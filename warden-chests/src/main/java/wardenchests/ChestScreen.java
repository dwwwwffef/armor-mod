package wardenchests;

import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

public final class ChestScreen extends Screen {
    public ChestScreen() {
        super(Text.literal("Сундуки Вардена"));
    }

    @Override
    protected void init() {
        ChestConfig c = ChestConfig.get();
        int left = width / 2 - 128;
        toggle(left, 24, "Мод", () -> c.warden, () -> c.warden = !c.warden);
        toggle(left + 86, 24, "Рамки", () -> c.markers, () -> c.markers = !c.markers);
        toggle(left + 172, 24, "Частицы", () -> c.wardenParticles, () -> c.wardenParticles = !c.wardenParticles);

        number(left + 70, 50, c.x1, v -> c.x1 = v);
        number(left + 172, 50, c.x2, v -> c.x2 = v);
        number(left + 70, 73, c.y1, v -> c.y1 = v);
        number(left + 172, 73, c.y2, v -> c.y2 = v);
        number(left + 70, 96, c.z1, v -> c.z1 = v);
        number(left + 172, 96, c.z2, v -> c.z2 = v);

        toggle(left, 121, "Зона", () -> c.zone, () -> c.zone = !c.zone);
        toggle(left + 86, 121, "Диагн.", () -> c.debug, () -> c.debug = !c.debug);
        button(left + 172, 121, 84, "Забыть всё", () -> c.chests.clear());

        number(left + 70, 147, c.listX, v -> c.listX = Math.max(0, Math.min(90, v)));
        number(left + 172, 147, c.listY, v -> c.listY = Math.max(0, Math.min(90, v)));
        number(left + 70, 170, c.listRows, v -> c.listRows = Math.max(1, Math.min(10, v)));
        number(left + 172, 170, c.listScale, v -> c.listScale = v);

        addDrawableChild(new RangeSlider(left, 219, 256));
        button(left, 196, 126, "§6Все испытания", () -> client.setScreen(new TrialScreen(this)));
        button(left + 130, 196, 126, "Готово", this::close);
    }

    /** How far chests are still shown, in steps of 100 blocks. They are not forgotten. */
    private static final class RangeSlider extends SliderWidget {
        RangeSlider(int x, int y, int width) {
            super(x, y, width, 18, Text.empty(), (ChestConfig.get().forgetRange - 100) / 1900.0);
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            int range = ChestConfig.get().forgetRange;
            setMessage(Text.literal("Показывать до: "
                    + (range >= ChestConfig.FORGET_NEVER ? "без предела" : range + " блоков")));
        }

        @Override
        protected void applyValue() {
            ChestConfig.get().forgetRange = 100 + (int) Math.round(value * 19) * 100;
        }
    }

    private void button(int x, int y, int w, String label, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 20).build());
    }

    private void toggle(int x, int y, String label, BooleanSupplier state, Runnable flip) {
        addDrawableChild(ButtonWidget.builder(label(label, state), button -> {
            flip.run();
            button.setMessage(label(label, state));
        }).dimensions(x, y, 84, 20).build());
    }

    private static Text label(String label, BooleanSupplier state) {
        return Text.literal(label + ": " + (state.getAsBoolean() ? "§aВКЛ" : "§cВЫКЛ"));
    }

    private void number(int x, int y, int current, IntConsumer setter) {
        TextFieldWidget field = new TextFieldWidget(textRenderer, x, y, 84, 20, Text.literal("Число"));
        field.setMaxLength(9);
        field.setText(Integer.toString(current));
        field.setChangedListener(text -> {
            if (text.trim().matches("-?\\d+")) {
                setter.accept(Integer.parseInt(text.trim()));
            }
        });
        addDrawableChild(field);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int left = width / 2 - 128;
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 9, 0xFFFFFFFF);
        note(context, "X от", left, 56);
        note(context, "до", left + 158, 56);
        note(context, "Высота Y от", left, 79);
        note(context, "до", left + 158, 79);
        note(context, "Z от", left, 102);
        note(context, "до", left + 158, 102);
        note(context, "Список X %", left, 153);
        note(context, "Y %", left + 156, 153);
        note(context, "Строк", left, 176);
        note(context, "A %", left + 156, 176);
    }

    private void note(DrawContext context, String text, int x, int y) {
        context.drawTextWithShadow(textRenderer, Text.literal(text), x, y, 0xFFFFFFFF);
    }

    @Override
    public void close() {
        ChestConfig.save();
        super.close();
    }
}
