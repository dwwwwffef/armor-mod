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
