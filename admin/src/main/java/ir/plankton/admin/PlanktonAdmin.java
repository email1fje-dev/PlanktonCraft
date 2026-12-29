package ir.plankton.admin;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;

public final class PlanktonAdmin extends JavaPlugin implements Listener {
    @Override public void onEnable() {
        saveConfig();
        getServer().getPluginManager().registerEvents(this, this);
    }

    private boolean listed(String list, String name) {
        return getConfig().getStringList(list).contains(name.toLowerCase(Locale.ROOT));
    }

    private void set(String list, String name, boolean on) {
        Set<String> names = new HashSet<>(getConfig().getStringList(list));
        if (on) names.add(name.toLowerCase(Locale.ROOT)); else names.remove(name.toLowerCase(Locale.ROOT));
        getConfig().set(list, new ArrayList<>(names));
        saveConfig();
    }

    @EventHandler public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        if (listed("banned", e.getName()))
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, Component.text("You are banned."));
    }

    @EventHandler public void onJoin(PlayerJoinEvent e) {
        if (listed("muted", e.getPlayer().getName()))
            e.getPlayer().setMetadata("muted", new FixedMetadataValue(this, true));
    }

    @EventHandler(priority = EventPriority.LOW) public void onChat(AsyncChatEvent e) {
        if (e.getPlayer().hasMetadata("muted")) e.setCancelled(true);
    }

    @Override public boolean onCommand(CommandSender s, Command c, String l, String[] a) {
        if (a.length != 1) return false;
        String name = a[0];
        Player target = Bukkit.getPlayerExact(name);
        switch (c.getName()) {
            case "ban" -> { set("banned", name, true); if (target != null) target.kick(Component.text("You are banned.")); }
            case "unban" -> set("banned", name, false);
            case "kick" -> { if (target != null) target.kick(Component.text("Kicked by staff.")); }
            case "mute" -> { set("muted", name, true); if (target != null) target.setMetadata("muted", new FixedMetadataValue(this, true)); }
            default -> { set("muted", name, false); if (target != null) target.removeMetadata("muted", this); }
        }
        s.sendMessage("Done: " + c.getName() + " " + name);
        return true;
    }
}
