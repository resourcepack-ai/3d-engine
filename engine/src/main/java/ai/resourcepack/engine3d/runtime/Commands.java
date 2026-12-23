package ai.resourcepack.engine3d.runtime;

import ai.resourcepack.common.text.MiniText;
import ai.resourcepack.engine3d.text.Messages;
import ai.resourcepack.engine3d.api.ModelInstance;
import ai.resourcepack.engine3d.runtime.movement.Terrain;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * {@code /3d}: list, place, remove, scale, rotate, animate and give models, and
 * re-read config.yml and re-bake the folder. A model is picked by looking at
 * it, or by ending the command with {@code #name} (what {@code /3d name} called
 * it, so the console and command blocks can too) or {@code #nearest}.
 */
final class Commands implements CommandExecutor, TabCompleter, Listener {

    private static final NamespacedKey PLACES = new NamespacedKey("3dengine", "places");

    /** {@code #nearest}: the closest model, however it is hidden, within this many blocks. */
    private static final String NEAREST = "nearest";
    private static final double NEAREST_RANGE = 16;
    /** How many models /3d near lists. */
    private static final int NEAR_LINES = 10;
    /** Subcommands that change models in the world. */
    private static final java.util.Set<String> TARGETED = java.util.Set.of("remove", "scale", "rotate", "move", "name", "state", "play", "pause", "resume", "sit");
    private static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");

    private final Engine engine;
    private final JavaPlugin plugin;
    /** Effects put down with /3d effect, so /3d effect clear can take them away. */
    private final List<ai.resourcepack.engine3d.api.EffectInstance> placedEffects = new ArrayList<>();

    Commands(Engine engine, JavaPlugin plugin) {
        this.engine = engine;
        this.plugin = plugin;
    }

    /** Whether {@code sender} may run {@code /3d <sub>}. */
    private static boolean allowed(CommandSender sender, String sub) {
        return CommandPermissions.SUBS.contains(sub) && sender.hasPermission(CommandPermissions.permissionFor(sub));
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, String @NotNull [] args) {
        // Permissions are the sender's own, also when the console acts as a player below.
        CommandSender actor = sender;
        // From the console, a trailing player name acts as that player: /3d effect fire 2 Steve.
        if (!(sender instanceof Player) && args.length > 1) {
            Player as = plugin.getServer().getPlayerExact(args[args.length - 1]);
            if (as != null) {
                sender = as;
                args = java.util.Arrays.copyOf(args, args.length - 1);
            }
        }
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        if (CommandPermissions.SUBS.contains(sub) && !allowed(actor, sub)) {
            Messages.tell(sender, "no-permission", "permission", CommandPermissions.permissionFor(sub));
            return true;
        }
        switch (sub) {
            case "list" -> {
                if (engine.loadedModels().isEmpty()) Messages.tell(sender, "no-models", "folder", plugin.getDataFolder().getName());
                for (LoadedModel m : engine.loadedModels().values())
                    Messages.tell(sender, "model-line", "model", m.name(), "height", decimal(2, m.height()), "states", String.join(", ", m.states()));
                for (String e : engine.errors()) Messages.tell(sender, "model-failed", "problem", e);
            }
            case "effect" -> {
                if (args.length < 2) {
                    if (engine.effectNames().isEmpty()) Messages.tell(sender, "no-effects", "folder", plugin.getDataFolder().getName());
                    else Messages.tell(sender, "effects", "effects", String.join(", ", engine.effectNames()));
                    return usage(sender, "usage.effect");
                }
                if (args[1].equalsIgnoreCase("clear")) {
                    placedEffects.forEach(ai.resourcepack.engine3d.api.EffectInstance::remove);
                    Messages.tell(sender, "effects-cleared", "count", placedEffects.size());
                    placedEffects.clear();
                    return true;
                }
                Player p = player(sender);
                if (p == null) return true;
                if (!engine.effectNames().contains(args[1].toLowerCase(Locale.ROOT))) {
                    Messages.tell(sender, "no-such-effect", "name", args[1], "effects", String.join(", ", engine.effectNames()));
                    return true;
                }
                double size = args.length > 2 ? parse(args[2], 1) : 1;
                Location at = placeAt(p);
                if (at == null) at = p.getEyeLocation().add(p.getEyeLocation().getDirection().multiply(3));
                placedEffects.add(engine.effect(args[1].toLowerCase(Locale.ROOT), at.add(0, size / 2, 0), size));
            }
            case "reload" -> {
                // Both files first, so an edit to either applies without a restart.
                Messages.load(plugin);
                if (engine.rereadConfig(sender)) Messages.tell(sender, "config-read");
                Messages.tell(sender, "baking");
                engine.reload(sender);
            }
            case "quality" -> {
                Registry.Quality q = engine.quality();
                if (args.length < 2) {
                    Messages.tell(sender, "quality-default", "triangles", q.triangles(), "texture", q.textureWidth(), "most-triangles", q.maxTriangles(), "most-texture", q.maxTextureWidth());
                    for (var e : q.models().entrySet())
                        Messages.tell(sender, "quality-line", "model", e.getKey(),
                                "triangles", e.getValue()[0] > 0 ? e.getValue()[0] : Messages.get("commands.quality-is-default"),
                                "texture", e.getValue()[1] > 0 ? e.getValue()[1] + "px" : Messages.get("commands.quality-is-default"));
                    return usage(sender, "usage.quality");
                }
                LoadedModel m = model(sender, args[1]);
                if (m == null) return true;
                if (args.length < 3) {
                    Messages.tell(sender, "quality-of", "model", m.name(), "triangles", m.spec.triangles, "texture", m.spec.textureWidth, "megatexels", decimal(1, m.manifest.texels / 1e6));
                    return usage(sender, "usage.quality-of", "model", m.name());
                }
                if (args[2].equalsIgnoreCase("reset")) {
                    Messages.tell(sender, "quality-reset", "model", m.name());
                    engine.setQuality(m.name(), 0, 0, sender);
                    return true;
                }
                int t = (int) parse(args[2], 0), w = args.length > 3 ? (int) parse(args[3], 0) : 0;
                if (t <= 0) return usage(sender, "usage.quality");
                if (t > q.maxTriangles()) Messages.tell(sender, "quality-over-limit", "most", q.maxTriangles());
                Messages.tell(sender, w > 0 ? "quality-baking-both" : "quality-baking", "model", m.name(), "triangles", Math.min(t, q.maxTriangles()), "texture", w);
                engine.setQuality(m.name(), t, w, sender);
            }
            case "pack" -> {
                if (sender instanceof Player p) {
                    engine.send(p);
                    Messages.tell(sender, "pack-sent");
                }
            }
            case "place" -> {
                Player p = player(sender);
                if (p == null || args.length < 2) return usage(sender, "usage.place");
                LoadedModel m = model(sender, args[1]);
                if (m == null) return true;
                Location at = placeAt(p);
                if (at == null) {
                    Messages.tell(sender, "look-at-a-block");
                    return true;
                }
                Double scale = args.length > 2 ? number(sender, args[2]) : Double.valueOf(1);
                if (scale == null) return true;
                ModelInstance i = engine.spawn(m.name(), at, true);
                if (scale != 1) i.scale(scale);
                Messages.tell(sender, "placed", "model", m.name());
            }
            case "give" -> {
                if (args.length < 2) return usage(sender, "usage.give");
                LoadedModel m = model(sender, args[1]);
                if (m == null) return true;
                Player to = args.length > 2 ? plugin.getServer().getPlayerExact(args[2]) : player(sender);
                if (to == null) return usage(sender, "usage.give-player");
                if (to != actor && !actor.hasPermission(CommandPermissions.othersPermissionFor("give"))) {
                    Messages.tell(sender, "no-permission-others", "permission", CommandPermissions.othersPermissionFor("give"));
                    return true;
                }
                to.getInventory().addItem(placer(m));
                Messages.tell(sender, "gave", "player", to.getName(), "model", m.name());
            }
            case "near" -> near(sender, args);
            case "remove", "scale", "rotate", "move", "name", "state", "play", "pause", "resume", "sit" -> {
                List<Instance> on = targets(sender, args);
                if (on == null) return true;
                // What is left once the #name is taken off.
                if (args[args.length - 1].startsWith("#")) args = java.util.Arrays.copyOf(args, args.length - 1);
                change(sender, sub, on, args);
            }
            case "info" -> {
                LoadedModel m = args.length > 1 ? model(sender, args[1]) : null;
                Instance placed = m == null && sender instanceof Player p ? lookedAt(p) : null;
                if (placed != null) m = placed.model;
                if (m == null) return usage(sender, "usage.info");
                String none = Messages.get("commands.info-none");
                Messages.tell(sender, "info", "model", m.name(), "height", decimal(2, m.height()), "width", decimal(2, m.radius() * 2),
                        "states", String.join(", ", m.states()), "points", m.points().isEmpty() ? none : String.join(", ", m.points()),
                        "count", m.manifest.models.size(), "megatexels", decimal(1, m.manifest.texels / 1e6));
                Messages.tell(sender, m.drivable() ? "info-seats-driven" : "info-seats",
                        "seats", m.seats().isEmpty() ? none : String.join(", ", m.seats()), "driver", m.driverSeat());
                if (m.spec.look == null) Messages.tell(sender, "info-looks-not");
                else if (m.spec.look.bone == null) Messages.tell(sender, "info-looks-body");
                else Messages.tell(sender, "info-looks-bone", "bone", m.spec.look.bone);
                Messages.tell(sender, m.spec.solid ? "info-hitboxes-solid" : "info-hitboxes", "count", Instance.boxesOf(m).size());
                if (placed != null) Messages.tell(sender, "info-placed", "name", placed.name() == null ? none : "#" + placed.name(),
                        "state", stateOf(placed), "scale", decimal(2, placed.scale()));
            }
            default -> help(actor, sender);
        }
        return true;
    }

    /** Does {@code sub} to every model in {@code on}; {@code args} no longer has the #name. */
    private void change(CommandSender sender, String sub, List<Instance> on, String[] args) {
        long now = on.get(0).display.getWorld().getGameTime();
        switch (sub) {
            case "remove" -> {
                on.forEach(Instance::remove);
                Messages.tell(sender, "removed", "model", called(on));
            }
            case "scale" -> {
                if (args.length < 2) {
                    usage(sender, "usage.scale");
                    return;
                }
                Double to = number(sender, args[1]);
                if (to == null) return;
                on.forEach(i -> i.scale(to));
                Messages.tell(sender, "scaled", "model", called(on), "scale", decimal(2, on.get(0).scale()));
            }
            case "rotate" -> {
                if (args.length < 2) {
                    usage(sender, "usage.rotate");
                    return;
                }
                Double by = number(sender, args[1]);
                if (by == null) return;
                for (Instance i : on) {
                    Location l = i.location();
                    l.setYaw(l.getYaw() + by.floatValue());
                    i.teleport(l);
                }
            }
            case "move" -> move(sender, on, args);
            case "name" -> {
                String name = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
                if (name.isEmpty()) usage(sender, "usage.name");
                else if (name.equals("none")) {
                    on.forEach(i -> i.name(null));
                    Messages.tell(sender, "unnamed", "model", called(on));
                } else if (name.equals(NEAREST) || !NAME.matcher(name).matches()) Messages.tell(sender, "bad-name", "name", name);
                else {
                    on.forEach(i -> i.name(name));
                    Messages.tell(sender, "named", "model", called(on), "name", name);
                }
            }
            case "state", "play" -> {
                if (args.length < 2) {
                    String states = String.join("|", on.get(0).model.states());
                    if (sub.equals("play")) usage(sender, "usage.play", "states", states);
                    else usage(sender, "usage.state", "states", states);
                    return;
                }
                List<Instance> can = new ArrayList<>();
                for (Instance i : on) if (i.model.states().contains(args[1])) can.add(i);
                if (can.isEmpty()) {
                    LoadedModel m = on.get(0).model;
                    Messages.tell(sender, "no-such-state", "model", m.name(), "state", args[1], "states", String.join(", ", m.states()));
                    return;
                }
                for (Instance i : can) {
                    if (sub.equals("play")) i.play(args[1]);
                    else {
                        i.resume();
                        i.stopPlaying();
                        i.state(args[1]);
                    }
                }
                Messages.tell(sender, sub.equals("play") ? "playing" : "state-set", "model", called(can), "state", args[1]);
            }
            case "pause" -> {
                Double seconds = args.length > 1 ? number(sender, args[1]) : Double.valueOf(-1);
                if (seconds == null) return;
                on.forEach(i -> i.pause(seconds < 0 ? -1 : (int) Math.round(Math.min(seconds, 86400) * 20)));
                Messages.tell(sender, "paused", "model", called(on), "seconds", decimal(2, on.get(0).animator.loopPhase(now) / 20.0));
            }
            case "resume" -> {
                on.forEach(Instance::resume);
                Messages.tell(sender, "resumed", "model", called(on));
            }
            case "sit" -> {
                Player p = player(sender);
                if (p == null) return;
                Instance i = on.get(0);
                if (i.model.seats().isEmpty()) Messages.tell(sender, "no-seats", "model", i.model.name());
                else if (args.length > 1) {
                    if (!i.mount(p, args[1])) Messages.tell(sender, "no-free-seat-called", "seat", args[1]);
                } else if (!i.mount(p, null)) Messages.tell(sender, "no-free-seat");
            }
            default -> { }
        }
    }

    /** {@code /3d move <x> <y> <z>}, in blocks from where it is, or {@code /3d move here}, to the block looked at. */
    private void move(CommandSender sender, List<Instance> on, String[] args) {
        if (args.length == 2 && args[1].equalsIgnoreCase("here")) {
            Player p = player(sender);
            if (p == null) return;
            Location to = placeAt(p);
            if (to == null) {
                Messages.tell(sender, "look-at-a-block");
                return;
            }
            for (Instance i : on) {
                to.setYaw(i.location().getYaw());
                i.teleport(to);
            }
        } else {
            if (args.length < 4) {
                usage(sender, "usage.move");
                return;
            }
            Double x = number(sender, args[1]), y = x == null ? null : number(sender, args[2]), z = y == null ? null : number(sender, args[3]);
            if (z == null) return;
            for (Instance i : on) i.teleport(i.location().add(x, y, z));
        }
        Location at = on.get(0).location();
        Messages.tell(sender, "moved", "model", called(on), "x", decimal(2, at.getX()), "y", decimal(2, at.getY()), "z", decimal(2, at.getZ()));
    }

    /** {@code /3d near [blocks]}: the placed models around, nearest first, which is how to find one that can't be seen or looked at. */
    private void near(CommandSender sender, String[] args) {
        Location from = where(sender);
        if (from == null) {
            Messages.tell(sender, "players-only");
            return;
        }
        Double radius = args.length > 1 ? number(sender, args[1]) : Double.valueOf(32);
        if (radius == null) return;
        List<Instance> found = around(from, radius);
        if (found.isEmpty()) {
            Messages.tell(sender, "near-none", "blocks", decimal(0, radius));
            return;
        }
        Messages.tell(sender, "near", "count", found.size(), "blocks", decimal(0, radius));
        for (Instance i : found.subList(0, Math.min(NEAR_LINES, found.size()))) {
            Location at = i.location();
            String distance = decimal(0, at.distance(from));
            if (i.name() == null) Messages.tell(sender, "near-line", "model", i.model.name(), "state", stateOf(i),
                    "x", at.getBlockX(), "y", at.getBlockY(), "z", at.getBlockZ(), "distance", distance);
            else Messages.tell(sender, "near-line-named", "model", i.model.name(), "name", i.name(), "state", stateOf(i),
                    "x", at.getBlockX(), "y", at.getBlockY(), "z", at.getBlockZ(), "distance", distance);
        }
        if (found.size() > NEAR_LINES) Messages.tell(sender, "near-more", "count", found.size() - NEAR_LINES);
    }

    private static String stateOf(Instance i) {
        return i.paused() ? Messages.get("commands.state-paused", "state", i.state()) : i.state();
    }

    /** One model by its name, several by how many. */
    private static String called(List<Instance> on) {
        return on.size() == 1 ? on.get(0).model.name() : Messages.get("commands.several", "count", on.size());
    }

    /**
     * The models a command is about: those its last word names with a #, or the
     * one its player looks at. Null, having said why, when there is none.
     */
    private List<Instance> targets(CommandSender sender, String[] args) {
        String last = args[args.length - 1];
        if (!last.startsWith("#")) {
            if (!(sender instanceof Player p)) {
                Messages.tell(sender, "say-which");
                return null;
            }
            Instance i = lookedAt(p);
            if (i == null) Messages.tell(sender, "look-at-a-model");
            return i == null ? null : List.of(i);
        }
        String name = last.substring(1).toLowerCase(Locale.ROOT);
        List<Instance> found = new ArrayList<>();
        if (name.equals(NEAREST)) {
            Location from = where(sender);
            List<Instance> near = from == null ? List.of() : around(from, NEAREST_RANGE);
            if (!near.isEmpty()) found.add(near.get(0));
        } else for (Instance i : engine.all()) if (i.valid() && name.equals(i.name())) found.add(i);
        if (found.isEmpty()) {
            Messages.tell(sender, "none-called", "name", name);
            return null;
        }
        return found;
    }

    private List<Instance> around(Location from, double radius) {
        List<Instance> found = new ArrayList<>();
        for (Instance i : engine.all())
            if (i.valid() && i.display.getWorld().equals(from.getWorld()) && i.location().distanceSquared(from) <= radius * radius) found.add(i);
        found.sort(java.util.Comparator.comparingDouble(i -> i.location().distanceSquared(from)));
        return found;
    }

    /** Where a command is run from; null for the console, which is nowhere. */
    private static Location where(CommandSender sender) {
        if (sender instanceof Player p) return p.getLocation();
        return sender instanceof BlockCommandSender b ? b.getBlock().getLocation().add(0.5, 0.5, 0.5) : null;
    }

    /** The subcommands {@code actor} may run, and only those. */
    private static void help(CommandSender actor, CommandSender to) {
        List<String> theirs = new ArrayList<>();
        for (String sub : CommandPermissions.SUBS) if (allowed(actor, sub)) theirs.add(Messages.get("help." + sub));
        if (theirs.isEmpty()) {
            Messages.tell(to, "no-permission-at-all");
            return;
        }
        Messages.tell(to, "help", "commands", String.join(" | ", theirs));
        if (allowed(actor, "remove") || allowed(actor, "scale") || allowed(actor, "rotate") || allowed(actor, "state"))
            Messages.tell(to, "help-look");
    }

    private static boolean usage(CommandSender to, String key, Object... values) {
        Messages.tell(to, "usage", "usage", Messages.get(key, values));
        return true;
    }

    private static String decimal(int places, double value) {
        return String.format("%." + places + "f", value);
    }

    private static Player player(CommandSender sender) {
        if (sender instanceof Player p) return p;
        Messages.tell(sender, "players-only");
        return null;
    }

    private LoadedModel model(CommandSender to, String name) {
        LoadedModel m = engine.loadedModels().get(name.toLowerCase(Locale.ROOT));
        if (m == null) Messages.tell(to, "no-such-model", "name", name);
        return m;
    }

    private static double parse(String s, double fallback) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** A number typed as an argument; null, having said so, when it isn't one. */
    private static Double number(CommandSender to, String s) {
        double n = parse(s, Double.NaN);
        if (Double.isFinite(n)) return n;
        Messages.tell(to, "not-a-number", "text", s);
        return null;
    }

    /** On top of (or against) the block looked at, facing the player. */
    private static Location placeAt(Player p) {
        Block b = p.getTargetBlockExact(8);
        if (b == null) return null;
        org.bukkit.util.RayTraceResult hit = p.rayTraceBlocks(8);
        BlockFace face = hit == null ? null : hit.getHitBlockFace();
        Location at;
        if (face == null || face == BlockFace.UP) at = b.getLocation().add(0.5, Terrain.height(b) > 0 ? Terrain.height(b) : 1, 0.5);
        else at = b.getRelative(face).getLocation().add(0.5, 0, 0.5);
        at.setYaw(p.getLocation().getYaw() + 180);
        return at;
    }

    /** The model the player is looking at, within eight blocks. */
    private Instance lookedAt(Player p) {
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection();
        Instance best = null;
        double bestT = Double.MAX_VALUE;
        for (Instance i : engine.all()) {
            if (!i.valid() || i.display.getWorld() != eye.getWorld()) continue;
            Location at = i.location();
            if (at.distanceSquared(eye) > 16 * 16) continue;
            double r = Math.max(0.3, i.model.radius() * i.scale()), h = Math.max(0.3, i.model.height() * i.scale());
            for (double t = 0; t < 8 && t < bestT; t += 0.1) {
                double x = eye.getX() + dir.getX() * t, y = eye.getY() + dir.getY() * t, z = eye.getZ() + dir.getZ() * t;
                if (y < at.getY() || y > at.getY() + h) continue;
                if (Math.hypot(x - at.getX(), z - at.getZ()) <= r) {
                    best = i;
                    bestT = t;
                    break;
                }
            }
        }
        return best;
    }

    /** An item that places {@code m} where it's used; it shows the model itself in the inventory. */
    private static ItemStack placer(LoadedModel m) {
        String still = m.manifest.icon != null ? m.manifest.icon : m.manifest.states.get(m.defaultState()).model;
        ItemStack item = Animator.item(m.name(), still, 0);
        ItemMeta meta = item.getItemMeta();
        meta.setItemName(MiniText.legacy(Messages.get("commands.item-name", "model", m.name())));
        meta.setLore(MiniText.legacy(Messages.get("commands.item-lore")).lines().toList());
        meta.getPersistentDataContainer().set(PLACES, PersistentDataType.STRING, m.name());
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND || e.getItem() == null || !e.getItem().hasItemMeta()) return;
        String name = e.getItem().getItemMeta().getPersistentDataContainer().get(PLACES, PersistentDataType.STRING);
        if (name == null) return;
        e.setCancelled(true);
        if (!e.getPlayer().hasPermission("3dengine.place")) {
            Messages.tell(e.getPlayer(), "no-permission-place", "permission", "3dengine.place");
            return;
        }
        LoadedModel m = engine.loadedModels().get(name);
        if (m == null) {
            Messages.tell(e.getPlayer(), "model-gone");
            return;
        }
        Block b = e.getClickedBlock();
        Location at = e.getBlockFace() == BlockFace.UP ? b.getLocation().add(0.5, Terrain.height(b) > 0 ? Terrain.height(b) : 1, 0.5)
                : b.getRelative(e.getBlockFace()).getLocation().add(0.5, 0, 0.5);
        at.setYaw(e.getPlayer().getLocation().getYaw() + 180);
        engine.spawn(m.name(), at, true);
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, String @NotNull [] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            // Only what they may run: completing a command that then refuses is worse than not completing it.
            for (String s : CommandPermissions.SUBS) if (s.startsWith(args[0].toLowerCase(Locale.ROOT)) && allowed(sender, s)) out.add(s);
        } else if (!allowed(sender, args[0].toLowerCase(Locale.ROOT))) {
            return out;
        } else if (args.length == 2 && (args[0].equalsIgnoreCase("place") || args[0].equalsIgnoreCase("give") || args[0].equalsIgnoreCase("info") || args[0].equalsIgnoreCase("quality"))) {
            for (String m : engine.loadedModels().keySet()) if (m.startsWith(args[1].toLowerCase(Locale.ROOT))) out.add(m);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("effect")) {
            for (String m : engine.effectNames()) if (m.startsWith(args[1].toLowerCase(Locale.ROOT))) out.add(m);
            if ("clear".startsWith(args[1].toLowerCase(Locale.ROOT))) out.add("clear");
        } else if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            return null; // player names, as the game completes them
        } else if (TARGETED.contains(args[0].toLowerCase(Locale.ROOT))) {
            String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
            if (args.length == 2) {
                Instance i = sender instanceof Player p ? lookedAt(p) : null;
                java.util.Collection<String> first = switch (args[0].toLowerCase(Locale.ROOT)) {
                    // Looking at nothing, it may be for a #name: every state there is.
                    case "state", "play" -> i != null ? i.model.states() : allStates();
                    case "sit" -> i != null ? i.model.seats() : List.of();
                    case "move" -> List.of("here");
                    case "name" -> List.of("none");
                    default -> List.of();
                };
                for (String s : first) if (s.toLowerCase(Locale.ROOT).startsWith(typed)) out.add(s);
            }
            java.util.Set<String> names = new java.util.TreeSet<>();
            for (Instance i : engine.all()) if (i.name() != null) names.add("#" + i.name());
            names.add("#" + NEAREST);
            for (String s : names) if (s.startsWith(typed)) out.add(s);
        }
        return out;
    }

    private java.util.Set<String> allStates() {
        java.util.Set<String> all = new java.util.TreeSet<>();
        for (Instance i : engine.all()) if (i.name() != null) all.addAll(i.model.states());
        return all;
    }
}
