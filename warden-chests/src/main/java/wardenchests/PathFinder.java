package wardenchests;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import net.minecraft.block.BlockState;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.World;

/**
 * A walking path to the next chest of the route, going round walls (A* over the loaded blocks).
 * The search is spread over several ticks so the game does not stutter.
 */
final class PathFinder {
    private static final long BUDGET = 1_500_000L; // nanoseconds of each tick spent searching
    private static final int LIMIT = 15_000;
    private static final long REFRESH = 10_000L;
    /** What has already been looked up in this search; blocks are read many times otherwise. */
    private static final Map<BlockPos, Boolean> PASSABLE = new HashMap<>();
    private static final Map<BlockPos, Boolean> STANDABLE = new HashMap<>();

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
                    && System.currentTimeMillis() - finished < REFRESH && onPath(client);
            if (!fresh) {
                start(client, chest);
            }
        }
        if (open != null) {
            search(world, wardens);
        }
    }

    private static boolean onPath(MinecraftClient client) {
        BlockPos me = client.player.getBlockPos();
        return path.stream().anyMatch(p -> p.getSquaredDistance(me) <= 9);
    }

    private static void start(MinecraftClient client, BlockPos chest) {
        World world = client.world;
        // The half block covers standing on slabs; going down covers being in mid-jump.
        BlockPos from = BlockPos.ofFloored(client.player.getX(), client.player.getY() + 0.6, client.player.getZ());
        for (int i = 0; i < 3 && !standable(world, from); i++) {
            from = from.down();
        }
        if (world != pathWorld) {
            path = new ArrayList<>();
            pathGoal = null;
        }
        pathWorld = world;
        PASSABLE.clear();
        STANDABLE.clear();
        goal = chest;
        open = new PriorityQueue<>((a, b) -> Double.compare(a.estimate(), b.estimate()));
        costs = new HashMap<>();
        parents = new HashMap<>();
        closest = from;
        closestAway = Double.MAX_VALUE;
        expanded = 0;
        costs.put(from, 0.0);
        open.add(new Node(from, 0.0, away(from)));
    }

    private static double away(BlockPos pos) {
        return Math.sqrt(pos.getSquaredDistance(goal));
    }

    private static boolean reached(BlockPos pos) {
        int dx = Math.abs(pos.getX() - goal.getX());
        int dz = Math.abs(pos.getZ() - goal.getZ());
        int dy = pos.getY() - goal.getY();
        // Within sight of the hologram, with eyes 1.6 above the floor.
        if (stopAt > 0 && Vec3d.ofCenter(goal).distanceTo(new Vec3d(pos.getX() + 0.5, pos.getY() + 1.6,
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
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx != 0 || dz != 0) {
                        step(world, node, dx, dz, wardens);
                    }
                }
            }
            // Ladders, vines and water let you move straight up and down.
            if (liquidOrLadder(world, pos)) {
                for (BlockPos next : new BlockPos[] {pos.up(), pos.down()}) {
                    if (standable(world, next)) {
                        add(node, next, 1.5, wardens);
                    }
                }
            }
        }
    }

    private static void step(World world, Node node, int dx, int dz, List<Vec3d> wardens) {
        BlockPos pos = node.pos();
        BlockPos side = pos.add(dx, 0, dz);
        if (dx != 0 && dz != 0) {
            // Diagonally only on the level and without cutting a corner.
            if (standable(world, side) && clear(world, pos.add(dx, 0, 0)) && clear(world, pos.add(0, 0, dz))) {
                add(node, side, 1.414, wardens);
            }
            return;
        }
        if (standable(world, side)) {
            add(node, side, 1.0, wardens);
        } else if (standable(world, side.up()) && passable(world, pos.up(2))) {
            add(node, side.up(), 1.6, wardens); // a jump
        } else if (clear(world, side)) {
            for (int drop = 1; drop <= 3; drop++) {
                BlockPos below = side.down(drop);
                if (standable(world, below)) {
                    add(node, below, 1.0 + drop * 0.3, wardens);
                    return;
                }
                if (!passable(world, below)) {
                    return;
                }
            }
        }
    }

    private static void add(Node from, BlockPos to, double price, List<Vec3d> wardens) {
        for (Vec3d warden : wardens) {
            if (warden.squaredDistanceTo(Vec3d.ofCenter(to)) <= 14 * 14) {
                price += 8.0; // go round a warden when there is another way
                break;
            }
        }
        double cost = from.cost() + price;
        Double known = costs.get(to);
        if (known == null || cost < known) {
            costs.put(to, cost);
            parents.put(to, from.pos());
            open.add(new Node(to, cost, cost + away(to) * 1.1));
        }
    }

    private static void finish(BlockPos end, boolean reachedGoal) {
        List<BlockPos> result = new ArrayList<>();
        for (BlockPos p = end; p != null; p = parents.get(p)) {
            result.add(p);
        }
        Collections.reverse(result);
        path = result;
        pathGoal = goal;
        complete = reachedGoal;
        finished = System.currentTimeMillis();
        open = null;
        costs = null;
        parents = null;
        PASSABLE.clear();
        STANDABLE.clear();
    }

    private static boolean liquidOrLadder(World world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return state.isIn(BlockTags.CLIMBABLE) || state.getFluidState().isIn(FluidTags.WATER);
    }

    /** Nothing here stops a player (doors and gates can be opened). */
    private static boolean passable(World world, BlockPos pos) {
        Boolean known = PASSABLE.get(pos);
        if (known == null) {
            known = readPassable(world, pos);
            PASSABLE.put(pos.toImmutable(), known);
        }
        return known;
    }

    private static boolean readPassable(World world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        if (state.getFluidState().isIn(FluidTags.LAVA)) {
            return false;
        }
        if (state.getBlock() instanceof DoorBlock || state.getBlock() instanceof FenceGateBlock) {
            return true;
        }
        VoxelShape shape = state.getCollisionShape(world, pos);
        return shape.isEmpty() || shape.getMax(Direction.Axis.Y) <= 0.2;
    }

    private static boolean clear(World world, BlockPos pos) {
        return passable(world, pos) && passable(world, pos.up());
    }

    private static boolean standable(World world, BlockPos pos) {
        Boolean known = STANDABLE.get(pos);
        if (known == null) {
            known = readStandable(world, pos);
            STANDABLE.put(pos.toImmutable(), known);
        }
        return known;
    }

    private static boolean readStandable(World world, BlockPos pos) {
        if (!clear(world, pos)) {
            return false;
        }
        if (liquidOrLadder(world, pos)) {
            return true;
        }
        VoxelShape floor = world.getBlockState(pos.down()).getCollisionShape(world, pos.down());
        // Fences and walls are taller than a block and cannot be stood on by jumping.
        return !floor.isEmpty() && floor.getMax(Direction.Axis.Y) <= 1.0;
    }
}
