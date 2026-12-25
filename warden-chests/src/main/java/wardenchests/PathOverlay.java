package wardenchests;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/** Draws the recorded walk and marks in red the parts that now run into blocks. */
final class PathOverlay {
    private static final double SPACING = 0.5;
    private static final double BROKEN = 8.0; // a longer step is a teleport
    private static final double SEEN = 48.0;
    private static final int CHECKS_PER_TICK = 100;

    private enum State { UNKNOWN, CLEAR, BLOCKED }

    /** A drawn piece of the walk, covering the recorded ticks first..last. */
    private static final class Piece {
        final int first;
        final int last;
        State state = State.UNKNOWN;

        Piece(int first, int last) {
            this.first = first;
            this.last = last;
        }
    }

    private static final List<Piece> PIECES = new ArrayList<>();
    private static boolean shown;
    private static int built = -1;
    private static int next;

    private PathOverlay() {
    }

    static void toggle(MinecraftClient client) {
        if (client.player == null) {
            return;
        }
        shown = !shown;
        if (shown) {
            PathRecorder.load();
        }
        client.player.sendMessage(Text.literal(!shown ? "Маршрут скрыт"
                : PathRecorder.points().isEmpty() ? "Записанного маршрута нет" : "Маршрут показан"), true);
    }

    private static Vec3d at(PathRecorder.Point p) {
        return new Vec3d(p.x(), p.y(), p.z());
    }

    private static void build() {
        PIECES.clear();
        next = 0;
        built = PathRecorder.version();
        List<PathRecorder.Point> points = PathRecorder.points();
        int from = 0;
        for (int i = 1; i < points.size(); i++) {
            if (at(points.get(i)).distanceTo(at(points.get(i - 1))) > BROKEN) {
                if (i - 1 > from) {
                    PIECES.add(new Piece(from, i - 1));
                }
                from = i;
            } else if (at(points.get(i)).distanceTo(at(points.get(from))) >= SPACING || i == points.size() - 1) {
                PIECES.add(new Piece(from, i));
                from = i;
            }
        }
    }

    static void tick(MinecraftClient client) {
        if (!shown || PathRecorder.recording() || client.player == null || client.world == null) {
            return;
        }
        if (built != PathRecorder.version()) {
            build();
        }
        // A few pieces each tick, round and round, so that a changed block is noticed soon.
        Vec3d me = new Vec3d(client.player.getX(), client.player.getY(), client.player.getZ());
        int checked = 0;
        for (int seen = 0; seen < PIECES.size() && checked < CHECKS_PER_TICK; seen++) {
            next = (next + 1) % PIECES.size();
            Piece piece = PIECES.get(next);
            if (at(PathRecorder.points().get(piece.first)).distanceTo(me) <= SEEN) {
                piece.state = check(client, piece);
                checked++;
            }
        }
    }

    private static State check(MinecraftClient client, Piece piece) {
        List<PathRecorder.Point> points = PathRecorder.points();
        for (int i = piece.first + 1; i <= piece.last; i++) {
            PathRecorder.Point a = points.get(i - 1);
            PathRecorder.Point b = points.get(i);
            Vec3d from = at(a);
            Vec3d to = at(b);
            if (!client.world.isChunkLoaded(BlockPos.ofFloored(from))
                    || !client.world.isChunkLoaded(BlockPos.ofFloored(to))) {
                return State.UNKNOWN;
            }
            // A step up a slab or a stair is checked at the higher of the two heights.
            double rise = to.y - from.y;
            if (Math.abs(rise) <= 0.6) {
                double y = Math.max(from.y, to.y);
                from = new Vec3d(from.x, y, from.z);
                to = new Vec3d(to.x, y, to.z);
            }
            double height = a.sneak() || b.sneak() ? 1.45 : 1.75;
            Vec3d up = new Vec3d(0, height / 2, 0);
            if (client.world.raycast(new RaycastContext(from.add(up), to.add(up),
                    RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE,
                    client.player)).getType() != HitResult.Type.MISS) {
                return State.BLOCKED;
            }
            int steps = Math.max(1, (int) Math.ceil(from.distanceTo(to) / 0.25));
            for (int s = 0; s <= steps; s++) {
                Vec3d p = from.lerp(to, (double) s / steps);
                // Slightly smaller than the player, so that brushing a wall does not count.
                Box body = new Box(p.x - 0.25, p.y + 0.05, p.z - 0.25, p.x + 0.25, p.y + height, p.z + 0.25);
                if (client.world.getBlockCollisions(client.player, body).iterator().hasNext()) {
                    return State.BLOCKED;
                }
            }
        }
        return State.CLEAR;
    }

    static void render(DrawContext context, float tickProgress) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.world == null) {
            return;
        }
        if (PathRecorder.recording()) {
            context.drawTextWithShadow(client.textRenderer,
                    Text.literal("● Запись " + PathRecorder.points().size() / 20 + "с"), 6, 6, 0xFFFF5555);
            return;
        }
        if (!shown || built != PathRecorder.version()) {
            return;
        }
        Draw3d draw = new Draw3d(context, tickProgress);
        Vec3d me = new Vec3d(client.player.getX(), client.player.getY(), client.player.getZ());
        Vec3d lift = new Vec3d(0, 0.15, 0);
        int blocked = 0;
        for (Piece piece : PIECES) {
            Vec3d from = at(PathRecorder.points().get(piece.first));
            if (from.distanceTo(me) > SEEN) {
                continue;
            }
            Vec3d to = at(PathRecorder.points().get(piece.last)).add(lift);
            int color = piece.state == State.BLOCKED ? 0xFFFF3333
                    : piece.state == State.CLEAR ? 0xFF55FF55 : 0xFF999999;
            blocked += piece.state == State.BLOCKED ? 1 : 0;
            draw.segment(from.add(lift), to, piece.state == State.BLOCKED ? 3 : 2, color);
            double[] p = draw.screen(to);
            if (p != null) {
                context.fill((int) p[0] - 2, (int) p[1] - 2, (int) p[0] + 2, (int) p[1] + 2, color);
            }
        }
        if (blocked > 0) {
            context.drawTextWithShadow(client.textRenderer,
                    Text.literal("Маршрут перекрыт (красные участки)"), 6, 6, 0xFFFF5555);
        }
    }
}
