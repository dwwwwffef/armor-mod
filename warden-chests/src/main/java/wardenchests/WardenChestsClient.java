package wardenchests;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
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
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (menu.wasPressed()) {
                if (client.currentScreen == null) {
                    client.setScreen(new ChestScreen());
                }
            }
        });
    }
}
