package armorindication.screen;

import armorindication.config.ModConfig;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

public final class ParserScreen extends Screen {
    private final Screen parent;

    public ParserScreen(Screen parent) {
        super(Text.literal("Парсер цен (клавиша X на аукционе)"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        ModConfig c = ModConfig.get();
        int left = width / 2 - 110;
        toggle(left, 30, "Парсер", () -> c.parser, () -> c.parser = !c.parser);
        number(left + 160, 56, c.discount, v -> c.discount = Math.min(99, v));
        number(left + 160, 82, c.parserSeconds, v -> c.parserSeconds = Math.min(600, v));
        toggle(left, 108, "Учитывать чары", () -> c.parserSameEnchants,
                () -> c.parserSameEnchants = !c.parserSameEnchants);
        addDrawableChild(ButtonWidget.builder(Text.literal("Список скидок (" + c.deals.size() + ")"),
                button -> client.setScreen(new DealsScreen(this)))
                .dimensions(left, 138, 220, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Назад"), button -> close())
                .dimensions(left, 170, 220, 20).build());
    }

    private void toggle(int x, int y, String label, BooleanSupplier state, Runnable flip) {
        addDrawableChild(ButtonWidget.builder(label(label, state), button -> {
            flip.run();
            button.setMessage(label(label, state));
        }).dimensions(x, y, 220, 20).build());
    }

    private static Text label(String label, BooleanSupplier state) {
        return Text.literal(label + ": " + (state.getAsBoolean() ? "§aВКЛ" : "§cВЫКЛ"));
    }

    private void number(int x, int y, int current, IntConsumer setter) {
        TextFieldWidget field = new TextFieldWidget(textRenderer, x, y, 60, 20, Text.literal("Число"));
        field.setMaxLength(3);
        field.setText(Integer.toString(current));
        field.setChangedListener(text -> {
            if (text.trim().matches("\\d+")) {
                setter.accept(Integer.parseInt(text.trim()));
            }
        });
        addDrawableChild(field);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int left = width / 2 - 110;
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 12, 0xFFFFFFFF);
        context.drawTextWithShadow(textRenderer, Text.literal("Скидка, %"), left, 62, 0xFFFFFFFF);
        context.drawTextWithShadow(textRenderer, Text.literal("Показывать, секунд"), left, 88, 0xFFFFFFFF);
    }

    @Override
    public void close() {
        ModConfig.save();
        client.setScreen(parent);
    }
}
