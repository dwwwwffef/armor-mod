package wardenchests;

import java.util.function.Consumer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/** The commands for going home and to the warden city. */
public final class CommandScreen extends Screen {
    private final Screen parent;

    public CommandScreen(Screen parent) {
        super(Text.literal("Команды"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        ChestConfig c = ChestConfig.get();
        int left = width / 2 - 140;
        field(left + 90, 40, c.homeCommand, v -> c.homeCommand = v);
        field(left + 90, 66, c.wardenCommand, v -> c.wardenCommand = v);
        button("Домой сейчас", left, 96, 138, () -> go(c.homeCommand));
        button("На вардена сейчас", left + 142, 96, 138, () -> go(c.wardenCommand));
        button("Назад", left + 70, 150, 140, this::close);
    }

    private void go(String command) {
        ChestConfig.save();
        client.setScreen(null);
        Travel.send(client, command);
    }

    private void field(int x, int y, String value, Consumer<String> set) {
        TextFieldWidget field = new TextFieldWidget(textRenderer, x, y, 190, 18, Text.empty());
        field.setMaxLength(100);
        field.setText(value);
        field.setChangedListener(set);
        addDrawableChild(field);
    }

    private void button(String label, int x, int y, int w, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 20).build());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int left = width / 2 - 140;
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 16, 0xFFFFFFFF);
        context.drawTextWithShadow(textRenderer, Text.literal("Домой"), left, 45, 0xFFCCCCCC);
        context.drawTextWithShadow(textRenderer, Text.literal("На вардена"), left, 71, 0xFFCCCCCC);
        context.drawTextWithShadow(textRenderer, Text.literal("Есть и клавиши: K — домой, N — на вардена"),
                left, 126, 0xFF8A979D);
    }

    @Override
    public void close() {
        ChestConfig.save();
        client.setScreen(parent);
    }
}
