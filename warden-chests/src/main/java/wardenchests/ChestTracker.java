package wardenchests;

import wardenchests.mixin.TextDisplayAccessor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.block.AbstractChestBlock;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.Block;
import net.minecraft.block.VaultBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.Entity;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.mob.WardenEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.decoration.DisplayEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/** Remembers chests that have a countdown hologram above them and shows their timers. */
public final class ChestTracker {
    private static final Pattern CLOCK = Pattern.compile("(?<!\\d)(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{2})(?!\\d)");
    /** A chest this close to a warden is marked red. */
    private static final double DANGER = 10.0;
    private static final List<Entity> WARDENS = new ArrayList<>();
    private static int ticks;
    private static boolean changed;

    private ChestTracker() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(ChestTracker::tick);
        HudElementRegistry.addLast(Identifier.of(WardenChestsClient.MOD_ID, "warden_chests"),
                (context, tickCounter) -> render(context));
    }

    /** Identifies the server and dimension, so chests of different worlds never mix. */
    public static String worldKey(MinecraftClient client) {
        String server = client.getCurrentServerEntry() == null ? "local" : client.getCurrentServerEntry().address;
        return server + "|" + client.world.getRegistryKey().getValue();
    }

    private static boolean active(MinecraftClient client) {
        ChestConfig config = ChestConfig.get();
        return config.warden && client.world != null && client.player != null;
    }

    private static void tick(MinecraftClient client) {
        if (!active(client)) {
            return;
        }
        ticks++;
        if (ticks % 5 == 0) {
            findWardens(client);
        }
        ChestConfig config = ChestConfig.get();
        String world = worldKey(client);
        if (ticks % 10 == 0) {
            scan(client, world);
            // A remembered chest that is no longer there (checked only from close by) is dropped.
            changed |= config.chests.removeIf(c -> c.world.equals(world) && distance(client, c) < 8
                    && !isChest(client, new BlockPos(c.x, c.y, c.z)));
        }
        if (changed && ticks % 100 == 0) {
            ChestConfig.save();
            changed = false;
        }
        if (config.wardenParticles && ticks % 5 == 0) {
            for (ChestConfig.Chest chest : nearest(client, world)) {
                boolean danger = wardenDistance(chest) <= DANGER;
                if ((danger || lootable(chest)) && distance(client, chest) < 48) {
                    for (int i = 0; i < 3; i++) {
                        client.world.addParticleClient(
                                danger ? new DustParticleEffect(0xFF0000, 1.5F) : ParticleTypes.HAPPY_VILLAGER,
                                chest.x + 0.5, chest.y + 1.2 + i * 0.5, chest.z + 0.5, 0.0, 0.03, 0.0);
                    }
                }
            }
        }
    }

    private static void findWardens(MinecraftClient client) {
        WARDENS.clear();
        for (Entity entity : client.world.getEntities()) {
            boolean named = entity instanceof LivingEntity && !(entity instanceof ArmorStandEntity)
                    && !(entity instanceof PlayerEntity) && entity.getCustomName() != null
                    && entity.getCustomName().getString().toLowerCase(Locale.ROOT).contains("варден");
            if (entity instanceof WardenEntity || named) {
                WARDENS.add(entity);
            }
        }
    }

    /** Distance from the chest to the closest visible warden. */
    private static double wardenDistance(ChestConfig.Chest chest) {
        double best = Double.MAX_VALUE;
        for (Entity warden : WARDENS) {
            double dx = chest.x + 0.5 - warden.getX();
            double dy = chest.y + 0.5 - warden.getY();
            double dz = chest.z + 0.5 - warden.getZ();
            best = Math.min(best, Math.sqrt(dx * dx + dy * dy + dz * dz));
        }
        return best;
    }

    /** Open right now, or the countdown to opening has run out. */
    private static boolean lootable(ChestConfig.Chest chest) {
        boolean over = chest.readyAt <= System.currentTimeMillis();
        return chest.open ? !over : over;
    }

    /** What the holograms above one chest say at the moment. */
    private static final class Seen {
        Long seconds;
        boolean open;
        boolean trial;
    }

    private static void scan(MinecraftClient client, String world) {
        Map<BlockPos, Seen> chests = new HashMap<>();
        for (Entity entity : client.world.getEntities()) {
            Text text = null;
            if (entity instanceof ArmorStandEntity) {
                text = entity.getCustomName();
            } else if (entity instanceof DisplayEntity.TextDisplayEntity display) {
                text = ((TextDisplayAccessor) display).wardenChests$getText();
            }
            if (text == null) {
                continue;
            }
            String line = text.getString().replaceAll("§.", "");
            String lower = line.toLowerCase(Locale.ROOT);
            Matcher m = CLOCK.matcher(line);
            boolean timed = m.find();
            boolean trial = lower.contains("испытан");
            if (!timed && !trial) {
                continue;
            }
            BlockPos pos = chestBelow(client, entity.getBlockPos());
            if (pos == null || !inZone(world, pos.getX(), pos.getZ())) {
                continue;
            }
            Seen seen = chests.computeIfAbsent(pos, key -> new Seen());
            seen.trial |= trial;
            if (timed) {
                seen.seconds = (m.group(1) == null ? 0 : Long.parseLong(m.group(1)) * 3600)
                        + Long.parseLong(m.group(2)) * 60 + Long.parseLong(m.group(3));
                // "Сундук открыт / Закроется через: 12:45" counts down to closing, a bare timer to opening.
                seen.open = lower.contains("закро");
            }
        }
        chests.forEach((pos, seen) -> remember(world, pos, seen));
    }

    private static void remember(String world, BlockPos pos, Seen seen) {
        long now = System.currentTimeMillis();
        ChestConfig.Chest chest = null;
        for (ChestConfig.Chest known : ChestConfig.get().chests) {
            if (known.world.equals(world) && known.x == pos.getX() && known.y == pos.getY() && known.z == pos.getZ()) {
                chest = known;
            }
        }
        if (chest == null) {
            chest = new ChestConfig.Chest();
            chest.world = world;
            chest.x = pos.getX();
            chest.y = pos.getY();
            chest.z = pos.getZ();
            chest.readyAt = now;
            ChestConfig.get().chests.add(chest);
            changed = true;
        }
        if (seen.trial && !chest.trial) {
            chest.trial = true;
            changed = true;
        }
        if (seen.seconds != null) {
            long readyAt = now + seen.seconds * 1000;
            if (chest.open != seen.open || Math.abs(chest.readyAt - readyAt) > 1500) {
                chest.open = seen.open;
                chest.readyAt = readyAt;
                changed = true;
            }
        } else if (chest.open || chest.readyAt > now) {
            // The trial chest shows only its name: the countdown is over.
            chest.open = false;
            chest.readyAt = now;
            changed = true;
        }
    }

    private static BlockPos chestBelow(MinecraftClient client, BlockPos from) {
        for (int down = 0; down <= 4; down++) {
            BlockPos pos = from.down(down);
            if (isChest(client, pos)) {
                return pos;
            }
        }
        return null;
    }

    private static boolean isChest(MinecraftClient client, BlockPos pos) {
        Block block = client.world.getBlockState(pos).getBlock();
        return block instanceof AbstractChestBlock<?> || block instanceof BarrelBlock || block instanceof VaultBlock;
    }

    private static boolean inZone(String world, int x, int z) {
        ChestConfig config = ChestConfig.get();
        if (config.wardenZone == null || config.wardenZone.isEmpty()) {
            return true;
        }
        long dx = x - config.wardenZoneX;
        long dz = z - config.wardenZoneZ;
        return config.wardenZone.equals(world) && dx * dx + dz * dz <= (long) config.wardenRadius * config.wardenRadius;
    }

    private static List<ChestConfig.Chest> nearest(MinecraftClient client, String world) {
        List<ChestConfig.Chest> list = new ArrayList<>();
        for (ChestConfig.Chest chest : ChestConfig.get().chests) {
            if (chest.world.equals(world) && inZone(world, chest.x, chest.z)) {
                list.add(chest);
            }
        }
        list.sort(Comparator.comparingDouble(c -> distance(client, c)));
        return list;
    }

    private static double distance(MinecraftClient client, ChestConfig.Chest chest) {
        double dx = chest.x + 0.5 - client.player.getX();
        double dy = chest.y + 0.5 - client.player.getY();
        double dz = chest.z + 0.5 - client.player.getZ();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Which way to turn to face the chest. */
    private static String arrow(MinecraftClient client, ChestConfig.Chest chest) {
        double dx = chest.x + 0.5 - client.player.getX();
        double dz = chest.z + 0.5 - client.player.getZ();
        double angle = Math.toDegrees(Math.atan2(-dx, dz)) - client.player.getYaw();
        String[] arrows = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};
        return arrows[Math.floorMod((int) Math.round(angle / 45.0), 8)];
    }

    private static void render(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!active(client)) {
            return;
        }
        ChestConfig config = ChestConfig.get();
        List<ChestConfig.Chest> list = nearest(client, worldKey(client));
        // Away from the city the list would only be in the way.
        if (list.isEmpty() || distance(client, list.get(0)) > config.wardenRadius * 2.0) {
            return;
        }
        int x = context.getScaledWindowWidth() * config.wardenHudX / 100;
        int y = context.getScaledWindowHeight() * config.wardenHudY / 100;
        double warden = Double.MAX_VALUE;
        for (Entity entity : WARDENS) {
            warden = Math.min(warden, client.player.distanceTo(entity));
        }
        String header = "Сундуки: " + list.size() + "  Варден: "
                + (warden == Double.MAX_VALUE ? "не виден" : Math.round(warden) + "м");
        context.drawTextWithShadow(client.textRenderer, Text.literal(header), x, y, 0xFF33CCCC);
        for (int i = 0; i < Math.min(config.wardenRows, list.size()); i++) {
            ChestConfig.Chest chest = list.get(i);
            long left = Math.max(0, (chest.readyAt - System.currentTimeMillis() + 999) / 1000);
            String clock = String.format("%d:%02d", left / 60, left % 60);
            String time;
            int color = i == 0 ? 0xFFFFFF55 : 0xFFFFFFFF;
            if (chest.open) {
                // After closing the next opening time is unknown until the chest is seen again.
                time = left > 0 ? "ОТКРЫТ " + clock : "закрылся";
                color = left > 0 ? 0xFF55FF55 : 0xFFAAAAAA;
            } else {
                time = left > 0 ? clock : "ГОТОВ";
                color = left > 0 ? color : 0xFF55FF55;
            }
            String line = arrow(client, chest) + " " + time + "  " + Math.round(distance(client, chest)) + "м"
                    + (chest.trial ? " (ключ)" : "");
            double danger = wardenDistance(chest);
            if (danger != Double.MAX_VALUE) {
                line += "  В:" + Math.round(danger) + "м";
            }
            if (danger <= DANGER) {
                color = 0xFFFF3333;
            }
            context.drawTextWithShadow(client.textRenderer, Text.literal(line), x, y + 10 * (i + 1), color);
        }
    }
}
