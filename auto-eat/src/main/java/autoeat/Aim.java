package autoeat;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.MathHelper;

/**
 * Плавный поворот: не больше 150 градусов в секунду (7.5 за тик),
 * а при включённом повторе камеры — так, как поворачиваешь ты.
 */
final class Aim {
    private static final float STEP = 150f / 20f;

    /** Поворачивает к цели на один тик и возвращает, сколько градусов ещё осталось. */
    static float turn(ClientPlayerEntity player, float yaw, float pitch) {
        CameraLearner camera = CameraLearner.get();
        if (Config.get().cameraReplay && camera.ready()) return camera.turn(player, yaw, pitch);
        float dy = MathHelper.wrapDegrees(yaw - player.getYaw());
        float dp = pitch - player.getPitch();
        float length = (float) Math.sqrt(dy * dy + dp * dp);
        float part = length > STEP ? STEP / length : 1f; // лимит на весь поворот, не на каждую ось
        player.setYaw(player.getYaw() + dy * part);
        player.setPitch(player.getPitch() + dp * part);
        return Math.max(0, length - STEP);
    }
}
