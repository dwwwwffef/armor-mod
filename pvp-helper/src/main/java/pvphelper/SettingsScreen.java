package pvphelper;

import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

public final class SettingsScreen extends Screen {
    private static final String[] LABELS = {"Кд гэпла, сек", "Кд чарки, сек", "Кд зелья, сек",
            "Советовать при HP ≤", "Чинить при прочности ≤ %", "Панель X %", "Панель Y %"};

    public SettingsScreen() {
        super(Text.literal("PvP-помощник"));
    }

    @Override
    protected void init() {
        Config c = Config.get();
        toggle(width / 2 - 100, "Хил", () -> c.enabled, () -> c.enabled = !c.enabled);
        toggle(width / 2 - 32, "Звук", () -> c.sound, () -> c.sound = !c.sound);
        toggle(width / 2 + 36, "Бой", () -> c.fight, () -> c.fight = !c.fight);
        number(0, c.gappleCooldown, v -> c.gappleCooldown = v);
        number(1, c.enchantedCooldown, v -> c.enchantedCooldown = v);
        number(2, c.potionCooldown, v -> c.potionCooldown = v);
        number(3, c.lowHp, v -> c.lowHp = v);
        number(4, c.durability, v -> c.durability = v);
        number(5, c.x, v -> c.x = Math.min(90, v));
        number(6, c.y, v -> c.y = Math.min(90, v));
        addDrawableChild(ButtonWidget.builder(Text.literal("Готово"), b -> close())
                .dimensions(width / 2 - 100, 200, 200, 20).build());
    }

    private void toggle(int x, String label, BooleanSupplier state, Runnable flip) {
        addDrawableChild(ButtonWidget.builder(label(label, state), button -> {
            flip.run();
            button.setMessage(label(label, state));
        }).dimensions(x, 24, 64, 20).build());
    }

    private static Text label(String label, BooleanSupplier state) {
        return Text.literal(label + ": " + (state.getAsBoolean() ? "§aвкл" : "§cвыкл"));
    }

    private void number(int row, int value, IntConsumer set) {
        TextFieldWidget field = new TextFieldWidget(textRenderer, width / 2 + 40, 50 + row * 21, 60, 18,
                Text.literal(LABELS[row]));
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
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 10, 0xFFFFFFFF);
        for (int i = 0; i < LABELS.length; i++) {
            context.drawTextWithShadow(textRenderer, Text.literal(LABELS[i]), width / 2 - 100, 55 + i * 21, 0xFFCCCCCC);
        }
    }

    @Override
    public void close() {
        Config.save();
        super.close();
    }
}
