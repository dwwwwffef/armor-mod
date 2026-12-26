package autoeat;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;

import java.util.List;

public class MenuScreen extends Screen {
    private String message = "";

    public MenuScreen() {
        super(Text.literal("Авто-еда и зелья"));
    }

    @Override
    protected void init() {
        Config c = Config.get();
        int x = width / 2 - 100;
        int y = 45;

        button(x, y, 200, "Еда: взять из руки", () -> {
            ItemStack hand = client.player.getMainHandStack();
            if (hand.get(net.minecraft.component.DataComponentTypes.FOOD) == null) {
                message = "Возьми в руку еду";
                return;
            }
            c.foodId = Registries.ITEM.getId(hand.getItem()).toString();
            c.foodName = hand.getName().getString();
            message = "Еда выбрана";
        });
        button(x, y + 24, 200, "Зелье: взять из руки", () -> {
            ItemStack hand = client.player.getMainHandStack();
            List<Config.Effect> effects = AutoEatClient.effectsOf(hand);
            if (!hand.isOf(Items.POTION) || effects.stream().noneMatch(e -> e.duration() > 1)) {
                message = "Возьми в руку питьевое зелье с длительным эффектом";
                return;
            }
            c.potion = effects;
            c.potionName = hand.getName().getString();
            message = "Зелье выбрано";
        });
        button(x, y + 48, 200, "Авто-еда: " + onOff(c.autoEat), () -> c.autoEat = !c.autoEat);
        button(x, y + 72, 200, "Авто-зелье: " + onOff(c.autoDrink), () -> c.autoDrink = !c.autoDrink);
        button(x, y + 96, 200, "Пить, если эффекта нет: " + onOff(c.drinkIfMissing),
                () -> c.drinkIfMissing = !c.drinkIfMissing);
        button(x, y + 120, 98, "Голод -1", () -> c.hunger = Math.max(1, c.hunger - 1));
        button(x + 102, y + 120, 98, "Голод +1", () -> c.hunger = Math.min(19, c.hunger + 1));
        button(x, y + 144, 64, "Склад…", () -> client.setScreen(new StorageScreen(this)));
        button(x + 68, y + 144, 64, "Ходьба…", () -> client.setScreen(new LearnScreen(this)));
        button(x + 136, y + 144, 64, "Готово", this::close);
    }

    private void button(int x, int y, int w, String label, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> {
            action.run();
            Config.save();
            if (client.currentScreen == this) clearAndInit(); // обновить надписи
        }).dimensions(x, y, w, 20).build());
    }

    private static String onOff(boolean value) {
        return value ? "ВКЛ" : "ВЫКЛ";
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        Config c = Config.get();
        String food = c.foodId.isEmpty() ? "не выбрана" : c.foodName;
        String potion = c.potion.isEmpty() ? "не выбрано" : c.potionName;
        context.drawCenteredTextWithShadow(textRenderer, "Еда: " + food + " (при голоде " + c.hunger + "/20)",
                width / 2, 12, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, "Зелье: " + potion, width / 2, 26, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, message, width / 2, 216, 0xFFFFFF55);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
