package wardenchests;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.World;

/**
 * A walking path to the next chest of the route, going round walls and wardens (A* over the
 * loaded blocks, with the real heights of slabs and other partial blocks).
 * The search is spread over several ticks so the game does not stutter.
 */
final class PathFinder {
    private static final long BUDGET = 2_500_000L; // nanoseconds of each tick spent searching
    private static final int LIMIT = 60_000;
    private static final long REFRESH = 10_000L;
    /** What has already been looked up in this search; blocks are read many times otherwise. */
    /** Height a player would stand at in each block, NaN where standing is impossible. */
    private static final Map<BlockPos, Double> FLOORS = new HashMap<>();
    private static final double WARDEN_BLOCKED = 5.0;
    private static boolean wardenOnTheWay;

    /** Health the player keeps after any fall the path asks for: three and a half hearts. */
    private static final float KEPT_HEALTH = 7.0F;
    private static double budget; // fall damage the path may cost
    private static float healthThen;
    private static Map<BlockPos, Double> damages;
    private static double pathDamage;

    private record Node(BlockPos pos, double cost, double estimate) {
    }

    private static PriorityQueue<Node> open;
    private static Map<BlockPos, Double> costs;
    private static Map<BlockPos, BlockPos> parents;
    private static BlockPos goal;
    private static double stopAt; // close enough from this far; 0 = walk right up to the chest
    private static BlockPos closest;
    private static double closestAway;
    private static int expanded;

    private static List<BlockPos> path = new ArrayList<>();
    private static BlockPos pathGoal;
    private static World pathWorld;
    private static boolean complete;
    private static long finished;

    private PathFinder() {
    }

    /** The blocks to walk through towards the chest; empty until a search has finished. */
    static List<BlockPos> path(BlockPos chest) {
        return chest.equals(pathGoal) && pathWorld == MinecraftClient.getInstance().world ? path : List.of();
    }

    /** False when the path only leads part of the way. */
    static boolean complete() {
        return complete;
    }

    static void tick(MinecraftClient client, BlockPos chest, double reach, List<Vec3d> wardens) {
        World world = client.world;
        boolean otherReach = reach != stopAt;
        stopAt = reach;
        if (open != null && (!chest.equals(goal) || world != pathWorld || otherReach)) {
            open = null;
        }
        if (open == null) {
            boolean fresh = !otherReach && chest.equals(pathGoal) && world == pathWorld
                    && (complete || System.currentTimeMillis() - finished < REFRESH) && onPath(client);
            // A warden has walked onto the path: find another one.
            boolean blocked = chest.equals(pathGoal) && System.currentTimeMillis() - finished > 1000
                    && path.stream().anyMatch(q -> nearestWarden(q, wardens) < WARDEN_BLOCKED);
            // After losing health the falls of the old path may be too much.
            if (!fresh || blocked || client.player.getHealth() < healthThen - 1.5F) {
                start(client, chest);
            }
        }
        if (open != null) {
            search(world, wardens);
        }
    }

    private static boolean onPath(MinecraftClient client) {
        BlockPos me = client.player.getBlockPos();
        return path.stream().anyMatch(p -> p.getSquaredDistance(me) <= 64); // room to walk one's own way
    }

    private static void start(MinecraftClient client, BlockPos chest) {
        World world = client.world;
        // The half block covers standing on slabs; going down covers being in mid-jump.
        BlockPos from = BlockPos.ofFloored(client.player.getX(), client.player.getY() + 0.2, client.player.getZ());
        FLOORS.clear();
        if (Double.isNaN(floor(world, from))) {
            from = besideStart(world, client, from);
        }
        if (world != pathWorld) {
            path = new ArrayList<>();
            pathGoal = null;
        }
        pathWorld = world;
        FLOORS.clear();
        wardenOnTheWay = false;
        goal = chest;
        open = new PriorityQueue<>((a, b) -> Double.compare(a.estimate(), b.estimate()));
        costs = new HashMap<>();
        damages = new HashMap<>();
        healthThen = client.player.getHealth();
        budget = Math.max(0, healthThen - KEPT_HEALTH);
        parents = new HashMap<>();
        closest = from;
        closestAway = Double.MAX_VALUE;
        expanded = 0;
        costs.put(from, 0.0);
        open.add(new Node(from, 0.0, away(from)));
    }

    /** The closest block to stand in next to the player, on the same level before lower ones. */
    private static BlockPos besideStart(World world, MinecraftClient client, BlockPos at) {
        for (int down = 0; down <= 3; down++) {
            BlockPos best = null;
            double nearest = Double.MAX_VALUE;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos next = at.add(dx, -down, dz);
                    double x = next.getX() + 0.5 - client.player.getX();
                    double z = next.getZ() + 0.5 - client.player.getZ();
                    if (x * x + z * z < nearest && !Double.isNaN(floor(world, next))) {
                        nearest = x * x + z * z;
                        best = next;
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return at;
    }

    /** Height counts double: a spot right under the chest is not near it. */
    private static double away(BlockPos pos) {
        double dx = pos.getX() - goal.getX();
        double dy = (pos.getY() - goal.getY()) * 2.0;
        double dz = pos.getZ() - goal.getZ();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static boolean reached(BlockPos pos) {
        int dx = Math.abs(pos.getX() - goal.getX());
        int dz = Math.abs(pos.getZ() - goal.getZ());
        int dy = pos.getY() - goal.getY();
        // Within sight of the hologram, with eyes 1.6 above the floor.
        if (stopAt > 0 && Math.abs(dy) <= 2 && Vec3d.ofCenter(goal).distanceTo(new Vec3d(pos.getX() + 0.5, pos.getY() + 1.6,
                pos.getZ() + 0.5)) <= stopAt) {
            return true;
        }
        return dx + dz == 1 && Math.abs(dy) <= 1 || dx + dz == 0 && dy == 1;
    }

    private static void search(World world, List<Vec3d> wardens) {
        long stop = System.nanoTime() + BUDGET;
        for (int n = 0; (n & 15) != 0 || System.nanoTime() < stop; n++) {
            Node node = open.poll();
            if (node == null || expanded >= LIMIT) {
                finish(closest, false);
                return;
            }
            BlockPos pos = node.pos();
            if (node.cost() > costs.get(pos)) {
                continue;
            }
            expanded++;
            if (reached(pos)) {
                finish(pos, true);
                return;
            }
            if (away(pos) < closestAway) {
                closestAway = away(pos);
                closest = pos;
            }
            double height = floor(world, pos);
            if (Double.isNaN(height)) {
                height = pos.getY(); // the start, when the player is in the air
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx != 0 || dz != 0) {
                        step(world, node, height, dx, dz, wardens);
                    }
                }
            }
            MinecraftClient client = MinecraftClient.getInstance();
            double hurt = damages.getOrDefault(pos, 0.0);
            Trails.from(client, pos).forEach((next, taken) -> {
                double damage = Math.max(0, pos.getY() - next.getY() - 3);
                if (hurt + damage <= budget) {
                    double price = Math.sqrt(pos.getSquaredDistance(next))
                            * Math.max(0.3, 0.7 - 0.08 * taken.times);
                    add(node, next, price + damage * 4.0, hurt + damage, wardens);
                }
            });
            // Ladders, vines and water let you move straight up and down.
            if (liquidOrLadder(world, pos)) {
                for (BlockPos next : new BlockPos[] {pos.up(), pos.down()}) {
                    if (!Double.isNaN(floor(world, next))) {
                        add(node, next, 1.5, damages.getOrDefault(pos, 0.0), wardens);
                    }
                }
            }
        }
    }

    private static void step(World world, Node node, double height, int dx, int dz, List<Vec3d> wardens) {
        BlockPos pos = node.pos();
        BlockPos side = pos.add(dx, 0, dz);
        double x = pos.getX() + 0.5;
        double z = pos.getZ() + 0.5;
        if (dx != 0 && dz != 0) {
            // Diagonally only on the level and without cutting a corner.
            double there = floor(world, side);
            if (Math.abs(there - height) <= 0.1 && free(world, x + dx, z, height, height + 1.8)
                    && free(world, x, z + dz, height, height + 1.8)) {
                add(node, side, 1.414, damages.getOrDefault(pos, 0.0), wardens);
            }
            return;
        }
        double hurt = damages.getOrDefault(pos, 0.0);
        // A fall of up to three blocks is free, every further block costs a hit point.
        int deepest = 3 + (int) (budget - hurt);
        for (int dy = 1; dy >= -Math.min(deepest, 14); dy--) {
            BlockPos next = side.up(dy);
            double there = floor(world, next);
            double rise = there - height;
            boolean solid = dy < 0 && !world.getBlockState(next).getCollisionShape(world, next).isEmpty();
            if (!Double.isNaN(there) && rise <= 1.25) {
                double top = Math.max(height, there);
                boolean water = world.getBlockState(next).getFluidState().isIn(FluidTags.WATER);
                double damage = water ? 0 : Math.max(0, Math.ceil(-rise - 3.0));
                // The edge between the two blocks must be open, with head room for a jump or a fall.
                if (hurt + damage <= budget && free(world, x + dx * 0.5, z + dz * 0.5, top, top + 1.8)
                        && (rise <= 0.6 || free(world, x, z, height, there + 1.8))
                        && (rise >= -0.6 || free(world, x + dx, z + dz, there, height + 1.8))) {
                    add(node, next, (rise > 0.6 ? 1.6 : 1.0 + Math.max(0, -rise) * 0.3) + damage * 4.0,
                            hurt + damage, wardens);
                    if (dy <= 0) {
                        return; // nothing below a floor can be fallen to
                    }
                }
            }
            if (solid) {
                return;
            }
        }
    }

    private static double nearestWarden(BlockPos pos, List<Vec3d> wardens) {
        double best = Double.MAX_VALUE;
        for (Vec3d warden : wardens) {
            best = Math.min(best, warden.distanceTo(Vec3d.ofCenter(pos)));
        }
        return best;
    }

    private static void add(Node from, BlockPos to, double price, double hurt, List<Vec3d> wardens) {
        double warden = nearestWarden(to, wardens);
        // Right by a warden there is no going, only getting away from it.
        if (warden < WARDEN_BLOCKED && warden <= nearestWarden(from.pos(), wardens)) {
            wardenOnTheWay = true;
            return;
        }
        price += warden < 10 ? 30.0 : warden < 16 ? 6.0 : 0.0;
        double cost = from.cost() + price;
        Double known = costs.get(to);
        if (known == null || cost < known) {
            costs.put(to, cost);
            damages.put(to, hurt);
            parents.put(to, from.pos());
            open.add(new Node(to, cost, cost + away(to) * 1.6));
        }
    }

    private static void finish(BlockPos end, boolean reachedGoal) {
        List<BlockPos> result = new ArrayList<>();
        for (BlockPos p = end; p != null; p = parents.get(p)) {
            result.add(p);
        }
        Collections.reverse(result);
        path = result;
        pathDamage = damages.getOrDefault(end, 0.0);
        pathGoal = goal;
        complete = reachedGoal;
        finished = System.currentTimeMillis();
        open = null;
        costs = null;
        parents = null;
        damages = null;
        FLOORS.clear();
    }

    private static boolean liquidOrLadder(World world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return state.isIn(BlockTags.CLIMBABLE) || state.getFluidState().isIn(FluidTags.WATER);
    }

    /** Whether a player's body fits there, between the two heights. */
    private static boolean free(World world, double x, double z, double from, double to) {
        Box body = new Box(x - 0.3, from + 0.01, z - 0.3, x + 0.3, to, z + 0.3);
        BlockPos.Mutable pos = new BlockPos.Mutable();
        // One block lower as well: fences stick up into the block above them.
        for (int by = MathHelper.floor(body.minY) - 1; by <= MathHelper.floor(body.maxY); by++) {
            for (int bx = MathHelper.floor(body.minX); bx <= MathHelper.floor(body.maxX); bx++) {
                for (int bz = MathHelper.floor(body.minZ); bz <= MathHelper.floor(body.maxZ); bz++) {
                    BlockState state = world.getBlockState(pos.set(bx, by, bz));
                    if (state.isAir()) {
                        continue;
                    }
                    for (Box part : state.getCollisionShape(world, pos).getBoundingBoxes()) {
                        if (part.offset(bx, by, bz).intersects(body)) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }

    private static double floor(World world, BlockPos pos) {
        Double known = FLOORS.get(pos);
        if (known == null) {
            known = readFloor(world, pos);
            FLOORS.put(pos.toImmutable(), known);
        }
        return known;
    }

    private static double readFloor(World world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        BlockState under = world.getBlockState(pos.down());
        if (state.getFluidState().isIn(FluidTags.LAVA) || under.getFluidState().isIn(FluidTags.LAVA)) {
            return Double.NaN;
        }
        VoxelShape inside = state.getCollisionShape(world, pos);
        double height;
        if (!inside.isEmpty() && inside.getMax(Direction.Axis.Y) <= 0.6) {
            height = pos.getY() + inside.getMax(Direction.Axis.Y); // a slab, carpet or snow
        } else {
            VoxelShape below = under.getCollisionShape(world, pos.down());
            double top = below.isEmpty() ? 0 : below.getMax(Direction.Axis.Y);
            // Fences and walls are taller than a block and cannot be stood on by jumping.
            if (top > 0.6 && top <= 1.0) {
                height = pos.getY() - 1 + top;
            } else if (liquidOrLadder(world, pos)) {
                height = pos.getY();
            } else {
                return Double.NaN;
            }
        }
        return free(world, pos.getX() + 0.5, pos.getZ() + 0.5, height, height + 1.8) ? height : Double.NaN;
    }

    /** Hit points the falls of the current path take. */
    static int damage() {
        return (int) Math.round(pathDamage);
    }

    /** True when the last search had to keep off a warden. */
    static boolean wardenOnTheWay() {
        return wardenOnTheWay;
    }
}
