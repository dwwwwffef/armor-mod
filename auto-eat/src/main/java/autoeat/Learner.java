package autoeat;

import com.google.gson.Gson;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Онлайн Q-обучение с линейной аппроксимацией: у каждого действия свой вектор весов.
 * Память фиксирована (ACTIONS x FEATURES чисел), таблица не растёт.
 */
final class Learner {
    static final int FORWARD = 0, FORWARD_JUMP = 1, FORWARD_LEFT = 2, FORWARD_RIGHT = 3,
            LEFT = 4, RIGHT = 5, BACK = 6;
    static final String[] NAMES = {"вперёд", "вперёд+прыжок", "вперёд-влево", "вперёд-вправо",
            "влево", "вправо", "назад"};
    private static final int ACTIONS = 7;
    private static final int FEATURES = 17;
    private static final int INTERVAL = 4;      // решение раз в 4 тика (0.2 с)
    private static final double ALPHA = 0.05;
    private static final double GAMMA = 0.8;
    private static final double LIMIT = 10.0;

    private static final Gson GSON = new Gson();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("auto_eat_brain.json");
    // строго после GSON и FILE: конструктор сразу читает файл
    private static final Learner INSTANCE = new Learner();

    /** То, что лежит в JSON. */
    private static final class Brain {
        int version = 1;
        long steps;
        double[][] weights;
        double[][] style;      // твоя манера: какие клавиши ты жмёшь в какой обстановке
        long styleSteps;
        double sprint;         // доля времени со спринтом при беге вперёд
        List<int[]> runs = new ArrayList<>();    // твои отрезки спринта: {тиков, с прыжками 0/1}
        List<Integer> walks = new ArrayList<>(); // перерывы между ними, тиков
        long forwardTicks;                       // сколько тиков ты шёл вперёд
    }

    private static final int STYLE_NEEDED = 150; // около 30 секунд твоей ходьбы

    private Brain brain;
    private final Random random = new Random();
    private boolean dirty;

    private double[] previous;      // признаки в момент прошлого решения
    private Vec3d previousPos;
    private Vec3d previousDirection;
    private float previousHealth;
    private int action = -1;
    private int timer;
    private int still;              // сколько решений подряд почти не двигались
    private boolean controlling;
    // клавиши за интервал, пока ходишь ты
    private int held, heldForward, heldLeft, heldRight, heldBack, heldSprint;
    private boolean jumped;

    // текущий отрезок бега или шага
    private boolean runSprint;
    private int runTicks, runJumps;

    double lastReward;
    String status = "ожидание";

    static Learner get() {
        return INSTANCE;
    }

    private Learner() {
        load();
    }

    long steps() {
        return brain.steps;
    }

    long styleSteps() {
        return brain.styleSteps;
    }

    boolean styleReady() {
        return brain.styleSteps >= STYLE_NEEDED;
    }

    /** Бегаешь ли ты обычно со спринтом. */
    boolean likesSprint() {
        return styleReady() && brain.sprint > 0.5;
    }

    String actionName() {
        return action < 0 ? "-" : NAMES[action];
    }

    double epsilon() {
        return Math.max(0.03, 0.15 * Math.pow(0.5, brain.steps / 3000.0));
    }

    /** Каждый тик, пока ты идёшь вперёд: запоминаем, сколько длится спринт и сколько перерывы. */
    void watchSprint(boolean sprinting, boolean jumping) {
        // слишком длинный отрезок делим, чтобы бег без перерывов тоже запоминался
        if (runTicks > 0 && (sprinting != runSprint || runTicks >= 200)) endRun();
        runSprint = sprinting;
        runTicks++;
        if (jumping) runJumps++;
        brain.forwardTicks++;
        dirty = true;
    }

    void endRun() {
        if (runTicks >= 5) { // мигания короче четверти секунды не считаем
            if (runSprint) brain.runs.add(new int[] {runTicks, runJumps * 8 > runTicks ? 1 : 0});
            else brain.walks.add(runTicks);
            if (brain.runs.size() > 100) brain.runs.remove(0);
            if (brain.walks.size() > 100) brain.walks.remove(0);
        }
        runTicks = runJumps = 0;
    }

    /** Достаточно ли записано (около минуты ходьбы вперёд). */
    boolean sprintReady() {
        return brain.forwardTicks >= 1200;
    }

    int runCount() {
        return brain.runs.size();
    }

    /** Случайный из твоих отрезков спринта; null — ты не спринтишь. */
    int[] someRun(Random r) {
        return brain.runs.isEmpty() ? null : brain.runs.get(r.nextInt(brain.runs.size()));
    }

    /** Случайный из твоих перерывов; 0 — бежишь без перерывов. */
    int someWalk(Random r) {
        return brain.walks.isEmpty() ? 0 : brain.walks.get(r.nextInt(brain.walks.size()));
    }

    /** Пауза: прошлый переход забываем, чтобы не учиться на разрыве (меню, чат, телепорт). */
    void pause(String why) {
        endRun();
        previous = null;
        action = -1;
        timer = 0;
        still = 0;
        forget();
        status = why;
    }

    /**
     * Один тик обучения.
     *
     * @param target  точка, к которой идём; null — ты ходишь сам, целью считается направление взгляда
     * @param control true — действие выбирает обучаемая модель, false — только наблюдаем за клавишами
     * @return действие для выполнения или -1
     */
    int tick(MinecraftClient client, ClientPlayerEntity player, Vec3d target, boolean control) {
        Config c = Config.get();
        boolean train = c.learnTrain;
        if (previous != null && control != controlling) pause(status);
        controlling = control;
        status = control ? (train ? "идёт и учится" : "идёт по весам") : "учится, наблюдая";

        Vec3d pos = new Vec3d(player.getX(), player.getY(), player.getZ());
        Vec3d goal = target != null ? target : pos.add(direction(player.getYaw()).multiply(4));
        if (!control) remember(client, player);

        if (previous != null && ++timer >= INTERVAL) {
            Vec3d moved = pos.subtract(previousPos);
            if (moved.horizontalLength() > 5) { // телепорт или откат сервера
                pause(status);
            } else {
                double flat = moved.horizontalLength();
                still = flat < 0.1 ? still + 1 : 0;
                double progress = moved.x * previousDirection.x + moved.z * previousDirection.z;
                double reward = 1.5 * MathHelper.clamp(progress, -1.0, 1.0);
                if (player.horizontalCollision) reward -= 0.4;
                if (flat < 0.1) reward -= 0.3;               // стоит на месте
                if (still >= 3) reward -= 0.5;               // застрял
                reward -= Math.min(2.0, Math.max(0, previousHealth - player.getHealth()) * 0.5);
                lastReward = reward;
                int taken = control ? action : observed();
                if (train && !control && taken >= 0) imitate(previous, taken);
                if (train && taken >= 0) {
                    update(previous, taken, reward, features(client, player, goal));
                }
                previous = null;
            }
        }

        if (previous == null) {
            previous = features(client, player, goal);
            previousPos = pos;
            Vec3d to = new Vec3d(goal.x - pos.x, 0, goal.z - pos.z);
            previousDirection = to.lengthSquared() < 1e-6 ? direction(player.getYaw()) : to.normalize();
            previousHealth = player.getHealth();
            timer = 0;
            forget();
            action = control ? choose(client, player, previous, train) : -1;
        }
        return action;
    }

    private int choose(MinecraftClient client, ClientPlayerEntity player, double[] x, boolean explore) {
        // идём свободно — выбираем клавиши так же часто, как ты; упёрлись — выручают веса
        if (styleReady() && still < 2 && !player.horizontalCollision) {
            int mine = mimic(client.world, player, x);
            if (mine >= 0) return mine;
        }
        boolean exploring = explore && random.nextDouble() < epsilon();
        int best = -1;
        double bestValue = -Double.MAX_VALUE;
        int allowed = 0;
        for (int a = 0; a < ACTIONS; a++) {
            if (!safe(client.world, player, a)) continue;
            allowed++;
            if (exploring) {
                // равновероятный выбор одного из разрешённых действий
                if (random.nextInt(allowed) == 0) best = a;
            } else {
                double q = value(a, x);
                if (q > bestValue) {
                    bestValue = q;
                    best = a;
                }
            }
        }
        return best;
    }

    /** Случайное действие с теми вероятностями, с какими так поступаешь ты (только вперёд). */
    private int mimic(World world, ClientPlayerEntity player, double[] x) {
        double[] p = chances(x);
        double total = 0;
        for (int a = 0; a <= FORWARD_RIGHT; a++) {
            if (p[a] < 0.03 || !safe(world, player, a)) p[a] = 0;
            total += p[a];
        }
        double pick = random.nextDouble() * total;
        for (int a = 0; a <= FORWARD_RIGHT; a++) {
            pick -= p[a];
            if (p[a] > 0 && pick <= 0) return a;
        }
        return -1;
    }

    private double[] chances(double[] x) {
        double[] p = new double[ACTIONS];
        double max = -Double.MAX_VALUE;
        for (int a = 0; a < ACTIONS; a++) {
            for (int i = 0; i < FEATURES; i++) p[a] += brain.style[a][i] * x[i];
            max = Math.max(max, p[a]);
        }
        double sum = 0;
        for (int a = 0; a < ACTIONS; a++) sum += p[a] = Math.exp(p[a] - max);
        for (int a = 0; a < ACTIONS; a++) p[a] /= sum;
        return p;
    }

    /** Учимся поступать как ты. */
    private void imitate(double[] x, int taken) {
        double[] p = chances(x);
        double norm = 0;
        for (double v : x) norm += v * v;
        for (int a = 0; a < ACTIONS; a++) {
            double error = (a == taken ? 1 : 0) - p[a];
            for (int i = 0; i < FEATURES; i++) {
                double w = brain.style[a][i] + 0.3 * error * x[i] / Math.max(1.0, norm);
                brain.style[a][i] = MathHelper.clamp(w, -LIMIT, LIMIT);
            }
        }
        if (taken <= FORWARD_RIGHT && held > 0) {
            double share = (double) heldSprint / held;
            brain.sprint += (share - brain.sprint) * Math.max(0.01, 1.0 / (brain.styleSteps + 1));
        }
        brain.styleSteps++;
        dirty = true;
    }

    private double value(int a, double[] x) {
        double sum = 0;
        for (int i = 0; i < FEATURES; i++) sum += brain.weights[a][i] * x[i];
        return sum;
    }

    private void update(double[] x, int a, double reward, double[] next) {
        double best = -Double.MAX_VALUE;
        for (int b = 0; b < ACTIONS; b++) best = Math.max(best, value(b, next));
        double error = reward + GAMMA * MathHelper.clamp(best, -LIMIT, LIMIT) - value(a, x);
        if (!Double.isFinite(error)) {
            reset();
            return;
        }
        error = MathHelper.clamp(error, -2.0, 2.0);
        double norm = 0;
        for (double v : x) norm += v * v;
        for (int i = 0; i < FEATURES; i++) {
            double w = brain.weights[a][i] + ALPHA * error * x[i] / Math.max(1.0, norm);
            brain.weights[a][i] = Double.isFinite(w) ? MathHelper.clamp(w, -LIMIT, LIMIT) : 0;
        }
        brain.steps++;
        dirty = true;
    }

    private double[] features(MinecraftClient client, ClientPlayerEntity player, Vec3d goal) {
        World world = client.world;
        float yaw = player.getYaw();
        double dx = goal.x - player.getX();
        double dz = goal.z - player.getZ();
        float wanted = (float) (MathHelper.atan2(dz, dx) * 180 / Math.PI) - 90f;
        double error = Math.toRadians(MathHelper.wrapDegrees(wanted - yaw));
        BlockPos ahead = cell(player, yaw, 0.8);
        boolean feet = solid(world, ahead);
        boolean head = solid(world, ahead.up());
        boolean step = feet && !head && !solid(world, ahead.up(2));
        int drop = drop(world, ahead);

        return new double[] {
                1.0,
                Math.sin(error),
                Math.cos(error),
                Math.min(Math.sqrt(dx * dx + dz * dz), 8) / 8,
                MathHelper.clamp(goal.y - player.getY(), -3, 3) / 3,
                feet ? 1 : 0,
                head ? 1 : 0,
                step ? 1 : 0,
                Math.min(drop, 4) / 4.0,
                solid(world, cell(player, yaw - 90, 0.8)) ? 1 : 0,
                solid(world, cell(player, yaw + 90, 0.8)) ? 1 : 0,
                Math.min(player.getVelocity().horizontalLength() * 4, 1),
                player.horizontalCollision ? 1 : 0,
                Math.min(still, 5) / 5.0,
                player.hurtTime > 0 ? 1 : 0,
                player.isOnGround() ? 1 : 0,
                player.isTouchingWater() ? 1 : 0
        };
    }

    /** Нельзя выбирать действие, которое ведёт в лаву или с высоты больше 3 блоков. */
    static boolean safe(World world, ClientPlayerEntity player, int a) {
        float yaw = player.getYaw() + switch (a) {
            case FORWARD_LEFT -> -45f;
            case FORWARD_RIGHT -> 45f;
            case LEFT -> -90f;
            case RIGHT -> 90f;
            case BACK -> 180f;
            default -> 0f;
        };
        BlockPos next = cell(player, yaw, 0.8);
        if (world.getFluidState(next).isIn(FluidTags.LAVA)) return false;
        return solid(world, next) || drop(world, next) <= 3;
    }

    private static Vec3d direction(float yaw) {
        double r = Math.toRadians(yaw);
        return new Vec3d(-Math.sin(r), 0, Math.cos(r));
    }

    private static BlockPos cell(ClientPlayerEntity player, float yaw, double distance) {
        Vec3d d = direction(yaw);
        return BlockPos.ofFloored(player.getX() + d.x * distance, player.getY() + 0.2,
                player.getZ() + d.z * distance);
    }

    private static boolean solid(World world, BlockPos pos) {
        return !world.getBlockState(pos).getCollisionShape(world, pos).isEmpty();
    }

    /** Сколько пустых блоков под клеткой (0..5); лава считается бездной. */
    private static int drop(World world, BlockPos pos) {
        for (int down = 1; down <= 5; down++) {
            BlockPos under = pos.down(down);
            if (world.getFluidState(under).isIn(FluidTags.LAVA)) return 5;
            if (solid(world, under) || world.getFluidState(under).isIn(FluidTags.WATER)) return down - 1;
        }
        return 5;
    }

    /** Копим клавиши каждый тик, чтобы не пропустить короткий прыжок. */
    private void remember(MinecraftClient client, ClientPlayerEntity player) {
        held++;
        if (client.options.forwardKey.isPressed()) heldForward++;
        if (client.options.leftKey.isPressed()) heldLeft++;
        if (client.options.rightKey.isPressed()) heldRight++;
        if (client.options.backKey.isPressed()) heldBack++;
        if (client.options.jumpKey.isPressed()) jumped = true;
        if (player.isSprinting()) heldSprint++;
    }

    private void forget() {
        held = heldForward = heldLeft = heldRight = heldBack = heldSprint = 0;
        jumped = false;
    }

    /** Что ты делал большую часть интервала. */
    private int observed() {
        boolean f = heldForward * 2 > held;
        boolean l = heldLeft * 2 > held;
        boolean r = heldRight * 2 > held;
        boolean b = heldBack * 2 > held;
        if (f && jumped) return FORWARD_JUMP;
        if (f && l) return FORWARD_LEFT;
        if (f && r) return FORWARD_RIGHT;
        if (f) return FORWARD;
        if (l) return LEFT;
        if (r) return RIGHT;
        if (b) return BACK;
        return -1;
    }

    /** Начальные веса: уже умеет идти вперёд и прыгать на ступеньку, дальше подстраивается. */
    private static double[][] initial() {
        double[][] w = new double[ACTIONS][FEATURES];
        w[FORWARD][0] = 0.6;
        w[FORWARD][2] = 0.6;
        w[FORWARD][5] = -0.6;
        w[FORWARD_JUMP][0] = 0.3;
        w[FORWARD_JUMP][2] = 0.4;
        w[FORWARD_JUMP][7] = 1.5;
        w[FORWARD_LEFT][0] = 0.3;
        w[FORWARD_LEFT][1] = -0.5;
        w[FORWARD_LEFT][10] = 0.3;
        w[FORWARD_RIGHT][0] = 0.3;
        w[FORWARD_RIGHT][1] = 0.5;
        w[FORWARD_RIGHT][9] = 0.3;
        w[LEFT][0] = -0.3;
        w[RIGHT][0] = -0.3;
        w[BACK][0] = -0.8;
        return w;
    }

    void reset() {
        runTicks = runJumps = 0;
        brain = new Brain();
        brain.weights = initial();
        brain.style = new double[ACTIONS][FEATURES];
        lastReward = 0;
        pause("память сброшена");
        dirty = true;
        save();
    }

    private void load() {
        try {
            if (Files.exists(FILE)) brain = GSON.fromJson(Files.readString(FILE), Brain.class);
        } catch (IOException | RuntimeException e) {
            System.err.println("[auto_eat] не удалось прочитать веса: " + e);
        }
        if (!valid(brain)) {
            brain = new Brain();
            brain.weights = initial();
        }
        if (brain.runs == null) brain.runs = new ArrayList<>();
        if (brain.walks == null) brain.walks = new ArrayList<>();
        brain.runs.removeIf(r -> r == null || r.length != 2 || r[0] < 1);
        brain.walks.removeIf(w -> w == null || w < 1);
        if (!shaped(brain.style)) { // память от прошлой версии: манеры в ней ещё нет
            brain.style = new double[ACTIONS][FEATURES];
            brain.styleSteps = 0;
            brain.sprint = 0;
        }
    }

    private static boolean valid(Brain b) {
        return b != null && b.version == 1 && shaped(b.weights);
    }

    private static boolean shaped(double[][] table) {
        if (table == null || table.length != ACTIONS) return false;
        for (double[] row : table) {
            if (row == null || row.length != FEATURES) return false;
            for (double v : row) {
                if (!Double.isFinite(v) || Math.abs(v) > LIMIT) return false;
            }
        }
        return true;
    }

    void save() {
        if (!dirty) return;
        try {
            Path temp = FILE.resolveSibling("auto_eat_brain.json.tmp");
            Files.writeString(temp, GSON.toJson(brain));
            Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
        } catch (IOException e) {
            System.err.println("[auto_eat] не удалось сохранить веса: " + e);
        }
    }
}
