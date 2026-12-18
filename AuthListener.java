package dev.voidauth;

import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;

import java.util.Locale;

public final class AuthListener implements Listener {

    private final VoidAuth plugin;

    public AuthListener(VoidAuth plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        plugin.startAuth(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        plugin.cleanup(e.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (!plugin.restricted(e.getPlayer(), "movement")) return;
        Location from = e.getFrom();
        Location to = e.getTo();
        if (to == null) return;
        // Kijken (yaw/pitch) mag, lopen niet
        if (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ()) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onChat(AsyncChatEvent e) {
        if (plugin.restricted(e.getPlayer(), "chat")) e.setCancelled(true);
    }

    @EventHandler
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (!plugin.restricted(p, "commands")) return;

        String token = e.getMessage().substring(1).split(" ")[0].toLowerCase(Locale.ROOT);
        int colon = token.indexOf(':');
        if (colon >= 0) token = token.substring(colon + 1);

        boolean allowed = false;
        for (String s : plugin.getConfig().getStringList("allowed-commands")) {
            if (s.equalsIgnoreCase(token)) {
                allowed = true;
                break;
            }
        }
        if (!allowed) {
            e.setCancelled(true);
            plugin.send(p, "must-login");
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (plugin.restricted(e.getPlayer(), "interaction")) e.setCancelled(true);
    }

    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        if (plugin.restricted(e.getPlayer(), "interaction")) e.setCancelled(true);
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (plugin.restricted(e.getPlayer(), "block-break-place")) e.setCancelled(true);
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        if (plugin.restricted(e.getPlayer(), "block-break-place")) e.setCancelled(true);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (plugin.restricted(e.getPlayer(), "item-drop-pickup")) e.setCancelled(true);
    }

    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (plugin.restricted(e.getPlayer(), "inventory")) e.setCancelled(true);
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && plugin.restricted(p, "item-drop-pickup")) e.setCancelled(true);
    }

    @EventHandler
    public void onInventory(InventoryClickEvent e) {
        if (e.getWhoClicked() instanceof Player p && plugin.restricted(p, "inventory")) e.setCancelled(true);
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && plugin.restricted(p, "damage")) e.setCancelled(true);
    }
}
