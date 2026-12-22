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

/** Purple highlight: any item by price, and armour by name. */
public final class SearchScreen extends Screen {
    private final Screen parent;

    public SearchScreen(Screen parent) {
        super(Text.literal("Поиск вещи"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        ModConfig config = ModConfig.get();
        int left = width / 2 - 110;

        toggle(left, 36, "Любой предмет по цене", () -> config.anyItem, () -> config.anyItem = !config.anyItem);
        price(left, 58, config.anyItemPrice, value -> config.anyItemPrice = value, "цена (пусто = выкл)");

        toggle(left, 100, "Броня по названию", () -> config.search, () -> config.search = !config.search);
        TextFieldWidget name = new TextFieldWidget(textRenderer, left, 122, 220, 20, Text.literal("Название"));
        name.setMaxLength(128);
        name.setText(config.searchName);
        name.setPlaceholder(Text.literal("название брони"));
        name.setChangedListener(text -> config.searchName = text);
        addDrawableChild(name);
        price(left, 144, config.searchPrice, value -> config.searchPrice = value, "цена (пусто = любая)");

        addDrawableChild(ButtonWidget.builder(Text.literal("Назад"), button -> close())
                .dimensions(left, 180, 220, 20).build());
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

    private void price(int x, int y, long current, LongConsumer setter, String placeholder) {
        TextFieldWidget field = new TextFieldWidget(textRenderer, x, y, 220, 20, Text.literal("Макс. цена"));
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
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 14, 0xFFFFFFFF);
    }

    @Override
    public void close() {
        ModConfig.save();
        client.setScreen(parent);
    }
}
