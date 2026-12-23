package pvphelper;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Config instance = new Config();

    public boolean enabled = true;
    public boolean sound = true;
    public boolean fight = true; // who is winning
    public int gappleCooldown = 15; // seconds; set to the server's values
    public int enchantedCooldown = 60;
    public int potionCooldown = 30;
    public int lowHp = 12; // hit points, two per heart; absorption counts
    public int durability = 15; // percent of armour left that triggers a warning
    public int x = 2; // percent of the screen
    public int y = 45;

    public static Config get() {
        return instance;
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("pvp_helper.json");
    }

    public static void load() {
        try {
            if (Files.exists(file())) {
                Config loaded = GSON.fromJson(Files.readString(file(), StandardCharsets.UTF_8), Config.class);
                if (loaded != null) {
                    instance = loaded;
                }
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[pvp_helper] Cannot read config: " + e);
        }
    }

    public static void save() {
        try {
            Files.writeString(file(), GSON.toJson(instance), StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("[pvp_helper] Cannot save config: " + e);
        }
    }
}
