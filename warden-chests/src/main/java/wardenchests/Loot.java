package wardenchests;

import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.block.AbstractChestBlock;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.Block;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.BlockPos;

/**
 * Takes the remembered items out of a chest, one stack at a time. It only works in a window that
 * opened right after using a chest block, so auctions and server menus are never clicked.
 */
final class Loot {
    private static final long OPENING = 3000L;
    private static final long CLOSE_AFTER = 250L;
    private static final long EMPTY_WAIT = 600L;
    private static long used;
    private static boolean usedInZone;
    private static int chestWindow = -1;
    private static boolean windowInZone;
    private static long taken;
    private static long opened;
    /** How often each slot has been tried: a full inventory must not mean clicking forever. */
    private static final Map<Integer, Integer> TRIES = new HashMap<>();

    private Loot() {
    }

    static void register() {
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (world.isClient()) {
                BlockPos pos = hit.getBlockPos();
                Block block = world.getBlockState(pos).getBlock();
                if (block instanceof AbstractChestBlock<?> || block instanceof BarrelBlock) {
                    used = System.currentTimeMillis();
                    usedInZone = ChestTracker.inZone(pos.getX(), pos.getY(), pos.getZ());
                }
            }
            return ActionResult.PASS;
        });
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof GenericContainerScreen chest) || !ChestConfig.get().warden) {
                return;
            }
            int window = chest.getScreenHandler().syncId;
            if (System.currentTimeMillis() - used < OPENING) {
                used = 0;
                chestWindow = window;
                windowInZone = usedInZone;
                TRIES.clear();
                opened = System.currentTimeMillis();
            }
            if (window != chestWindow) {
                return;
            }
            int x = Math.max(2, width / 2 - 88 - 98);
            int y = Math.max(2, height / 2 - 70);
            Screens.getButtons(screen).add(ButtonWidget.builder(Text.literal("Запомнить всё"),
                    b -> rememberChest(client, chest.getScreenHandler())).dimensions(x, y, 94, 20).build());
            Screens.getButtons(screen).add(ButtonWidget.builder(Text.literal("Из руки"),
                    b -> rememberHand(client)).dimensions(x, y + 24, 94, 20).build());
            Screens.getButtons(screen).add(ButtonWidget.builder(autoLabel(), b -> {
                ChestConfig.get().autoLoot = !ChestConfig.get().autoLoot;
                ChestConfig.save();
                TRIES.clear();
                b.setMessage(autoLabel());
            }).dimensions(x, y + 48, 94, 20).build());
        });
        ClientTickEvents.END_CLIENT_TICK.register(Loot::tick);
    }

    static Text autoLabel() {
        return Text.literal("Автозабор: " + (ChestConfig.get().autoLoot ? "§aвкл" : "§cвыкл"));
    }

    /** What tells one kind of item from another: its type and its name, not the amount. */
    static String key(ItemStack stack) {
        return Registries.ITEM.getId(stack.getItem()) + "|" + stack.getName().getString();
    }

    private static boolean remember(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        return ChestConfig.get().valuables.put(key(stack), stack.getName().getString()) == null;
    }

    private static void say(MinecraftClient client, String text) {
        if (client.player != null) {
            client.player.sendMessage(Text.literal(text), true);
        }
    }

    private static void rememberChest(MinecraftClient client, ScreenHandler handler) {
        int added = 0;
        for (Slot slot : handler.slots) {
            if (slot.inventory != client.player.getInventory() && remember(slot.getStack())) {
                added++;
            }
        }
        ChestConfig.save();
        TRIES.clear();
        say(client, "Запомнено новых вещей: " + added);
    }

    static void rememberHand(MinecraftClient client) {
        ItemStack stack = client.player.getMainHandStack();
        if (stack.isEmpty()) {
            say(client, "В руке пусто");
            return;
        }
        remember(stack);
        ChestConfig.save();
        TRIES.clear();
        say(client, "Запомнено: " + stack.getName().getString());
    }

    private static void tick(MinecraftClient client) {
        ChestConfig config = ChestConfig.get();
        if (!config.warden || !config.autoLoot || !windowInZone || client.player == null
                || !(client.currentScreen instanceof GenericContainerScreen screen)
                || screen.getScreenHandler().syncId != chestWindow) {
            return;
        }
        long now = System.currentTimeMillis();
        // Ticks are 50 ms apart and never exactly on time, hence the small allowance.
        int delay = Math.max(50, Math.min(1000, config.lootDelayMs));
        if (now - taken < delay - 10) {
            return;
        }
        ScreenHandler handler = screen.getScreenHandler();
        for (Slot slot : handler.slots) {
            ItemStack stack = slot.getStack();
            if (slot.inventory == client.player.getInventory() || stack.isEmpty()
                    || !config.valuables.containsKey(key(stack))
                    || TRIES.getOrDefault(slot.id, 0) >= 3) {
                continue;
            }
            TRIES.merge(slot.id, 1, Integer::sum);
            // Shift-click: the whole stack at once, whether it holds 2 items or 64.
            client.interactionManager.clickSlot(handler.syncId, slot.id, 0, SlotActionType.QUICK_MOVE,
                    client.player);
            taken = now;
            return;
        }
        // Items may arrive a moment after the window, so wait a little before closing it.
        if (config.autoClose && !config.valuables.isEmpty() && // A quarter of a second after the last take; longer when nothing was taken yet.
                && (taken > opened ? now - taken >= CLOSE_AFTER : now - opened >= EMPTY_WAIT)
                && handler.slots.stream().noneMatch(s -> s.inventory != client.player.getInventory()
                        && !s.getStack().isEmpty() && config.valuables.containsKey(key(s.getStack())))) {
            client.player.closeHandledScreen();
        }
    }
}
