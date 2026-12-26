package autoeat;

import com.google.gson.Gson;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.MathHelper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Обучаемая камера: запоминает твои повороты (как разгоняешься, тормозишь, ведёшь дугой,
 * перелетаешь) и наклон камеры при ходьбе, а потом поворачивает мод так же.
 */
final class CameraLearner {
    private static final int LIMIT = 300;       // сколько поворотов храним
    private static final int NEEDED = 15;       // с какого количества можно повторять
    private static final int LONGEST = 40;      // тиков в одном повороте
    private static final float STILL = 0.5f;    // меньше этого за тик — камера стоит
    private static final float SMALL = 3f;      // такие повороты не записываем и не разыгрываем
    private static final float MAX_STEP = 40f;  // потолок поворота за тик

    private static final Gson GSON = new Gson();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("auto_eat_camera.json");
    // строго после GSON и FILE: конструктор сразу читает файл
    private static final CameraLearner INSTANCE = new CameraLearner();

    /** Один поворот: по тикам доля пути вдоль прямой к цели и отклонение вбок (в долях длины). */
    private record Turn(float length, float[] along, float[] side) {}

    private static final class Memory {
        List<Turn> turns = new ArrayList<>();
        float walkPitch;
        long walkTicks;
    }

    private Memory memory;
    private boolean dirty;
    private final Random random = new Random();

    // запись
    private ClientPlayerEntity watched;
    private float lastYaw;
    private float lastPitch;
    private final List<float[]> points = new ArrayList<>(); // смещения от начала поворота
    private int quiet;

    // повтор
    private Turn playing;
    private int step;
    private float totalYaw;
    private float totalPitch;
    private float goalYaw;
    private float goalPitch;
    private int lastAge;

    static CameraLearner get() {
        return INSTANCE;
    }

    private CameraLearner() {
        load();
    }

    int samples() {
        return memory.turns.size();
    }

    boolean ready() {
        return memory.turns.size() >= NEEDED;
    }

    static int needed() {
        return NEEDED;
    }

    /** Наклон камеры при ходьбе, выученный у тебя. */
    float walkPitch(float fallback) {
        return Config.get().learnWalk && memory.walkTicks >= 100 ? memory.walkPitch : fallback;
    }

    /** Прерывает запись текущего поворота (меню, мод управляет сам). */
    void pause() {
        watched = null;
        points.clear();
        quiet = 0;
    }

    /** Вызывается каждый тик, пока камерой управляешь ты. */
    void watch(MinecraftClient client, ClientPlayerEntity player) {
        float yaw = player.getYaw();
        float pitch = player.getPitch();
        if (player != watched) {
            pause();
            watched = player;
            lastYaw = yaw;
            lastPitch = pitch;
            return;
        }
        float dy = MathHelper.wrapDegrees(yaw - lastYaw);
        float dp = pitch - lastPitch;
        lastYaw = yaw;
        lastPitch = pitch;

        if (client.options.forwardKey.isPressed() && Math.abs(pitch) < 60) {
            float weight = Math.max(0.005f, 1f / (memory.walkTicks + 1));
            memory.walkPitch += (pitch - memory.walkPitch) * weight;
            memory.walkTicks++;
            dirty = true;
        }

        double moved = Math.hypot(dy, dp);
        if (moved > 90) { // сервер повернул тебя сам
            points.clear();
            quiet = 0;
            return;
        }
        if (points.isEmpty() && moved < STILL) return;
        float[] previous = points.isEmpty() ? new float[2] : points.get(points.size() - 1);
        points.add(new float[] {previous[0] + dy, previous[1] + dp});
        quiet = moved < STILL ? quiet + 1 : 0;
        if (quiet >= 2 || points.size() >= LONGEST) {
            finish();
            points.clear();
            quiet = 0;
        }
    }

    private void finish() {
        int count = points.size() - quiet; // хвост, где камера стояла, не нужен
        if (count < 1) return;
        float[] end = points.get(count - 1);
        float length = (float) Math.hypot(end[0], end[1]);
        if (length < SMALL) return;
        double travelled = 0;
        float[] previous = new float[2];
        for (int i = 0; i < count; i++) {
            float[] p = points.get(i);
            travelled += Math.hypot(p[0] - previous[0], p[1] - previous[1]);
            previous = p;
        }
        if (length < travelled * 0.6) return; // крутился туда-сюда: это не поворот к цели

        float[] along = new float[count];
        float[] side = new float[count];
        float square = length * length;
        for (int i = 0; i < count; i++) {
            float[] p = points.get(i);
            along[i] = MathHelper.clamp((p[0] * end[0] + p[1] * end[1]) / square, -0.2f, 1.4f);
            side[i] = MathHelper.clamp((end[0] * p[1] - end[1] * p[0]) / square, -0.5f, 0.5f);
        }
        memory.turns.add(new Turn(length, along, side));
        if (memory.turns.size() > LIMIT) memory.turns.remove(0);
        dirty = true;
    }

    /**
     * Один тик поворота в твоей манере.
     *
     * @return сколько градусов ещё осталось; 0 — поворот закончен
     */
    float turn(ClientPlayerEntity player, float yaw, float pitch) {
        float dy = MathHelper.wrapDegrees(yaw - player.getYaw());
        float dp = pitch - player.getPitch();
        float length = (float) Math.hypot(dy, dp);

        boolean interrupted = player.age - lastAge > 1 || player.age < lastAge;
        lastAge = player.age;
        boolean moved = playing != null
                && Math.hypot(MathHelper.wrapDegrees(yaw - goalYaw), pitch - goalPitch) > 10;
        if (interrupted || moved) playing = null;

        if (playing == null) {
            if (length < SMALL) { // мелкая поправка
                apply(player, dy, dp);
                return 0;
            }
            playing = similar(length);
            step = 0;
            totalYaw = dy;
            totalPitch = dp;
            goalYaw = yaw;
            goalPitch = pitch;
        }

        float along = playing.along()[step];
        float side = playing.side()[step];
        step++;
        boolean done = step >= playing.along().length;
        // в конце записи along = 1 и side = 0, то есть приходим точно в цель
        float moveYaw = MathHelper.wrapDegrees(yaw - totalYaw * (1 - along) - totalPitch * side - player.getYaw());
        float movePitch = pitch - totalPitch * (1 - along) + totalYaw * side - player.getPitch();
        apply(player, moveYaw, movePitch);

        float left = (float) Math.hypot(MathHelper.wrapDegrees(yaw - player.getYaw()), pitch - player.getPitch());
        if (!done) return Math.max(1f, left);
        playing = null;
        return left < 1f ? 0 : left;
    }

    private static void apply(ClientPlayerEntity player, float dy, float dp) {
        float length = (float) Math.hypot(dy, dp);
        float part = length > MAX_STEP ? MAX_STEP / length : 1f;
        player.setYaw(player.getYaw() + dy * part);
        player.setPitch(MathHelper.clamp(player.getPitch() + dp * part, -90f, 90f));
    }

    /** Случайный из пяти записанных поворотов, самых близких по размаху. */
    private Turn similar(float length) {
        List<Turn> sorted = new ArrayList<>(memory.turns);
        sorted.sort((a, b) -> Double.compare(Math.abs(Math.log(a.length() / length)),
                Math.abs(Math.log(b.length() / length))));
        return sorted.get(random.nextInt(Math.min(5, sorted.size())));
    }

    void reset() {
        memory = new Memory();
        playing = null;
        pause();
        dirty = true;
        save();
    }

    private void load() {
        try {
            if (Files.exists(FILE)) memory = GSON.fromJson(Files.readString(FILE), Memory.class);
        } catch (IOException | RuntimeException e) {
            System.err.println("[auto_eat] не удалось прочитать камеру: " + e);
        }
        if (memory == null || memory.turns == null) memory = new Memory();
        memory.turns.removeIf(t -> t == null || !(t.length() >= SMALL) || t.along() == null || t.side() == null
                || t.along().length == 0 || t.along().length != t.side().length);
    }

    void save() {
        if (!dirty) return;
        try {
            Path temp = FILE.resolveSibling("auto_eat_camera.json.tmp");
            Files.writeString(temp, GSON.toJson(memory));
            Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
        } catch (IOException e) {
            System.err.println("[auto_eat] не удалось сохранить камеру: " + e);
        }
    }
}
