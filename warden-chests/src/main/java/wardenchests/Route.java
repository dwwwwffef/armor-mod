package wardenchests;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * Where to go: first past every known chest place to load its timer, then round the groups
 * with the most chests that are ready or about to be. Recomputed once a second.
 */
final class Route {
    private static final double SPEED = 5.0; // blocks per second
    private static final double GROUP = 14.0; // radius of one group of chests
    private static final int LENGTH = 12;

    /** One stop. chest is null when its timer is not known on this anarchy yet. */
    record Target(BlockPos pos, String kind, ChestConfig.Chest chest) {
        Vec3d centre() {
            return Vec3d.ofCenter(pos);
        }

        String status() {
            return chest == null ? "разведать" : ChestTracker.status(chest);
        }
    }

    private static List<Target> route = new ArrayList<>();
    private static String routeWorld = "";
    private static boolean scouting;
    private static int unknown;
    private static int trialKeys;
    private static int ominousKeys;
    /** Where other players were seen lately: {position, time}. */
    private static final Map<Integer, Seen> PLAYERS = new HashMap<>();

    private record Seen(Vec3d pos, long time) {
    }
    /** Stops left out for a while: looted, or nothing to read there. */
    private static final Map<String, Long> SKIP = new HashMap<>();
    private static final Map<String, Integer> NEAR = new HashMap<>();

    private Route() {
    }

    /** Leaves a stop out until the given time: the player got there and nothing happened. */
    static void skip(String world, BlockPos pos, long until) {
        SKIP.put(world + "@" + ChestConfig.spot(pos.getX(), pos.getY(), pos.getZ()), until);
    }

    static List<Target> current(String world) {
        return world.equals(routeWorld) ? route : List.of();
    }

    static String summary() {
        String keys = ChestConfig.get().useKeys ? " · ключи " + trialKeys + ", зловещие " + ominousKeys : "";
        ChestConfig c = ChestConfig.get();
        if (trialKeys > 0 && !c.showKeyTrials || ominousKeys > 0 && !c.showOminous) {
            keys += " · ИСПЫТАНИЯ ВЫКЛЮЧЕНЫ в J";
        }
        if (route.isEmpty()) {
            return "Маршрут: сейчас идти некуда" + keys;
        }
        return (scouting ? "Разведка: осталось " + unknown : "Фарм: целей " + route.size()) + keys;
    }

    /** Vanilla keys, or a server's own item named like one. */
    private static void countKeys(MinecraftClient client) {
        trialKeys = 0;
        ominousKeys = 0;
        PlayerInventory inventory = client.player.getInventory();
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack stack = inventory.getStack(i);
            if (stack.isEmpty()) {
                continue;
            }
            int key = keyKind(stack);
            if (key == 2) {
                ominousKeys += stack.getCount();
            } else if (key == 1) {
                trialKeys += stack.getCount();
            }
        }
    }

    /** 1 for a trial key, 2 for an ominous one, 0 for anything else. */
    static int keyKind(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        String name = stack.getName().getString().toLowerCase(Locale.ROOT);
        boolean key = name.contains("ключ");
        if (stack.isOf(Items.OMINOUS_TRIAL_KEY) || key && name.contains("злове")) {
            return 2;
        }
        return stack.isOf(Items.TRIAL_KEY)
                || key && (name.contains("испытан") || name.contains("trial") || name.contains("триал")) ? 1 : 0;
    }

    /** Invisible players are left out: they are meant not to be seen. */
    private static void watchPlayers(MinecraftClient client, long now) {
        for (PlayerEntity player : client.world.getPlayers()) {
            if (player != client.player && !player.isInvisible() && !player.isSpectator()) {
                PLAYERS.put(player.getId(),
                        new Seen(new Vec3d(player.getX(), player.getY(), player.getZ()), now));
            }
        }
        PLAYERS.values().removeIf(s -> now - s.time() > 15_000L);
    }

    private static long playersBy(Target t) {
        return PLAYERS.values().stream().filter(s -> s.pos().distanceTo(t.centre()) <= 12).count();
    }

    private static boolean shown(String kind) {
        ChestConfig c = ChestConfig.get();
        return "ender".equals(kind) ? c.showOminous : "trial".equals(kind) ? c.showKeyTrials : c.showPlain;
    }

    private static List<Target> targets(MinecraftClient client, String world, long now) {
        Map<String, ChestConfig.Chest> known = new HashMap<>();
        for (ChestConfig.Chest c : ChestConfig.get().chests) {
            if (c.world.equals(world)) {
                known.put(ChestConfig.spot(c.x, c.y, c.z), c);
            }
        }
        List<Target> targets = new ArrayList<>();
        for (Map.Entry<String, String> spot : ChestConfig.get().spots.entrySet()) {
            String[] xyz = spot.getKey().split(",");
            BlockPos pos = new BlockPos(Integer.parseInt(xyz[0]), Integer.parseInt(xyz[1]), Integer.parseInt(xyz[2]));
            if (client.world.getBlockState(pos).isOf(Blocks.ENDER_CHEST)) {
                spot.setValue("ender");
            }
            String kind = spot.getValue();
            if (!shown(kind) || !ChestTracker.inZone(pos.getX(), pos.getY(), pos.getZ())) {
                continue;
            }
            ChestConfig.Chest chest = known.get(spot.getKey());
            // An open chest whose time ran out is closed for an unknown time.
            if (chest != null && chest.open && chest.readyAt <= now) {
                continue;
            }
            String key = world + "@" + spot.getKey();
            double away = Math.sqrt(pos.getSquaredDistance(client.player.getBlockPos()));
            // Standing next to a ready chest, or to a place that gives nothing to read, is enough.
            // A chest on another floor is not "next to" the player.
            boolean level = Math.abs(pos.getY() - client.player.getBlockPos().getY()) <= 2;
            boolean done = level && (chest == null ? away <= ("plain".equals(kind) || "barrel".equals(kind) ? 4 : 2.5)
                    : ChestTracker.lootable(chest) && away <= 3.5);
            if (!done) {
                NEAR.remove(key);
            } else if (NEAR.merge(key, 1, Integer::sum) >= (chest == null ? 4 : 2)) {
                SKIP.put(key, now + (chest == null ? 10 : 5) * 60_000L);
                NEAR.remove(key);
            }
            Long until = SKIP.get(key);
            if (until == null || now >= until) {
                targets.add(new Target(pos, kind, chest));
            }
        }
        return targets;
    }

    /** How much it is worth going there if the walk takes this many seconds. */
    private static double value(Target t, double travel, long now) {
        double weight = "trial".equals(t.kind()) ? 2.0 : "ender".equals(t.kind()) ? 1.5 : 1.0;
        // The more keys are carried, the more the chests they open are worth.
        if (ChestConfig.get().useKeys && ("trial".equals(t.kind()) || "ender".equals(t.kind()))) {
            weight *= 1.0 + 0.25 * Math.min(4, "trial".equals(t.kind()) ? trialKeys : ominousKeys);
        }
        // The more players are by a chest, the less likely anything is left for this one.
        weight /= 1.0 + 0.8 * playersBy(t);
        ChestConfig.Chest chest = t.chest();
        if (chest == null) {
            // With a key in the pocket an unexplored trial chest is worth going to at once.
            boolean keyed = "trial".equals(t.kind()) && trialKeys > 0 || "ender".equals(t.kind()) && ominousKeys > 0;
            return scouting || keyed ? weight : weight * 0.25;
        }
        double left = (chest.readyAt - now) / 1000.0;
        if (chest.open) {
            return left > travel ? weight * 1.5 : 0; // worth it only if reached before it closes
        }
        double wait = Math.max(0, left - travel);
        if (wait > 90) {
            return 0;
        }
        // While scouting, only what is already ready is picked up on the way.
        double value = weight * (1.0 - wait / 105.0); // the sooner the timer, the more
        return scouting && wait > 0 ? 0 : value;
    }

    private static double waitFor(Target t, long now, double travel) {
        ChestConfig.Chest chest = t.chest();
        return chest == null || chest.open ? 0 : Math.max(0, (chest.readyAt - now) / 1000.0 - travel);
    }

    private static boolean dangerous(Vec3d at) {
        return ChestTracker.wardenDistance(at) <= GROUP;
    }

    static void update(MinecraftClient client, String world) {
        long now = System.currentTimeMillis();
        List<Target> left = targets(client, world, now);
        countKeys(client);
        watchPlayers(client, now);
        boolean useKeys = ChestConfig.get().useKeys;
        int trialLeft = useKeys ? trialKeys : Integer.MAX_VALUE;
        int ominousLeft = useKeys ? ominousKeys : Integer.MAX_VALUE;
        // Without a key there is no point going to such a chest at all.
        if (trialLeft == 0) {
            left.removeIf(t -> t.kind().equals("trial"));
        }
        if (ominousLeft == 0) {
            left.removeIf(t -> t.kind().equals("ender"));
        }
        unknown = (int) left.stream().filter(t -> t.chest() == null).count();
        // A fresh anarchy: a third or more of the places still have no timer.
        scouting = unknown > 0 && unknown * 3 >= left.size();
        BlockPos previous = world.equals(routeWorld) && !route.isEmpty() ? route.get(0).pos() : null;

        List<Target> result = new ArrayList<>();
        Vec3d from = new Vec3d(client.player.getX(), client.player.getY(), client.player.getZ());
        // Stay with the chosen chest until it is done, unless a warden comes or a ready one is right here.
        Vec3d me = from;
        boolean readyHere = left.stream().anyMatch(t -> t.chest() != null && ChestTracker.lootable(t.chest())
                && !t.pos().equals(previous) && me.distanceTo(t.centre()) <= 8);
        Target locked = readyHere ? null : left.stream()
                .filter(t -> t.pos().equals(previous) && !dangerous(t.centre())
                        && value(t, me.distanceTo(t.centre()) / SPEED, now) > 0)
                .findFirst().orElse(null);
        if (locked != null) {
            left.remove(locked);
            result.add(locked);
            from = locked.centre();
            if (locked.kind().equals("trial") && --trialLeft == 0) {
                left.removeIf(t -> t.kind().equals("trial"));
            } else if (locked.kind().equals("ender") && --ominousLeft == 0) {
                left.removeIf(t -> t.kind().equals("ender"));
            }
        }
        while (result.size() < LENGTH && !left.isEmpty()) {
            Target best = null;
            double bestScore = 0;
            for (Target centre : left) {
                double travel = from.distanceTo(centre.centre()) / SPEED;
                double gain = 0;
                boolean keeps = false;
                for (Target t : left) {
                    if (t.pos().getSquaredDistance(centre.pos()) <= GROUP * GROUP) {
                        gain += value(t, travel, now);
                        keeps |= t.pos().equals(previous);
                    }
                }
                double score = gain / (travel + 4);
                // Do not jump between two groups that are about as good.
                if (keeps && result.isEmpty()) {
                    score *= 1.3;
                }
                if (dangerous(centre.centre())) {
                    score *= 0.1;
                }
                if (score > bestScore) {
                    bestScore = score;
                    best = centre;
                }
            }
            if (best == null) {
                break;
            }
            BlockPos middle = best.pos();
            double travel = from.distanceTo(best.centre()) / SPEED;
            List<Target> group = new ArrayList<>(left.stream()
                    .filter(t -> t.pos().getSquaredDistance(middle) <= GROUP * GROUP && value(t, travel, now) > 0)
                    .toList());
            while (!group.isEmpty() && result.size() < LENGTH) {
                Vec3d here = from;
                Target next = group.stream()
                        // Distance, plus the wait for the timer and the players around, as blocks.
                        .min(Comparator.comparingDouble(t -> here.distanceTo(t.centre())
                                + SPEED * waitFor(t, now, here.distanceTo(t.centre()) / SPEED)
                                + 8 * playersBy(t)
                                - (result.isEmpty() && t.pos().equals(previous) ? 6 : 0)))
                        .orElseThrow();
                group.remove(next);
                left.remove(next);
                result.add(next);
                from = next.centre();
                // One key per chest: when they are all spoken for, drop the other such chests.
                if (next.kind().equals("trial") && --trialLeft == 0) {
                    group.removeIf(t -> t.kind().equals("trial"));
                    left.removeIf(t -> t.kind().equals("trial"));
                } else if (next.kind().equals("ender") && --ominousLeft == 0) {
                    group.removeIf(t -> t.kind().equals("ender"));
                    left.removeIf(t -> t.kind().equals("ender"));
                }
            }
        }
        if (result.isEmpty()) {
            // Everything is far from ready: wait by the soonest ones.
            left.stream().filter(t -> t.chest() != null && !t.chest().open)
                    .sorted(Comparator.comparingDouble((Target t) -> t.chest().readyAt
                            + (dangerous(t.centre()) ? 600_000 : 0)))
                    .limit(3).forEach(result::add);
        }
        route = result;
        routeWorld = world;
    }
}
