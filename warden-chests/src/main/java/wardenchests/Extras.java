package wardenchests;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.Entity;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/** Reminders about chests of all anarchies, the 3D warden and the route. */
final class Extras {
    private static final long SHOWN_FOR = 8000L;
    private static final Map<String, Long> REMINDED = new HashMap<>();
    private static final List<ChestConfig.Chest> BANNERS = new ArrayList<>();
    private static long bannerUntil;

    private Extras() {
    }

    /** A minute or less before a chest of any anarchy opens: a banner and a sound, once. */
    static void remind(MinecraftClient client) {
        ChestConfig config = ChestConfig.get();
        long now = System.currentTimeMillis();
        for (ChestConfig.Chest chest : config.chests) {
            boolean ominous = "ender".equals(chest.kind);
            boolean wanted = ominous ? config.remindOminous : chest.trial ? config.remindKey : config.remindPlain;
            long left = chest.readyAt - now;
            if (!wanted || chest.open || left <= 0 || left > 60_000L) {
                continue;
            }
            String key = chest.world + "@" + ChestConfig.spot(chest.x, chest.y, chest.z);
            Long before = REMINDED.put(key, chest.readyAt);
            if (before == null || Math.abs(before - chest.readyAt) > 10_000L) {
                if (now > bannerUntil) {
                    BANNERS.clear();
                }
                BANNERS.add(chest);
                bannerUntil = now + SHOWN_FOR;
                client.player.playSound(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0F, 0.6F);
            }
        }
    }

    static void renderReminders(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (System.currentTimeMillis() > bannerUntil) {
            return;
        }
        int y = 44; // below the warden warning
        for (ChestConfig.Chest chest : BANNERS.subList(Math.max(0, BANNERS.size() - 3), BANNERS.size())) {
            int at = chest.world.lastIndexOf('#');
            String text = (at < 0 ? "" : "Ан-" + chest.world.substring(at + 1) + ": ")
                    + ("ender".equals(chest.kind) ? "зловещий" : chest.trial ? "испытание"
                            : "barrel".equals(chest.kind) ? "бочка" : "сундук") + " " + ChestTracker.status(chest);
            int width = client.textRenderer.getWidth(text);
            int x = (context.getScaledWindowWidth() - width) / 2;
            context.fill(x - 4, y - 3, x + width + 4, y + 11, 0xC0101418);
            context.drawTextWithShadow(client.textRenderer, Text.literal(text), x, y, ChestTracker.kindColor(chest));
            y += 15;
        }
    }

    static void renderWardens(DrawContext context, float tickProgress, List<Entity> wardens) {
        if (!ChestConfig.get().warden3d) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        Draw3d draw = new Draw3d(context, tickProgress);
        Entity nearest = null;
        for (Entity warden : wardens) {
            if (warden.isRemoved()) {
                continue;
            }
            Vec3d moved = warden.getLerpedPos(tickProgress)
                    .subtract(warden.getX(), warden.getY(), warden.getZ());
            Box box = warden.getBoundingBox().offset(moved);
            double[] bounds = draw.box(new Vec3d(box.minX, box.minY, box.minZ),
                    new Vec3d(box.maxX, box.maxY, box.maxZ), 3, 0xFFFF0000);
            if (bounds != null) {
                context.fill((int) bounds[0], (int) bounds[1], (int) bounds[2], (int) bounds[3], 0x60FF0000);
                context.drawCenteredTextWithShadow(client.textRenderer,
                        Text.literal("ВАРДЕН " + Math.round(client.player.distanceTo(warden)) + "м"),
                        (int) ((bounds[0] + bounds[2]) / 2), (int) bounds[1] - 11, 0xFFFF5555);
            }
            if (nearest == null || client.player.distanceTo(warden) < client.player.distanceTo(nearest)) {
                nearest = warden;
            }
        }
        for (Map.Entry<Integer, ChestTracker.Sighting> seen : ChestTracker.SIGHTINGS.entrySet()) {
            if (wardens.stream().anyMatch(w -> !w.isRemoved() && w.getId() == seen.getKey())) {
                continue;
            }
            Vec3d at = seen.getValue().pos();
            double[] bounds = draw.box(at.add(-0.45, 0, -0.45), at.add(0.45, 2.9, 0.45), 1, 0xFFAA2222);
            if (bounds != null) {
                long ago = (System.currentTimeMillis() - seen.getValue().time()) / 1000;
                context.drawCenteredTextWithShadow(client.textRenderer, Text.literal("варден был " + ago + "с назад"),
                        (int) ((bounds[0] + bounds[2]) / 2), (int) bounds[1] - 11, 0xFFCC6666);
            }
        }
        if (nearest != null) {
            Draw3d.arrow(context, nearest.getLerpedPos(tickProgress), 46, 0xFFFF3333,
                    Math.round(client.player.distanceTo(nearest)) + "м");
        }
    }

    static void renderRoute(DrawContext context, float tickProgress) {
        MinecraftClient client = MinecraftClient.getInstance();
        String world = ChestTracker.worldKey(client);
        // On the way back to the base only that way is shown.
        boolean goingHome = Base.returning() && Base.point(world) != null;
        if (!ChestConfig.get().route || goingHome || !ChestTracker.nearCity(client)) {
            return;
        }
        String summary = Route.summary();
        context.drawCenteredTextWithShadow(client.textRenderer, Text.literal(summary),
                context.getScaledWindowWidth() / 2, context.getScaledWindowHeight() - 62, 0xFF00E5FF);
        List<Route.Target> route = Route.current(world);
        if (route.isEmpty()) {
            return;
        }
        Draw3d draw = new Draw3d(context, tickProgress);
        for (int i = 0; i < Math.min(6, route.size()); i++) {
            Vec3d at = route.get(i).centre();
            double[] p = draw.screen(at);
            if (p != null) {
                context.drawCenteredTextWithShadow(client.textRenderer, Text.literal("№" + (i + 1)),
                        (int) p[0], (int) p[1] - 4, 0xFF00E5FF);
            }
        }
        Route.Target next = route.get(0);
        List<BlockPos> path = PathFinder.path(next.pos());
        // Draw from the point of the path closest to the player, so the walked part disappears.
        int start = 0;
        for (int i = 1; i < path.size(); i++) {
            if (path.get(i).getSquaredDistance(client.player.getBlockPos())
                    < path.get(start).getSquaredDistance(client.player.getBlockPos())) {
                start = i;
            }
        }
        // From the feet to the path, then a line with a dot on every block to walk through.
        Vec3d previous = client.player.getLerpedPos(tickProgress).add(0.0, 0.15, 0.0);
        for (int i = start; i < Math.min(path.size(), start + 60); i++) {
            Vec3d at = onFloor(path.get(i));
            draw.segment(previous, at, 3, 0xFF00E5FF);
            previous = at;
            // Purple where this player usually jumps.
            boolean jump = i + 1 < path.size() && Trails.isJump(path.get(i), path.get(i + 1));
            double[] p = draw.screen(at);
            if (p != null) {
                context.fill((int) p[0] - 3, (int) p[1] - 3, (int) p[0] + 3, (int) p[1] + 3, jump ? 0xFFFF40FF : 0xFFFFFF00);
            }
        }
        // The arrow leads along the path, a few blocks ahead, not straight through the walls.
        Vec3d target = path.isEmpty() ? next.centre()
                : onFloor(path.get(Math.min(path.size() - 1, start + 2)));
        String note = path.isEmpty() ? " (ищу путь)" : PathFinder.complete() ? ""
                : PathFinder.wardenOnTheWay() ? " (варден на пути)" : " (путь не до конца)";
        int up = next.pos().getY() - client.player.getBlockPos().getY();
        if (Math.abs(up) >= 3) {
            note = (up > 0 ? " выше на " : " ниже на ") + Math.abs(up) + note;
        }
        if (!path.isEmpty() && PathFinder.damage() > 0) {
            note += " · прыжок −" + PathFinder.damage() / 2.0 + "♥";
        }
        String caption = "№1 " + next.status() + " "
                + Math.round(Math.sqrt(next.pos().getSquaredDistance(client.player.getBlockPos()))) + "м" + note;
        if (path.isEmpty()) {
            // No arrow yet: a straight one would point through the walls.
            context.drawCenteredTextWithShadow(client.textRenderer, Text.literal(caption),
                    context.getScaledWindowWidth() / 2, context.getScaledWindowHeight() / 2 - 40, 0xFF00E5FF);
        } else {
            Draw3d.arrow(context, target, 30, 0xFF00E5FF, caption);
        }
    }

    private static Vec3d onFloor(BlockPos pos) {
        return new Vec3d(pos.getX() + 0.5, pos.getY() + 0.15, pos.getZ() + 0.5);
    }
}
