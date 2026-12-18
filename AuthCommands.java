package dev.voidauth;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;

public final class AuthCommands implements CommandExecutor {

    private final VoidAuth plugin;

    public AuthCommands(VoidAuth plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd,
                             @NotNull String label, @NotNull String[] args) {
        switch (cmd.getName().toLowerCase()) {
            case "register" -> register(sender, args);
            case "login" -> login(sender, args);
            case "voidauth" -> admin(sender, args);
        }
        return true;
    }

    private void register(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        UUID id = p.getUniqueId();

        if (plugin.isAuthed(p)) {
            plugin.send(p, "already-logged-in");
            return;
        }
        if (plugin.isRegistered(id)) {
            plugin.send(p, "already-registered");
            return;
        }
        if (args.length != 2) {
            plugin.send(p, "usage-register");
            return;
        }
        if (!args[0].equals(args[1])) {
            plugin.send(p, "password-mismatch");
            return;
        }
        int min = plugin.getConfig().getInt("min-password-length", 6);
        if (args[0].length() < min) {
            plugin.send(p, "password-too-short", "{min}", String.valueOf(min));
            return;
        }

        String password = args[0];
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            String hash = PasswordUtil.hash(password);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!p.isOnline() || plugin.isAuthed(p) || plugin.isRegistered(id)) return;
                plugin.setPassword(id, hash);
                plugin.completeAuth(p, "register-success");
            });
        });
    }

    private void login(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return;
        UUID id = p.getUniqueId();

        if (plugin.isAuthed(p)) {
            plugin.send(p, "already-logged-in");
            return;
        }
        if (!plugin.isRegistered(id)) {
            plugin.send(p, "not-registered");
            return;
        }
        if (args.length != 1) {
            plugin.send(p, "usage-login");
            return;
        }

        String password = args[0];
        String stored = plugin.getHash(id);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            boolean ok = PasswordUtil.verify(password, stored);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!p.isOnline() || plugin.isAuthed(p)) return;
                if (ok) {
                    plugin.completeAuth(p, "login-success");
                    return;
                }
                int max = plugin.getConfig().getInt("max-login-attempts", 5);
                int failed = plugin.addFailedAttempt(id);
                if (failed >= max) {
                    p.kick(plugin.component("too-many-attempts"));
                } else {
                    plugin.send(p, "wrong-password", "{remaining}", String.valueOf(max - failed));
                }
            });
        });
    }

    private void admin(CommandSender sender, String[] args) {
        if (!sender.hasPermission("voidauth.admin")) {
            plugin.send(sender, "no-permission");
            return;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            plugin.reload();
            plugin.send(sender, "admin-reload");
            return;
        }
        if (args.length != 2 || !args[0].equalsIgnoreCase("unregister")) {
            plugin.send(sender, "admin-usage");
            return;
        }
        OfflinePlayer target = Bukkit.getOfflinePlayerIfCached(args[1]);
        if (target == null || !plugin.isRegistered(target.getUniqueId())) {
            plugin.send(sender, "admin-not-found");
            return;
        }
        plugin.removePassword(target.getUniqueId());
        plugin.send(sender, "admin-unregistered", "{player}", args[1]);

        Player online = target.getPlayer();
        if (online != null) plugin.startAuth(online);
    }
}
