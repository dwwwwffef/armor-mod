package autoeat;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Тропы из config/warden_trails.json (пишет мод на сундуки). Только читаем. */
final class TrailMap {
    private static final Set<String> CITY = new HashSet<>();
    private static final Set<String> OTHER = new HashSet<>();
    private static FileTime loaded;

    /** Перечитывает файл, если он изменился. */
    static void refresh() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("warden_trails.json");
        try {
            if (!Files.exists(file)) return;
            FileTime time = Files.getLastModifiedTime(file);
            if (time.equals(loaded)) return;
            Map<String, Map<String, Map<String, Object>>> all = new Gson().fromJson(Files.readString(file),
                    new TypeToken<Map<String, Map<String, Map<String, Object>>>>() {}.getType());
            CITY.clear();
            OTHER.clear();
            if (all != null) {
                all.forEach((scope, places) -> {
                    Set<String> set = scope.equals("city") ? CITY : OTHER;
                    places.forEach((from, steps) -> steps.keySet().forEach(to -> set.add(from + ">" + to)));
                });
            }
            loaded = time;
        } catch (IOException | RuntimeException e) {
            System.err.println("[auto_eat] не удалось прочитать warden_trails.json: " + e);
        }
    }

    static boolean walked(BlockPos from, BlockPos to) {
        boolean city = from.getX() >= -2100 && from.getX() <= -1900 && from.getZ() >= -2100 && from.getZ() <= -1900
                && from.getY() >= -61 && from.getY() <= 1;
        return (city ? CITY : OTHER).contains(name(from) + ">" + name(to));
    }

    private static String name(BlockPos p) {
        return p.getX() + "," + p.getY() + "," + p.getZ();
    }
}
