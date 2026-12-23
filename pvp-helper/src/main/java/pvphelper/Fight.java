package pvphelper;

import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;

/**
 * Judges a fight by what actually happens (hits and damage both ways, healing left), since the
 * opponent's enchantments, talismans and spheres cannot be seen.
 */
final class Fight {
    private static final long WINDOW = 8000L;
    private static final long OVER = 8000L; // no hits for this long: the fight has ended

    private enum Verdict {
        UNKNOWN("Оцениваю бой…", 0xC0404040), WIN("ПОБЕЖДАЕШЬ — дерись", 0xD0008020),
        EVEN("НА РАВНЫХ — осторожно", 0xD0A08000), RUN("БЕГИ", 0xE0C00000);

        final String text;
        final int color;

        Verdict(String text, int color) {
            this.text = text;
            this.color = color;
        }
    }

    private record Event(long time, float amount) {
    }

    private static final Deque<Event> TAKEN = new ArrayDeque<>();
    private static final Deque<Event> DEALT = new ArrayDeque<>();
    private static final Deque<Event> MY_HITS = new ArrayDeque<>();
    private static PlayerEntity target;
    private static float targetHealth = -1;
    private static long started;
    private static long lastAction;
    private static long changed;
    private static Verdict verdict = Verdict.UNKNOWN;
    private static String reason = "";
    private static boolean targetHealing;

    private Fight() {
    }

    static void reset() {
        TAKEN.clear();
        DEALT.clear();
        MY_HITS.clear();
        target = null;
        targetHealth = -1;
        lastAction = 0;
        verdict = Verdict.UNKNOWN;
    }

    private static void begin(long now) {
        if (now - lastAction > OVER) {
            TAKEN.clear();
            DEALT.clear();
            MY_HITS.clear();
            started = now;
            verdict = Verdict.UNKNOWN;
        }
        lastAction = now;
    }

    /** The player lost this much health. */
    static void damaged(float amount) {
        long now = System.currentTimeMillis();
        // Small ticks of poison or fire do not start a fight, but count once one is going.
        if (amount >= 1.5F) {
            begin(now);
        }
        TAKEN.addLast(new Event(now, amount));
    }

    /** The player swung at an entity. */
    static void attacked(Entity entity) {
        if (!(entity instanceof PlayerEntity other)) {
            return;
        }
        long now = System.currentTimeMillis();
        begin(now);
        if (other != target) {
            target = other;
            targetHealth = -1;
            DEALT.clear();
        }
        // Clicks during the invulnerability frames do nothing and are not counted.
        if (other.hurtTime == 0 && (MY_HITS.isEmpty() || now - MY_HITS.getLast().time() >= 400)) {
            MY_HITS.addLast(new Event(now, 1));
        }
    }

    private static float sum(Deque<Event> events, long now) {
        while (!events.isEmpty() && now - events.getFirst().time() > WINDOW) {
            events.removeFirst();
        }
        float sum = 0;
        for (Event event : events) {
            sum += event.amount();
        }
        return sum;
    }

    static void tick(MinecraftClient client, PlayerEntity player, float health, float reserve) {
        long now = System.currentTimeMillis();
        if (!Config.get().fight || !player.isAlive() || now - lastAction > OVER) {
            targetHealing = false;
            verdict = Verdict.UNKNOWN;
            return;
        }
        if (target != null && (target.isRemoved() || !target.isAlive() || target.distanceTo(player) > 20)) {
            target = null;
            targetHealth = -1;
        }
        // The health of an invisible player is deliberately left alone.
        boolean visible = target != null && !target.isInvisible();
        float theirs = visible ? target.getHealth() + target.getAbsorptionAmount() : -1;
        if (theirs >= 0 && targetHealth >= 0 && theirs < targetHealth) {
            DEALT.addLast(new Event(now, targetHealth - theirs));
        }
        targetHealth = theirs;
        ItemStack using = visible && target.isUsingItem() ? target.getActiveItem() : ItemStack.EMPTY;
        targetHealing = using.isOf(Items.GOLDEN_APPLE) || using.isOf(Items.ENCHANTED_GOLDEN_APPLE)
                || using.isOf(Items.POTION);

        float seconds = Math.max(3.0F, Math.min(WINDOW, now - started) / 1000.0F);
        float taken = sum(TAKEN, now) / seconds;
        float dealt = sum(DEALT, now) / seconds;
        float myHits = sum(MY_HITS, now);
        long theirHits = TAKEN.stream().filter(e -> e.amount() >= 1.5F).count();
        float mine = taken > 0 ? (health + reserve) / taken : 999;

        Verdict next;
        String why;
        if (health <= 8 && reserve < 4) {
            next = Verdict.RUN;
            why = "мало HP и нечем лечиться";
        } else if (wornOut(player)) {
            next = Verdict.RUN;
            why = "броня вот-вот сломается";
        } else if (theirs > 0 && dealt > 0) {
            float his = theirs / dealt;
            next = mine > his * 1.3F ? Verdict.WIN : his > mine * 1.3F ? Verdict.RUN : Verdict.EVEN;
            why = "ты продержишься " + time(mine) + ", он " + time(his);
        } else if (myHits + theirHits >= 4) {
            next = mine < 6 || theirHits >= myHits * 1.6F && mine < 15 ? Verdict.RUN
                    : myHits >= theirHits * 1.3F && mine >= 8 ? Verdict.WIN : Verdict.EVEN;
            why = "удары " + (int) myHits + ":" + theirHits + ", ты продержишься " + time(mine)
                    + " (его HP неизвестно)";
        } else {
            next = mine < 5 ? Verdict.RUN : Verdict.UNKNOWN;
            why = "ты продержишься " + time(mine);
        }
        reason = why;
        // Hold a verdict for a moment so it does not flicker; a call to run is never delayed.
        if (next != verdict && (next == Verdict.RUN || now - changed > 1500)) {
            verdict = next;
            changed = now;
            if (next == Verdict.RUN && Config.get().sound) {
                player.playSound(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0F, 0.5F);
            }
        }
    }

    private static String time(float seconds) {
        return seconds > 60 ? ">60с" : "~" + Math.round(seconds) + "с";
    }

    private static boolean wornOut(PlayerEntity player) {
        for (net.minecraft.entity.EquipmentSlot slot : new net.minecraft.entity.EquipmentSlot[] {
                net.minecraft.entity.EquipmentSlot.CHEST, net.minecraft.entity.EquipmentSlot.LEGS}) {
            ItemStack stack = player.getEquippedStack(slot);
            if (stack.isDamageable() && (stack.getMaxDamage() - stack.getDamage()) * 100 < stack.getMaxDamage() * 8) {
                return true;
            }
        }
        return false;
    }

    static void render(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!Config.get().fight || System.currentTimeMillis() - lastAction > OVER) {
            return;
        }
        String text = verdict.text + (targetHealing ? " · ОН ЛЕЧИТСЯ, дави" : "");
        int width = Math.max(client.textRenderer.getWidth(text), client.textRenderer.getWidth(reason));
        int centre = context.getScaledWindowWidth() / 2;
        context.fill(centre - width / 2 - 5, 24, centre + width / 2 + 5, 48, verdict.color);
        context.drawCenteredTextWithShadow(client.textRenderer, Text.literal(text), centre, 27, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(client.textRenderer, Text.literal(reason), centre, 38, 0xFFDDDDDD);
    }
}
