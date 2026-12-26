package autoeat;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.Vec3d;

import java.util.Random;
import java.util.function.Function;

/** Живые мелочи на маршруте: спринт рывками, прыжки, короткие остановки, взгляд по сторонам. */
final class Lively {
    private static final double QUIET = 16;  // ближе к вардену не бегаем и не прыгаем: услышит
    private static final double SNEAK = 10;  // ещё ближе крадёмся

    private final Random random = new Random();
    private int sprintTicks, calmTicks, pauseTicks, untilPause = 200, driftTicks;
    private boolean hopping;
    private float glance, drift, driftGoal;
    double warden = Double.MAX_VALUE;

    @SuppressWarnings("unchecked")
    void tick(ClientPlayerEntity player) {
        Object share = FabricLoader.getInstance().getObjectShare().get("warden_chests:warden");
        warden = share == null ? Double.MAX_VALUE : ((Function<Vec3d, Double>) share)
                .apply(new Vec3d(player.getX(), player.getY(), player.getZ()));

        if (sprintTicks > 0) sprintTicks--;
        else if (calmTicks > 0) calmTicks--;
        else {
            sprintTicks = between(40, 120);      // 2–6 секунд бега
            calmTicks = between(20, 80);         // 1–4 секунды шагом
            hopping = random.nextFloat() < 0.7f; // чаще всего бежим с прыжками
        }
        if (pauseTicks > 0) pauseTicks--;
        else if (--untilPause <= 0) {
            untilPause = between(160, 500);      // раз в 8–25 секунд
            if (!quiet()) {
                pauseTicks = between(8, 28);
                glance = (random.nextBoolean() ? 1 : -1) * between(25, 70);
            }
        }
        if (quiet()) pauseTicks = 0;             // рядом с варденом не стоим
        if (--driftTicks <= 0) {
            driftTicks = between(10, 35);
            driftGoal = random.nextFloat() * 8 - 4;
        }
        drift += (driftGoal - drift) * 0.15f;
    }

    boolean quiet() {
        return warden < QUIET;
    }

    boolean sneak() {
        return warden < SNEAK;
    }

    boolean sprint() {
        return !quiet() && sprintTicks > 0;
    }

    boolean hop() {
        return sprint() && hopping;
    }

    boolean paused() {
        return pauseTicks > 0;
    }

    /** На сколько градусов отвести взгляд во время остановки. */
    float glance() {
        return glance;
    }

    /** Лёгкое покачивание взгляда на ходу. */
    float drift() {
        return drift;
    }

    private int between(int from, int to) {
        return from + random.nextInt(to - from + 1);
    }
}
