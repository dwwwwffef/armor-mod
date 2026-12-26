package autoeat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.BiPredicate;

/** Простой поиск пути (по блокам, со ступенькой вверх и спуском до 3) и ходьба по нему. */
final class Walker {
    enum Result { WALKING, ARRIVED, FAILED }

    private static final double REACH = 3.5;

    private record Node(BlockPos pos, double cost) {}

    private List<BlockPos> path;
    private BlockPos target;
    private int index;
    private int stuck;
    private int repaths;
    private Vec3d last = Vec3d.ZERO;
    private boolean holdingLeft;
    private boolean holdingRight;
    private boolean holdingBack;
    private double bestLeft;     // сколько точек пути оставалось в лучший момент
    private int noProgress;      // тиков без продвижения по пути
    private int fallback;        // тиков идти обычным способом после застревания
    private final Lively lively = new Lively();
    private boolean alive;       // живые мелочи: только на маршруте
    private boolean sneaking;

    void reset(MinecraftClient client) {
        path = null;
        target = null;
        repaths = 0;
        release(client);
    }

    /** Отпускает все клавиши движения, которые нажимал мод. */
    void release(MinecraftClient client) {
        client.options.forwardKey.setPressed(false);
        client.options.jumpKey.setPressed(false);
        if (holdingLeft) client.options.leftKey.setPressed(false);
        if (holdingRight) client.options.rightKey.setPressed(false);
        if (holdingBack) client.options.backKey.setPressed(false);
        holdingLeft = holdingRight = holdingBack = false;
        sneak(client, false);
        if (alive && client.player != null) client.player.setSprinting(false);
        Learner.get().pause("пауза");
    }

    private void sneak(MinecraftClient client, boolean on) {
        if (on || sneaking) client.options.sneakKey.setPressed(on);
        sneaking = on;
    }

    /** true, если боковую клавишу или «назад» нажал сам игрок, а не мод. */
    boolean playerOverrides(MinecraftClient client) {
        return client.options.backKey.isPressed() && !holdingBack
                || client.options.leftKey.isPressed() && !holdingLeft
                || client.options.rightKey.isPressed() && !holdingRight;
    }

    private void press(MinecraftClient client, boolean forward, boolean jump, boolean left, boolean right,
                       boolean back) {
        client.options.forwardKey.setPressed(forward);
        client.options.jumpKey.setPressed(jump);
        if (left || holdingLeft) client.options.leftKey.setPressed(left);
        if (right || holdingRight) client.options.rightKey.setPressed(right);
        if (back || holdingBack) client.options.backKey.setPressed(back);
        holdingLeft = left;
        holdingRight = right;
        holdingBack = back;
    }

    static boolean inReach(ClientPlayerEntity player, BlockPos chest) {
        return player.getEyePos().distanceTo(Vec3d.ofCenter(chest)) <= REACH + 0.3;
    }

    Result tick(MinecraftClient client, BlockPos chest) {
        ClientPlayerEntity player = client.player;
        alive = Config.get().learnWalk; // на складе тоже по-твоему: камера, спринт, прыжки
        if (inReach(player, chest) && (player.isOnGround() || player.isTouchingWater())) {
            release(client);
            return Result.ARRIVED;
        }
        if (path == null || !chest.equals(target)) {
            target = chest;
            path = find(client.world, player.getBlockPos().up(player.getY() % 1 > 0.4 ? 1 : 0), chest);
            index = 0;
            stuck = 0;
            bestLeft = Double.MAX_VALUE;
            noProgress = 0;
            fallback = 0;
            last = new Vec3d(player.getX(), player.getY(), player.getZ());
            if (path == null) return Result.FAILED;
        }
        while (index < path.size() - 1 && (close(player, path.get(index))
                || alive && (passed(player) || nearer(player)))) index++;

        if (alive) lively.tick(player);
        move(client, null);

        // раз в 2 секунды проверяем, что не застряли
        if (++stuck >= 60) {
            Vec3d now = new Vec3d(player.getX(), player.getY(), player.getZ());
            if (now.distanceTo(last) < 1.0) {
                path = null;
                fallback = 0;
                release(client);
                if (++repaths > 3) return Result.FAILED;
            }
            last = now;
            stuck = 0;
        }
        return Result.WALKING;
    }

    /**
     * Один тик ходьбы по готовому пути мода на сундуки.
     *
     * @param jumps на каких шагах ты обычно прыгаешь (из записанных троп); может быть null
     */
    Result follow(MinecraftClient client, List<BlockPos> route, BiPredicate<BlockPos, BlockPos> jumps) {
        ClientPlayerEntity player = client.player;
        if (route != path) { // путь перестроен: продолжаем с ближайшей точки
            path = route;
            target = null;
            index = 0;
            double best = Double.MAX_VALUE;
            for (int i = 0; i < path.size(); i++) {
                double d = path.get(i).getSquaredDistance(player.getBlockPos());
                if (d < best) {
                    best = d;
                    index = i;
                }
            }
            bestLeft = Double.MAX_VALUE;
            noProgress = 0;
        }
        while (index < path.size() - 1 && (close(player, path.get(index)) || passed(player)
                || nearer(player))) index++;
        BlockPos end = path.get(path.size() - 1);
        if (index == path.size() - 1 && distance(player, end) < 0.4 && Math.abs(end.getY() - player.getY()) < 1.2) {
            return Result.ARRIVED;
        }
        alive = true;
        lively.tick(player);
        move(client, jumps);
        if (++stuck >= 60) {
            Vec3d now = new Vec3d(player.getX(), player.getY(), player.getZ());
            if (now.distanceTo(last) < 1.0) fallback = 40; // застрял: идём без модели, точнее
            last = now;
            stuck = 0;
        }
        return Result.WALKING;
    }

    private static double distance(ClientPlayerEntity player, BlockPos node) {
        return Math.hypot(node.getX() + 0.5 - player.getX(), node.getZ() + 0.5 - player.getZ());
    }

    /** Точку чуть проскочили: не разворачиваемся назад, а идём к следующей. */
    private boolean passed(ClientPlayerEntity player) {
        BlockPos node = path.get(index);
        BlockPos after = path.get(index + 1);
        return Math.abs(node.getY() - player.getY()) < 1.0 && distance(player, node) < 1.2
                && distance(player, after) < Math.hypot(after.getX() - node.getX(), after.getZ() - node.getZ());
    }

    /** Следующая точка уже ближе текущей: идём по прямой и не возвращаемся назад. */
    private boolean nearer(ClientPlayerEntity player) {
        BlockPos node = path.get(index);
        BlockPos after = path.get(index + 1);
        return after.getY() == node.getY() && Math.abs(node.getY() - player.getY()) < 0.6
                && distance(player, node) < 2.5 && distance(player, after) < distance(player, node);
    }

    /** Самая дальняя из ближних точек пути, до которой можно пройти по прямой. */
    private BlockPos ahead(World world, ClientPlayerEntity player) {
        BlockPos best = path.get(index);
        for (int i = index; i <= Math.min(path.size() - 1, index + 6); i++) {
            BlockPos node = path.get(i);
            if (Math.abs(node.getY() - player.getY()) > 0.6 || !clearLine(world, player, node)) break;
            best = node;
        }
        return best;
    }

    private static boolean clearLine(World world, ClientPlayerEntity player, BlockPos to) {
        double dx = to.getX() + 0.5 - player.getX();
        double dz = to.getZ() + 0.5 - player.getZ();
        double length = Math.hypot(dx, dz);
        if (length < 0.4) return true;
        for (double d = 0.4; d <= length; d += 0.4) {
            for (double side = -0.3; side <= 0.3; side += 0.6) { // ширина игрока
                BlockPos cell = BlockPos.ofFloored(player.getX() + (dx * d - dz * side) / length, to.getY(),
                        player.getZ() + (dz * d + dx * side) / length);
                if (!standable(world, cell)) return false;
            }
        }
        return true;
    }

    private void move(MinecraftClient client, BiPredicate<BlockPos, BlockPos> jumps) {
        ClientPlayerEntity player = client.player;
        BlockPos next = path.get(index);
        double dx = next.getX() + 0.5 - player.getX();
        double dz = next.getZ() + 0.5 - player.getZ();
        double flat = Math.sqrt(dx * dx + dz * dz);
        // камеру ведём не на ближайший блок, а дальше по пути, пока туда можно идти прямо
        BlockPos aim = alive ? ahead(client.world, player) : next;
        double ax = aim.getX() + 0.5 - player.getX();
        double az = aim.getZ() + 0.5 - player.getZ();
        double reach = Math.hypot(ax, az);
        float yaw = (float) (MathHelper.atan2(az, ax) * 180 / Math.PI) - 90f;
        float error = Math.abs(MathHelper.wrapDegrees(yaw - player.getYaw()));
        // мелкое отклонение на ходу не поправляем: камера не дёргается
        if (!alive || error > 6f || reach < 1.5) {
            Aim.turn(player, yaw, CameraLearner.get().walkPitch(10f));
            error = Math.abs(MathHelper.wrapDegrees(yaw - player.getYaw()));
        }
        // при медленном повороте идём только когда смотрим куда надо, иначе будем кружить
        boolean forward = flat > 0.15 && error < (reach > 2 ? 40f : reach > 1.2 ? 25f : 8f);
        boolean jump = player.isTouchingWater()
                || forward && next.getY() > player.getY() + 0.6 && flat < 1.4;
        boolean leap = jumps != null && index > 0 && jumps.test(path.get(index - 1), next);
        if (leap && forward && player.isOnGround() && distance(player, path.get(index - 1)) < 0.8) jump = true;

        // продвижение по пути: если модель топчется, на время берём обычную ходьбу
        double remaining = path.size() - index;
        if (remaining < bestLeft) {
            bestLeft = remaining;
            noProgress = 0;
        } else if (++noProgress > 30) {
            fallback = 40;
            noProgress = 0;
        }
        if (fallback > 0) fallback--;

        Config c = Config.get();
        int action = -1;
        if (c.learnWalk) {
            BlockPos goal = path.get(Math.min(path.size() - 1, index + 2));
            Vec3d point = new Vec3d(goal.getX() + 0.5, goal.getY(), goal.getZ() + 0.5);
            // у самого конца пути и при развороте модель не управляет: нужна точность
            boolean drive = fallback == 0 && !leap && remaining > 2 && error < 30f;
            // клавиши мода за твою манеру не принимаем: учим веса только когда ведёт модель
            if (drive) action = Learner.get().tick(client, player, point, true);
            else Learner.get().pause("обычная ходьба");
        }
        // бежать и прыгать на ходу можно только по ровному прямому участку
        boolean open = c.learnWalk && forward && error < 15f && straight(player);
        if (action == Learner.FORWARD_JUMP && !open && !jump) action = Learner.FORWARD;
        if (open && Learner.get().likesSprint()) player.setSprinting(true);
        else if (c.learnWalk) player.setSprinting(false);
        if (alive) {
            boolean clear = forward && error < 15f && !leap && straight(player);
            // спринт — где можно идти прямо; прыжки — только на ровном прямом участке
            player.setSprinting(forward && !leap && error < 25f && reach > 1.8 && lively.sprint()
                    && (target == null || path.size() - index > 3)); // у сундука не разгоняемся
            if (clear && lively.hop()) jump = true;
            if (lively.quiet()) {
                if (action == Learner.FORWARD_JUMP) action = Learner.FORWARD;
            } else if (action == Learner.FORWARD_JUMP && !open && !jump) {
                action = Learner.FORWARD;
            }
            // красться только по ровному: перед прыжком нужна полная скорость
            sneak(client, lively.sneak() && !jump && !leap);
        }
        if (action >= 0 && Learner.safe(client.world, player, action)) {
            press(client,
                    action <= Learner.FORWARD_RIGHT,
                    action == Learner.FORWARD_JUMP || jump,
                    action == Learner.FORWARD_LEFT || action == Learner.LEFT,
                    action == Learner.FORWARD_RIGHT || action == Learner.RIGHT,
                    action == Learner.BACK);
        } else {
            press(client, forward, jump, false, false, false);
        }
    }

    /** Следующие несколько блоков пути идут по прямой и на одной высоте. */
    private boolean straight(ClientPlayerEntity player) {
        if (index + 4 >= path.size()) return false;
        BlockPos first = path.get(index);
        BlockPos step = path.get(index + 1).subtract(first);
        if (Math.abs(first.getY() - player.getY()) > 0.6) return false;
        for (int i = index + 1; i <= index + 4; i++) {
            if (step.getY() != 0 || !path.get(i).subtract(path.get(i - 1)).equals(step)) return false;
        }
        return true;
    }

    private static boolean close(ClientPlayerEntity player, BlockPos node) {
        double dx = node.getX() + 0.5 - player.getX();
        double dz = node.getZ() + 0.5 - player.getZ();
        return dx * dx + dz * dz < 0.16 && Math.abs(node.getY() - player.getY()) < 1.0;
    }

    private static boolean passable(World world, BlockPos pos) {
        if (world.getFluidState(pos).isIn(FluidTags.LAVA)) return false;
        VoxelShape shape = world.getBlockState(pos).getCollisionShape(world, pos);
        return shape.isEmpty() || shape.getMax(Direction.Axis.Y) <= 0.2;
    }

    private static boolean standable(World world, BlockPos pos) {
        return passable(world, pos) && passable(world, pos.up()) && !passable(world, pos.down())
                && !world.getFluidState(pos.down()).isIn(FluidTags.LAVA);
    }

    private static List<BlockPos> find(World world, BlockPos start, BlockPos chest) {
        TrailMap.refresh();
        // Дейкстра: шаги по твоим записанным тропам дешевле, поэтому путь их предпочитает
        PriorityQueue<Node> queue = new PriorityQueue<>((x, y) -> Double.compare(x.cost(), y.cost()));
        Map<BlockPos, BlockPos> parent = new HashMap<>();
        Map<BlockPos, Double> costs = new HashMap<>();
        queue.add(new Node(start, 0));
        costs.put(start, 0.0);
        parent.put(start, start);
        Vec3d goal = Vec3d.ofCenter(chest);
        while (!queue.isEmpty() && parent.size() < 30_000) {
            Node node = queue.poll();
            BlockPos at = node.pos();
            if (node.cost() > costs.get(at)) continue;
            if (new Vec3d(at.getX() + 0.5, at.getY() + 1.62, at.getZ() + 0.5).distanceTo(goal) <= REACH) {
                List<BlockPos> result = new ArrayList<>();
                for (BlockPos p = at; !p.equals(start); p = parent.get(p)) result.add(p);
                if (result.isEmpty()) result.add(at);
                Collections.reverse(result);
                return result;
            }
            for (Direction side : Direction.Type.HORIZONTAL) {
                BlockPos flat = at.offset(side);
                for (int dy = 1; dy >= -3; dy--) {
                    BlockPos next = flat.up(dy);
                    if (!standable(world, next)) continue;
                    if (dy == 1 && !passable(world, at.up(2))) continue;          // некуда прыгать
                    if (dy < 0 && !passable(world, flat.up()))  continue;          // мешает блок над краем
                    if (dy < -1 && !passable(world, flat)) continue;
                    double cost = node.cost() + (TrailMap.walked(at, next) ? 0.6 : 1.0);
                    if (cost < costs.getOrDefault(next, Double.MAX_VALUE)) {
                        costs.put(next, cost);
                        parent.put(next, at);
                        queue.add(new Node(next, cost));
                    }
                    break;
                }
            }
        }
        return null;
    }
}
