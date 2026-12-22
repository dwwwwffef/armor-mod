package armorindication.screen;

import armorindication.config.ModConfig;
import armorindication.warden.ChestTracker;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

public final class WardenScreen extends Screen {
    private final Screen parent;

    public WardenScreen(Screen parent) {
        super(Text.literal("Сундуки Вардена"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        ModConfig c = ModConfig.get();
        int left = width / 2 - 128;
        toggle(left, 24, "Таймеры", () -> c.warden, () -> c.warden = !c.warden);
        toggle(left + 130, 24, "Частицы", () -> c.wardenParticles, () -> c.wardenParticles = !c.wardenParticles);

        button(left, 48, 126, c.wardenZone.isEmpty() ? "Зона: центр здесь" : "Перенести центр", () -> {
            if (client.world != null && client.player != null) {
                c.wardenZone = ChestTracker.worldKey(client);
                c.wardenZoneX = client.player.getBlockX();
                c.wardenZoneZ = client.player.getBlockZ();
                clearAndInit();
            }
        });
        button(left + 130, 48, 126, "Убрать зону", () -> {
            c.wardenZone = "";
            clearAndInit();
        });

        number(left + 160, 74, c.wardenRadius, v -> c.wardenRadius = v);
        number(left + 160, 98, c.wardenRows, v -> c.wardenRows = Math.min(20, v));
        number(left + 160, 122, c.wardenHudX, v -> c.wardenHudX = Math.min(90, v));
        number(left + 160, 146, c.wardenHudY, v -> c.wardenHudY = Math.min(90, v));

        button(left, 174, 126, "Забыть сундуки", () -> c.chests.clear());
        button(left + 130, 174, 126, "Назад", this::close);
    }

    private void button(int x, int y, int w, String label, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 20).build());
    }

    private void toggle(int x, int y, String label, BooleanSupplier state, Runnable flip) {
        addDrawableChild(ButtonWidget.builder(label(label, state), button -> {
            flip.run();
            button.setMessage(label(label, state));
        }).dimensions(x, y, 126, 20).build());
    }

    private static Text label(String label, BooleanSupplier state) {
        return Text.literal(label + ": " + (state.getAsBoolean() ? "§aВКЛ" : "§cВЫКЛ"));
    }

    private void number(int x, int y, int current, IntConsumer setter) {
        TextFieldWidget field = new TextFieldWidget(textRenderer, x, y, 96, 20, Text.literal("Число"));
        field.setMaxLength(4);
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
        int left = width / 2 - 128;
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 9, 0xFFFFFFFF);
        String[] labels = {"Радиус зоны, блоков", "Строк в списке", "Список по ширине, %", "Список по высоте, %"};
        for (int i = 0; i < labels.length; i++) {
            context.drawTextWithShadow(textRenderer, Text.literal(labels[i]), left, 80 + i * 24, 0xFFFFFFFF);
        }
    }

    @Override
    public void close() {
        ModConfig.save();
        client.setScreen(parent);
    }
}
