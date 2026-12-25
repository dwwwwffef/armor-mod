package autoeat;

import autoeat.mixin.BossBarHudAccessor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.hud.ClientBossBar;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.screen.GenericContainerScreenHandler;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Отсчёт ПВП-режима: сундук в городе вардена, удар по игроку или от игрока, полоска сервера. */
final class Pvp {
    private static final long LENGTH = 30_000L;
    private static final Pattern NUMBER = Pattern.compile("(\\d+)\\s*сек");
    private static long until;
    private static boolean chestWasOpen;

    static void start() {
        until = Math.max(until, System.currentTimeMillis() + LENGTH);
    }

    static int seconds() {
        return (int) Math.max(0, (until - System.currentTimeMillis() + 999) / 1000);
    }

    static boolean inCity(ClientPlayerEntity p) {
        return p.getX() >= -2100 && p.getX() <= -1900 && p.getZ() >= -2100 && p.getZ() <= -1900
                && p.getY() >= -61 && p.getY() <= 1;
    }

    static boolean hitByPlayer(ClientPlayerEntity player) {
        DamageSource source = player.getRecentDamageSource();
        return player.hurtTime > 0 && source != null && source.getAttacker() instanceof PlayerEntity other
                && other != player;
    }

    static void tick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || !player.isAlive()) {
            until = 0;
            return;
        }
        if (hitByPlayer(player)) start();

        boolean chestOpen = player.currentScreenHandler instanceof GenericContainerScreenHandler;
        if (chestOpen && !chestWasOpen && inCity(player)) start();
        chestWasOpen = chestOpen;

        for (ClientBossBar bar : ((BossBarHudAccessor) client.inGameHud.getBossBarHud()).autoEat$getBars().values()) {
            String name = bar.getName().getString().replaceAll("§.", "").toLowerCase(Locale.ROOT);
            Matcher m = NUMBER.matcher(name);
            if ((name.contains("pvp") || name.contains("пвп")) && m.find()) {
                until = System.currentTimeMillis() + Integer.parseInt(m.group(1)) * 1000L;
            }
        }
    }
}
