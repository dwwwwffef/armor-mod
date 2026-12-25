package autoeat;

import net.minecraft.block.entity.LootableContainerBlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Инвентарь заполнился -> ждём конца ПВП -> команда 1 -> идём к сундукам и складываем -> команда 2.
 */
final class Storage {
    private enum State { IDLE, WAIT_PVP, TELEPORT, WALK, OPEN, DEPOSIT, NEXT }

    private State state = State.IDLE;
    private final Walker walker = new Walker();
    private final List<Stop> stops = new ArrayList<>();
    private int stop;
    private int ticks;
    private int tries;
    private int idle;
    private int lastCount;
    private int cooldown;
    private int arrived;
    private Vec3d from = Vec3d.ZERO;

    private record Stop(BlockPos pos, boolean base) {}

    /** Пока true, авто-еда не вмешивается. */
    boolean busy() {
        return state != State.IDLE && state != State.WAIT_PVP;
    }

    void stop(MinecraftClient client, String reason) {
        if (busy()) {
            walker.reset(client);
            if (client.player != null && client.player.currentScreenHandler instanceof GenericContainerScreenHandler) {
                client.player.closeHandledScreen();
            }
        }
        state = State.IDLE;
        cooldown = 200;
        if (reason != null) say(client, "§cСклад остановлен: " + reason);
    }

    /** Ошибка, после которой повторять нельзя: выключаем склад. */
    private void fail(MinecraftClient client, String reason) {
        Config.get().storage = false;
        Config.save();
        stop(client, reason + " (склад выключен)");
    }

    private static void say(MinecraftClient client, String text) {
        if (client.player != null) client.player.sendMessage(Text.literal(text), true);
    }

    /** Еда и выбранное зелье остаются при себе. */
    private static boolean keep(ItemStack stack) {
        Config c = Config.get();
        if (Registries.ITEM.getId(stack.getItem()).toString().equals(c.foodId)) return true;
        return !c.potion.isEmpty() && stack.isOf(Items.POTION) && AutoEatClient.effectsOf(stack).equals(c.potion);
    }

    /** Занятые слоты инвентаря без хотбара. */
    static int occupied(ClientPlayerEntity player) {
        int count = 0;
        for (int i = 9; i < 36; i++) {
            ItemStack stack = player.getInventory().getStack(i);
            if (!stack.isEmpty() && !keep(stack)) count++;
        }
        return count;
    }

    private static int food(ClientPlayerEntity player) {
        int count = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = player.getInventory().getStack(i);
            if (Registries.ITEM.getId(s.getItem()).toString().equals(Config.get().foodId)) count += s.getCount();
        }
        return count;
    }

    private static int potions(ClientPlayerEntity player) {
        int count = 0;
        for (int i = 0; i < 36; i++) {
            if (isPotion(player.getInventory().getStack(i))) count++;
        }
        return count;
    }

    private static boolean isPotion(ItemStack stack) {
        Config c = Config.get();
        return !c.potion.isEmpty() && stack.isOf(Items.POTION) && AutoEatClient.effectsOf(stack).equals(c.potion);
    }

    private static boolean wantsFood() {
        return Config.get().autoEat && !Config.get().foodId.isEmpty();
    }

    private static boolean wantsPotion() {
        return Config.get().autoDrink && !Config.get().potion.isEmpty();
    }

    /** Еда или зелье кончились совсем: пора на базу. */
    private static boolean ranOut(ClientPlayerEntity player) {
        return !Config.get().baseChests.isEmpty()
                && (wantsFood() && food(player) == 0 || wantsPotion() && potions(player) == 0);
    }

    private static boolean needRestock(ClientPlayerEntity player) {
        Config c = Config.get();
        return wantsFood() && food(player) < c.foodTarget || wantsPotion() && potions(player) < c.potionTarget;
    }

    /** Остались ли свободные (не отмеченные полными) склады. */
    private static boolean hasStorage(Config c) {
        return c.chests.stream().anyMatch(chest -> !c.fullChests.contains(chest));
    }

    private static void markIfFull(MinecraftClient client, GenericContainerScreenHandler handler, BlockPos pos) {
        for (int i = 0; i < handler.getRows() * 9; i++) {
            if (handler.slots.get(i).getStack().isEmpty()) return;
        }
        Config.Chest chest = new Config.Chest(worldKey(client), pos.getX(), pos.getY(), pos.getZ());
        if (!Config.get().fullChests.contains(chest)) {
            Config.get().fullChests.add(chest);
            Config.save();
        }
    }

    static String worldKey(MinecraftClient client) {
        return client.world.getRegistryKey().getValue().toString();
    }

    void tick(MinecraftClient client, boolean eating) {
        ClientPlayerEntity player = client.player;
        Config c = Config.get();
        if (player == null || client.world == null || !player.isAlive()) {
            if (state != State.IDLE) stop(client, null);
            return;
        }
        if (!c.storage) {
            if (state != State.IDLE) stop(client, null);
            return;
        }
        if (busy()) {
            if (Pvp.hitByPlayer(player)) {
                stop(client, "тебя ударил игрок");
                return;
            }
            if (client.options.backKey.isPressed() || client.options.leftKey.isPressed()
                    || client.options.rightKey.isPressed()) {
                stop(client, "управление забрал ты");
                return;
            }
        }
        ticks++;
        switch (state) {
            case IDLE -> {
                if (cooldown > 0) cooldown--;
                else if ((occupied(player) >= c.slots || ranOut(player)) && (!c.cityOnly || Pvp.inCity(player))) {
                    if (c.command1.isBlank() || c.chests.isEmpty() && c.baseChests.isEmpty()) {
                        fail(client, "задай команду и сундуки в меню");
                    } else if (occupied(player) >= c.slots && !hasStorage(c)) {
                        fail(client, "все склады заполнены или не назначены");
                    } else {
                        next(State.WAIT_PVP);
                    }
                }
            }
            case WAIT_PVP -> {
                if (Pvp.seconds() > 0) {
                    say(client, "Пора на базу, жду конца ПВП: " + Pvp.seconds() + "с");
                } else if (!eating && client.currentScreen == null) {
                    from = new Vec3d(player.getX(), player.getY(), player.getZ());
                    arrived = 0;
                    command(client, c.command1);
                    next(State.TELEPORT);
                }
            }
            case TELEPORT -> {
                // ждём, пока перенесёт (или 15 секунд), потом ещё 3 секунды на прогрузку
                double moved = from.distanceTo(new Vec3d(player.getX(), player.getY(), player.getZ()));
                if (arrived == 0 && (moved > 8 || ticks > 300)) arrived = ticks;
                if (arrived > 0 && ticks - arrived >= 60) {
                    plan(client, c);
                    if (stops.isEmpty()) fail(client, "после команды рядом нет подходящих сундуков");
                    else startWalk(client);
                }
            }
            case WALK -> {
                if (client.currentScreen != null) {
                    Walker.release(client);
                    return;
                }
                Walker.Result result = walker.tick(client, stops.get(stop).pos());
                if (result == Walker.Result.ARRIVED) {
                    tries = 0;
                    next(State.OPEN);
                } else if (result == Walker.Result.FAILED || ticks > 1200) {
                    say(client, "§eНе могу дойти до сундука, пробую следующий");
                    next(State.NEXT);
                }
            }
            case OPEN -> {
                Stop now = stops.get(stop);
                BlockPos pos = now.pos();
                if (player.currentScreenHandler instanceof GenericContainerScreenHandler) {
                    idle = 0;
                    lastCount = progress(player, now);
                    next(State.DEPOSIT);
                    return;
                }
                if (client.currentScreen != null) return;
                float left = lookAt(player, Vec3d.ofCenter(pos));
                // открываем только когда уже смотрим на сундук
                if (left < 1f && ticks % 20 == 10) {
                    if (++tries > 3 || !(client.world.getBlockEntity(pos) instanceof LootableContainerBlockEntity)) {
                        next(State.NEXT);
                        return;
                    }
                    Vec3d eye = player.getEyePos().subtract(Vec3d.ofCenter(pos));
                    Direction side = Direction.getFacing(eye.x, eye.y, eye.z);
                    client.interactionManager.interactBlock(player, Hand.MAIN_HAND,
                            new BlockHitResult(Vec3d.ofCenter(pos), side, pos, false));
                } else if (ticks > 200) {
                    next(State.NEXT);
                }
            }
            case DEPOSIT -> {
                Stop now = stops.get(stop);
                if (!(player.currentScreenHandler instanceof GenericContainerScreenHandler handler)) {
                    next(State.NEXT);
                    return;
                }
                if (ticks < 5) return; // ждём содержимое сундука
                int count = progress(player, now);
                if (count != lastCount) idle = 0;
                else idle++;
                lastCount = count;
                boolean done = now.base() ? !needRestock(player) : occupied(player) == 0;
                // 3 секунды максимум; если 1 секунду ничего не перемещается, закрываем раньше
                if (ticks >= 60 || idle >= 20 || done) {
                    if (!now.base()) markIfFull(client, handler, now.pos());
                    player.closeHandledScreen();
                    next(State.NEXT);
                    return;
                }
                if (ticks % 3 != 0) return;
                int slot = now.base() ? slotToTake(player, handler) : slotToPut(handler);
                if (slot >= 0) {
                    client.interactionManager.clickSlot(handler.syncId, slot, 0, SlotActionType.QUICK_MOVE, player);
                }
            }
            case NEXT -> {
                if (ticks < 10) return;
                // пропускаем сундуки, которые уже не нужны
                while (++stop < stops.size()) {
                    if (stops.get(stop).base() ? needRestock(player) : occupied(player) > 0) {
                        startWalk(client);
                        return;
                    }
                }
                int left = occupied(player);
                boolean empty = ranOut(player);
                if (!c.command2.isBlank()) command(client, c.command2);
                walker.reset(client);
                if (left >= c.slots) fail(client, "не всё влезло, осталось слотов: " + left);
                else if (empty) fail(client, "на базе нет еды или зелий");
                else {
                    state = State.IDLE;
                    cooldown = 200;
                    say(client, "§aГотово");
                }
            }
        }
    }

    /** Меняется, пока предметы перемещаются. */
    private static int progress(ClientPlayerEntity player, Stop now) {
        return now.base() ? food(player) + potions(player) : occupied(player);
    }

    /** Слот инвентаря, который надо переложить в склад, или -1. */
    private static int slotToPut(GenericContainerScreenHandler handler) {
        int start = handler.getRows() * 9; // дальше идут 27 слотов инвентаря, потом хотбар
        for (int i = start; i < start + 27; i++) {
            ItemStack stack = handler.slots.get(i).getStack();
            if (!stack.isEmpty() && !keep(stack) && fits(handler, stack)) return i;
        }
        return -1;
    }

    /** Слот сундука базы с нужной едой или зельем, или -1. */
    private static int slotToTake(ClientPlayerEntity player, GenericContainerScreenHandler handler) {
        Config c = Config.get();
        boolean food = wantsFood() && food(player) < c.foodTarget;
        boolean potion = wantsPotion() && potions(player) < c.potionTarget;
        for (int i = 0; i < handler.getRows() * 9; i++) {
            ItemStack stack = handler.slots.get(i).getStack();
            if (stack.isEmpty()) continue;
            if (potion && isPotion(stack)
                    || food && Registries.ITEM.getId(stack.getItem()).toString().equals(c.foodId)) return i;
        }
        return -1;
    }

    private static boolean fits(GenericContainerScreenHandler handler, ItemStack stack) {
        for (int i = 0; i < handler.getRows() * 9; i++) {
            ItemStack there = handler.slots.get(i).getStack();
            if (there.isEmpty()) return true;
            if (ItemStack.areItemsAndComponentsEqual(there, stack) && there.getCount() < there.getMaxCount()) {
                return true;
            }
        }
        return false;
    }

    private void startWalk(MinecraftClient client) {
        walker.reset(client);
        next(State.WALK);
    }

    private void next(State s) {
        state = s;
        ticks = 0;
    }

    private static void command(MinecraftClient client, String command) {
        client.player.networkHandler.sendChatCommand(command.trim().replaceFirst("^/+", ""));
    }

    /** Сначала склады (освободить место), потом база; ближайшие первыми. */
    private void plan(MinecraftClient client, Config c) {
        stops.clear();
        stop = 0;
        if (occupied(client.player) > 0) {
            for (BlockPos pos : nearby(client, c.chests, c.fullChests)) stops.add(new Stop(pos, false));
        }
        if (needRestock(client.player)) {
            for (BlockPos pos : nearby(client, c.baseChests, List.of())) stops.add(new Stop(pos, true));
        }
    }

    private static List<BlockPos> nearby(MinecraftClient client, List<Config.Chest> saved, List<Config.Chest> skip) {
        BlockPos me = client.player.getBlockPos();
        List<BlockPos> list = new ArrayList<>();
        for (Config.Chest chest : saved) {
            BlockPos pos = new BlockPos(chest.x(), chest.y(), chest.z());
            if (!skip.contains(chest) && chest.world().equals(worldKey(client))
                    && pos.getSquaredDistance(me) <= 64 * 64) {
                list.add(pos);
            }
        }
        list.sort((x, y) -> Double.compare(x.getSquaredDistance(me), y.getSquaredDistance(me)));
        return list;
    }

    private static float lookAt(ClientPlayerEntity player, Vec3d target) {
        Vec3d d = target.subtract(player.getEyePos());
        float yaw = (float) (MathHelper.atan2(d.z, d.x) * 180 / Math.PI) - 90f;
        float pitch = (float) -(MathHelper.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * 180 / Math.PI);
        return Aim.turn(player, yaw, pitch);
    }
}
