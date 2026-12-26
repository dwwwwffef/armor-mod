package autoeat;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

public class LearnScreen extends Screen {
    private final Screen parent;
    private String message = "";

    public LearnScreen(Screen parent) {
        super(Text.literal("Обучаемая ходьба"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        Config c = Config.get();
        int x = width / 2 - 100;
        button(x, 40, "Обучаемая ходьба: " + (c.learnWalk ? "ВКЛ" : "ВЫКЛ"), () -> {
            c.learnWalk = !c.learnWalk;
            if (!c.learnWalk) stopMoving();
        });
        button(x, 64, "Режим: " + c.learnMode.label, () -> {
            Config.LearnMode[] all = Config.LearnMode.values();
            c.learnMode = all[(c.learnMode.ordinal() + 1) % all.length];
            stopMoving();
        });
        button(x, 88, "HUD: " + (c.learnHud ? "ВКЛ" : "ВЫКЛ"), () -> c.learnHud = !c.learnHud);
        button(x, 112, "Сбросить память/веса", () -> {
            Learner.get().reset();
            message = "Веса сброшены";
        });
        button(x, 136, "Назад", this::close);
    }

    /** Сразу отпускает все клавиши движения и гасит горизонтальную скорость. */
    private void stopMoving() {
        client.options.forwardKey.setPressed(false);
        client.options.backKey.setPressed(false);
        client.options.leftKey.setPressed(false);
        client.options.rightKey.setPressed(false);
        client.options.jumpKey.setPressed(false);
        if (client.player != null) client.player.setVelocity(0, client.player.getVelocity().y, 0);
        Learner.get().pause("остановлена");
        Learner.get().save();
    }

    private void button(int x, int y, String label, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> {
            action.run();
            Config.save();
            if (client.currentScreen == this) clearAndInit();
        }).dimensions(x, y, 200, 20).build());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, "Выучено шагов: " + Learner.get().steps(),
                width / 2, 18, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, message, width / 2, 164, 0xFFFFFF55);
    }

    @Override
    public void close() {
        Config.save();
        client.setScreen(parent);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
