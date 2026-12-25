package wardenchests;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.text.Text;

/** Text warnings about hunger, health and effects that run out. It presses and switches nothing. */
final class ConsumableHud {
    private static final int ENDING = 200; // ticks, ten seconds

    private ConsumableHud() {
    }

    static void render(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        ClientPlayerEntity player = client.player;
        ChestConfig config = ChestConfig.get();
        if (!config.hints || player == null || !player.isAlive()
                || player.isCreative() || player.isSpectator()) {
            return;
        }
        List<Text> lines = new ArrayList<>();
        if (player.getHealth() <= config.lowHealth) {
            lines.add(Text.literal("§cМало здоровья: " + (int) Math.ceil(player.getHealth())));
        }
        if (player.getHungerManager().getFoodLevel() <= config.lowFood) {
            lines.add(Text.literal("§6Пора поесть: " + player.getHungerManager().getFoodLevel() + "/20"));
        }
        for (StatusEffectInstance effect : player.getStatusEffects()) {
            if (effect.getEffectType().value().isBeneficial() && !effect.isAmbient() && !effect.isInfinite()
                    && effect.getDuration() <= ENDING) {
                lines.add(Text.translatable(effect.getTranslationKey())
                        .append(" кончается: " + (effect.getDuration() + 19) / 20 + "с"));
            }
        }
        int y = context.getScaledWindowHeight() / 2 + 20;
        for (Text line : lines) {
            int x = context.getScaledWindowWidth() - client.textRenderer.getWidth(line) - 6;
            context.fill(x - 3, y - 2, context.getScaledWindowWidth() - 3, y + 10, 0xA0101418);
            context.drawTextWithShadow(client.textRenderer, line, x, y, 0xFFFFFFFF);
            y += 13;
        }
    }
}
