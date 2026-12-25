package wardenchests;

import java.util.function.IntConsumer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;

/** What to carry, and when to go back to the base. */
public final class BaseScreen extends Screen {
    private final Screen parent;

    public BaseScreen(Screen parent) {
        super(Text.literal("База"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        ChestConfig c = ChestConfig.get();
        int left = width / 2 - 140;
        number(left + 210, 28, c.potionCount, v -> c.potionCount = Math.min(36, v));
        number(left + 210, 52, c.foodCount, v -> c.foodCount = Math.min(2304, v));
        number(left + 210, 76, c.freeSlots, v -> c.freeSlots = Math.min(27, v));
        button("Зелье: из руки", left, 104, 138, () -> fromHand(true));
        button("Еда: из руки", left + 142, 104, 138, () -> fromHand(false));
        addDrawableChild(ButtonWidget.builder(signalLabel(), b -> {
            c.baseSignals = !c.baseSignals;
            b.setMessage(signalLabel());
        }).dimensions(left, 128, 280, 20).build());
        button("Команды…", left, 200, 138, () -> client.setScreen(new CommandScreen(this)));
        button("Назад", left + 142, 200, 138, this::close);
    }

    private static Text signalLabel() {
        return Text.literal("Сигналы «на базу»: " + (ChestConfig.get().baseSignals ? "§aвкл" : "§cвыкл"));
    }

    private void fromHand(boolean potion) {
        ItemStack stack = client.player.getMainHandStack();
        if (stack.isEmpty()) {
            return;
        }
        ChestConfig c = ChestConfig.get();
        if (potion) {
            c.potionKey = Loot.key(stack);
        } else {
            c.foodKey = Loot.key(stack);
        }
        ChestConfig.save();
    }

    private static String name(String key) {
        return key.isEmpty() ? "не задано" : key.substring(key.indexOf('|') + 1);
    }

    private void button(String label, int x, int y, int w, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 20).build());
    }

    private void number(int x, int y, int value, IntConsumer set) {
        TextFieldWidget field = new TextFieldWidget(textRenderer, x, y, 60, 18, Text.empty());
        field.setMaxLength(4);
        field.setText(String.valueOf(value));
        field.setChangedListener(text -> {
            if (text.matches("\\d{1,4}")) {
                set.accept(Integer.parseInt(text));
            }
        });
        addDrawableChild(field);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        ChestConfig c = ChestConfig.get();
        int left = width / 2 - 140;
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 10, 0xFFFFFFFF);
        String[] labels = {"Зелий держать в инвентаре", "Еды держать в инвентаре", "На базу, если свободно слотов ≤"};
        for (int i = 0; i < labels.length; i++) {
            context.drawTextWithShadow(textRenderer, Text.literal(labels[i]), left, 33 + i * 24, 0xFFCCCCCC);
        }
        context.drawTextWithShadow(textRenderer, Text.literal("Зелье: " + name(c.potionKey)), left, 156, 0xFFFFFFFF);
        context.drawTextWithShadow(textRenderer, Text.literal("Еда: " + name(c.foodKey)), left, 168, 0xFFFFFFFF);
        context.drawTextWithShadow(textRenderer,
                Text.literal("Сундук снабжения отмечается кнопкой в самом сундуке"), left, 184, 0xFF8A979D);
    }

    @Override
    public void close() {
        ChestConfig.save();
        client.setScreen(parent);
    }
}
