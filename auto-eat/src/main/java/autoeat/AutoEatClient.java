package autoeat;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

public class AutoEatClient implements ClientModInitializer {
    private enum State { IDLE, USING, RESTORE }

    private State state = State.IDLE;
    private int previousSlot;   // какой слот хотбара был выбран
    private int useSlot;        // слот хотбара, из которого едим/пьём
    private int swappedFrom;    // слот инвентаря, откуда взяли предмет (-1 = не брали)
    private int ticks;
    private int cooldown;
    private ClientPlayerEntity owner;
    private final Storage storage = new Storage();
    private final RouteFollower follower = new RouteFollower();
    private int saveTimer;

    @Override
    public void onInitializeClient() {
        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of("auto_eat", "main"));
        KeyBinding menu = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.auto_eat.menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, category));

        KeyBinding stop = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.auto_eat.stop", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_L, category));

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (world.isClient() && entity instanceof PlayerEntity) Pvp.start();
            return ActionResult.PASS;
        });

        HudElementRegistry.addLast(Identifier.of("auto_eat", "learn"),
                (context, tickCounter) -> LearnHud.render(context));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            Learner.get().save();
            CameraLearner.get().save();
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            Learner.get().save();
            CameraLearner.get().save();
        });

        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            while (menu.wasPressed()) {
                if (client.currentScreen == null) client.setScreen(new MenuScreen());
            }
            while (stop.wasPressed()) {
                storage.stop(client, "нажата клавиша стоп");
                follower.stop(client, "нажата клавиша стоп");
                Config.get().storage = false;
                Config.save();
            }
            Pvp.tick(client);
            tick(client);
            storage.tick(client, state != State.IDLE);
            follower.tick(client, storage);
            learn(client);
            watchCamera(client);
        });
    }

    /** Запоминаем повороты только тогда, когда камерой управляешь ты. */
    private void watchCamera(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (!Config.get().learnTrain || player == null || !player.isAlive() || client.currentScreen != null
                || client.isPaused() || storage.busy() || follower.walking()) {
            CameraLearner.get().pause();
        } else {
            CameraLearner.get().watch(client, player);
        }
    }

    /** Обучение на твоей ручной ходьбе и периодическое сохранение весов. */
    private void learn(MinecraftClient client) {
        if (++saveTimer >= 200) { // раз в 10 секунд: игру на телефоне могут закрыть без предупреждения
            saveTimer = 0;
            Learner.get().save();
            CameraLearner.get().save();
        }
        Config c = Config.get();
        ClientPlayerEntity player = client.player;
        if (!c.learnTrain) { // без обучения наблюдать нечего
            if (!storage.walking() && !follower.walking()) Learner.get().pause("ожидание");
            return;
        }
        if (player == null || client.world == null || !player.isAlive()) {
            Learner.get().pause("ожидание");
        } else if (client.currentScreen != null || client.isPaused()) {
            Learner.get().pause("пауза (открыто меню)");
        } else if (!storage.walking() && !follower.walking()) {
            boolean moving = client.options.forwardKey.isPressed() || client.options.backKey.isPressed()
                    || client.options.leftKey.isPressed() || client.options.rightKey.isPressed();
            boolean normal = (player.isOnGround() || player.isTouchingWater()) && !player.getAbilities().flying
                    && !player.hasVehicle();
            if (client.options.forwardKey.isPressed() && !player.getAbilities().flying && !player.hasVehicle()) {
                Learner.get().watchSprint(player.isSprinting(), client.options.jumpKey.isPressed());
            } else {
                Learner.get().endRun();
            }
            // в воздухе во время прыжка наблюдение не прерываем
            if (moving && !player.getAbilities().flying
                    && !player.hasVehicle()) {
                Learner.get().tick(client, player, null, false);
            } else if (normal || !moving) {
                Learner.get().pause("ожидание");
            }
        }
    }

    private void tick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.interactionManager == null || !player.isAlive() || player != owner) {
            if (state == State.USING) client.options.useKey.setPressed(false);
            state = State.IDLE;
            owner = player;
            return;
        }

        switch (state) {
            case IDLE -> {
                if (cooldown > 0) cooldown--;
                else if (!storage.busy()) start(client, player);
            }
            case USING -> {
                ticks++;
                boolean switched = player.getInventory().getSelectedSlot() != useSlot;
                if (!player.isUsingItem() || switched || ticks > 100) {
                    client.options.useKey.setPressed(false);
                    if (player.isUsingItem()) client.interactionManager.stopUsingItem(player);
                    state = State.RESTORE;
                    ticks = 0;
                } else {
                    client.options.useKey.setPressed(true); // держим «использовать»
                }
            }
            case RESTORE -> {
                // пара тиков, чтобы сервер прислал обновлённый инвентарь
                if (++ticks >= 5) restore(client, player);
            }
        }
    }

    private void start(MinecraftClient client, ClientPlayerEntity player) {
        if (client.currentScreen != null || player.isUsingItem() || player.isSpectator()
                || player.currentScreenHandler != player.playerScreenHandler
                || !player.currentScreenHandler.getCursorStack().isEmpty()) return;

        Config c = Config.get();
        int slot = -1;
        if (c.autoDrink && needPotion(player, c)) {
            slot = find(player, s -> s.isOf(Items.POTION) && effectsOf(s).equals(c.potion));
        }
        if (slot < 0 && c.autoEat && !c.foodId.isEmpty() && !player.isCreative()
                && player.getHungerManager().getFoodLevel() <= c.hunger) {
            slot = find(player, s -> Registries.ITEM.getId(s.getItem()).toString().equals(c.foodId));
        }
        if (slot < 0) return;

        previousSlot = player.getInventory().getSelectedSlot();
        if (slot < 9) {
            useSlot = slot;
            swappedFrom = -1;
            player.getInventory().setSelectedSlot(slot);
        } else {
            useSlot = previousSlot;
            swappedFrom = slot;
            swap(client, player);
        }

        client.interactionManager.interactItem(player, Hand.MAIN_HAND);
        ticks = 0;
        if (player.isUsingItem()) {
            client.options.useKey.setPressed(true);
            state = State.USING;
        } else {
            state = State.RESTORE; // предмет не использовался, всё вернуть
        }
    }

    private void restore(MinecraftClient client, ClientPlayerEntity player) {
        if (swappedFrom >= 0) {
            // открыт сундук или предмет на курсоре: ждём
            if (player.currentScreenHandler != player.playerScreenHandler
                    || !player.currentScreenHandler.getCursorStack().isEmpty()) return;
            swap(client, player); // остаток или пустая бутылка уходит назад, твой предмет — в руку
        } else if (player.getInventory().getSelectedSlot() == useSlot) {
            player.getInventory().setSelectedSlot(previousSlot);
        }
        state = State.IDLE;
        cooldown = 20;
    }

    /** Меняет местами слот инвентаря (9-35) и слот хотбара useSlot. */
    private void swap(MinecraftClient client, ClientPlayerEntity player) {
        client.interactionManager.clickSlot(player.playerScreenHandler.syncId,
                swappedFrom, useSlot, SlotActionType.SWAP, player);
    }

    private static int find(ClientPlayerEntity player, Predicate<ItemStack> match) {
        for (int i = 0; i < 36; i++) {
            ItemStack stack = player.getInventory().getStack(i);
            if (!stack.isEmpty() && match.test(stack)) return i;
        }
        return -1;
    }

    static List<Config.Effect> effectsOf(ItemStack stack) {
        List<Config.Effect> list = new ArrayList<>();
        PotionContentsComponent contents = stack.get(DataComponentTypes.POTION_CONTENTS);
        if (contents == null) return list;
        for (StatusEffectInstance e : contents.getEffects()) {
            list.add(new Config.Effect(e.getEffectType().getIdAsString(), e.getAmplifier(), e.getDuration()));
        }
        return list;
    }

    private static boolean needPotion(ClientPlayerEntity player, Config c) {
        for (Config.Effect wanted : c.potion) {
            if (wanted.duration() <= 1) continue; // мгновенные эффекты не отслеживаем
            var type = Registries.STATUS_EFFECT.getEntry(Identifier.of(wanted.id()));
            if (type.isEmpty()) continue;
            StatusEffectInstance active = player.getStatusEffect(type.get());
            if (active == null) {
                if (c.drinkIfMissing) return true;
                continue;
            }
            // минута; для коротких зелий — половина их длительности, чтобы не выпить всё подряд
            int limit = Math.min(20 * 60, wanted.duration() / 2);
            if (!active.isInfinite() && active.getDuration() <= limit) return true;
        }
        return false;
    }
}
