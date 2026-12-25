package wardenchests;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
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
        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of(MOD_ID, "main"));
        KeyBinding menu = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.warden_chests.menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, category));
        KeyBinding home = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.warden_chests.home", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, category));
        KeyBinding warden = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.warden_chests.warden", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_N, category));
        KeyBinding record = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.warden_chests.record", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_Y, category));
        KeyBinding path = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.warden_chests.path", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_B, category));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (record.wasPressed()) {
                PathRecorder.toggle(client);
            }
            while (path.wasPressed()) {
                PathOverlay.toggle(client);
            }
            PathRecorder.tick(client);
            PathOverlay.tick(client);
        });
        HudElementRegistry.addLast(Identifier.of(MOD_ID, "assist"), (context, tickCounter) -> {
            PathOverlay.render(context, tickCounter.getTickProgress(false));
            ConsumableHud.render(context);
        });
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
