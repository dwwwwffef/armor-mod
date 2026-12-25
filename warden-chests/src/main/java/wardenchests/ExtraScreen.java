package wardenchests;

import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/** Switches for the route, the 3D warden and the reminders. */
public final class ExtraScreen extends Screen {
    private final Screen parent;

    public ExtraScreen(Screen parent) {
        super(Text.literal("Маршрут, варден, напоминания"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        ChestConfig c = ChestConfig.get();
        toggle(40, "Маршрут", () -> c.route, () -> c.route = !c.route);
        toggle(64, "3D варден и стрелка", () -> c.warden3d, () -> c.warden3d = !c.warden3d);
        toggle(88, "Напоминать: обычный ключ", () -> c.remindKey, () -> c.remindKey = !c.remindKey);
        toggle(112, "Напоминать: зловещий ключ", () -> c.remindOminous, () -> c.remindOminous = !c.remindOminous);
        toggle(136, "Напоминать: обычные и бочки", () -> c.remindPlain, () -> c.remindPlain = !c.remindPlain);
        toggle(160, "Показывать обычные и бочки", () -> c.showPlain, () -> c.showPlain = !c.showPlain);
        toggle(184, "Маршрут учитывает ключи", () -> c.useKeys, () -> c.useKeys = !c.useKeys);
        addDrawableChild(ButtonWidget.builder(label("Мои тропы", () -> c.trails), b -> {
            c.trails = !c.trails;
            b.setMessage(label("Мои тропы", () -> c.trails));
        }).dimensions(width / 2 - 100, 208, 100, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Стереть"), b -> Trails.clear())
                .dimensions(width / 2 + 2, 208, 52, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Назад"), b -> close())
                .dimensions(width / 2 + 56, 208, 44, 20).build());
    }

    private void toggle(int y, String label, BooleanSupplier state, Runnable flip) {
        addDrawableChild(ButtonWidget.builder(label(label, state), button -> {
            flip.run();
            button.setMessage(label(label, state));
        }).dimensions(width / 2 - 100, y, 200, 20).build());
    }

    private static Text label(String label, BooleanSupplier state) {
        return Text.literal(label + ": " + (state.getAsBoolean() ? "§aвкл" : "§cвыкл"));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 18, 0xFFFFFFFF);
    }

    @Override
    public void close() {
        ChestConfig.save();
        client.setScreen(parent);
    }
}
