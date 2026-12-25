package wardenchests;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.BlockPos;

/**
 * The ways the player has walked: which block led to which, how often and whether by a jump.
 * The drawn path prefers them, so it goes the way this player likes to go.
 */
final class Trails {
    private static final Gson GSON = new Gson();
    private static final int MOST_PLACES = 30_000;

    /** One step taken before. */
    static final class Step {
        int times;
        boolean jump;
    }

    /** Scope (the city, or a world outside it) to block to the blocks walked to from it. */
    private static Map<String, Map<String, Map<String, Step>>> all = new HashMap<>();
    private static BlockPos last;
    private static String lastScope;
    private static int lastTick;
    private static boolean jumped;
    private static boolean changed;
    private static int ticks;

    private Trails() {
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("warden_trails.json");
    }

    static void load() {
        try {
            if (Files.exists(file())) {
                Map<String, Map<String, Map<String, Step>>> loaded = GSON.fromJson(
                        Files.readString(file(), StandardCharsets.UTF_8),
                        new TypeToken<Map<String, Map<String, Map<String, Step>>>>() { }.getType());
                if (loaded != null) {
                    all = loaded;
                }
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[warden_chests] Cannot read trails: " + e);
        }
    }

    private static void save() {
        String json = GSON.toJson(all);
        new Thread(() -> {
            synchronized (GSON) {
                try {
                    Files.writeString(file(), json, StandardCharsets.UTF_8);
                } catch (IOException e) {
                    System.err.println("[warden_chests] Cannot save trails: " + e);
                }
            }
        }, "warden-trails-save").start();
    }

    static void clear() {
        all.clear();
        last = null;
        save();
    }

    private static String name(BlockPos pos) {
        return ChestConfig.spot(pos.getX(), pos.getY(), pos.getZ());
    }

    private static BlockPos pos(String name) {
        String[] xyz = name.split(",");
        return new BlockPos(Integer.parseInt(xyz[0]), Integer.parseInt(xyz[1]), Integer.parseInt(xyz[2]));
    }

    /** The city is the same on every anarchy; everywhere else is kept apart. */
    private static String scope(MinecraftClient client, BlockPos at) {
        return ChestTracker.inZone(at.getX(), at.getY(), at.getZ()) && ChestConfig.get().zone
                ? "city" : ChestTracker.worldKey(client);
    }

    static void tick(MinecraftClient client) {
        ticks++;
        if (changed && ticks % 600 == 0) {
            save();
            changed = false;
        }
        ClientPlayerEntity player = client.player;
        if (!ChestConfig.get().trails || player == null || client.world == null || player.hasVehicle()
                || player.isGliding() || player.getAbilities().flying) {
            last = null;
            return;
        }
        if (!player.isOnGround() && !player.isClimbing() && !player.isTouchingWater()) {
            jumped |= player.getVelocity().y > 0.2;
            return;
        }
        BlockPos at = BlockPos.ofFloored(player.getX(), player.getY() + 0.2, player.getZ());
        if (at.equals(last)) {
            lastTick = ticks;
            jumped = false;
            return;
        }
        String scope = scope(client, at);
        // A longer gap or a far landing is a teleport or a fall nobody would repeat.
        if (last != null && scope.equals(lastScope) && ticks - lastTick <= 40
                && Math.abs(at.getX() - last.getX()) <= 6 && Math.abs(at.getZ() - last.getZ()) <= 6
                && at.getY() - last.getY() <= 2 && last.getY() - at.getY() <= 12) {
            Map<String, Map<String, Step>> places = all.computeIfAbsent(scope, s -> new HashMap<>());
            if (places.size() < MOST_PLACES || places.containsKey(name(last))) {
                Step step = places.computeIfAbsent(name(last), k -> new HashMap<>())
                        .computeIfAbsent(name(at), k -> new Step());
                step.times++;
                step.jump = jumped;
                changed = true;
            }
        }
        last = at;
        lastScope = scope;
        lastTick = ticks;
        jumped = false;
    }

    /** Where the player has gone from this block, with how often. */
    static Map<BlockPos, Step> from(MinecraftClient client, BlockPos at) {
        Map<BlockPos, Step> result = new HashMap<>();
        if (!ChestConfig.get().trails) {
            return result;
        }
        Map<String, Map<String, Step>> places = all.get(scope(client, at));
        Map<String, Step> steps = places == null ? null : places.get(name(at));
        if (steps != null) {
            steps.forEach((to, step) -> result.put(pos(to), step));
        }
        return result;
    }

    static boolean isJump(BlockPos from, BlockPos to) {
        Step step = from(MinecraftClient.getInstance(), from).get(to);
        return step != null && step.jump;
    }
}
