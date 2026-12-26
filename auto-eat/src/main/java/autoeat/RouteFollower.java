package autoeat;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Supplier;

/** Ведёт по маршруту мода на сундуки с выученными ходьбой и камерой. */
final class RouteFollower {
    private final Walker walker = new Walker();
    private boolean walking;

    boolean walking() {
        return walking;
    }

    @SuppressWarnings("unchecked")
    void tick(MinecraftClient client, Storage storage) {
        Config c = Config.get();
        ClientPlayerEntity player = client.player;
        if (!c.followRoute || !c.learnWalk || player == null || client.world == null || !player.isAlive()
                || client.currentScreen != null || storage.busy()) {
            halt(client);
            return;
        }
        if (walking && walker.playerOverrides(client)) {
            stop(client, "управление забрал ты");
            return;
        }
        if (walking && Pvp.hitByPlayer(player)) {
            stop(client, "тебя ударил игрок");
            return;
        }
        Object path = FabricLoader.getInstance().getObjectShare().get("warden_chests:path");
        if (!(path instanceof Supplier<?> supplier)) {
            stop(client, "нужен мод на сундуки 2.23.0 или новее");
            return;
        }
        List<BlockPos> route = (List<BlockPos>) supplier.get();
        if (route.isEmpty()) {
            halt(client);
            return;
        }
        Object jumps = FabricLoader.getInstance().getObjectShare().get("warden_chests:jump");
        walking = true;
        if (walker.follow(client, route, (BiPredicate<BlockPos, BlockPos>) jumps) == Walker.Result.ARRIVED) {
            halt(client);
        }
    }

    /** Отпускает клавиши, если их держал этот режим. */
    private void halt(MinecraftClient client) {
        if (!walking) return;
        walking = false;
        walker.release(client);
        if (client.player != null) client.player.setSprinting(false);
    }

    void stop(MinecraftClient client, String reason) {
        halt(client);
        if (!Config.get().followRoute) return;
        Config.get().followRoute = false;
        if (client.player != null) client.player.sendMessage(Text.literal("§cМаршрут остановлен: " + reason), true);
    }
}
