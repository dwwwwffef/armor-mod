package wardenchests;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

public final class ChestConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static ChestConfig instance = new ChestConfig();

    public boolean warden = true;
    public boolean wardenParticles = true;
    public java.util.Set<String> anarchyServers = new java.util.HashSet<>();
    public boolean markers = true; // boxes visible through blocks
    public int forgetRange = 500; // FORGET_NEVER = shown at any distance
    public static final int FORGET_NEVER = 2000;
    public boolean showKeyTrials = true; // trial chests for the ordinary key
    public boolean showOminous = true;   // ender chests, for the ominous key
    public boolean route = true;
    public boolean useKeys = true; // the route counts the trial keys carried
    public boolean warden3d = true;
    public boolean remindKey = true;
    public boolean remindOminous = true;
    public boolean remindPlain = false; // ordinary chests and barrels
    public boolean showPlain = true;
    public int listRows = 4;
    public int listScale = 70; // percent of the normal text size
    public int listX = 33; // percent of the screen
    public int listY = 9;
    // Warden city, both ends of each range in any order.
    public boolean zone = true;
    public int x1 = -2100;
    public int x2 = -1900;
    public int y1 = -60;
    public int y2 = 0;
    public int z1 = -2100;
    public int z2 = -1900;
    public boolean debug = false;
    public java.util.List<Chest> chests = new java.util.ArrayList<>();

    /** Places where a trial chest was seen: the same on every anarchy, kept for good. */
    public java.util.Set<String> trialSpots = new java.util.HashSet<>();

    /** Every chest place ever seen ("x,y,z" to kind), the same on all anarchies, kept for good. */
    public java.util.Map<String, String> spots = new java.util.HashMap<>();

    /** The farthest distance at which each place's hologram has appeared. */
    public java.util.Map<String, Double> loadRange = new java.util.HashMap<>();

    public boolean autoLoot = true;
    public int lootDelayMs = 200; // between two stacks, 50 to 1000
    public boolean autoClose = false; // close the chest once everything valuable is taken
    public java.util.Map<String, String> valuables = new java.util.LinkedHashMap<>(); // key to name

    /** Chests the valuables are put into ("world@x,y,z"), both halves of a double one. */
    public java.util.Set<String> storages = new java.util.HashSet<>();

    public boolean autoOpen = false; // open ready ordinary chests in view by itself
    public boolean autoTurn = false; // turn towards such a chest, 45 to 60 degrees a second

    /** Chests supplies are taken from ("world@x,y,z"), and the base of each world ("x,y,z"). */
    public java.util.Set<String> supplies = new java.util.HashSet<>();
    public java.util.Map<String, String> bases = new java.util.HashMap<>();
    public String potionKey = ""; // the potion remembered from the hand
    public String foodKey = "minecraft:golden_carrot|Золотая морковь";
    public int potionCount = 2;
    public int foodCount = 32;
    public int freeSlots = 5; // go back when this few inventory slots are empty
    public boolean baseSignals = true;

    public boolean trails = true; // remember the ways walked and draw the path along them

    public boolean hints = true; // warnings about hunger, health and effects
    public int lowFood = 14; // of 20
    public float lowHealth = 12; // of 20, two to a heart

    public String homeCommand = "/home home";
    public String wardenCommand = "/warp warden";

    public static String spot(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    public static final class Chest {
        public String world;
        public int x;
        public int y;
        public int z;
        public long readyAt; // opening time, or closing time when open
        public boolean open;
        public long seenAt; // last time the chest was seen, wall clock
        public String kind; // "barrel", "ender" or null for a plain chest
        public boolean trial; // "Сундук испытаний", needs a key
    }

    public static String kindName(Chest chest) {
        return "ender".equals(chest.kind) ? "ender" : chest.trial ? "trial"
                : "barrel".equals(chest.kind) ? "barrel" : "plain";
    }

    public static ChestConfig get() {
        return instance;
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("warden_chests.json");
    }

    public static void load() {
        try {
            if (Files.exists(file())) {
                ChestConfig loaded = GSON.fromJson(Files.readString(file(), StandardCharsets.UTF_8), ChestConfig.class);
                if (loaded != null) {
                    instance = loaded;
                    // Version 2.2.0 stored the places per anarchy ("world@x,y,z").
                    loaded.trialSpots = loaded.trialSpots.stream()
                            .map(s -> s.substring(s.lastIndexOf('@') + 1))
                            .collect(java.util.stream.Collectors.toCollection(java.util.HashSet::new));
                    // Trial chests remembered by an older version become permanent places.
                    for (Chest chest : loaded.chests) {
                        if (chest.trial) {
                            loaded.trialSpots.add(spot(chest.x, chest.y, chest.z));
                        }
                    }
                    for (Chest chest : loaded.chests) {
                        chest.trial |= loaded.trialSpots.contains(spot(chest.x, chest.y, chest.z));
                        loaded.spots.put(spot(chest.x, chest.y, chest.z), kindName(chest));
                    }
                    for (String place : loaded.trialSpots) {
                        loaded.spots.putIfAbsent(place, "trial");
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[warden_chests] Cannot read config: " + e);
        }
        instance.addBuiltInSpots();
    }

    /** Chest places of the city that come with the mod ("x,y,z kind" per line). */
    private void addBuiltInSpots() {
        try (java.io.InputStream in = ChestConfig.class.getResourceAsStream("/warden_spots.txt")) {
            if (in == null) {
                return;
            }
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                String[] parts = line.trim().split(" ");
                if (parts.length == 2) {
                    spots.putIfAbsent(parts[0], parts[1]);
                    if (parts[1].equals("trial")) {
                        trialSpots.add(parts[0]);
                    }
                }
            }
        } catch (IOException e) {
            System.err.println("[warden_chests] Cannot read chest places: " + e);
        }
    }

    private static final Object WRITING = new Object();
    private static long saves;
    private static long written;

    /** Writing to a phone's storage can take long, so it happens off the game thread. */
    public static void save() {
        String json = GSON.toJson(instance);
        long number = ++saves;
        new Thread(() -> {
            synchronized (WRITING) {
                if (number < written) {
                    return; // a newer one is already on disk
                }
                written = number;
                try {
                    Files.writeString(file(), json, StandardCharsets.UTF_8);
                } catch (IOException e) {
                    System.err.println("[warden_chests] Cannot save config: " + e);
                }
            }
        }, "warden-chests-save").start();
    }
}
