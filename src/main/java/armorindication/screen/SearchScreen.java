package armorindication.screen;

import armorindication.config.ModConfig;
import armorindication.util.PriceParser;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/** Settings of the purple highlight: any item by name, up to a price. */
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

        TextFieldWidget name = new TextFieldWidget(textRenderer, left, 46, 220, 20, Text.literal("Название"));
        name.setMaxLength(128);
        name.setText(config.searchName);
        name.setPlaceholder(Text.literal("например: тотем"));
        name.setChangedListener(text -> config.searchName = text);
        addDrawableChild(name);

        TextFieldWidget price = new TextFieldWidget(textRenderer, left, 88, 220, 20, Text.literal("Макс. цена"));
        price.setMaxLength(16);
        price.setText(config.searchPrice > 0 ? Long.toString(config.searchPrice) : "");
        price.setPlaceholder(Text.literal("любая"));
        price.setChangedListener(text -> {
            if (text.isBlank()) {
                config.searchPrice = 0L;
            } else {
                PriceParser.parse(text.trim()).ifPresent(value -> config.searchPrice = value);
            }
        });
        addDrawableChild(price);

        addDrawableChild(ButtonWidget.builder(searchLabel(), button -> {
            config.search = !config.search;
            button.setMessage(searchLabel());
        }).dimensions(left, 118, 220, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Назад"), button -> close())
                .dimensions(left, 144, 220, 20).build());
    }

    private static Text searchLabel() {
        return Text.literal("Фиолетовая подсветка: " + (ModConfig.get().search ? "§aВКЛ" : "§cВЫКЛ"));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int left = width / 2 - 110;
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 14, 0xFFFFFFFF);
        context.drawTextWithShadow(textRenderer, Text.literal("Название (можно несколько через запятую)"),
                left, 34, 0xFFAAAAAA);
        context.drawTextWithShadow(textRenderer, Text.literal("Макс. цена"), left, 76, 0xFFAAAAAA);
    }

    @Override
    public void close() {
        ModConfig.save();
        client.setScreen(parent);
    }
}
