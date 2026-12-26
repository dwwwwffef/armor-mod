package autoeat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

import java.util.Locale;

final class LearnHud {
    static void render(DrawContext context) {
        Config c = Config.get();
        MinecraftClient client = MinecraftClient.getInstance();
        if (!(c.learnWalk || c.learnTrain) || !c.learnHud || client.player == null) return;
        Learner learner = Learner.get();
        CameraLearner camera = CameraLearner.get();
        String[] lines = {
                "Ходьба " + (c.learnWalk ? "ВКЛ" : "ВЫКЛ") + ", обучение " + (c.learnTrain ? "ВКЛ" : "ВЫКЛ")
                        + ": " + learner.status,
                "Твоих шагов: " + learner.styleSteps() + (learner.styleReady() ? "" : " (мало)")
                        + ", поворотов камеры: " + camera.samples() + (camera.ready() ? "" : " (мало)"),
                "Отрезков спринта: " + learner.runCount() + (learner.sprintReady() ? "" : " (мало)"),
                "Действие: " + learner.actionName(),
                String.format(Locale.ROOT, "Reward: %+.2f  ε: %.2f", learner.lastReward, learner.epsilon())
        };
        for (int i = 0; i < lines.length; i++) {
            context.drawTextWithShadow(client.textRenderer, lines[i], 4, 4 + i * 10, 0xFF55FFFF);
        }
    }
}
