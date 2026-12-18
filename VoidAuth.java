package dev.voidauth;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class VoidAuth extends JavaPlugin {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private final Set<UUID> authed = new HashSet<>();
    private final Map<UUID, BukkitTask> timeouts = new HashMap<>();
    private final Map<UUID, Integer> attempts = new HashMap<>();

    private World authWorld;
    private File passFile;
    private File locFile;
    private YamlConfiguration passwords;
    private YamlConfiguration locations;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        passFile = new File(getDataFolder(), "passwords.yml");
        locFile = new File(getDataFolder(), "locations.yml");
        passwords = YamlConfiguration.loadConfiguration(passFile);
        locations = YamlConfiguration.loadConfiguration(locFile);

        setupAuthWorld();

        getServer().getPluginManager().registerEvents(new AuthListener(this), this);
        AuthCommands commands = new AuthCommands(this);
        for (String name : List.of("login", "register", "voidauth")) {
            getCommand(name).setExecutor(commands);
        }

        // Bij /reload van de server: alle online spelers opnieuw laten inloggen
        for (Player p : Bukkit.getOnlinePlayers()) {
            startAuth(p);
        }
    }

    public void reload() {
        reloadConfig();
        buildPlatform();
    }

    // ------------------------------------------------------------------ wereld

    private void setupAuthWorld() {
        String name = getConfig().getString("auth-world", "auth_void");
        World world = Bukkit.getWorld(name);
        if (world == null) {
            world = new WorldCreator(name)
                    .generator(new VoidGenerator())
                    .generateStructures(false)
                    .createWorld();
        }
        if (world == null) {
            throw new IllegalStateException("Kon de void-wereld '" + name + "' niet aanmaken");
        }
        authWorld = world;
        authWorld.setDifficulty(Difficulty.PEACEFUL);
        authWorld.setSpawnLocation(authSpawn());
        buildPlatform();
    }

    private void buildPlatform() {
        FileConfiguration c = getConfig();
        if (!c.getBoolean("platform.enabled", true)) return;

        Material mat = Material.matchMaterial(c.getString("platform.material", "GLASS"));
        if (mat == null || !mat.isBlock()) mat = Material.GLASS;
        int radius = Math.max(0, c.getInt("platform.radius", 2));

        Location spawn = authSpawn();
        int cx = spawn.getBlockX();
        int cz = spawn.getBlockZ();
        int y = spawn.getBlockY() - 1;
        for (int x = cx - radius; x <= cx + radius; x++) {
            for (int z = cz - radius; z <= cz + radius; z++) {
                authWorld.getBlockAt(x, y, z).setType(mat, false);
            }
        }
    }

    public Location authSpawn() {
        FileConfiguration c = getConfig();
        return new Location(authWorld,
                c.getDouble("auth-spawn.x", 0.5),
                c.getDouble("auth-spawn.y", 65.0),
                c.getDouble("auth-spawn.z", 0.5),
                (float) c.getDouble("auth-spawn.yaw", 0.0),
                0f);
    }

    // ------------------------------------------------------------------ auth-status

    public boolean isAuthed(Player p) {
        return authed.contains(p.getUniqueId());
    }

    /** True als deze speler nu beperkt moet worden voor de gegeven restrictie uit de config. */
    public boolean restricted(Player p, String restriction) {
        return !isAuthed(p) && getConfig().getBoolean("restrictions." + restriction, true);
    }

    public boolean isRegistered(UUID id) {
        return passwords.contains(id.toString());
    }

    public String getHash(UUID id) {
        return passwords.getString(id.toString());
    }

    public void setPassword(UUID id, String hash) {
        passwords.set(id.toString(), hash);
        save(passwords, passFile);
    }

    public void removePassword(UUID id) {
        passwords.set(id.toString(), null);
        save(passwords, passFile);
    }

    public int addFailedAttempt(UUID id) {
        return attempts.merge(id, 1, Integer::sum);
    }

    /** Speler komt binnen (of plugin wordt herladen): onthoud locatie, stuur naar de void. */
    public void startAuth(Player p) {
        UUID id = p.getUniqueId();
        authed.remove(id);
        attempts.remove(id);

        // Alleen onthouden als de speler niet al in de void-wereld staat
        // (bv. na een crash), anders zou de echte locatie overschreven worden.
        if (!p.getWorld().equals(authWorld)) {
            saveLastLocation(p);
        }
        p.teleportAsync(authSpawn());

        send(p, isRegistered(id) ? "welcome-login" : "welcome-register");

        cancelTimeout(id);
        int seconds = getConfig().getInt("login-timeout-seconds", 60);
        if (seconds > 0) {
            timeouts.put(id, Bukkit.getScheduler().runTaskLater(this, () -> {
                if (p.isOnline() && !authed.contains(id)) {
                    p.kick(component("timeout-kick"));
                }
            }, seconds * 20L));
        }
    }

    /** Succesvol ingelogd: terug naar de laatste survival-locatie. */
    public void completeAuth(Player p, String successMessageKey) {
        UUID id = p.getUniqueId();
        authed.add(id);
        attempts.remove(id);
        cancelTimeout(id);

        Location target = loadLastLocation(id);
        if (target == null) {
            World survival = Bukkit.getWorld(getConfig().getString("survival-world", "world"));
            if (survival == null) survival = Bukkit.getWorlds().get(0);
            target = survival.getSpawnLocation();
        }
        p.teleportAsync(target);
        send(p, successMessageKey);
    }

    public void cleanup(Player p) {
        UUID id = p.getUniqueId();
        authed.remove(id);
        attempts.remove(id);
        cancelTimeout(id);
    }

    private void cancelTimeout(UUID id) {
        BukkitTask t = timeouts.remove(id);
        if (t != null) t.cancel();
    }

    // ------------------------------------------------------------------ locaties

    private void saveLastLocation(Player p) {
        Location l = p.getLocation();
        String k = p.getUniqueId().toString();
        locations.set(k + ".world", l.getWorld().getName());
        locations.set(k + ".x", l.getX());
        locations.set(k + ".y", l.getY());
        locations.set(k + ".z", l.getZ());
        locations.set(k + ".yaw", (double) l.getYaw());
        locations.set(k + ".pitch", (double) l.getPitch());
        save(locations, locFile);
    }

    private Location loadLastLocation(UUID id) {
        String k = id.toString();
        if (!locations.contains(k)) return null;
        World w = Bukkit.getWorld(locations.getString(k + ".world", ""));
        if (w == null || w.equals(authWorld)) return null;
        return new Location(w,
                locations.getDouble(k + ".x"),
                locations.getDouble(k + ".y"),
                locations.getDouble(k + ".z"),
                (float) locations.getDouble(k + ".yaw"),
                (float) locations.getDouble(k + ".pitch"));
    }

    private void save(YamlConfiguration yaml, File file) {
        try {
            yaml.save(file);
        } catch (IOException e) {
            getLogger().severe("Kon " + file.getName() + " niet opslaan: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ berichten (uit config)

    private String raw(String key, String... pairs) {
        String s = getConfig().getString("messages." + key, "&c[ontbrekend bericht: " + key + "]");
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            s = s.replace(pairs[i], pairs[i + 1]);
        }
        return s;
    }

    /** Bericht zonder prefix (bv. voor kick-redenen). */
    public Component component(String key, String... pairs) {
        return LEGACY.deserialize(raw(key, pairs));
    }

    /** Bericht met prefix. Placeholders als paren: "{min}", "6". */
    public void send(CommandSender to, String key, String... pairs) {
        String text = raw(key, pairs);
        if (text.isEmpty()) return;
        to.sendMessage(LEGACY.deserialize(raw("prefix")).append(LEGACY.deserialize(text)));
    }
}
