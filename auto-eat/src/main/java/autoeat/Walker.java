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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Простой поиск пути (по блокам, со ступенькой вверх и спуском до 3) и ходьба по нему. */
final class Walker {
    enum Result { WALKING, ARRIVED, FAILED }

    private static final double REACH = 3.5;

    private List<BlockPos> path;
    private BlockPos target;
    private int index;
    private int stuck;
    private int repaths;
    private Vec3d last = Vec3d.ZERO;

    void reset(MinecraftClient client) {
        path = null;
        target = null;
        repaths = 0;
        release(client);
    }

    static void release(MinecraftClient client) {
        client.options.forwardKey.setPressed(false);
        client.options.jumpKey.setPressed(false);
    }

    static boolean inReach(ClientPlayerEntity player, BlockPos chest) {
        return player.getEyePos().distanceTo(Vec3d.ofCenter(chest)) <= REACH + 0.3;
    }

    Result tick(MinecraftClient client, BlockPos chest) {
        ClientPlayerEntity player = client.player;
        if (inReach(player, chest) && (player.isOnGround() || player.isTouchingWater())) {
            release(client);
            return Result.ARRIVED;
        }
        if (path == null || !chest.equals(target)) {
            target = chest;
            path = find(client.world, player.getBlockPos().up(player.getY() % 1 > 0.4 ? 1 : 0), chest);
            index = 0;
            stuck = 0;
            last = new Vec3d(player.getX(), player.getY(), player.getZ());
            if (path == null) return Result.FAILED;
        }
        while (index < path.size() - 1 && close(player, path.get(index))) index++;

        BlockPos next = path.get(index);
        double dx = next.getX() + 0.5 - player.getX();
        double dz = next.getZ() + 0.5 - player.getZ();
        double flat = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (MathHelper.atan2(dz, dx) * 180 / Math.PI) - 90f;
        Aim.turn(player, yaw, 10f);
        float error = Math.abs(MathHelper.wrapDegrees(yaw - player.getYaw()));
        // при медленном повороте идём только когда смотрим куда надо, иначе будем кружить
        boolean forward = flat > 0.15 && error < (flat > 1.2 ? 25f : 8f);
        client.options.forwardKey.setPressed(forward);
        client.options.jumpKey.setPressed(player.isTouchingWater()
                || forward && next.getY() > player.getY() + 0.6 && flat < 1.4);

        // раз в 2 секунды проверяем, что не застряли
        if (++stuck >= 60) {
            Vec3d now = new Vec3d(player.getX(), player.getY(), player.getZ());
            if (now.distanceTo(last) < 1.0) {
                path = null;
                release(client);
                if (++repaths > 3) return Result.FAILED;
            }
            last = now;
            stuck = 0;
        }
        return Result.WALKING;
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
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Map<BlockPos, BlockPos> parent = new HashMap<>();
        queue.add(start);
        parent.put(start, start);
        Vec3d goal = Vec3d.ofCenter(chest);
        while (!queue.isEmpty() && parent.size() < 30_000) {
            BlockPos at = queue.poll();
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
                    if (!parent.containsKey(next)) {
                        parent.put(next, at);
                        queue.add(next);
                    }
                    break;
                }
            }
        }
        return null;
    }
}
