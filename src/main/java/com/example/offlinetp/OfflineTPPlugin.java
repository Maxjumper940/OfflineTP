package com.example.offlinetp;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.representer.Representer;

/**
 * 1.0.1: logout positions are stored as plain data (world key + coordinates) instead of
 * live org.bukkit.Location objects. Locations held a reference to the World they were in;
 * when a world was unloaded (e.g. an unloaded minigame world) every later save threw
 * "World unloaded". Loading also no longer depends on the world being loaded at startup.
 * The on-disk format is unchanged (same "==: org.bukkit.Location" maps).
 */
public class OfflineTPPlugin extends JavaPlugin implements Listener {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());
    private final Map<UUID, PlayerLog> logs = new HashMap<>();
    private File dataFile;
    private int historySize;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        historySize = Math.max(1, getConfig().getInt("history-size", 10));
        dataFile = new File(getDataFolder(), "logouts.yml");
        load();
        getServer().getPluginManager().registerEvents(this, this);
    }

    @Override
    public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            try { record(p); } catch (Exception ex) { getLogger().warning("Could not record " + p.getName() + ": " + ex.getMessage()); }
        }
        try {
            getDataFolder().mkdirs();
            Files.writeString(dataFile.toPath(), toYaml(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            getLogger().warning("Could not save logouts.yml: " + e.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        try {
            record(event.getPlayer());
            saveAsync();
        } catch (Exception ex) {
            getLogger().warning("Could not record logout for " + event.getPlayer().getName() + ": " + ex.getMessage());
        }
    }

    private void record(Player p) {
        PlayerLog log = logs.computeIfAbsent(p.getUniqueId(), id -> new PlayerLog(p.getName()));
        log.name = p.getName();
        Location loc = p.getLocation();
        World w = loc.getWorld();
        String key = w != null ? w.getKey().toString() : "minecraft:overworld";
        String wname = w != null ? w.getName() : null;
        log.logouts.addFirst(new Logout(key, wname, loc.getX(), loc.getY(), loc.getZ(), loc.getYaw(), loc.getPitch(),
                System.currentTimeMillis(), p.getHealth(), p.getFoodLevel(), p.getGameMode().name()));
        while (log.logouts.size() > historySize) log.logouts.removeLast();
    }

    private String toYaml() {
        Map<String, Object> players = new LinkedHashMap<>();
        logs.forEach((uuid, log) -> {
            Map<String, Object> ps = new LinkedHashMap<>();
            ps.put("name", log.name);
            Map<String, Object> ls = new LinkedHashMap<>();
            int i = 0;
            for (Logout l : log.logouts) {
                Map<String, Object> loc = new LinkedHashMap<>();
                loc.put("==", "org.bukkit.Location");
                loc.put("world_key", l.worldKey());
                loc.put("x", l.x());
                loc.put("y", l.y());
                loc.put("z", l.z());
                loc.put("pitch", (double) l.pitch());
                loc.put("yaw", (double) l.yaw());
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("location", loc);
                e.put("time", l.time());
                e.put("health", l.health());
                e.put("food", l.food());
                e.put("gamemode", l.mode());
                ls.put(String.valueOf(i++), e);
            }
            ps.put("logouts", ls);
            players.put(uuid.toString(), ps);
        });
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("players", players);
        DumperOptions opt = new DumperOptions();
        opt.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        opt.setIndent(2);
        opt.setWidth(4096);
        return new Yaml(new Representer(opt), opt).dump(root);
    }

    private void saveAsync() {
        String text = toYaml();
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try {
                getDataFolder().mkdirs();
                synchronized (this) {
                    Files.writeString(dataFile.toPath(), text, StandardCharsets.UTF_8);
                }
            } catch (IOException e) {
                getLogger().warning("Could not save logouts.yml: " + e.getMessage());
            }
        });
    }

    private static double num(Object o, double def) { return o instanceof Number n ? n.doubleValue() : def; }

    @SuppressWarnings("unchecked")
    private void load() {
        if (!dataFile.exists()) return;
        Object rootObj;
        try {
            LoaderOptions lo = new LoaderOptions();
            lo.setCodePointLimit(Integer.MAX_VALUE);
            rootObj = new Yaml(new SafeConstructor(lo)).load(Files.readString(dataFile.toPath(), StandardCharsets.UTF_8));
        } catch (Exception ex) {
            getLogger().warning("Could not read logouts.yml: " + ex.getMessage());
            return;
        }
        if (!(rootObj instanceof Map<?, ?> root) || !(root.get("players") instanceof Map<?, ?> players)) return;
        int count = 0;
        for (Map.Entry<?, ?> pe : players.entrySet()) {
            String key = String.valueOf(pe.getKey());
            try {
                Map<String, Object> ps = (Map<String, Object>) pe.getValue();
                PlayerLog log = new PlayerLog(String.valueOf(ps.getOrDefault("name", "?")));
                if (ps.get("logouts") instanceof Map<?, ?> ls) {
                    List<String> idx = new ArrayList<>();
                    for (Object k : ls.keySet()) idx.add(String.valueOf(k));
                    idx.sort(Comparator.comparingInt(Integer::parseInt));
                    for (String i : idx) {
                        Object eo = ls.get(i);
                        if (eo == null) eo = ls.get(Integer.parseInt(i));
                        if (!(eo instanceof Map<?, ?> e) || !(e.get("location") instanceof Map<?, ?> loc)) continue;
                        Object wk = loc.get("world_key");
                        Object wn = loc.get("world");
                        String worldKey = wk != null ? String.valueOf(wk) : null;
                        String worldName = wn != null ? String.valueOf(wn) : null;
                        if (worldKey == null && worldName == null) continue;
                        log.logouts.addLast(new Logout(worldKey != null ? worldKey : worldName, worldName,
                                num(loc.get("x"), 0), num(loc.get("y"), 0), num(loc.get("z"), 0),
                                (float) num(loc.get("yaw"), 0), (float) num(loc.get("pitch"), 0),
                                (long) num(e.get("time"), 0), num(e.get("health"), 0), (int) num(e.get("food"), 0),
                                String.valueOf(e.get("gamemode") != null ? e.get("gamemode") : "?")));
                    }
                }
                while (log.logouts.size() > historySize) log.logouts.removeLast();
                logs.put(UUID.fromString(key), log);
                count++;
            } catch (Exception ex) {
                getLogger().warning("Skipping bad entry for " + key + ": " + ex.getMessage());
            }
        }
        getLogger().info("Loaded logout history for " + count + " players.");
    }

    /** Resolve a stored logout to a fresh Location in the currently loaded world, or null. */
    private static Location resolve(Logout l) {
        World w = null;
        if (l.worldKey() != null) {
            NamespacedKey k = NamespacedKey.fromString(l.worldKey());
            if (k != null) w = Bukkit.getWorld(k);
            if (w == null) w = Bukkit.getWorld(l.worldKey());
        }
        if (w == null && l.worldName() != null) w = Bukkit.getWorld(l.worldName());
        return w == null ? null : new Location(w, l.x(), l.y(), l.z(), l.yaw(), l.pitch());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage(ChatColor.RED + "Usage: /" + label + " <player> [number]  or  /" + label + " info <player>");
            return true;
        }
        if (args[0].equalsIgnoreCase("info") && args.length >= 2) {
            info(sender, args[1]);
            return true;
        }
        if (!(sender instanceof Player admin)) {
            sender.sendMessage(ChatColor.RED + "Only players can teleport. Use /" + label + " info <player> from console.");
            return true;
        }
        String name = args[0];
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            sender.sendMessage(ChatColor.YELLOW + online.getName() + " is online right now - use /tp " + online.getName() + " instead.");
            return true;
        }
        PlayerLog log = find(name);
        if (log == null || log.logouts.isEmpty()) {
            sender.sendMessage(ChatColor.RED + "No logout recorded for " + name + ".");
            return true;
        }
        int n = 1;
        if (args.length >= 2) {
            try { n = Integer.parseInt(args[1]); }
            catch (NumberFormatException e) {
                sender.sendMessage(ChatColor.RED + "Usage: /" + label + " <player> [number]");
                return true;
            }
        }
        if (n < 1 || n > log.logouts.size()) {
            sender.sendMessage(ChatColor.RED + log.name + " has " + log.logouts.size() + " logout(s) saved. Pick 1 to " + log.logouts.size() + ".");
            return true;
        }
        Logout l = log.logouts.get(n - 1);
        Location target = resolve(l);
        if (target == null) {
            sender.sendMessage(ChatColor.RED + "That world (" + l.worldKey() + ") is not loaded.");
            return true;
        }
        admin.teleport(target);
        sender.sendMessage(ChatColor.GREEN + "Teleported to " + log.name + "'s logout #" + n + ChatColor.GRAY + " (" + describe(l) + ")");
        return true;
    }

    private void info(CommandSender sender, String name) {
        PlayerLog log = find(name);
        if (log == null || log.logouts.isEmpty()) {
            sender.sendMessage(ChatColor.RED + "No logout recorded for " + name + ".");
            return;
        }
        boolean online = Bukkit.getPlayerExact(log.name) != null;
        sender.sendMessage(ChatColor.GOLD + "Logouts for " + log.name + (online ? ChatColor.GREEN + " (online now)" : "") + ChatColor.GOLD + ", newest first:");
        int i = 1;
        for (Logout l : log.logouts) sender.sendMessage(ChatColor.WHITE + "#" + i++ + " " + ChatColor.GRAY + describe(l));
    }

    private static String describe(Logout l) {
        String world = l.worldName() != null ? l.worldName() : l.worldKey();
        if (resolve(l) == null) world = world + " (not loaded)";
        return String.format("%s, %s %d %d %d, %.0f hp, %d food, %s, %s", TIME.format(Instant.ofEpochMilli(l.time())), world,
                (int) Math.floor(l.x()), (int) Math.floor(l.y()), (int) Math.floor(l.z()), l.health(), l.food(), l.mode().toLowerCase(), ago(l.time()));
    }

    private static String ago(long time) {
        long mins = (System.currentTimeMillis() - time) / 60000L;
        if (mins < 1L) return "just now";
        if (mins < 60L) return mins + "m ago";
        if (mins < 1440L) return mins / 60L + "h ago";
        return mins / 1440L + "d ago";
    }

    private PlayerLog find(String name) {
        PlayerLog best = null;
        for (PlayerLog log : logs.values()) {
            if (!log.name.equalsIgnoreCase(name) || log.logouts.isEmpty()) continue;
            if (best != null && log.logouts.getFirst().time() <= best.logouts.getFirst().time()) continue;
            best = log;
        }
        return best;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        String prefix = args[args.length - 1].toLowerCase();
        if (args.length == 1 && "info".startsWith(prefix)) out.add("info");
        if (args.length == 1 || (args.length == 2 && args[0].equalsIgnoreCase("info"))) {
            for (PlayerLog log : logs.values()) if (log.name.toLowerCase().startsWith(prefix)) out.add(log.name);
        } else if (args.length == 2) {
            PlayerLog log = find(args[0]);
            if (log != null) for (int i = 1; i <= log.logouts.size(); i++) out.add(String.valueOf(i));
        }
        return out;
    }

    private static final class PlayerLog {
        String name;
        final LinkedList<Logout> logouts = new LinkedList<>();
        PlayerLog(String name) { this.name = name; }
    }

    private record Logout(String worldKey, String worldName, double x, double y, double z, float yaw, float pitch,
                          long time, double health, int food, String mode) {}
}
