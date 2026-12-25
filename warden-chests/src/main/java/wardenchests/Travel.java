package wardenchests;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import wardenchests.mixin.BossBarHudAccessor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.ClientBossBar;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;

/** The PvP mode countdown, and the commands for going home and back, sent when a key is pressed. */
final class Travel {
    private static final long PVP = 30_000L;
    private static final Pattern NUMBER = Pattern.compile("(\\d+)\\s*сек");
    private static long until;

    private Travel() {
    }

    /** A chest was opened, or a player hit. */
    static void pvpStarted() {
        until = Math.max(until, System.currentTimeMillis() + PVP);
    }

    static int pvpSeconds() {
        return (int) Math.max(0, (until - System.currentTimeMillis() + 999) / 1000);
    }

    static void tick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || !player.isAlive()) {
            until = 0;
            return;
        }
        DamageSource source = player.getRecentDamageSource();
        if (player.hurtTime > 0 && source != null && source.getAttacker() instanceof PlayerEntity other
                && other != player) {
            pvpStarted();
        }
        // The server's own countdown over the screen is the exact one.
        for (ClientBossBar bar : ((BossBarHudAccessor) client.inGameHud.getBossBarHud())
                .wardenChests$getBars().values()) {
            String name = bar.getName().getString().replaceAll("§.", "").toLowerCase(Locale.ROOT);
            Matcher m = NUMBER.matcher(name);
            if ((name.contains("pvp") || name.contains("пвп")) && m.find()) {
                until = System.currentTimeMillis() + Integer.parseInt(m.group(1)) * 1000L;
            }
        }
    }

    static void send(MinecraftClient client, String command) {
        if (client.player == null) {
            return;
        }
        String text = command.trim().replaceFirst("^/+", "");
        if (text.isEmpty()) {
            client.player.sendMessage(Text.literal("Команда не задана: J → База… → Команды"), true);
        } else if (pvpSeconds() > 0) {
            client.player.sendMessage(Text.literal("§cPvP-режим ещё " + pvpSeconds() + "с"), true);
        } else {
            client.player.networkHandler.sendChatCommand(text);
        }
    }

    static void render(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (pvpSeconds() > 0) {
            context.drawCenteredTextWithShadow(client.textRenderer, Text.literal("PvP " + pvpSeconds() + "с"),
                    context.getScaledWindowWidth() / 2, context.getScaledWindowHeight() - 92, 0xFFFF5555);
        }
    }
}
