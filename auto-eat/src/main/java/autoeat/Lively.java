package autoeat;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.Vec3d;

import java.util.Random;
import java.util.function.Function;

/** Живые мелочи на маршруте: спринт рывками, прыжки, тишина у вардена. */
final class Lively {
    private static final double QUIET = 16;  // ближе к вардену не бегаем и не прыгаем: услышит
    private static final double SNEAK = 10;  // ещё ближе крадёмся

    private final Random random = new Random();
    private int sprintTicks, calmTicks;
    private boolean hopping;
    double warden = Double.MAX_VALUE;

    @SuppressWarnings("unchecked")
    void tick(ClientPlayerEntity player) {
        Object share = FabricLoader.getInstance().getObjectShare().get("warden_chests:warden");
        warden = share == null ? Double.MAX_VALUE : ((Function<Vec3d, Double>) share)
                .apply(new Vec3d(player.getX(), player.getY(), player.getZ()));

        if (sprintTicks > 0) sprintTicks--;
        else if (calmTicks > 0) calmTicks--;
        else {
            Learner you = Learner.get();
            if (you.sprintReady()) { // длины и частота — из твоей игры
                int[] run = you.someRun(random);
                sprintTicks = run == null ? 0 : run[0];
                hopping = run != null && run[1] == 1;
                calmTicks = run == null ? 40 : you.someWalk(random);
            } else {
                sprintTicks = between(40, 120);      // пока мало данных: 2–6 секунд бега
                calmTicks = between(20, 80);         // и 1–4 секунды шагом
                hopping = random.nextFloat() < 0.7f;
            }
        }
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

    private int between(int from, int to) {
        return from + random.nextInt(to - from + 1);
    }
}
