package pvphelper;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ConsumableComponent;
import net.minecraft.component.type.FoodComponent;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.consume.ApplyEffectsConsumeEffect;
import net.minecraft.item.consume.ConsumeEffect;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Arm;
import net.minecraft.text.Text;

/** Watches health, damage, armour and cooldowns and says what to use. It never uses anything itself. */
final class Advisor {
    private static final long WINDOW = 3000L;

    /** Kinds of healing items, cheapest first. */
    enum Heal {
        FOOD("Еда"), GAPPLE("Гэпл"), POTION("Зелья"), ENCHANTED("Чарка");

        final String label;

        Heal(String label) {
            this.label = label;
        }
    }

    /** One stack that can be used to heal. slot: 1-9 hotbar, 0 off hand, -1 elsewhere. */
    private record Item(Heal heal, String name, int slot, boolean splash, float now, float soon,
            boolean cooling) {
        /** Hit points gained (with golden hearts): at once, and with what arrives in a few seconds. */
        float total() {
            return now + soon;
        }
    }

    private record Hit(long time, float amount) {
    }

    private static final Deque<Hit> HITS = new ArrayDeque<>();
    private static final long[] READY = new long[4];
    private static final int[] COUNT = new int[4];
    private static final List<Item> ITEMS = new ArrayList<>();
    private static Heal held;
    private static float lastHealth = -1;
    private static Object lastPlayer;
    private static String advice = "";
    private static String second = "";
    private static Item pick; // what the advice is about
    private static final long NOTICE = 4000L;
    private static final List<RegistryEntry<StatusEffect>> BUFFS =
            List.of(StatusEffects.STRENGTH, StatusEffects.SPEED, StatusEffects.RESISTANCE);
    private static final String[] BUFF_NAMES = {"Сила", "Скорость", "Сопротивление"};
    private static final int[] BUFF_LEFT = new int[3]; // seconds on the previous tick, 0 = not active
    private static final String[] NOTICES = new String[3];
    private static final long[] NOTICE_UNTIL = new long[3];
    /** When the game started showing a cooldown, per kind; 0 = none. */
    private static final long[] COOLING_SINCE = new long[4];
    private static final boolean[] WAS_COOLING = new boolean[4];
    private static String last = "";

    private Advisor() {
    }

    private static List<StatusEffectInstance> effects(ItemStack stack) {
        List<StatusEffectInstance> effects = new ArrayList<>();
        PotionContentsComponent potion = stack.get(DataComponentTypes.POTION_CONTENTS);
        if (potion != null) {
            potion.getEffects().forEach(effects::add);
        }
        ConsumableComponent consumable = stack.get(DataComponentTypes.CONSUMABLE);
        if (consumable != null) {
            for (ConsumeEffect effect : consumable.onConsumeEffects()) {
                if (effect instanceof ApplyEffectsConsumeEffect apply) {
                    effects.addAll(apply.effects());
                }
            }
        }
        return effects;
    }

    /** What the stack would give this player right now, or null when it does not heal. */
    private static Item item(PlayerEntity player, ItemStack stack, int slot) {
        if (stack.isEmpty()) {
            return null;
        }
        float now = 0;
        float soon = 0;
        for (StatusEffectInstance effect : effects(stack)) {
            var type = effect.getEffectType();
            int level = effect.getAmplifier();
            if (type.equals(StatusEffects.INSTANT_DAMAGE) || type.equals(StatusEffects.POISON)
                    || type.equals(StatusEffects.WITHER)) {
                return null;
            }
            if (type.equals(StatusEffects.INSTANT_HEALTH)) {
                now += 4 << level;
            } else if (type.equals(StatusEffects.ABSORPTION)) {
                // Golden hearts do not add up; only what is above the present ones counts.
                now += Math.max(0, 4 * (level + 1) - player.getAbsorptionAmount());
            } else if (type.equals(StatusEffects.REGENERATION)) {
                StatusEffectInstance active = player.getStatusEffect(StatusEffects.REGENERATION);
                if (active == null || active.getAmplifier() < level || active.getDuration() < 40) {
                    soon += Math.min(effect.getDuration(), 160) / (float) Math.max(1, 50 >> level);
                }
            } else if (type.equals(StatusEffects.RESISTANCE) && !player.hasStatusEffect(StatusEffects.RESISTANCE)) {
                soon += 2 * (level + 1);
            }
        }
        String name = stack.getName().getString();
        String lower = name.toLowerCase(Locale.ROOT);
        // A server's own potion may not carry real effects, so its name counts too.
        if (now + soon == 0 && lower.contains("исцел") && lower.contains("реген")) {
            now = 8;
            soon = 4;
        }
        FoodComponent food = stack.get(DataComponentTypes.FOOD);
        boolean drink = stack.isOf(Items.POTION) || stack.isOf(Items.SPLASH_POTION)
                || stack.isOf(Items.LINGERING_POTION);
        Heal heal;
        if (stack.isOf(Items.ENCHANTED_GOLDEN_APPLE)) {
            heal = Heal.ENCHANTED;
        } else if (stack.isOf(Items.GOLDEN_APPLE)) {
            heal = Heal.GAPPLE;
        } else if (now + soon > 0) {
            heal = drink || food == null ? Heal.POTION : Heal.GAPPLE;
        } else if (food != null && !stack.isOf(Items.ROTTEN_FLESH) && !stack.isOf(Items.SPIDER_EYE)
                && !stack.isOf(Items.POISONOUS_POTATO) && !stack.isOf(Items.PUFFERFISH)
                && !stack.isOf(Items.CHORUS_FRUIT) && player.getHungerManager().getFoodLevel() < 18) {
            // Plain food only matters when hunger stops natural regeneration.
            heal = Heal.FOOD;
            soon = 1;
        } else {
            return null;
        }
        boolean splash = stack.isOf(Items.SPLASH_POTION) || stack.isOf(Items.LINGERING_POTION);
        return new Item(heal, name, slot, splash, now, soon,
                player.getItemCooldownManager().isCoolingDown(stack));
    }

    private static int cooldown(Heal heal) {
        Config c = Config.get();
        return switch (heal) {
            case FOOD -> 0;
            case GAPPLE -> c.gappleCooldown;
            case POTION -> c.potionCooldown;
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
            Fight.reset();
            lastHealth = -1;
            held = null;
        }
        buffs(player, now, fresh);
        float health = player.getHealth() + player.getAbsorptionAmount();
        if (lastHealth >= 0 && health < lastHealth - 0.01F) {
            HITS.addLast(new Hit(now, lastHealth - health));
            Fight.damaged(lastHealth - health);
        }
        lastHealth = health;
        while (!HITS.isEmpty() && now - HITS.getFirst().time() > WINDOW) {
            HITS.removeFirst();
        }
        scan(client, player, now, fresh);
        decide(player, health, now);
        Fight.tick(client, player, health, reserve(now));
    }

    /** A notice and a sound ten seconds before strength, speed or resistance ends, and when it does. */
    private static void buffs(PlayerEntity player, long now, boolean fresh) {
        for (int i = 0; i < BUFFS.size(); i++) {
            StatusEffectInstance effect = player.getStatusEffect(BUFFS.get(i));
            int left = effect == null ? 0
                    : effect.isInfinite() || effect.isAmbient() ? Integer.MAX_VALUE // beacons renew theirs
                    : Math.max(1, effect.getDuration() / 20);
            int before = fresh ? 0 : BUFF_LEFT[i];
            BUFF_LEFT[i] = left;
            if (fresh || !player.isAlive()) {
                NOTICE_UNTIL[i] = 0;
                continue;
            }
            String text = null;
            if (before > 0 && left == 0) {
                text = BUFF_NAMES[i] + ": ЗАКОНЧИЛАСЬ";
            } else if (left > 0 && left <= 10 && (before > 10 || before == 0)) {
                text = BUFF_NAMES[i] + ": осталось " + left + "с";
            } else if (left > 10) {
                NOTICE_UNTIL[i] = 0; // renewed
            }
            if (text != null) {
                if (i == 2) {
                    text = text.replace("ЗАКОНЧИЛАСЬ", "ЗАКОНЧИЛОСЬ");
                }
                NOTICES[i] = text;
                NOTICE_UNTIL[i] = now + NOTICE;
                if (Config.get().enabled && Config.get().sound) {
                    player.playSound(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0F, 0.8F);
                }
            }
        }
    }

    /** Lists the healing items and starts a cooldown when one of those in hand gets used up. */
    private static void scan(MinecraftClient client, PlayerEntity player, long now, boolean fresh) {
        int[] count = new int[4];
        ITEMS.clear();
        ItemStack offStack = player.getOffHandStack();
        for (int i = 0; i <= player.getInventory().size(); i++) {
            ItemStack stack = i < player.getInventory().size() ? player.getInventory().getStack(i)
                    : player.currentScreenHandler.getCursorStack();
            Item item = item(player, stack, i < 9 ? i + 1 : stack == offStack ? 0 : -1);
            if (item == null) {
                continue;
            }
            count[item.heal().ordinal()] += stack.getCount();
            ITEMS.add(item);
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
        System.arraycopy(count, 0, COUNT, 0, 4);
        learn(now, fresh);
        Item main = item(player, player.getMainHandStack(), 1);
        Item off = item(player, offStack, 0);
        held = main != null ? main.heal() : off != null ? off.heal() : null;
    }

    /**
     * When the server sends its cooldowns to the game, they are used as they are, and their
     * length is measured and saved, so that it does not have to be typed in.
     */
    private static void learn(long now, boolean fresh) {
        for (Heal heal : Heal.values()) {
            int n = heal.ordinal();
            if (heal == Heal.FOOD) {
                continue;
            }
            boolean present = ITEMS.stream().anyMatch(i -> i.heal() == heal);
            boolean cooling = ITEMS.stream().anyMatch(i -> i.heal() == heal && i.cooling());
            if (fresh || !present) {
                COOLING_SINCE[n] = 0; // cannot tell when it ends
            } else if (cooling && !WAS_COOLING[n]) {
                COOLING_SINCE[n] = now;
            } else if (!cooling && WAS_COOLING[n]) {
                READY[n] = 0; // the game knows better than the typed number
                int seconds = Math.round((now - COOLING_SINCE[n]) / 1000.0F);
                if (COOLING_SINCE[n] > 0 && seconds >= 3 && seconds <= 600 && seconds != cooldown(heal)) {
                    Config c = Config.get();
                    switch (heal) {
                        case GAPPLE -> c.gappleCooldown = seconds;
                        case POTION -> c.potionCooldown = seconds;
                        case ENCHANTED -> c.enchantedCooldown = seconds;
                        default -> { }
                    }
                    Config.save();
                }
                COOLING_SINCE[n] = 0;
            }
            WAS_COOLING[n] = present && cooling;
        }
    }

    private static float damagePerSecond() {
        float sum = 0;
        for (Hit hit : HITS) {
            sum += hit.amount();
        }
        return sum / (WINDOW / 1000.0F);
    }

    private static boolean available(Item item, long now) {
        return !item.cooling() && now >= READY[item.heal().ordinal()];
    }

    /** Hit points still to be had from the items that are ready: the best one of each kind. */
    private static float reserve(long now) {
        float total = 0;
        for (Heal heal : new Heal[] {Heal.GAPPLE, Heal.POTION, Heal.ENCHANTED}) {
            total += (float) ITEMS.stream().filter(i -> i.heal() == heal && available(i, now))
                    .mapToDouble(Item::total).max().orElse(0);
        }
        return total;
    }

    private static String where(Item item) {
        return item.slot() > 0 ? " [слот " + item.slot() + "]" : item.slot() == 0 ? " [левая рука]"
                : " [в инвентаре]";
    }

    private static String order(Item item) {
        String verb = item.splash() ? "КИНЬ" : item.heal() == Heal.POTION ? "ПЕЙ" : "ЕШЬ";
        return verb + " " + item.name() + where(item);
    }

    /** Best first. In an emergency the biggest quick gain wins; otherwise the cheapest that is enough. */
    private static List<Item> ranked(long now, boolean critical, float need) {
        Comparator<Item> order;
        if (critical) {
            order = Comparator.comparingDouble(
                    (Item i) -> (i.now() + i.soon() * 0.5F) * (i.splash() ? 1.5F : 1.0F)).reversed();
        } else {
            order = Comparator.<Item>comparingInt(i -> i.total() >= need ? 0 : 1)
                    .thenComparingInt(i -> i.total() >= need ? i.heal().ordinal() : -(int) i.total());
        }
        // What is in the hotbar can be used at once, what is in the inventory cannot.
        return ITEMS.stream().filter(i -> available(i, now))
                .sorted(Comparator.<Item>comparingInt(i -> i.slot() < 0 ? 1 : 0).thenComparing(order))
                .toList();
    }

    private static void decide(PlayerEntity player, float health, long now) {
        Config c = Config.get();
        float dps = damagePerSecond();
        boolean poisoned = player.hasStatusEffect(StatusEffects.POISON);
        boolean withered = player.hasStatusEffect(StatusEffects.WITHER);
        float seconds = dps > 0 ? health / dps : Float.MAX_VALUE;
        float missing = player.getMaxHealth() - player.getHealth();
        boolean critical = health <= 7 || seconds < 3;
        boolean low = health <= c.lowHp || seconds < 6 || withered && health <= c.lowHp + 4;
        boolean hungry = player.getHungerManager().getFoodLevel() < 18;
        StatusEffectInstance regen = player.getStatusEffect(StatusEffects.REGENERATION);
        // Strong regeneration that outpaces the damage: no reason to waste anything.
        boolean healing = !critical && regen != null && regen.getDuration() > 80
                && 20.0F / Math.max(1, 50 >> regen.getAmplifier()) >= dps;
        String text = "";
        String other = "";
        pick = null;
        boolean need = critical || low && (missing >= 4 || dps > 0) || hungry && missing >= 4;
        if (player.isAlive() && need) {
            List<Item> items = ranked(now, critical, Math.min(8, Math.max(4, missing)));
            // Plain food is no help while someone is hitting.
            if (dps > 0 || critical) {
                items = items.stream().filter(i -> i.heal() != Heal.FOOD).toList();
            }
            if (healing) {
                text = "ЖДИ — реген идёт";
            } else if (!items.isEmpty()) {
                text = order(items.get(0));
                Item first = items.get(0);
                pick = first;
                other = items.stream().filter(i -> !i.name().equals(first.name())).findFirst()
                        .map(i -> "или: " + i.name() + where(i)).orElse("");
            } else if (critical) {
                text = "НЕЧЕМ ЛЕЧИТЬСЯ — УХОДИ!";
            }
        }
        if (critical && player.isAlive() && !player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)
                && player.getInventory().count(Items.TOTEM_OF_UNDYING) > 0) {
            other = "ВОЗЬМИ ТОТЕМ В ЛЕВУЮ РУКУ!";
        }
        advice = text;
        second = other;
        if (!text.equals(last)) {
            if (c.enabled && c.sound && !text.isEmpty() && !healing) {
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
            if (COUNT[n] == 0) {
                continue;
            }
            long left = (READY[n] - now + 999) / 1000;
            boolean ready = ITEMS.stream().anyMatch(i -> i.heal() == heal && available(i, now));
            y += 10;
            line(context, client, heal.label + " ×" + COUNT[n] + "  " + (left > 0 ? left + "с" : ready ? "✔" : "кд"),
                    x, y, ready ? 0xFF55FF55 : 0xFF9AA8AE);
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
        int shown = 0;
        for (StatusEffectInstance effect : player.getStatusEffects()) {
            if (shown++ == 6) {
                break;
            }
            int left = effect.getDuration() / 20;
            String time = effect.isInfinite() ? "∞" : String.format("%d:%02d", left / 60, left % 60);
            String level = effect.getAmplifier() > 0 ? " " + (effect.getAmplifier() + 1) : "";
            y += 10;
            line(context, client, effect.getEffectType().value().getName().getString() + level + " " + time, x, y,
                    effect.getEffectType().value().isBeneficial() ? 0xFF7FD4FF : 0xFFFF7070);
        }
        if (!second.isEmpty()) {
            int width = client.textRenderer.getWidth(second);
            line(context, client, second, (context.getScaledWindowWidth() - width) / 2,
                    context.getScaledWindowHeight() / 2 + 38, 0xFFFFFFFF);
        }
        Fight.render(context);
        int noticeY = 58;
        for (int i = 0; i < NOTICES.length; i++) {
            if (now < NOTICE_UNTIL[i]) {
                int width = client.textRenderer.getWidth(NOTICES[i]);
                int cx = (context.getScaledWindowWidth() - width) / 2;
                context.fill(cx - 5, noticeY - 4, cx + width + 5, noticeY + 12, 0xD0B36B00);
                context.drawTextWithShadow(client.textRenderer, Text.literal(NOTICES[i]), cx, noticeY, 0xFFFFFFFF);
                noticeY += 18;
            }
        }
        if (pick != null && pick.slot() >= 0) {
            highlight(context, player, pick.slot(), now);
        } else if (pick != null) {
            String take = "ВОЗЬМИ ИЗ ИНВЕНТАРЯ: " + pick.name();
            int width = client.textRenderer.getWidth(take);
            int cx = (context.getScaledWindowWidth() - width) / 2;
            int cy = context.getScaledWindowHeight() / 4;
            context.fill(cx - 8, cy - 7, cx + width + 8, cy + 15, now / 300 % 2 == 0 ? 0xF0D000D0 : 0xF0700070);
            context.drawStrokedRectangle(cx - 8, cy - 7, width + 16, 22, 0xFF00FFFF);
            context.drawTextWithShadow(client.textRenderer, Text.literal(take), cx, cy, 0xFFFFFFFF);
        }
        if (!advice.isEmpty()) {
            int width = client.textRenderer.getWidth(advice);
            int cx = (context.getScaledWindowWidth() - width) / 2;
            int cy = context.getScaledWindowHeight() / 2 + 22;
            context.fill(cx - 5, cy - 4, cx + width + 5, cy + 12, 0xD0A00000);
            context.drawTextWithShadow(client.textRenderer, Text.literal(advice), cx, cy, 0xFFFFFF55);
        }
    }

    /** A blinking bright frame on the hotbar (or off hand) slot that should be used. */
    private static void highlight(DrawContext context, PlayerEntity player, int slot, long now) {
        int centre = context.getScaledWindowWidth() / 2;
        int top = context.getScaledWindowHeight() - 22;
        int left;
        if (slot > 0) {
            left = centre - 91 + (slot - 1) * 20;
        } else {
            left = player.getMainArm() == Arm.RIGHT ? centre - 120 : centre + 98;
        }
        int color = now / 250 % 2 == 0 ? 0x00FFFF : 0xFF00FF;
        context.fill(left, top, left + 22, top + 22, 0x70000000 | color);
        context.drawStrokedRectangle(left, top, 22, 22, 0xFF000000 | color);
        context.drawStrokedRectangle(left - 1, top - 1, 24, 24, 0xFF000000 | color);
        context.drawStrokedRectangle(left - 2, top - 2, 26, 26, 0xFFFFFFFF);
    }

    private static void line(DrawContext context, MinecraftClient client, String text, int x, int y, int color) {
        context.fill(x - 2, y - 1, x + client.textRenderer.getWidth(text) + 2, y + 9, 0x70000000);
        context.drawTextWithShadow(client.textRenderer, Text.literal(text), x, y, color);
    }
}
