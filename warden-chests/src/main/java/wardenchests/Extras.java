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
                    new Vec3d(box.maxX, box.maxY, box.maxZ), 2, 0xFFFF2020);
            if (bounds != null) {
                context.drawCenteredTextWithShadow(client.textRenderer,
                        Text.literal("ВАРДЕН " + Math.round(client.player.distanceTo(warden)) + "м"),
                        (int) ((bounds[0] + bounds[2]) / 2), (int) bounds[1] - 11, 0xFFFF5555);
            }
            if (nearest == null || client.player.distanceTo(warden) < client.player.distanceTo(nearest)) {
                nearest = warden;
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
        List<ChestConfig.Chest> route = Route.current();
        if (!ChestConfig.get().route || route.isEmpty() || !route.get(0).world.equals(world)
                || ChestTracker.distance(client, route.get(0)) > ChestTracker.range()) {
            return;
        }
        Draw3d draw = new Draw3d(context, tickProgress);
        for (int i = 0; i < Math.min(5, route.size()); i++) {
            ChestConfig.Chest chest = route.get(i);
            double[] p = draw.screen(new Vec3d(chest.x + 0.5, chest.y + 0.5, chest.z + 0.5));
            if (p != null) {
                context.drawCenteredTextWithShadow(client.textRenderer, Text.literal("№" + (i + 1)),
                        (int) p[0], (int) p[1] - 4, 0xFF00E5FF);
            }
        }
        ChestConfig.Chest next = route.get(0);
        BlockPos goal = new BlockPos(next.x, next.y, next.z);
        List<BlockPos> path = PathFinder.path(goal);
        // Draw from the point of the path closest to the player, so the walked part disappears.
        int start = 0;
        for (int i = 1; i < path.size(); i++) {
            if (path.get(i).getSquaredDistance(client.player.getBlockPos())
                    < path.get(start).getSquaredDistance(client.player.getBlockPos())) {
                start = i;
            }
        }
        for (int i = start + 1; i < Math.min(path.size(), start + 60); i++) {
            draw.segment(onFloor(path.get(i - 1)), onFloor(path.get(i)), 2, 0xFF00E5FF);
        }
        // The arrow leads along the path, a few blocks ahead, not straight through the walls.
        Vec3d target = path.isEmpty() ? new Vec3d(next.x + 0.5, next.y, next.z + 0.5)
                : onFloor(path.get(Math.min(path.size() - 1, start + 4)));
        String note = !path.isEmpty() && !PathFinder.complete() ? " (путь не до конца)" : "";
        Draw3d.arrow(context, target, 30, 0xFF00E5FF, "№1 " + ChestTracker.status(next) + " "
                + Math.round(ChestTracker.distance(client, next)) + "м" + note);
    }

    private static Vec3d onFloor(BlockPos pos) {
        return new Vec3d(pos.getX() + 0.5, pos.getY() + 0.15, pos.getZ() + 0.5);
    }
}
