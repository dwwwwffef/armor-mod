package autoeat;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

public class LearnScreen extends Screen {
    private final Screen parent;
    private String message = "";

    public LearnScreen(Screen parent) {
        super(Text.literal("Обучаемая ходьба и камера"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        Config c = Config.get();
        int x = width / 2 - 100;
        button(x, 40, "Обучение (ходьба и камера): " + onOff(c.learnTrain), () -> {
            c.learnTrain = !c.learnTrain;
            Learner.get().pause("ожидание");
            save();
        });
        button(x, 64, "Ходьба и камера по-моему: " + onOff(c.learnWalk), () -> {
            c.learnWalk = !c.learnWalk;
            if (!c.learnWalk) {
                c.followRoute = false;
                stopMoving();
            }
            else if (!Learner.get().styleReady() || !CameraLearner.get().ready()) {
                message = "Мало данных: включи обучение и походи сам";
            }
        });
        button(x, 88, "HUD: " + onOff(c.learnHud), () -> c.learnHud = !c.learnHud);
        button(x, 112, "Сбросить всё выученное", () -> {
            Learner.get().reset();
            CameraLearner.get().reset();
            message = "Память сброшена";
        });
        button(x, 136, "Идти по маршруту сундуков: " + onOff(c.followRoute), () -> {
            if (!c.followRoute && !CameraLearner.get().ready()) {
                message = "Сначала обучи камеру: " + CameraLearner.get().samples() + "/" + CameraLearner.needed();
                return;
            }
            c.followRoute = !c.followRoute;
            if (c.followRoute) {
                c.learnWalk = true;
                message = "Закрой меню, чтобы пойти. Стоп: клавиша L";
            }
        });
        button(x, 160, "Назад", this::close);
    }

    private static String onOff(boolean value) {
        return value ? "ВКЛ" : "ВЫКЛ";
    }

    private static void save() {
        Learner.get().save();
        CameraLearner.get().save();
    }

    /** Сразу отпускает все клавиши движения и гасит горизонтальную скорость. */
    private void stopMoving() {
        client.options.forwardKey.setPressed(false);
        client.options.backKey.setPressed(false);
        client.options.leftKey.setPressed(false);
        client.options.rightKey.setPressed(false);
        client.options.jumpKey.setPressed(false);
        if (client.player != null) client.player.setVelocity(0, client.player.getVelocity().y, 0);
        if (client.player != null) client.player.setSprinting(false);
        Learner.get().pause("остановлена");
        save();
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
        context.drawCenteredTextWithShadow(textRenderer, "Твоих шагов: " + Learner.get().styleSteps()
                        + ", поворотов камеры: " + CameraLearner.get().samples(),
                width / 2, 18, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, message, width / 2, 188, 0xFFFFFF55);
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
