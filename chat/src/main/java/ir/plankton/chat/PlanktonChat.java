package ir.plankton.chat;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.server.ServerListPingEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class PlanktonChat extends JavaPlugin implements Listener {
    private final Map<UUID, Long> last = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> reply = new HashMap<>();

    @Override public void onEnable() { getServer().getPluginManager().registerEvents(this, this); }

    @EventHandler public void onPing(ServerListPingEvent e) {
        e.motd(Component.text("PlanktonCraft", NamedTextColor.GREEN)
                .append(Component.text("\nSMP | In This Town", NamedTextColor.GRAY)));
    }

    @EventHandler(ignoreCancelled = true) public void onChat(AsyncChatEvent e) {
        long now = System.currentTimeMillis();
        Long before = last.get(e.getPlayer().getUniqueId());
        if (before != null && now - before < 1500) {
            e.setCancelled(true);
            e.getPlayer().sendMessage(Component.text("Slow down.", NamedTextColor.RED));
        } else last.put(e.getPlayer().getUniqueId(), now);
    }

    @Override public boolean onCommand(CommandSender s, Command c, String l, String[] a) {
        if (!(s instanceof Player p)) return true;
        boolean r = c.getName().equals("r");
        if (a.length < (r ? 1 : 2)) return false;
        if (p.hasMetadata("muted")) { p.sendMessage("You are muted."); return true; }
        UUID other = reply.get(p.getUniqueId());
        Player to = r ? (other == null ? null : Bukkit.getPlayer(other)) : Bukkit.getPlayerExact(a[0]);
        if (to == null) { p.sendMessage("Player not found."); return true; }
        String text = String.join(" ", Arrays.copyOfRange(a, r ? 0 : 1, a.length));
        p.sendMessage(Component.text("To " + to.getName() + ": " + text, NamedTextColor.LIGHT_PURPLE));
        to.sendMessage(Component.text("From " + p.getName() + ": " + text, NamedTextColor.LIGHT_PURPLE));
        reply.put(to.getUniqueId(), p.getUniqueId());
        reply.put(p.getUniqueId(), to.getUniqueId());
        return true;
    }
}
