package wardenchests;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.text.Text;

/** Writes down the player's own walk tick by tick. It only records: nothing is ever played back. */
final class PathRecorder {
    private static final Gson GSON = new Gson();
    private static final int MOST_TICKS = 36_000; // half an hour

    /** One tick of the walk. No server, world or player names are kept. */
    record Point(int tick, double x, double y, double z, float yaw, float pitch,
            boolean sprint, boolean sneak, boolean jump) {
    }

    private record Recording(List<Point> points) {
    }

    private static List<Point> points = new ArrayList<>();
    private static boolean recording;
    private static Object world;
    private static int version;

    private PathRecorder() {
    }

    static List<Point> points() {
        return points;
    }

    static boolean recording() {
        return recording;
    }

    /** Changes each time a whole new list of points is there. */
    static int version() {
        return version;
    }

    static void toggle(MinecraftClient client) {
        if (client.player == null) {
            return;
        }
        if (recording) {
            stop(client);
            return;
        }
        points = new ArrayList<>();
        version++;
        world = client.world;
        recording = true;
        say(client, "Запись маршрута начата");
    }

    static void tick(MinecraftClient client) {
        if (!recording) {
            return;
        }
        ClientPlayerEntity player = client.player;
        if (player == null || !player.isAlive() || client.world != world) {
            stop(client);
            return;
        }
        points.add(new Point(points.size(), player.getX(), player.getY(), player.getZ(),
                player.getYaw(), player.getPitch(), player.isSprinting(), player.isSneaking(),
                client.options.jumpKey.isPressed()));
        if (points.size() >= MOST_TICKS) {
            stop(client);
        }
    }

    private static void stop(MinecraftClient client) {
        recording = false;
        version++;
        save();
        say(client, "Маршрут записан: " + points.size() + " тиков");
    }

    private static void say(MinecraftClient client, String text) {
        if (client.player != null) {
            client.player.sendMessage(Text.literal(text), true);
        }
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("warden_path.json");
    }

    /** Also picks up changes made to the file by hand. */
    static void load() {
        if (recording) {
            return;
        }
        try {
            if (Files.exists(file())) {
                Recording loaded = GSON.fromJson(Files.readString(file(), StandardCharsets.UTF_8), Recording.class);
                if (loaded != null && loaded.points() != null) {
                    List<Point> read = new ArrayList<>(loaded.points());
                    read.removeIf(p -> p == null);
                    points = read;
                    version++;
                }
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[warden_chests] Cannot read the path: " + e);
        }
    }

    private static void save() {
        String json = GSON.toJson(new Recording(points));
        new Thread(() -> {
            synchronized (GSON) {
                try {
                    Path part = file().resolveSibling("warden_path.json.part");
                    Files.writeString(part, json, StandardCharsets.UTF_8);
                    Files.move(part, file(), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e) {
                    System.err.println("[warden_chests] Cannot save the path: " + e);
                }
            }
        }, "warden-path-save").start();
    }
}
