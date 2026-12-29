package ir.plankton.auth;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.*;
import org.bukkit.plugin.java.JavaPlugin;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.File;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;

public final class PlanktonAuth extends JavaPlugin implements Listener {
    private final Set<UUID> locked = new HashSet<>();
    private final Set<UUID> busy = new HashSet<>();
    private final Map<UUID, Integer> fails = new HashMap<>();
    private File file;
    private YamlConfiguration users;

    @Override public void onEnable() {
        getDataFolder().mkdirs();
        file = new File(getDataFolder(), "users.yml");
        users = YamlConfiguration.loadConfiguration(file);
        getServer().getPluginManager().registerEvents(this, this);
        Bukkit.getOnlinePlayers().forEach(this::lock);
    }

    private static String key(String n) { return n.toLowerCase(Locale.ROOT); }
    private static void msg(Player p, String text, NamedTextColor c) { p.sendMessage(Component.text(text, c)); }

    @EventHandler public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        // stop a second client from kicking the real player, or using a different letter case
        boolean online = Bukkit.getOnlinePlayers().stream().anyMatch(p -> p.getName().equalsIgnoreCase(e.getName()));
        String saved = users.getString(key(e.getName()) + ".name");
        if (online) e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, Component.text("This name is already online."));
        else if (saved != null && !saved.equals(e.getName()))
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, Component.text("Join with the name: " + saved));
    }

    @EventHandler public void onJoin(PlayerJoinEvent e) { lock(e.getPlayer()); }

    private void lock(Player p) {
        UUID id = p.getUniqueId();
        locked.add(id);
        boolean known = users.contains(key(p.getName()));
        msg(p, known ? "/login <password>" : "/register <password> <password>", NamedTextColor.YELLOW);
        Bukkit.getScheduler().runTaskLater(this, () -> {
            Player now = Bukkit.getPlayer(id);
            if (now == p && locked.contains(id)) p.kick(Component.text("Login timeout."));
        }, 20L * 60);
    }

    @EventHandler public void onQuit(PlayerQuitEvent e) {
        locked.remove(e.getPlayer().getUniqueId());
        busy.remove(e.getPlayer().getUniqueId());
    }

    @Override public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (!(s instanceof Player p) || !locked.contains(p.getUniqueId())) return true;
        boolean register = c.getName().equals("register");
        String k = key(p.getName());
        if (register == users.contains(k)) { msg(p, register ? "Use /login" : "Use /register", NamedTextColor.RED); return true; }
        if (register && (a.length != 2 || !a[0].equals(a[1]) || a[0].length() < 6)) {
            msg(p, "/register <password> <password> (min 6 characters, both the same)", NamedTextColor.RED);
            return true;
        }
        if (!register && a.length != 1) return true;
        if (!busy.add(p.getUniqueId())) return true;

        byte[] salt = register ? new byte[16] : Base64.getDecoder().decode(users.getString(k + ".salt"));
        if (register) new SecureRandom().nextBytes(salt);
        String stored = users.getString(k + ".hash");
        char[] password = a[0].toCharArray();
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            byte[] hash = hash(password, salt);
            Bukkit.getScheduler().runTask(this, () -> {
                busy.remove(p.getUniqueId());
                if (!p.isOnline()) return;
                if (register) {
                    users.set(k + ".name", p.getName());
                    users.set(k + ".salt", Base64.getEncoder().encodeToString(salt));
                    users.set(k + ".hash", Base64.getEncoder().encodeToString(hash));
                    try { users.save(file); } catch (IOException ex) { getLogger().severe("Save failed: " + ex.getMessage()); }
                } else if (!MessageDigest.isEqual(hash, Base64.getDecoder().decode(stored))) {
                    // counted per player until a successful login, so rejoining does not reset it
                    int n = fails.merge(p.getUniqueId(), 1, Integer::sum);
                    if (n % 5 == 0) p.kick(Component.text("Too many wrong passwords."));
                    else msg(p, "Wrong password.", NamedTextColor.RED);
                    return;
                }
                fails.remove(p.getUniqueId());
                locked.remove(p.getUniqueId());
                msg(p, "Welcome to PlanktonCraft!", NamedTextColor.GREEN);
            });
        });
        return true;
    }

    private static byte[] hash(char[] password, byte[] salt) {
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(new PBEKeySpec(password, salt, 120_000, 256)).getEncoded();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private void block(Cancellable e, org.bukkit.entity.Entity who) {
        if (who instanceof Player && locked.contains(who.getUniqueId())) e.setCancelled(true);
    }

    @EventHandler public void onMove(PlayerMoveEvent e) {
        if (locked.contains(e.getPlayer().getUniqueId()) && e.hasChangedPosition()) e.setCancelled(true);
    }
    @EventHandler public void onCmd(PlayerCommandPreprocessEvent e) {
        String cmd = e.getMessage().split(" ")[0].toLowerCase(Locale.ROOT);
        if (!Set.of("/login", "/l", "/register", "/reg").contains(cmd)) block(e, e.getPlayer());
    }
    @EventHandler public void onChat(AsyncChatEvent e) { block(e, e.getPlayer()); }
    @EventHandler public void onInteract(PlayerInteractEvent e) { block(e, e.getPlayer()); }
    @EventHandler public void onInteractEntity(PlayerInteractEntityEvent e) { block(e, e.getPlayer()); }
    @EventHandler public void onDrop(PlayerDropItemEvent e) { block(e, e.getPlayer()); }
    @EventHandler public void onSwap(PlayerSwapHandItemsEvent e) { block(e, e.getPlayer()); }
    @EventHandler public void onPickup(EntityPickupItemEvent e) { block(e, e.getEntity()); }
    @EventHandler public void onBreak(BlockBreakEvent e) { block(e, e.getPlayer()); }
    @EventHandler public void onPlace(BlockPlaceEvent e) { block(e, e.getPlayer()); }
    @EventHandler public void onClick(InventoryClickEvent e) { block(e, e.getWhoClicked()); }
    @EventHandler public void onOpen(InventoryOpenEvent e) { block(e, e.getPlayer()); }
    @EventHandler public void onDamage(EntityDamageEvent e) { block(e, e.getEntity()); }
    @EventHandler public void onAttack(EntityDamageByEntityEvent e) { block(e, e.getDamager()); }
}
