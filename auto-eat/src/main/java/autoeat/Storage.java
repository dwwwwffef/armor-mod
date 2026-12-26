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
    private static final int RETRY = 200;  // 10 секунд
    private static final int RETRIES = 6;
    private int cooldown;
    private int arrived;
    private boolean wasEnabled;   // чтобы заметить включение (и запуск игры)
    private boolean startPending; // нужен стартовый круг
    private boolean startRun;     // идёт стартовый круг: открываем все склады
    private boolean died;         // после возрождения начать круг заново
    private int deadTicks;
    private boolean wasLearning;
    private ClientPlayerEntity lastPlayer;
    private Vec3d from = Vec3d.ZERO;

    private record Stop(BlockPos pos, boolean base) {}

    /** Пока true, авто-еда не вмешивается. */
    boolean busy() {
        return state != State.IDLE && state != State.WAIT_PVP;
    }

    boolean walking() {
        return state == State.WALK;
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

    /** Выбранная еда или зелье кончились совсем: пора на базу. */
    private static boolean ranOut(ClientPlayerEntity player) {
        Config c = Config.get();
        if (c.baseChests.isEmpty()) return false;
        boolean food = false;
        boolean potion = false;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = player.getInventory().getStack(i);
            if (stack.isEmpty()) continue;
            if (Registries.ITEM.getId(stack.getItem()).toString().equals(c.foodId)) food = true;
            if (stack.isOf(Items.POTION) && AutoEatClient.effectsOf(stack).equals(c.potion)) potion = true;
        }
        return c.autoEat && !c.foodId.isEmpty() && !food || c.autoDrink && !c.potion.isEmpty() && !potion;
    }

    private static int total(ClientPlayerEntity player) {
        int count = 0;
        for (int i = 0; i < 36; i++) count += player.getInventory().getStack(i).getCount();
        return count;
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
        // выключили обучаемую ходьбу: текущий заход останавливаем сразу
        if (wasLearning && !c.learnWalk && busy()) stop(client, "обучаемая ходьба выключена");
        wasLearning = c.learnWalk;
        if (player == null || client.world == null) {
            if (state != State.IDLE) stop(client, null);
            return;
        }
        // мгновенное возрождение: мёртвого игрока уже заменил новый, но у старого здоровье 0
        if (lastPlayer != null && lastPlayer != player && lastPlayer.getHealth() <= 0 && c.storage) {
            if (state != State.IDLE) stop(client, null);
            died = true;
        }
        lastPlayer = player;
        if (!player.isAlive()) {
            if (state != State.IDLE) stop(client, null);
            if (c.storage) {
                died = true;
                // через 2 секунды жмём «Возродиться», потом раз в 5 секунд, если не вышло
                if (++deadTicks % 100 == 40) player.requestRespawn();
            }
            return;
        }
        deadTicks = 0;
        if (!c.storage) {
            if (state != State.IDLE) stop(client, null);
            wasEnabled = false;
            startPending = false;
            died = false;
            return;
        }
        if (!wasEnabled) {
            wasEnabled = true;
            startPending = true;
            cooldown = 60; // 3 секунды на прогрузку мира
        }
        if (died) {
            died = false;
            startPending = true;
            cooldown = 200; // 10 секунд после смерти: раньше команда не сработает
            say(client, "Умер: начинаю круг заново");
        }
        if (busy()) {
            if (Pvp.hitByPlayer(player)) {
                stop(client, "тебя ударил игрок");
                return;
            }
            if (walker.playerOverrides(client)) {
                stop(client, "управление забрал ты");
                return;
            }
        }
        ticks++;
        switch (state) {
            case IDLE -> {
                if (cooldown > 0) cooldown--;
                else if (startPending) {
                    if (client.currentScreen != null) return; // ждём, пока закроешь меню
                    startPending = false;
                    if (c.chests.isEmpty() && c.baseChests.isEmpty()) {
                        say(client, "§eСначала добавь сундуки в меню");
                    } else {
                        startRun = true;
                        next(State.WAIT_PVP);
                    }
                } else if ((occupied(player) >= c.slots || ranOut(player)) && (!c.cityOnly || Pvp.inCity(player))) {
                    if (c.command1.isBlank() || c.chests.isEmpty() && c.baseChests.isEmpty()) {
                        fail(client, "задай команду и сундуки в меню");
                    } else if (occupied(player) >= c.slots && !hasStorage(c)) {
                        fail(client, "все склады заполнены или не назначены");
                    } else {
                        startRun = false;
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
                    if (startRun && (!nearby(client, c.chests, c.fullChests).isEmpty()
                            || !nearby(client, c.baseChests, List.of()).isEmpty())) {
                        // сундуки уже рядом: идём без команды 1
                        plan(client, c);
                        startWalk(client);
                    } else if (c.command1.isBlank()) {
                        fail(client, "сундуки далеко, а команда 1 не задана");
                    } else {
                        command(client, c.command1);
                        tries = 0;
                        next(State.TELEPORT);
                    }
                }
            }
            case TELEPORT -> {
                // ждём переноса; если через 10 секунд рядом нет своих сундуков, повторяем команду
                double moved = from.distanceTo(new Vec3d(player.getX(), player.getY(), player.getZ()));
                boolean there = !nearby(client, c.chests, c.fullChests).isEmpty()
                        || !nearby(client, c.baseChests, List.of()).isEmpty();
                if (arrived == 0 && there && (moved > 8 || ticks >= RETRY)) arrived = ticks;
                if (arrived == 0 && ticks >= RETRY && client.currentScreen == null) {
                    if (++tries > RETRIES) {
                        fail(client, "команда 1 не переносит к сундукам");
                    } else {
                        say(client, "§eНе перенесло, повторяю команду (" + tries + "/" + RETRIES + ")");
                        from = new Vec3d(player.getX(), player.getY(), player.getZ());
                        command(client, c.command1);
                        ticks = 0;
                    }
                }
                if (arrived > 0 && ticks - arrived >= 60) {
                    plan(client, c);
                    if (stops.isEmpty()) fail(client, "после команды рядом нет подходящих сундуков");
                    else startWalk(client);
                }
            }
            case WALK -> {
                if (client.currentScreen != null) {
                    walker.release(client);
                    return;
                }
                Walker.Result result = walker.tick(client, stops.get(stop).pos());
                if (result != Walker.Result.WALKING) walker.release(client);
                if (result == Walker.Result.ARRIVED) {
                    tries = 0;
                    next(State.OPEN);
                } else if (result == Walker.Result.FAILED || ticks > 1200) {
                    say(client, "§eНе могу дойти до сундука, пробую следующий");
                    next(State.NEXT);
                }
            }
            case OPEN -> {
                BlockPos pos = stops.get(stop).pos();
                if (player.currentScreenHandler instanceof GenericContainerScreenHandler) {
                    idle = 0;
                    lastCount = stops.get(stop).base() ? total(player) : occupied(player);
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
                if (!(player.currentScreenHandler instanceof GenericContainerScreenHandler handler)) {
                    next(State.NEXT);
                    return;
                }
                if (ticks < 5) return; // ждём содержимое сундука
                if (stops.get(stop).base()) {
                    // забирает мод на сундуки; мы держим открытым, пока вещи прибывают
                    int now = total(player);
                    if (now != lastCount) idle = 0;
                    else idle++;
                    lastCount = now;
                    if (idle >= 30 || ticks >= 200) {
                        player.closeHandledScreen();
                        next(State.NEXT);
                    }
                    return;
                }
                int count = occupied(player);
                if (count != lastCount) idle = 0;
                else idle++;
                lastCount = count;
                // 3 секунды максимум; если 1 секунду ничего не перемещается, закрываем раньше
                if (ticks >= 60 || idle >= 20 || count == 0) {
                    markIfFull(client, handler, stops.get(stop).pos());
                    player.closeHandledScreen();
                    next(State.NEXT);
                    return;
                }
                if (ticks % 3 != 0) return;
                int slot = slotToPut(handler);
                if (slot >= 0) {
                    client.interactionManager.clickSlot(handler.syncId, slot, 0, SlotActionType.QUICK_MOVE, player);
                }
            }
            case NEXT -> {
                if (ticks < 10) return;
                // склады пропускаем, когда складывать нечего; базу открываем всегда
                while (++stop < stops.size()) {
                    if (startRun || stops.get(stop).base() || occupied(player) > 0) {
                        startWalk(client);
                        return;
                    }
                }
                int left = occupied(player);
                boolean empty = ranOut(player);
                if (!c.command2.isBlank()) command(client, c.command2);
                walker.reset(client);
                if (left >= c.slots) fail(client, "не всё влезло, осталось слотов: " + left);
                else if (empty) fail(client, "на базе не взялись еда или зелье");
                else {
                    state = State.IDLE;
                    cooldown = 200;
                    say(client, "§aГотово");
                }
            }
        }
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
        stop = 0;
        stops.clear();
        if (startRun || occupied(client.player) > 0) {
            for (BlockPos pos : nearby(client, c.chests, c.fullChests)) stops.add(new Stop(pos, false));
        }
        for (BlockPos pos : nearby(client, c.baseChests, List.of())) stops.add(new Stop(pos, true));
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
