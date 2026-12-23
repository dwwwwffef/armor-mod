package pvphelper;

import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;

/** Watches health, damage, armour and cooldowns and says what to use. It never uses anything itself. */
final class Advisor {
    private static final long WINDOW = 3000L;

    enum Heal {
        POTION("Зелье"), GAPPLE("Гэпл"), ENCHANTED("Чарка");

        final String label;

        Heal(String label) {
            this.label = label;
        }
    }

    private record Hit(long time, float amount) {
    }

    private static final Deque<Hit> HITS = new ArrayDeque<>();
    private static final long[] READY = new long[3];
    private static final int[] COUNT = new int[3];
    private static final int[] SLOT = new int[3]; // hotbar 1-9, 0 = off hand, -1 = not at hand
    private static final boolean[] COOLING = new boolean[3];
    private static Heal held;
    private static float lastHealth = -1;
    private static Object lastPlayer;
    private static String advice = "";
    private static String last = "";

    private Advisor() {
    }

    private static Heal kind(ItemStack stack) {
        if (stack.isOf(Items.ENCHANTED_GOLDEN_APPLE)) {
            return Heal.ENCHANTED;
        }
        if (stack.isOf(Items.GOLDEN_APPLE)) {
            return Heal.GAPPLE;
        }
        if (stack.isOf(Items.POTION) || stack.isOf(Items.SPLASH_POTION)) {
            PotionContentsComponent potion = stack.get(DataComponentTypes.POTION_CONTENTS);
            boolean instant = false;
            boolean regeneration = false;
            if (potion != null) {
                for (StatusEffectInstance effect : potion.getEffects()) {
                    instant |= effect.getEffectType().equals(StatusEffects.INSTANT_HEALTH) && effect.getAmplifier() >= 1;
                    regeneration |= effect.getEffectType().equals(StatusEffects.REGENERATION);
                }
            }
            // A server's own potion may not carry real effects, so its name counts too.
            String name = stack.getName().getString().toLowerCase(java.util.Locale.ROOT);
            if (instant && regeneration || name.contains("исцел") && name.contains("реген")) {
                return Heal.POTION;
            }
        }
        return null;
    }

    private static int cooldown(Heal heal) {
        Config c = Config.get();
        return switch (heal) {
            case POTION -> c.potionCooldown;
            case GAPPLE -> c.gappleCooldown;
            case ENCHANTED -> c.enchantedCooldown;
        };
    }

    static void tick(MinecraftClient client) {
        PlayerEntity player = client.player;
        if (player == null) {
            lastPlayer = null;
            return;
        }
        long now = System.currentTimeMillis();
        boolean fresh = player != lastPlayer; // joined, respawned or changed world
        if (fresh) {
            lastPlayer = player;
            HITS.clear();
            lastHealth = -1;
            held = null;
        }
        float health = player.getHealth() + player.getAbsorptionAmount();
        if (lastHealth >= 0 && health < lastHealth - 0.01F) {
            HITS.addLast(new Hit(now, lastHealth - health));
        }
        lastHealth = health;
        while (!HITS.isEmpty() && now - HITS.getFirst().time() > WINDOW) {
            HITS.removeFirst();
        }
        scan(client, player, now, fresh);
        decide(player, health, now);
    }

    /** Counts the healing items and starts a cooldown when one of those in hand gets used up. */
    private static void scan(MinecraftClient client, PlayerEntity player, long now, boolean fresh) {
        int[] count = new int[3];
        COOLING[0] = COOLING[1] = COOLING[2] = false;
        SLOT[0] = SLOT[1] = SLOT[2] = -1;
        for (int i = 0; i <= player.getInventory().size(); i++) {
            ItemStack stack = i < player.getInventory().size() ? player.getInventory().getStack(i)
                    : player.currentScreenHandler.getCursorStack();
            Heal heal = kind(stack);
            if (heal == null) {
                continue;
            }
            int n = heal.ordinal();
            count[n] += stack.getCount();
            COOLING[n] |= player.getItemCooldownManager().isCoolingDown(stack);
            if (i < 9 && SLOT[n] < 0) {
                SLOT[n] = i + 1;
            }
        }
        Heal off = kind(player.getOffHandStack());
        if (off != null) {
            SLOT[off.ordinal()] = 0;
        }
        // Moving items around in a menu or dropping them is not using them.
        if (!fresh && client.currentScreen == null && !client.options.dropKey.isPressed()) {
            for (Heal heal : Heal.values()) {
                int n = heal.ordinal();
                if (count[n] < COUNT[n] && held == heal) {
                    READY[n] = now + cooldown(heal) * 1000L;
                }
            }
        }
        System.arraycopy(count, 0, COUNT, 0, 3);
        Heal main = kind(player.getMainHandStack());
        held = main != null ? main : off;
    }

    private static float damagePerSecond() {
        float sum = 0;
        for (Hit hit : HITS) {
            sum += hit.amount();
        }
        return sum / (WINDOW / 1000.0F);
    }

    private static boolean available(Heal heal, long now) {
        int n = heal.ordinal();
        return COUNT[n] > 0 && !COOLING[n] && now >= READY[n];
    }

    private static Heal first(long now, Heal... order) {
        for (Heal heal : order) {
            if (available(heal, now)) {
                return heal;
            }
        }
        return null;
    }

    private static void decide(PlayerEntity player, float health, long now) {
        Config c = Config.get();
        float dps = damagePerSecond();
        float seconds = dps > 0 ? health / dps : Float.MAX_VALUE;
        float missing = player.getMaxHealth() - player.getHealth();
        boolean critical = health <= 7 || seconds < 3;
        boolean low = health <= c.lowHp || seconds < 6;
        String text = "";
        if (player.isAlive() && (critical || low && (missing >= 4 || dps > 0))) {
            // The strongest first in an emergency; otherwise the enchanted apple is saved.
            Heal heal = critical ? first(now, Heal.ENCHANTED, Heal.POTION, Heal.GAPPLE)
                    : missing >= 8 ? first(now, Heal.POTION, Heal.GAPPLE)
                    : first(now, Heal.GAPPLE, Heal.POTION);
            if (heal != null) {
                int slot = SLOT[heal.ordinal()];
                text = (heal == Heal.POTION ? "ПЕЙ ЗЕЛЬЕ" : heal == Heal.GAPPLE ? "ЕШЬ ГЭПЛ" : "ЕШЬ ЧАРКУ")
                        + (slot > 0 ? " [слот " + slot + "]" : slot == 0 ? " [левая рука]" : " [в инвентаре]");
            } else if (critical) {
                text = "НЕЧЕМ ЛЕЧИТЬСЯ — УХОДИ!";
            }
        }
        advice = text;
        if (!text.equals(last)) {
            if (c.enabled && c.sound && !text.isEmpty()) {
                player.playSound(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0F, critical ? 0.5F : 1.2F);
            }
            last = text;
        }
    }

    static void render(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        Config c = Config.get();
        PlayerEntity player = client.player;
        if (!c.enabled || player == null || client.options.hudHidden) {
            return;
        }
        long now = System.currentTimeMillis();
        int x = context.getScaledWindowWidth() * c.x / 100;
        int y = context.getScaledWindowHeight() * c.y / 100;
        float health = player.getHealth() + player.getAbsorptionAmount();
        float dps = damagePerSecond();
        line(context, client, "HP " + Math.round(health) + "  урон " + String.format("%.1f", dps) + "/с"
                + (dps > 0 ? "  ~" + Math.round(health / dps) + "с" : ""), x, y, 0xFFFFFFFF);
        for (Heal heal : Heal.values()) {
            int n = heal.ordinal();
            long left = (READY[n] - now + 999) / 1000;
            String state = COUNT[n] == 0 ? "нет" : left > 0 ? left + "с" : COOLING[n] ? "кд" : "✔";
            y += 10;
            line(context, client, heal.label + " ×" + COUNT[n] + "  " + state, x, y,
                    available(heal, now) ? 0xFF55FF55 : 0xFF9AA8AE);
        }
        // The most worn piece of armour.
        int worst = 101;
        String piece = "";
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        String[] names = {"Шлем", "Нагрудник", "Поножи", "Ботинки"};
        for (int i = 0; i < slots.length; i++) {
            ItemStack stack = player.getEquippedStack(slots[i]);
            if (stack.isDamageable()) {
                int left = (stack.getMaxDamage() - stack.getDamage()) * 100 / stack.getMaxDamage();
                if (left < worst) {
                    worst = left;
                    piece = names[i];
                }
            }
        }
        if (worst <= 100) {
            y += 10;
            line(context, client, piece + " " + worst + "%" + (worst <= c.durability ? " — ЧИНИ!" : ""), x, y,
                    worst <= c.durability ? 0xFFFF5555 : 0xFF9AA8AE);
        }
        if (!advice.isEmpty()) {
            int width = client.textRenderer.getWidth(advice);
            int cx = (context.getScaledWindowWidth() - width) / 2;
            int cy = context.getScaledWindowHeight() / 2 + 22;
            context.fill(cx - 5, cy - 4, cx + width + 5, cy + 12, 0xD0A00000);
            context.drawTextWithShadow(client.textRenderer, Text.literal(advice), cx, cy, 0xFFFFFF55);
        }
    }

    private static void line(DrawContext context, MinecraftClient client, String text, int x, int y, int color) {
        context.fill(x - 2, y - 1, x + client.textRenderer.getWidth(text) + 2, y + 9, 0x70000000);
        context.drawTextWithShadow(client.textRenderer, Text.literal(text), x, y, color);
    }
}
