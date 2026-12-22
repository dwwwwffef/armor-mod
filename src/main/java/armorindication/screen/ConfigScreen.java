package armorindication.screen;

import armorindication.config.ModConfig;
import armorindication.util.PriceParser;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

public final class ConfigScreen extends Screen {
    public ConfigScreen() {
        super(Text.literal("Armor Indication"));
    }

    @Override
    protected void init() {
        ModConfig config = ModConfig.get();
        int left = width / 2 - 155;
        toggle(left, 40, "Защ. V + Проч. V + Починка",
                () -> config.highlightMending, () -> config.highlightMending = !config.highlightMending);
        price(left + 230, 40, config.maxPriceMending, value -> config.maxPriceMending = value);
        toggle(left, 66, "Защ. V + Проч. V без Почин.",
                () -> config.highlightNoMending, () -> config.highlightNoMending = !config.highlightNoMending);
        price(left + 230, 66, config.maxPriceNoMending, value -> config.maxPriceNoMending = value);
        toggle(left, 92, "Особые иконки брони",
                () -> config.icons, () -> config.icons = !config.icons);
        toggle(left, 118, "Пропускать вещи с Шипами",
                () -> config.skipThorns, () -> config.skipThorns = !config.skipThorns);
        addDrawableChild(ButtonWidget.builder(Text.literal("Готово"), button -> close())
                .dimensions(width / 2 - 100, 154, 200, 20).build());
    }

    private void toggle(int x, int y, String label, BooleanSupplier state, Runnable flip) {
        addDrawableChild(ButtonWidget.builder(label(label, state), button -> {
            flip.run();
            button.setMessage(label(label, state));
        }).dimensions(x, y, 224, 20).build());
    }

    private static Text label(String label, BooleanSupplier state) {
        return Text.literal(label + ": " + (state.getAsBoolean() ? "ДА" : "НЕТ"));
    }

    private void price(int x, int y, long current, LongConsumer setter) {
        TextFieldWidget field = new TextFieldWidget(textRenderer, x, y, 80, 20, Text.literal("Макс. цена"));
        field.setMaxLength(16);
        field.setText(current > 0 ? Long.toString(current) : "");
        field.setPlaceholder(Text.literal("любая"));
        field.setChangedListener(text -> {
            if (text.isBlank()) {
                setter.accept(0L);
            } else {
                PriceParser.parse(text.trim()).ifPresent(setter::accept);
            }
        });
        addDrawableChild(field);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 12, 0xFFFFFFFF);
        context.drawTextWithShadow(textRenderer, Text.literal("Макс. цена"), width / 2 + 75, 28, 0xFFAAAAAA);
    }

    @Override
    public void close() {
        ModConfig.save();
        super.close();
    }
}
