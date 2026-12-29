package ir.plankton.lobby;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public final class PlanktonLobby extends JavaPlugin implements Listener {
    private NamespacedKey npcKey;

    @Override public void onEnable() {
        npcKey = new NamespacedKey(this, "npc");
        getDataFolder().mkdirs();
        World main = lobby("lobby");
        npc(main, -3, 6, "smp-lobby", "SMP", Villager.Profession.FARMER);
        npc(main, 3, 6, "town-lobby", "In This Town", Villager.Profession.LIBRARIAN);
        npc(lobby("lobby_smp"), 0, 6, "smp", "Play SMP", Villager.Profession.WEAPONSMITH);
        npc(lobby("lobby_town"), 0, 6, "town", "Join Round", Villager.Profession.CARTOGRAPHER);
        getServer().getPluginManager().registerEvents(this, this);
    }

    private World lobby(String name) {
        World w = new WorldCreator(name).generator(new ChunkGenerator() {}).createWorld();
        if (w.getBlockAt(0, 99, 0).getType().isAir()) {
            for (int x = -10; x <= 10; x++)
                for (int z = -10; z <= 10; z++)
                    w.getBlockAt(x, 99, z).setType((Math.abs(x) == 10 || Math.abs(z) == 10)
                            ? Material.SEA_LANTERN : Material.PRISMARINE_BRICKS);
        }
        w.setSpawnLocation(0, 100, 0);
        w.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
        w.setGameRule(GameRule.DO_MOB_SPAWNING, false);
        w.setTime(6000);
        return w;
    }

    private void npc(World w, int x, int z, String dest, String title, Villager.Profession job) {
        Location at = new Location(w, x + 0.5, 100, z + 0.5, 180, 0);
        at.getChunk().addPluginChunkTicket(this);
        w.spawn(at, Villager.class, v -> {
            v.setAI(false);
            v.setInvulnerable(true);
            v.setSilent(true);
            v.setPersistent(false);
            v.setProfession(job);
            v.customName(Component.text(title, NamedTextColor.GREEN));
            v.setCustomNameVisible(true);
            v.getPersistentDataContainer().set(npcKey, PersistentDataType.STRING, dest);
        });
    }

    private void toLobby(Player p, String name) {
        p.teleport(Bukkit.getWorld(name).getSpawnLocation().add(0.5, 0, 0.5));
    }

    @EventHandler(ignoreCancelled = true) public void onClick(PlayerInteractEntityEvent e) {
        String dest = e.getRightClicked().getPersistentDataContainer().get(npcKey, PersistentDataType.STRING);
        if (dest == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        switch (dest) {
            case "smp-lobby" -> toLobby(p, "lobby_smp");
            case "town-lobby" -> toLobby(p, "lobby_town");
            case "smp" -> p.performCommand("smp");
            default -> p.performCommand("town join");
        }
    }

    @Override public boolean onCommand(CommandSender s, Command c, String l, String[] a) {
        if (s instanceof Player p) {
            if (p.hasMetadata("combat")) p.sendMessage("You are in combat.");
            else toLobby(p, "lobby");
        }
        return true;
    }

    // separate inventory per game mode
    private static String group(World w) {
        String n = w.getName();
        if (n.startsWith("smp")) return "smp";
        if (n.startsWith("town")) return "town";
        return "lobby";
    }

    @EventHandler public void onWorld(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        String from = group(e.getFrom()), to = group(p.getWorld());
        p.setGameMode(to.equals("smp") ? GameMode.SURVIVAL : GameMode.ADVENTURE);
        if (from.equals(to)) return;
        File f = new File(getDataFolder(), p.getUniqueId() + ".yml");
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        y.set(from + ".inv", Arrays.asList(p.getInventory().getContents()));
        y.set(from + ".ender", Arrays.asList(p.getEnderChest().getContents()));
        y.set(from + ".level", p.getLevel());
        y.set(from + ".exp", (double) p.getExp());
        y.set(from + ".health", p.getHealth());
        y.set(from + ".food", p.getFoodLevel());
        try { y.save(f); } catch (IOException ex) { getLogger().severe(ex.getMessage()); }

        p.getInventory().setContents(items(y, to + ".inv", p.getInventory().getSize()));
        p.getEnderChest().setContents(items(y, to + ".ender", p.getEnderChest().getSize()));
        p.setLevel(y.getInt(to + ".level"));
        p.setExp((float) y.getDouble(to + ".exp"));
        p.setHealth(Math.max(1, Math.min(20, y.getDouble(to + ".health", 20))));
        p.setFoodLevel(y.getInt(to + ".food", 20));
        p.getActivePotionEffects().forEach(x -> p.removePotionEffect(x.getType()));
    }

    private static ItemStack[] items(YamlConfiguration y, String path, int size) {
        ItemStack[] out = new ItemStack[size];
        List<?> list = y.getList(path, List.of());
        for (int i = 0; i < Math.min(size, list.size()); i++) out[i] = (ItemStack) list.get(i);
        return out;
    }

    @EventHandler public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(this, () -> {
            if (!p.isOnline()) return;
            toLobby(p, "lobby");
            if (group(p.getWorld()).equals("lobby")) p.setGameMode(GameMode.ADVENTURE);
        });
    }

    // lobby protection
    private static boolean inLobby(World w) { return w.getName().startsWith("lobby"); }
    @EventHandler public void onBreak(BlockBreakEvent e) { if (inLobby(e.getBlock().getWorld()) && !e.getPlayer().isOp()) e.setCancelled(true); }
    @EventHandler public void onPlace(BlockPlaceEvent e) { if (inLobby(e.getBlock().getWorld()) && !e.getPlayer().isOp()) e.setCancelled(true); }
    @EventHandler public void onDamage(EntityDamageEvent e) { if (inLobby(e.getEntity().getWorld())) e.setCancelled(true); }
    @EventHandler public void onFood(FoodLevelChangeEvent e) { if (inLobby(e.getEntity().getWorld())) e.setCancelled(true); }
    @EventHandler public void onPortal(PlayerPortalEvent e) { e.setCancelled(true); }
    @EventHandler public void onFall(PlayerMoveEvent e) {
        if (inLobby(e.getTo().getWorld()) && e.getTo().getY() < 80) toLobby(e.getPlayer(), e.getTo().getWorld().getName());
    }
}
