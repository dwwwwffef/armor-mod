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
        ModConfig c = ModConfig.get();
        int left = width / 2 - 128;
        addDrawableChild(ButtonWidget.builder(Text.literal("§3Варден"),
                button -> client.setScreen(new WardenScreen(this)))
                .dimensions(width / 2 - 128, 2, 72, 16).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("§eПарсер цен"),
                button -> client.setScreen(new ParserScreen(this)))
                .dimensions(width / 2 + 56, 2, 72, 16).build());
        row(left, 30, "Шлем", () -> c.helmet, () -> c.helmet = !c.helmet,
                c.helmetPrice, v -> c.helmetPrice = v, "общая");
        row(left, 51, "Нагрудник", () -> c.chestplate, () -> c.chestplate = !c.chestplate,
                c.chestplatePrice, v -> c.chestplatePrice = v, "общая");
        row(left, 72, "Поножи", () -> c.leggings, () -> c.leggings = !c.leggings,
                c.leggingsPrice, v -> c.leggingsPrice = v, "общая");
        row(left, 93, "Ботинки", () -> c.boots, () -> c.boots = !c.boots,
                c.bootsPrice, v -> c.bootsPrice = v, "общая");
        row(left, 117, "С Починкой (З5 П5)", () -> c.highlightMending,
                () -> c.highlightMending = !c.highlightMending,
                c.maxPriceMending, v -> c.maxPriceMending = v, "любая");
        row(left, 138, "Без Починки (З5 П5)", () -> c.highlightNoMending,
                () -> c.highlightNoMending = !c.highlightNoMending,
                c.maxPriceNoMending, v -> c.maxPriceNoMending = v, "любая");
        toggle(left, 162, 126, "Иконки", () -> c.icons, () -> c.icons = !c.icons);
        toggle(left + 130, 162, 126, "Без Шипов", () -> c.skipThorns, () -> c.skipThorns = !c.skipThorns);
        toggle(left, 183, 126, "Уведомление", () -> c.notify, () -> c.notify = !c.notify);
        toggle(left + 130, 183, 126, "Звук", () -> c.sound, () -> c.sound = !c.sound);
        toggle(left, 212, 61, "Мод", () -> c.enabled, () -> c.enabled = !c.enabled);
        addDrawableChild(ButtonWidget.builder(Text.literal("Оружие"),
                button -> client.setScreen(new WeaponScreen(this)))
                .dimensions(left + 65, 212, 61, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("§dПоиск"),
                button -> client.setScreen(new SearchScreen(this)))
                .dimensions(left + 130, 212, 61, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Готово"), button -> close())
                .dimensions(left + 195, 212, 61, 20).build());
    }

    private void row(int x, int y, String label, BooleanSupplier state, Runnable flip,
                     long current, LongConsumer setter, String placeholder) {
        toggle(x, y, 156, label, state, flip);
        price(x + 160, y, current, setter, placeholder);
    }

    private void toggle(int x, int y, int w, String label, BooleanSupplier state, Runnable flip) {
        addDrawableChild(ButtonWidget.builder(label(label, state), button -> {
            flip.run();
            button.setMessage(label(label, state));
        }).dimensions(x, y, w, 20).build());
    }

    private static Text label(String label, BooleanSupplier state) {
        return Text.literal(label + ": " + (state.getAsBoolean() ? "§aВКЛ" : "§cВЫКЛ"));
    }

    private void price(int x, int y, long current, LongConsumer setter, String placeholder) {
        TextFieldWidget field = new TextFieldWidget(textRenderer, x, y, 96, 20, Text.literal("Макс. цена"));
        field.setMaxLength(16);
        field.setText(current > 0 ? Long.toString(current) : "");
        field.setPlaceholder(Text.literal(placeholder));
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
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 8, 0xFFFFFFFF);
        context.drawTextWithShadow(textRenderer, Text.literal("Макс. цена"), width / 2 + 32, 20, 0xFFAAAAAA);
    }

    @Override
    public void close() {
        ModConfig.save();
        super.close();
    }
}
