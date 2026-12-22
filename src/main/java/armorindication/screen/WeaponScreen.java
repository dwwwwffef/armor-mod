package armorindication.screen;

import armorindication.config.ModConfig;
import armorindication.util.PriceParser;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/** Settings for swords and crossbows. */
public final class WeaponScreen extends Screen {
    private final Screen parent;

    public WeaponScreen(Screen parent) {
        super(Text.literal("Меч и арбалет"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        ModConfig c = ModConfig.get();
        int left = width / 2 - 128;

        toggle(left, 26, 156, "Меч", () -> c.sword, () -> c.sword = !c.sword);
        price(left + 160, 26, c.swordPrice, v -> c.swordPrice = v);
        toggle(left, 48, 126, "С Починкой", () -> c.swordMending, () -> c.swordMending = !c.swordMending);
        toggle(left + 130, 48, 126, "Без Починки", () -> c.swordNoMending,
                () -> c.swordNoMending = !c.swordNoMending);
        level(left + 78, 70, c.swordSharpness, v -> c.swordSharpness = v);
        level(left + 216, 70, c.swordUnbreaking, v -> c.swordUnbreaking = v);

        toggle(left, 106, 156, "Арбалет", () -> c.crossbow, () -> c.crossbow = !c.crossbow);
        price(left + 160, 106, c.crossbowPrice, v -> c.crossbowPrice = v);
        toggle(left, 128, 126, "С Починкой", () -> c.crossbowMending,
                () -> c.crossbowMending = !c.crossbowMending);
        toggle(left + 130, 128, 126, "Без Починки", () -> c.crossbowNoMending,
                () -> c.crossbowNoMending = !c.crossbowNoMending);
        level(left + 78, 150, c.crossbowQuickCharge, v -> c.crossbowQuickCharge = v);
        level(left + 216, 150, c.crossbowUnbreaking, v -> c.crossbowUnbreaking = v);

        addDrawableChild(ButtonWidget.builder(Text.literal("Назад"), button -> close())
                .dimensions(width / 2 - 100, 190, 200, 20).build());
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

    private void price(int x, int y, long current, java.util.function.LongConsumer setter) {
        TextFieldWidget field = new TextFieldWidget(textRenderer, x, y, 96, 20, Text.literal("Макс. цена"));
        field.setMaxLength(16);
        field.setText(current > 0 ? Long.toString(current) : "");
        field.setPlaceholder(Text.literal("любая цена"));
        field.setChangedListener(text -> {
            if (text.isBlank()) {
                setter.accept(0L);
            } else {
                PriceParser.parse(text.trim()).ifPresent(setter::accept);
            }
        });
        addDrawableChild(field);
    }

    /** Minimum enchantment level; an empty field means the enchantment is not required. */
    private void level(int x, int y, int current, IntConsumer setter) {
        TextFieldWidget field = new TextFieldWidget(textRenderer, x, y, 40, 20, Text.literal("Уровень"));
        field.setMaxLength(3);
        field.setText(current > 0 ? Integer.toString(current) : "");
        field.setChangedListener(text -> {
            if (text.isBlank()) {
                setter.accept(0);
            } else if (text.trim().matches("\\d+")) {
                setter.accept(Integer.parseInt(text.trim()));
            }
        });
        addDrawableChild(field);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int left = width / 2 - 128;
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 10, 0xFFFFFFFF);
        note(context, "Острота от", left, 76);
        note(context, "Прочность от", left + 130, 76);
        note(context, "Перезар. от", left, 156);
        note(context, "Прочность от", left + 130, 156);
    }

    private void note(DrawContext context, String text, int x, int y) {
        context.drawTextWithShadow(textRenderer, Text.literal(text), x, y, 0xFFAAAAAA);
    }

    @Override
    public void close() {
        ModConfig.save();
        client.setScreen(parent);
    }
}
