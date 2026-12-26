package autoeat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

import java.util.Locale;

final class LearnHud {
    static void render(DrawContext context) {
        Config c = Config.get();
        MinecraftClient client = MinecraftClient.getInstance();
        if (!c.learnHud || client.player == null) return;
        if (c.cameraRecord || c.cameraReplay) {
            CameraLearner camera = CameraLearner.get();
            String text = "Камера: запись " + (c.cameraRecord ? "ВКЛ" : "ВЫКЛ") + ", повтор "
                    + (c.cameraReplay ? "ВКЛ" : "ВЫКЛ") + ", поворотов " + camera.samples()
                    + (camera.ready() ? "" : " (нужно " + CameraLearner.needed() + ")");
            context.drawTextWithShadow(client.textRenderer, text, 4, 34, 0xFF55FFFF);
        }
        if (!(c.learnWalk || c.learnTrain)) return;
        Learner learner = Learner.get();
        String[] lines = {
                "Ходьба " + (c.learnWalk ? "ВКЛ" : "ВЫКЛ") + ", обучение " + (c.learnTrain ? "ВКЛ" : "ВЫКЛ")
                        + ": " + learner.status,
                "Шаг: " + learner.steps() + "  действие: " + learner.actionName(),
                String.format(Locale.ROOT, "Reward: %+.2f  ε: %.2f", learner.lastReward, learner.epsilon())
        };
        for (int i = 0; i < lines.length; i++) {
            context.drawTextWithShadow(client.textRenderer, lines[i], 4, 4 + i * 10, 0xFF55FFFF);
        }
    }
}
