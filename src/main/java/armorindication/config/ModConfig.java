package armorindication.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

public final class ModConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static ModConfig instance = new ModConfig();

    public boolean icons = true;
    public boolean skipThorns = true;
    public boolean highlightMending = true;
    public long maxPriceMending = 0L; // 0 = any price
    public boolean highlightNoMending = true;
    public long maxPriceNoMending = 0L; // 0 = any price

    public boolean notify = true;
    public boolean sound = true;
    // Per armour piece. A price of 0 means "use the general price".
    public boolean helmet = true;
    public boolean chestplate = true;
    public boolean leggings = true;
    public boolean boots = true;
    public long helmetPrice = 0L;
    public long chestplatePrice = 0L;
    public long leggingsPrice = 0L;
    public long bootsPrice = 0L;

    public boolean enabled = true;
    // Purple highlight for any item found by name.
    public boolean search = true;
    public String searchName = "";
    public long searchPrice = 0L; // 0 = any price

    // Purple highlight for every item, by price only.
    public boolean anyItem = true;
    public long anyItemPrice = 0L; // 0 = off
    // Weapons. Levels are minimums, a price of 0 means any price.
    public boolean sword = true;
    public boolean swordMending = true;
    public boolean swordNoMending = true;
    public long swordPrice = 0L;
    public int swordSharpness = 5;
    public int swordUnbreaking = 3;
    public boolean crossbow = true;
    public boolean crossbowMending = true;
    public boolean crossbowNoMending = true;
    public long crossbowPrice = 0L;
    public int crossbowQuickCharge = 3;
    public int crossbowUnbreaking = 3;

    // Price parser.
    public boolean parser = true;
    public int discount = 10;
    public int parserSeconds = 5;
    public boolean parserSameEnchants = true;
    public java.util.List<Deal> deals = new java.util.ArrayList<>();

    public record Deal(String key, String name, long average, int discount, long suggested, int lots) {
    }

    // Warden city chests.
    public boolean warden = true;
    public boolean wardenParticles = true;
    public int wardenRadius = 150;
    public int wardenRows = 6;
    public int wardenHudX = 22; // percent of the screen
    public int wardenHudY = 30;
    public String wardenZone = ""; // world of the zone centre, empty = no zone
    public int wardenZoneX;
    public int wardenZoneZ;
    public java.util.List<Chest> chests = new java.util.ArrayList<>();

    public static final class Chest {
        public String world;
        public int x;
        public int y;
        public int z;
        public long readyAt;
    }

    public static ModConfig get() {
        return instance;
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("armor_indication.json");
    }

    public static void load() {
        try {
            if (Files.exists(file())) {
                ModConfig loaded = GSON.fromJson(Files.readString(file(), StandardCharsets.UTF_8), ModConfig.class);
                if (loaded != null) {
                    instance = loaded;
                }
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[armor_indication] Cannot read config: " + e);
        }
    }

    public static void save() {
        try {
            Files.writeString(file(), GSON.toJson(instance), StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("[armor_indication] Cannot save config: " + e);
        }
    }
}
