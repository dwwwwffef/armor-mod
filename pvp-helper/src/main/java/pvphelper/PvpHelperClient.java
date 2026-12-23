package pvphelper;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public final class PvpHelperClient implements ClientModInitializer {
    public static final String MOD_ID = "pvp_helper";

    @Override
    public void onInitializeClient() {
        Config.load();
        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of(MOD_ID, "main"));
        KeyBinding menu = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pvp_helper.menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_H, category));
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (world.isClient()) {
                Fight.attacked(entity);
            }
            return ActionResult.PASS;
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            Advisor.tick(client);
            while (menu.wasPressed()) {
                if (client.currentScreen == null) {
                    client.setScreen(new SettingsScreen());
                }
            }
        });
        HudElementRegistry.addLast(Identifier.of(MOD_ID, "advice"),
                (context, tickCounter) -> Advisor.render(context));
    }
}
