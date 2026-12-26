package wardenchests;

import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Supplier;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public final class WardenChestsClient implements ClientModInitializer {
    public static final String MOD_ID = "warden_chests";

    @Override
    public void onInitializeClient() {
        ChestConfig.load();
        ChestTracker.register();
        Trails.load();
        ClientTickEvents.END_CLIENT_TICK.register(Trails::tick);
        Loot.register();
        // For the auto-eat mod, which can walk this way by itself.
        FabricLoader.getInstance().getObjectShare().put("warden_chests:path",
                (Supplier<List<BlockPos>>) ChestTracker::walkPath);
        FabricLoader.getInstance().getObjectShare().put("warden_chests:jump",
                (BiPredicate<BlockPos, BlockPos>) Trails::isJump);
        FabricLoader.getInstance().getObjectShare().put("warden_chests:warden",
                (Function<Vec3d, Double>) ChestTracker::wardenDistance);
        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of(MOD_ID, "main"));
        KeyBinding menu = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.warden_chests.menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, category));
        KeyBinding home = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.warden_chests.home", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, category));
        KeyBinding warden = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.warden_chests.warden", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_N, category));
        ClientTickEvents.END_CLIENT_TICK.register(Travel::tick);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (home.wasPressed()) {
                Travel.send(client, ChestConfig.get().homeCommand);
            }
            while (warden.wasPressed()) {
                Travel.send(client, ChestConfig.get().wardenCommand);
            }
            while (menu.wasPressed()) {
                if (client.currentScreen == null) {
                    client.setScreen(new ChestScreen());
                }
            }
        });
    }
}
