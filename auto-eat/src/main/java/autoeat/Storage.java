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
    private List<BlockPos> chests = new ArrayList<>();
    private int chest;
    private int ticks;
    private int tries;
    private int idle;
    private int lastCount;
    private int cooldown;
    private int arrived;
    private Vec3d from = Vec3d.ZERO;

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
                else if (occupied(player) >= c.slots && (!c.cityOnly || Pvp.inCity(player))) {
                    if (c.command1.isBlank() || c.chests.isEmpty()) {
                        fail(client, "задай команду и сундуки в меню");
                    } else {
                        next(State.WAIT_PVP);
                    }
                }
            }
            case WAIT_PVP -> {
                if (Pvp.seconds() > 0) {
                    say(client, "Инвентарь полон, жду конца ПВП: " + Pvp.seconds() + "с");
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
                    chests = nearbyChests(client, c);
                    chest = 0;
                    if (chests.isEmpty()) fail(client, "после команды рядом нет твоих сундуков");
                    else startWalk(client);
                }
            }
            case WALK -> {
                if (client.currentScreen != null) {
                    Walker.release(client);
                    return;
                }
                Walker.Result result = walker.tick(client, chests.get(chest));
                if (result == Walker.Result.ARRIVED) {
                    tries = 0;
                    next(State.OPEN);
                } else if (result == Walker.Result.FAILED || ticks > 1200) {
                    say(client, "§eНе могу дойти до сундука, пробую следующий");
                    next(State.NEXT);
                }
            }
            case OPEN -> {
                BlockPos pos = chests.get(chest);
                if (player.currentScreenHandler instanceof GenericContainerScreenHandler) {
                    idle = 0;
                    lastCount = occupied(player);
                    next(State.DEPOSIT);
                    return;
                }
                if (client.currentScreen != null) return;
                lookAt(player, Vec3d.ofCenter(pos));
                if (ticks % 30 == 10) {
                    if (++tries > 3 || !(client.world.getBlockEntity(pos) instanceof LootableContainerBlockEntity)) {
                        next(State.NEXT);
                        return;
                    }
                    Vec3d eye = player.getEyePos().subtract(Vec3d.ofCenter(pos));
                    Direction side = Direction.getFacing(eye.x, eye.y, eye.z);
                    client.interactionManager.interactBlock(player, Hand.MAIN_HAND,
                            new BlockHitResult(Vec3d.ofCenter(pos), side, pos, false));
                }
            }
            case DEPOSIT -> {
                if (!(player.currentScreenHandler instanceof GenericContainerScreenHandler handler)) {
                    next(State.NEXT);
                    return;
                }
                int count = occupied(player);
                if (count < lastCount) idle = 0;
                else idle++;
                lastCount = count;
                // 3 секунды максимум; если 1 секунду ничего не перемещается, закрываем раньше
                if (ticks >= 60 || idle >= 20 || count == 0) {
                    player.closeHandledScreen();
                    next(State.NEXT);
                    return;
                }
                if (ticks >= 5 && ticks % 2 == 0) {
                    int start = handler.getRows() * 9; // дальше идут 27 слотов инвентаря, потом хотбар
                    for (int i = start; i < start + 27; i++) {
                        ItemStack stack = handler.slots.get(i).getStack();
                        if (!stack.isEmpty() && !keep(stack) && fits(handler, stack)) {
                            client.interactionManager.clickSlot(handler.syncId, i, 0,
                                    SlotActionType.QUICK_MOVE, player);
                            break;
                        }
                    }
                }
            }
            case NEXT -> {
                if (ticks < 10) return;
                if (occupied(player) > 0 && chest + 1 < chests.size()) {
                    chest++;
                    startWalk(client);
                    return;
                }
                int left = occupied(player);
                if (!c.command2.isBlank()) command(client, c.command2);
                walker.reset(client);
                if (left >= c.slots) fail(client, "не всё влезло, осталось слотов: " + left);
                else {
                    state = State.IDLE;
                    cooldown = 200;
                    say(client, "§aВещи сложены");
                }
            }
        }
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

    private static List<BlockPos> nearbyChests(MinecraftClient client, Config c) {
        List<BlockPos> list = new ArrayList<>();
        for (Config.Chest saved : c.chests) {
            BlockPos pos = new BlockPos(saved.x(), saved.y(), saved.z());
            if (saved.world().equals(worldKey(client))
                    && pos.getSquaredDistance(client.player.getBlockPos()) <= 64 * 64) {
                list.add(pos);
            }
        }
        return list;
    }

    private static void lookAt(ClientPlayerEntity player, Vec3d target) {
        Vec3d d = target.subtract(player.getEyePos());
        player.setYaw((float) (MathHelper.atan2(d.z, d.x) * 180 / Math.PI) - 90f);
        player.setPitch((float) -(MathHelper.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * 180 / Math.PI));
    }
}
