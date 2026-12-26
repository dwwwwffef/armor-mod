package autoeat;

import com.google.gson.Gson;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class Config {
    public boolean autoEat = true;
    public boolean autoDrink = true;
    public boolean drinkIfMissing = true; // пить, даже если эффекта уже нет
    public int hunger = 14;               // есть, когда голод <= этого (макс. 20)
    public String foodId = "";
    public String foodName = "";
    public String potionName = "";
    public List<Effect> potion = new ArrayList<>();

    public boolean storage = false;
    public boolean cityOnly = true;
    public int slots = 5;
    public String command1 = "";
    public String command2 = "";
    public List<Chest> chests = new ArrayList<>();

    public List<Chest> baseChests = new ArrayList<>(); // сундуки базы: только открыть
    public List<Chest> fullChests = new ArrayList<>(); // заполненные склады

    public boolean learnWalk = false;
    public boolean learnHud = true;
    public LearnMode learnMode = LearnMode.BOTH;

    public enum LearnMode {
        BOTH("обучение + движение"), APPLY("только применение"), TRAIN("только обучение");

        public final String label;

        LearnMode(String label) {
            this.label = label;
        }
    }

    public record Chest(String world, int x, int y, int z) {}

    public record Effect(String id, int amplifier, int duration) {}

    private static final Gson GSON = new Gson();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("auto_eat.json");
    private static Config instance;

    public static Config get() {
        if (instance == null) {
            try {
                instance = GSON.fromJson(Files.readString(FILE), Config.class);
            } catch (IOException | RuntimeException ignored) {
                // файла ещё нет или он испорчен
            }
            if (instance == null) instance = new Config();
            if (instance.learnMode == null) instance.learnMode = LearnMode.BOTH;
        }
        return instance;
    }

    public static void save() {
        try {
            Files.writeString(FILE, GSON.toJson(get()));
        } catch (IOException e) {
            System.err.println("[auto_eat] не удалось сохранить настройки: " + e);
        }
    }
}
