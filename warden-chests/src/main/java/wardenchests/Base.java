package wardenchests;

import java.util.List;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Supplies to carry, and telling the player when it is time to go back for them. */
final class Base {
    private static String signal = "";
    private static boolean returning;
    private static String lastSignal = "";
    /** Whether invisibility has been active, so that its end is reported. */
    private static boolean wasInvisible;

    private Base() {
    }

    static boolean isPotion(ItemStack stack) {
        return !stack.isEmpty() && Loot.key(stack).equals(ChestConfig.get().potionKey);
    }

    static boolean isFood(ItemStack stack) {
        return !stack.isEmpty() && Loot.key(stack).equals(ChestConfig.get().foodKey);
    }

    /** How many more of this kind of supply should be taken. */
    static int missing(MinecraftClient client, boolean potion) {
        ChestConfig config = ChestConfig.get();
        int have = 0;
        PlayerInventory inventory = client.player.getInventory();
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack stack = inventory.getStack(i);
            if (potion ? isPotion(stack) : isFood(stack)) {
                have += stack.getCount();
            }
        }
        return Math.max(0, (potion ? config.potionCount : config.foodCount) - have);
    }

    /** The place of the base in this world, or null. */
    static BlockPos point(String world) {
        String spot = ChestConfig.get().bases.get(world);
        if (spot == null) {
            return null;
        }
        String[] xyz = spot.split(",");
        return new BlockPos(Integer.parseInt(xyz[0]), Integer.parseInt(xyz[1]), Integer.parseInt(xyz[2]));
    }

    static boolean returning() {
        return returning;
    }

    static void tick(MinecraftClient client) {
        ChestConfig config = ChestConfig.get();
        ClientPlayerEntity player = client.player;
        String text = "";
        boolean back = false;
        if (config.warden && config.baseSignals && player != null && player.isAlive()) {
            boolean inCity = ChestTracker.nearCity(client);
            StatusEffectInstance invisible = player.getStatusEffect(StatusEffects.INVISIBILITY);
            if (invisible != null) {
                wasInvisible = true;
            }
            int free = 0;
            for (int i = 9; i < 36; i++) {
                if (player.getInventory().getStack(i).isEmpty()) {
                    free++;
                }
            }
            // Invisibility comes first: it matters even with an almost empty inventory.
            if (!config.potionKey.isEmpty() && invisible != null && !invisible.isInfinite()
                    && invisible.getDuration() <= 60 * 20) {
                text = "НА БАЗУ: невидимость " + invisible.getDuration() / 20 + "с";
                back = true;
            } else if (!config.potionKey.isEmpty() && invisible == null && wasInvisible && inCity) {
                text = "НА БАЗУ: невидимость кончилась";
                back = true;
            } else if (inCity && config.freeSlots > 0 && free <= config.freeSlots) {
                text = "НА БАЗУ: свободных слотов " + free;
                back = true;
            } else if (player.getHungerManager().getFoodLevel() <= 14) {
                text = "Поешь";
            }
        } else {
            wasInvisible = false;
        }
        returning = back;
        signal = text;
        // One sound for each new kind of signal, not one for each second counted down.
        String kind = text.replaceAll("\\d+", "");
        if (!kind.equals(lastSignal)) {
            if (!kind.isEmpty()) {
                player.playSound(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0F, 0.7F);
            }
            lastSignal = kind;
        }
    }

    static void render(DrawContext context, float tickProgress) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (signal.isEmpty() || client.player == null) {
            return;
        }
        int centre = context.getScaledWindowWidth() / 2;
        int top = context.getScaledWindowHeight() - 78;
        int width = client.textRenderer.getWidth(signal);
        context.fill(centre - width / 2 - 5, top - 3, centre + width / 2 + 5, top + 11,
                returning ? 0xE0B34700 : 0xC0404040);
        context.drawCenteredTextWithShadow(client.textRenderer, Text.literal(signal), centre, top, 0xFFFFFFFF);
        BlockPos base = point(ChestTracker.worldKey(client));
        if (!returning || base == null) {
            return;
        }
        // The dotted way to the base; the player walks it.
        Draw3d draw = new Draw3d(context, tickProgress);
        List<BlockPos> path = PathFinder.path(base);
        int start = 0;
        for (int i = 1; i < path.size(); i++) {
            if (path.get(i).getSquaredDistance(client.player.getBlockPos())
                    < path.get(start).getSquaredDistance(client.player.getBlockPos())) {
                start = i;
            }
        }
        Vec3d previous = client.player.getLerpedPos(tickProgress).add(0.0, 0.15, 0.0);
        for (int i = start; i < Math.min(path.size(), start + 60); i++) {
            BlockPos p = path.get(i);
            Vec3d at = new Vec3d(p.getX() + 0.5, p.getY() + 0.15, p.getZ() + 0.5);
            draw.segment(previous, at, 3, 0xFFFF9A00);
            previous = at;
        }
        Vec3d target = path.isEmpty() ? Vec3d.ofCenter(base)
                : Vec3d.ofCenter(path.get(Math.min(path.size() - 1, start + 2)));
        Draw3d.arrow(context, target, 30, 0xFFFF9A00,
                "база " + Math.round(Math.sqrt(base.getSquaredDistance(client.player.getBlockPos()))) + "м");
    }
}
