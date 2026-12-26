package wardenchests;

import wardenchests.mixin.TextDisplayAccessor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.block.AbstractChestBlock;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.enums.ChestType;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.BlockState;
import net.minecraft.item.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.block.Blocks;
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
import net.minecraft.scoreboard.ScoreboardDisplaySlot;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Remembers chests that have a countdown hologram above them and shows their timers. */
public final class ChestTracker {
    private static final Pattern CLOCK = Pattern.compile("(?<!\\d)(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{2})(?!\\d)");
    /** A chest this close to a warden is marked red. */
    static final double DANGER = 10.0;
    private static final List<Entity> WARDENS = new ArrayList<>();
    /** Where each warden was seen last: position and time. */
    static final Map<Integer, Sighting> SIGHTINGS = new HashMap<>();
    static final long SIGHTING_KEPT = 30_000L;

    record Sighting(Vec3d pos, long time) {
    }
    /** A chest not seen for this long is forgotten; trial chests are kept longer. */
    private static final long KEEP_PLAIN = 20 * 60_000L;
    private static final long KEEP_TRIAL = 35 * 60_000L;
    /**
     * Scans (four per second) without a hologram before a trial chest counts as ready: its label
     * loads late. An ordinary chest or barrel is marked at once.
     */
    private static final int TRIAL_BARE_SCANS = 8;
    private static Map<BlockPos, Integer> bare = new HashMap<>();
    private static int ticks;
    private static boolean changed;
    private static int labels;
    private static int timers;
    private static int noChest;
    private static Object lastWorld;
    private static long settledAt;

    private ChestTracker() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(ChestTracker::tick);
        HudElementRegistry.addLast(Identifier.of(WardenChestsClient.MOD_ID, "warden_chests"),
                (context, tickCounter) -> {
                    MinecraftClient client = MinecraftClient.getInstance();
                    float progress = tickCounter.getTickProgress(false);
                    renderMarkers(context, progress);
                    if (active(client) && System.currentTimeMillis() >= settledAt) {
                        Extras.renderRoute(context, progress);
                        Extras.renderWardens(context, progress, WARDENS);
                        Extras.renderReminders(context);
                    }
                    render(context);
                    renderWardenAlert(context);
                    if (active(client) && System.currentTimeMillis() >= settledAt) {
                        Base.render(context, progress);
                        Travel.render(context);
                    }
                });
    }

    private static final Pattern ANARCHY = Pattern.compile("анархи\\p{L}*\\D{0,4}(\\d+)");
    /** Suffix used while the anarchy number cannot be read; nothing is stored under it. */
    private static final String UNKNOWN = "#?";

    /** Identifies the server, dimension and anarchy, so chests of different worlds never mix. */
    public static String worldKey(MinecraftClient client) {
        String server = client.getCurrentServerEntry() == null ? "local" : client.getCurrentServerEntry().address;
        String key = server + "|" + client.world.getRegistryKey().getValue();
        String anarchy = anarchy(client);
        if (anarchy != null) {
            if (ChestConfig.get().anarchyServers.add(server)) {
                changed = true;
            }
            return key + "#" + anarchy;
        }
        return ChestConfig.get().anarchyServers.contains(server) ? key + UNKNOWN : key;
    }

    private static int anarchyTick = -1;
    private static Object anarchyWorld;
    private static String anarchyNumber;

    private static String anarchy(MinecraftClient client) {
        if (anarchyTick != ticks || anarchyWorld != client.world) {
            anarchyTick = ticks;
            anarchyWorld = client.world;
            anarchyNumber = readAnarchy(client);
        }
        return anarchyNumber;
    }

    /** The number from the sidebar title, for example "Анархия-204". */
    private static String readAnarchy(MinecraftClient client) {
        ScoreboardObjective sidebar = client.world.getScoreboard().getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR);
        if (sidebar == null) {
            return null;
        }
        String title = sidebar.getDisplayName().getString().replaceAll("§.", "").toLowerCase(Locale.ROOT);
        Matcher m = ANARCHY.matcher(title);
        return m.find() ? m.group(1) : null;
    }

    /** The way being walked now: home, or to the first chest of the route. Read by the auto-eat mod. */
    static List<BlockPos> walkPath() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!active(client) || System.currentTimeMillis() < settledAt) {
            return List.of();
        }
        String world = worldKey(client);
        BlockPos home = Base.returning() ? Base.point(world) : null;
        if (home != null) {
            return PathFinder.path(home);
        }
        if (!ChestConfig.get().route || world.endsWith(UNKNOWN)) {
            return List.of();
        }
        List<Route.Target> route = Route.current(world);
        return route.isEmpty() ? List.of() : PathFinder.path(route.get(0).pos());
    }

    private static boolean active(MinecraftClient client) {
        ChestConfig config = ChestConfig.get();
        return config.warden && client.world != null && client.player != null;
    }

    private static void tick(MinecraftClient client) {
        ticks++;
        // Runs on the wall clock, so time spent outside the game counts too.
        if (ticks % 20 == 0) {
            long now = System.currentTimeMillis();
            changed |= ChestConfig.get().chests.removeIf(c ->
                    now - c.seenAt > (c.trial || "ender".equals(c.kind) ? KEEP_TRIAL : KEEP_PLAIN));
            // A trial chest is ready again as soon as its open period ends (it then reads
            // "Сундук испытаний"), so there is no need to walk up to it to find that out.
            for (ChestConfig.Chest chest : ChestConfig.get().chests) {
                if (chest.open && chest.readyAt <= now && (chest.trial || "ender".equals(chest.kind))) {
                    chest.open = false;
                    changed = true;
                }
            }
        }
        if (!active(client)) {
            return;
        }
        if (client.world != lastWorld) {
            lastWorld = client.world;
            settledAt = System.currentTimeMillis() + 3000;
            WARDENS.clear();
            SIGHTINGS.clear();
            bare.clear();
            labelledBefore.clear();
            WALK_UP.clear();
        }
        if (System.currentTimeMillis() < settledAt) {
            return;
        }
        if (ticks % 5 == 0) {
            findWardens(client);
        }
        ChestConfig config = ChestConfig.get();
        String world = worldKey(client);
        if (ticks % 5 == 0 && !world.endsWith(UNKNOWN)) {
            scan(client, world);
            // A remembered chest that is no longer there (checked only from close by) is dropped.
            changed |= config.chests.removeIf(c -> c.world.equals(world) && distance(client, c) < 8
                    && !isChest(client, new BlockPos(c.x, c.y, c.z)));
        }
        if (changed && ticks % 200 == 0) {
            ChestConfig.save();
            changed = false;
        }
        if (ticks % 20 == 0) {
            Extras.remind(client);
            Base.tick(client);
        }
        BlockPos home = Base.returning() ? Base.point(world) : null;
        if (home != null) {
            PathFinder.tick(client, home, 0, SIGHTINGS.values().stream().map(Sighting::pos).toList());
        }
        if (config.route && home == null && !world.endsWith(UNKNOWN)) {
            if (ticks % 20 == 0) {
                Route.update(client, world);
            }
            List<Route.Target> route = Route.current(world);
            if (!route.isEmpty()) {
                Route.Target next = route.get(0);
                // A chest only being scouted need not be walked up to: its timer is read from afar.
                double stopAt = next.chest() == null
                        ? reach(next.pos(), next.kind().equals("trial") || next.kind().equals("ender")) : 0;
                // Already that close and still nothing read: walk all the way up.
                // For good: otherwise stepping back out of range would send the player here again.
                if (stopAt > 0 && client.player.getEyePos().distanceTo(next.centre()) <= stopAt) {
                    WALK_UP.add(next.pos());
                    String place = ChestConfig.spot(next.pos().getX(), next.pos().getY(), next.pos().getZ());
                    changed |= ChestConfig.get().loadRange.remove(place) != null;
                }
                if (WALK_UP.contains(next.pos())) {
                    stopAt = 0;
                }
                PathFinder.tick(client, next.pos(), stopAt,
                        SIGHTINGS.values().stream().map(Sighting::pos).toList());
                watchStall(client, world, next);
            }
        }
        if (config.wardenParticles && ticks % 5 == 0) {
            for (ChestConfig.Chest chest : nearest(client, world)) {
                boolean danger = wardenDistance(chest) <= DANGER;
                if (highlighted(chest) && distance(client, chest) < 48) { // particles are only visible nearby
                    for (int i = 0; i < 3; i++) {
                        client.world.addParticleClient(
                                danger ? new DustParticleEffect(0xFF0000, 1.5F)
                                        : "ender".equals(chest.kind) || chest.trial
                                        ? new DustParticleEffect(kindColor(chest) & 0xFFFFFF, 1.5F)
                                        : ParticleTypes.HAPPY_VILLAGER,
                                chest.x + 0.5, chest.y + 1.2 + i * 0.5, chest.z + 0.5, 0.0, 0.03, 0.0);
                    }
                }
            }
        }
    }

    /**
     * Only these are highlighted: a minute or less before opening (or already ready),
     * and for an open chest a minute or less before it closes.
     */
    private static boolean highlighted(ChestConfig.Chest chest) {
        long left = chest.readyAt - System.currentTimeMillis();
        return left <= 60_000L && (!chest.open || left > 0);
    }

    private static void findWardens(MinecraftClient client) {
        WARDENS.clear();
        for (Entity entity : client.world.getEntities()) {
            boolean named = entity instanceof LivingEntity && !(entity instanceof ArmorStandEntity)
                    && !(entity instanceof PlayerEntity) && entity.getCustomName() != null
                    && entity.getCustomName().getString().toLowerCase(Locale.ROOT).contains("варден");
            if (entity instanceof WardenEntity || named) {
                WARDENS.add(entity);
                SIGHTINGS.put(entity.getId(), new Sighting(
                        new Vec3d(entity.getX(), entity.getY(), entity.getZ()), System.currentTimeMillis()));
            }
        }
        SIGHTINGS.values().removeIf(s -> System.currentTimeMillis() - s.time() > SIGHTING_KEPT);
    }

    /** Distance from the chest to the closest warden seen now or lately. */
    static double wardenDistance(ChestConfig.Chest chest) {
        return wardenDistance(new Vec3d(chest.x + 0.5, chest.y + 0.5, chest.z + 0.5));
    }

    static double wardenDistance(Vec3d at) {
        double best = Double.MAX_VALUE;
        for (Sighting seen : SIGHTINGS.values()) {
            best = Math.min(best, seen.pos().distanceTo(at));
        }
        return best;
    }

    /** Open right now, or the countdown to opening has run out. */
    static boolean lootable(ChestConfig.Chest chest) {
        boolean over = chest.readyAt <= System.currentTimeMillis();
        return chest.open ? !over : over;
    }

    static double range() {
        int range = ChestConfig.get().forgetRange;
        return range >= ChestConfig.FORGET_NEVER ? Double.MAX_VALUE : range;
    }

    /** A chest or barrel in the city that is looked at up close and has no hologram is ready. */
    private static void markBare(MinecraftClient client, String world, Map<BlockPos, Seen> labelled) {
        if (!ChestConfig.get().zone) {
            return; // without a zone this would pick up the chests of a base
        }
        Map<BlockPos, Integer> still = new HashMap<>();
        BlockPos me = client.player.getBlockPos();
        List<BlockPos> near = new ArrayList<>();
        BlockPos.iterate(me.add(-6, -3, -6), me.add(6, 4, 6)).forEach(p -> near.add(p.toImmutable()));
        // Places known to load from farther than the box around the player.
        ChestConfig.get().loadRange.forEach((place, seen) -> {
            if (seen > 7.0) {
                String[] xyz = place.split(",");
                BlockPos p = new BlockPos(Integer.parseInt(xyz[0]), Integer.parseInt(xyz[1]),
                        Integer.parseInt(xyz[2]));
                if (p.getSquaredDistance(me) <= 256 && !near.contains(p)) {
                    near.add(p);
                }
            }
        });
        for (BlockPos cursor : near) {
            if (!isChest(client, cursor) || !inZone(cursor.getX(), cursor.getY(), cursor.getZ())) {
                continue;
            }
            BlockPos pos = cursor.toImmutable();
            if (labelled.containsKey(pos) || otherHalfLabelled(client, pos, labelled)) {
                continue;
            }
            ChestConfig.Chest known = find(world, pos);
            boolean trial = client.world.getBlockState(pos).isOf(Blocks.ENDER_CHEST) || (known != null && known.trial)
                    || isTrialSpot(pos);
            if (client.player.getEyePos().distanceTo(Vec3d.ofCenter(pos)) > reach(pos, trial)) {
                continue;
            }
            int scans = bare.getOrDefault(pos, 0) + 1;
            still.put(pos, scans);
            if (scans >= (trial ? TRIAL_BARE_SCANS : 1)) {
                remember(client, world, pos, new Seen());
            }
        }
        bare = still;
    }

    /** Chests whose hologram was there on the previous scan. */
    private static java.util.Set<BlockPos> labelledBefore = new java.util.HashSet<>();

    /** Only the moment a hologram appears shows how far it loads from: it stays loaded longer. */
    private static void learnRange(MinecraftClient client, java.util.Set<BlockPos> labelled) {
        for (BlockPos pos : labelled) {
            if (labelledBefore.contains(pos)) {
                continue;
            }
            double away = Math.min(16.0, client.player.getEyePos().distanceTo(Vec3d.ofCenter(pos)));
            String place = ChestConfig.spot(pos.getX(), pos.getY(), pos.getZ());
            Double known = ChestConfig.get().loadRange.get(place);
            if (known == null || away > known + 0.5) {
                ChestConfig.get().loadRange.put(place, away);
                changed = true;
            }
        }
        labelledBefore = new java.util.HashSet<>(labelled);
    }

    /** From how far this chest's timer can be read; a block short of the best seen, to be sure. */
    static double reach(BlockPos pos, boolean trial) {
        Double seen = ChestConfig.get().loadRange.get(ChestConfig.spot(pos.getX(), pos.getY(), pos.getZ()));
        // Holograms load from about 8 blocks, on trial chests only from 3-4.
        double usual = trial ? 3.0 : 6.0;
        return seen == null ? usual : Math.max(usual, Math.min(9.0, seen - 1.0));
    }

    private static BlockPos stallGoal;
    private static Vec3d stallAt = Vec3d.ZERO;
    private static int stallTicks;

    /** The player is at the end of the path, or stuck near the chest: go on to the next one. */
    private static void watchStall(MinecraftClient client, String world, Route.Target next) {
        Vec3d me = new Vec3d(client.player.getX(), client.player.getY(), client.player.getZ());
        if (!next.pos().equals(stallGoal) || me.distanceTo(stallAt) > 1.5 || client.currentScreen != null) {
            stallGoal = next.pos();
            stallAt = me;
            stallTicks = 0;
            return;
        }
        stallTicks++;
        List<BlockPos> path = PathFinder.path(next.pos());
        boolean atEnd = !path.isEmpty()
                && path.get(path.size() - 1).getSquaredDistance(client.player.getBlockPos()) <= 3;
        boolean near = me.distanceTo(next.centre()) <= 12;
        // Four seconds where the path ends, eight against something on the way.
        if (!(atEnd && stallTicks >= 80 || near && stallTicks >= 160)) {
            return;
        }
        long now = System.currentTimeMillis();
        ChestConfig.Chest chest = next.chest();
        long until = now + 3 * 60_000L;
        if (chest != null && !chest.open) {
            // A timer still running: come back shortly before it ends.
            until = chest.readyAt - now > 15_000L ? chest.readyAt - 10_000L : now + 60_000L;
        }
        Route.skip(world, next.pos(), until);
        Route.update(client, world);
        stallTicks = 0;
    }

    /** Chests whose timer did not show from afar. */
    private static final java.util.Set<BlockPos> WALK_UP = new java.util.HashSet<>();

    /** Whether a timer or trial label hung over the chest on the last scan. */
    static boolean hasHologram(BlockPos pos) {
        return labelledBefore.contains(pos);
    }

    private static boolean isTrialSpot(BlockPos pos) {
        return ChestConfig.get().trialSpots.contains(ChestConfig.spot(pos.getX(), pos.getY(), pos.getZ()));
    }

    private static boolean otherHalfLabelled(MinecraftClient client, BlockPos pos, Map<BlockPos, Seen> labelled) {
        BlockState state = client.world.getBlockState(pos);
        if (!state.contains(ChestBlock.CHEST_TYPE) || state.get(ChestBlock.CHEST_TYPE) == ChestType.SINGLE) {
            return false;
        }
        return labelled.containsKey(pos.north()) || labelled.containsKey(pos.south())
                || labelled.containsKey(pos.east()) || labelled.containsKey(pos.west());
    }

    private static ChestConfig.Chest find(String world, BlockPos pos) {
        for (ChestConfig.Chest chest : ChestConfig.get().chests) {
            if (chest.world.equals(world) && chest.x == pos.getX() && chest.y == pos.getY() && chest.z == pos.getZ()) {
                return chest;
            }
        }
        return null;
    }

    /** What the holograms above one chest say at the moment. */
    private static final class Seen {
        Long seconds;
        boolean open;
        boolean trial;
    }

    private static void scan(MinecraftClient client, String world) {
        Map<BlockPos, Seen> chests = new HashMap<>();
        labels = 0;
        timers = 0;
        noChest = 0;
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
            labels++;
            String line = text.getString().replaceAll("§.", "");
            String lower = line.toLowerCase(Locale.ROOT);
            Matcher m = CLOCK.matcher(line);
            boolean timed = m.find();
            boolean trial = lower.contains("испытан");
            if (!timed && !trial) {
                continue;
            }
            BlockPos pos = chestBelow(client, entity.getBlockPos());
            timers++;
            if (pos == null) {
                noChest++;
            }
            if (pos == null || !inZone(pos.getX(), pos.getY(), pos.getZ())) {
                continue;
            }
            Seen seen = chests.computeIfAbsent(pos, key -> new Seen());
            seen.trial |= trial;
            if (timed) {
                seen.seconds = (m.group(1) == null ? 0 : Long.parseLong(m.group(1)) * 3600)
                        + Long.parseLong(m.group(2)) * 60 + Long.parseLong(m.group(3));
                // "Сундук открыт / Закроется через: 12:45" counts down to closing, a bare timer to opening.
                seen.open = lower.contains("закро");
                seen.trial |= seen.open;
            }
        }
        chests.forEach((pos, seen) -> remember(client, world, pos, seen));
        learnRange(client, chests.keySet());
        markBare(client, world, chests);
    }

    private static void remember(MinecraftClient client, String world, BlockPos pos, Seen seen) {
        long now = System.currentTimeMillis();
        ChestConfig.Chest chest = find(world, pos);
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
        if (now - chest.seenAt > 10_000L) {
            changed = true;
        }
        chest.seenAt = now;
        Block block = client.world.getBlockState(pos).getBlock();
        String kind = block instanceof BarrelBlock ? "barrel" : block == Blocks.ENDER_CHEST ? "ender" : null;
        if (!Objects.equals(kind, chest.kind)) {
            chest.kind = kind;
            changed = true;
        }
        if (seen.trial) {
            changed |= ChestConfig.get().trialSpots
                    .add(ChestConfig.spot(pos.getX(), pos.getY(), pos.getZ()));
        }
        if (!chest.trial && (seen.trial || isTrialSpot(pos))) {
            chest.trial = true;
            changed = true;
        }
        String place = ChestConfig.spot(pos.getX(), pos.getY(), pos.getZ());
        String name = ChestConfig.kindName(chest);
        if (!name.equals(ChestConfig.get().spots.put(place, name))) {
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
            // No countdown (a bare chest, or only the trial chest's name): it is ready.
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

    static boolean inZone(int x, int y, int z) {
        ChestConfig config = ChestConfig.get();
        return !config.zone || (between(x, config.x1, config.x2, 0)
                && between(y, config.y1, config.y2, 0) && between(z, config.z1, config.z2, 0));
    }

    private static boolean between(int value, int a, int b, int margin) {
        return value >= Math.min(a, b) - margin && value <= Math.max(a, b) + margin;
    }

    /** In the city or close to it, at any height. */
    static boolean nearCity(MinecraftClient client) {
        ChestConfig config = ChestConfig.get();
        return !config.zone || (between(client.player.getBlockX(), config.x1, config.x2, 100)
                && between(client.player.getBlockZ(), config.z1, config.z2, 100));
    }

    static boolean keyTrial(ChestConfig.Chest chest) {
        return chest.trial && !"ender".equals(chest.kind);
    }

    /** Whether the settings let this kind of chest appear. */
    static boolean shown(ChestConfig.Chest chest) {
        ChestConfig config = ChestConfig.get();
        if ("ender".equals(chest.kind)) {
            return config.showOminous;
        }
        return chest.trial ? config.showKeyTrials : config.showPlain;
    }

    private static int nearestTick = -1;
    private static String nearestWorld;
    private static List<ChestConfig.Chest> nearestList = List.of();

    private static List<ChestConfig.Chest> nearest(MinecraftClient client, String world) {
        if (nearestTick != ticks || !world.equals(nearestWorld)) {
            nearestTick = ticks;
            nearestWorld = world;
            nearestList = sortNearest(client, world);
        }
        return nearestList;
    }

    private static List<ChestConfig.Chest> sortNearest(MinecraftClient client, String world) {
        List<ChestConfig.Chest> list = new ArrayList<>();
        for (ChestConfig.Chest chest : ChestConfig.get().chests) {
            if (chest.world.equals(world) && inZone(chest.x, chest.y, chest.z) && shown(chest)) {
                list.add(chest);
            }
        }
        // A chest next to a warden is the most important (first in the list, drawn on top),
        // then trial chests for the ordinary key, then everything else by distance.
        list.sort(Comparator.<ChestConfig.Chest>comparingInt(c -> wardenDistance(c) <= DANGER ? 0 : keyTrial(c) ? 1 : 2)
                .thenComparingDouble(c -> distance(client, c)));
        return list;
    }

    static double distance(MinecraftClient client, ChestConfig.Chest chest) {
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

    /** A blinking strip under the boss bar while a warden is within 10 blocks of the player. */
    private static void renderWardenAlert(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!active(client)) {
            return;
        }
        double near = Double.MAX_VALUE;
        for (Entity warden : WARDENS) {
            if (!warden.isRemoved()) {
                near = Math.min(near, client.player.distanceTo(warden));
            }
        }
        if (near > DANGER) {
            return;
        }
        String text = "⚠ ВАРДЕН РЯДОМ: " + Math.round(near) + "м ⚠";
        int width = client.textRenderer.getWidth(text);
        int left = (context.getScaledWindowWidth() - width) / 2;
        int top = 24;
        boolean flash = System.currentTimeMillis() / 250 % 2 == 0;
        context.fill(left - 6, top - 4, left + width + 6, top + 12, flash ? 0xF0D00000 : 0xC0300000);
        context.drawStrokedRectangle(left - 6, top - 4, width + 12, 16, flash ? 0xFFFFFF00 : 0xFFFF3333);
        context.drawTextWithShadow(client.textRenderer, Text.literal(text), left, top,
                flash ? 0xFFFFFF00 : 0xFFFFFFFF);
    }

    /** 3D wireframe boxes, drawn on the screen so that blocks never hide them. */
    private static void renderMarkers(DrawContext context, float tickProgress) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!active(client) || !ChestConfig.get().markers || System.currentTimeMillis() < settledAt) {
            return;
        }
        Draw3d draw = new Draw3d(context, tickProgress);
        for (ChestConfig.Chest chest : nearest(client, worldKey(client)).reversed()) {
            double away = distance(client, chest);
            if (away > range() || !highlighted(chest)) {
                continue;
            }
            int color = wardenDistance(chest) <= DANGER ? 0xFFFF2020 : kindColor(chest);
            double[] bounds = draw.box(new Vec3d(chest.x, chest.y, chest.z),
                    new Vec3d(chest.x + 1, chest.y + 1, chest.z + 1), lootable(chest) ? 2 : 1, color);
            if (bounds == null) {
                continue;
            }
            int x = (int) Math.round((bounds[0] + bounds[2]) / 2.0);
            // From far away the cube is only a few pixels, so add a dot that can be noticed.
            if (bounds[2] - bounds[0] < 8) {
                int y = (int) Math.round((bounds[1] + bounds[3]) / 2.0);
                context.fill(x - 3, y - 3, x + 3, y + 3, color);
            }
            context.drawCenteredTextWithShadow(client.textRenderer,
                    Text.literal(status(chest) + " " + Math.round(away) + "м"
                            + ("ender".equals(chest.kind) ? " · зловещий ключ" : chest.trial ? " · ключ" : "")),
                    x, (int) Math.round(bounds[1]) - 11, color);
        }
    }

    /** Short state of a chest, shared by the list and the markers. */
    static String status(ChestConfig.Chest chest) {
        long left = Math.max(0, (chest.readyAt - System.currentTimeMillis() + 999) / 1000);
        String clock = String.format("%d:%02d", left / 60, left % 60);
        if (chest.open) {
            // After closing the next opening time is unknown until the chest is seen again.
            return left > 0 ? "ОТКРЫТ " + clock : "закрылся";
        }
        return left > 0 ? clock : "ГОТОВ";
    }

    private static final int PANEL = 106;
    private static final int ROW = 10;
    /** Ender chests: trial chests that need the ominous key. */
    private static final int PURPLE = 0xFFC060FF;
    /** Trial chests that open with the ordinary trial key. */
    private static final int ORANGE = 0xFFFF8C00;

    /** Colour of a highlighted chest: by the key it needs. */
    static int kindColor(ChestConfig.Chest chest) {
        if ("ender".equals(chest.kind)) {
            return PURPLE;
        }
        return chest.trial ? ORANGE : 0xFF00FF00;
    }

    static ItemStack icon(ChestConfig.Chest chest) {
        if ("ender".equals(chest.kind)) {
            return new ItemStack(Items.ENDER_CHEST);
        }
        if (chest.trial) {
            return new ItemStack(Items.TRIAL_KEY);
        }
        if ("barrel".equals(chest.kind)) {
            return new ItemStack(Items.BARREL);
        }
        return new ItemStack(Items.CHEST);
    }

    private static void render(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!active(client) || System.currentTimeMillis() < settledAt) {
            return;
        }
        ChestConfig config = ChestConfig.get();
        String world = worldKey(client);
        if (world.endsWith(UNKNOWN)) {
            return;
        }
        List<ChestConfig.Chest> list = nearest(client, world);
        // Far from every chest the list is hidden; the chests stay remembered.
        boolean away = list.isEmpty() ? !nearCity(client) : list.stream().allMatch(c -> distance(client, c) > range());
        if (away && !config.debug) {
            return;
        }
        TextRenderer font = client.textRenderer;
        int rows = Math.min(config.listRows, list.size());
        int height = 22 + Math.max(1, rows) * ROW;
        float scale = Math.max(40, Math.min(150, config.listScale)) / 100.0F;
        int x = Math.max(2, Math.min(context.getScaledWindowWidth() - (int) (PANEL * scale) - 2,
                context.getScaledWindowWidth() * config.listX / 100));
        int y = Math.max(2, context.getScaledWindowHeight() * config.listY / 100);

        double warden = Double.MAX_VALUE;
        for (Entity entity : WARDENS) {
            warden = Math.min(warden, client.player.distanceTo(entity));
        }

        context.getMatrices().pushMatrix();
        context.getMatrices().translate(x, y);
        context.getMatrices().scale(scale, scale);
        context.fill(0, 0, PANEL, height, 0x80101418);
        context.fill(0, 20, PANEL, 21, 0xC029DFEB);
        String number = anarchy(client);
        String header = (number == null ? "Сундуки " : "Ан-" + number + " · ") + list.size();
        context.drawTextWithShadow(font, Text.literal(header), 3, 1, 0xFF29DFEB);
        context.drawTextWithShadow(font, Text.literal(
                        warden == Double.MAX_VALUE ? "Варден не виден" : "Варден " + Math.round(warden) + "м"),
                3, 11, warden == Double.MAX_VALUE ? 0xFF8A979D : 0xFFFF6060);
        if (config.debug) {
            context.drawTextWithShadow(font, Text.literal(
                    "надписей " + labels + ", таймеров " + timers + ", без сундука " + noChest),
                    0, height + 2, 0xFFFF88FF);
        }
        if (list.isEmpty()) {
            context.drawTextWithShadow(font, Text.literal("пусто"), 5, 23, 0xFF9AA8AE);
        }
        for (int i = 0; i < rows; i++) {
            ChestConfig.Chest chest = list.get(i);
            int top = 22 + i * ROW;
            String time = status(chest).replace("ОТКРЫТ", "откр");
            double danger = wardenDistance(chest);
            // The stripe tells the key, the text colour tells whether it is time to go.
            int stripe = danger <= DANGER ? 0xFFFF3333 : kindColor(chest);
            int color = danger <= DANGER ? 0xFFFF5555
                    : highlighted(chest) ? kindColor(chest) : 0xFFC8D0D4;
            context.fill(1, top, 3, top + ROW - 1, stripe);
            // A small icon of the chest (or of its key), shrunk to the row height.
            context.getMatrices().pushMatrix();
            context.getMatrices().translate(4, top);
            context.getMatrices().scale(0.58F, 0.58F);
            context.drawItem(icon(chest), 0, 0);
            context.getMatrices().popMatrix();
            context.drawTextWithShadow(font, Text.literal(time), 15, top + 1, color);
            String where = Math.round(distance(client, chest)) + "м " + arrow(client, chest);
            context.drawTextWithShadow(font, Text.literal(where), PANEL - 3 - font.getWidth(where), top + 1,
                    0xFFE8EEF0);
        }
        context.getMatrices().popMatrix();
    }
}
