package wardenchests;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.Vec3d;

/** The order in which to go round the remembered chests of this anarchy. */
final class Route {
    private static final double SPEED = 5.0; // blocks per second
    private static final double LOOTING = 3.0; // seconds spent at a chest
    private static final int LIMIT = 30;
    private static final long SKIP = 5 * 60_000L;

    private static List<ChestConfig.Chest> route = new ArrayList<>();
    /** Chests already stood next to while ready: {their readyAt then, when}. */
    private static final Map<String, long[]> VISITED = new HashMap<>();
    private static final Map<String, Integer> NEAR = new HashMap<>();

    private Route() {
    }

    static List<ChestConfig.Chest> current() {
        return route;
    }

    private static String key(ChestConfig.Chest c) {
        return c.world + "@" + ChestConfig.spot(c.x, c.y, c.z);
    }

    private static boolean visited(ChestConfig.Chest chest, long now) {
        long[] v = VISITED.get(key(chest));
        // A new countdown or five minutes puts the chest back on the route.
        return v != null && now - v[1] < SKIP && Math.abs(chest.readyAt - v[0]) < 5000;
    }

    static void update(MinecraftClient client, List<ChestConfig.Chest> chests) {
        long now = System.currentTimeMillis();
        List<ChestConfig.Chest> open = new ArrayList<>();
        for (ChestConfig.Chest chest : chests) {
            if (ChestTracker.lootable(chest) && ChestTracker.distance(client, chest) <= 3.5) {
                if (NEAR.merge(key(chest), 1, Integer::sum) >= 2) {
                    VISITED.put(key(chest), new long[] {chest.readyAt, now});
                }
            } else {
                NEAR.remove(key(chest));
            }
            // An open chest whose time ran out is closed for an unknown time.
            if (!visited(chest, now) && !(chest.open && chest.readyAt <= now)) {
                open.add(chest);
            }
        }
        open.sort(Comparator.comparingDouble(c -> ChestTracker.distance(client, c)));
        if (open.size() > LIMIT) {
            open = new ArrayList<>(open.subList(0, LIMIT));
        }
        Vec3d start = new Vec3d(client.player.getX(), client.player.getY(), client.player.getZ());
        route = order(start, open, now);
    }

    /** Puts each chest where it costs least, then moves and reverses pieces while that helps. */
    private static List<ChestConfig.Chest> order(Vec3d start, List<ChestConfig.Chest> chests, long now) {
        List<ChestConfig.Chest> best = new ArrayList<>();
        for (ChestConfig.Chest chest : chests) {
            int at = 0;
            double lowest = Double.MAX_VALUE;
            for (int i = 0; i <= best.size(); i++) {
                best.add(i, chest);
                double cost = cost(start, best, now);
                best.remove(i);
                if (cost < lowest) {
                    lowest = cost;
                    at = i;
                }
            }
            best.add(at, chest);
        }
        double lowest = cost(start, best, now);
        boolean better = true;
        for (int pass = 0; better && pass < 4; pass++) {
            better = false;
            for (int i = 0; i < best.size(); i++) {
                for (int j = 0; j < best.size(); j++) {
                    if (i == j) {
                        continue;
                    }
                    List<ChestConfig.Chest> trial = new ArrayList<>(best);
                    if (i < j) {
                        Collections.reverse(trial.subList(i, j + 1));
                    } else {
                        trial.add(j, trial.remove(i));
                    }
                    double cost = cost(start, trial, now);
                    if (cost < lowest - 0.001) {
                        lowest = cost;
                        best = trial;
                        better = true;
                    }
                }
            }
        }
        return best;
    }

    /**
     * The sum of the moments each chest gets looted, so ready and near ones come first.
     * Trial chests weigh more; chests next to a warden are left for later.
     */
    private static double cost(Vec3d from, List<ChestConfig.Chest> order, long now) {
        double time = 0;
        double total = 0;
        for (ChestConfig.Chest chest : order) {
            Vec3d to = new Vec3d(chest.x + 0.5, chest.y + 0.5, chest.z + 0.5);
            time += from.distanceTo(to) / SPEED;
            double left = (chest.readyAt - now) / 1000.0;
            double weight = ChestTracker.keyTrial(chest) ? 3 : chest.trial || "ender".equals(chest.kind) ? 2 : 1;
            if (ChestTracker.wardenDistance(chest) <= ChestTracker.DANGER) {
                weight *= 0.1;
                time += 30;
            }
            if (!chest.open) {
                time = Math.max(time, left);
            } else if (time > left) {
                total += weight * 600; // it will have closed by then
            }
            total += weight * time;
            time += LOOTING;
            from = to;
        }
        return total;
    }
}
