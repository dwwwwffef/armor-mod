package armorindication;

import armorindication.config.ModConfig;
import armorindication.screen.ConfigScreen;
import armorindication.warden.ChestTracker;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public final class ArmorIndicationClient implements ClientModInitializer {
    public static final String MOD_ID = "armor_indication";

    /** Pressed over an auction lot; handled by the screen mixin. */
    public static KeyBinding parseKey;

    @Override
    public void onInitializeClient() {
        ModConfig.load();
        ChestTracker.register();
        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of(MOD_ID, "main"));
        KeyBinding menuKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.armor_indication.menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_U, category));
        parseKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.armor_indication.parse", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_X, category));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (menuKey.wasPressed()) {
                if (client.currentScreen == null) {
                    client.setScreen(new ConfigScreen());
                }
            }
        });
    }
}
