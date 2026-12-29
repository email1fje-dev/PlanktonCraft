package ir.plankton.smp;

import ir.plankton.core.PlanktonCore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class PlanktonSMP extends JavaPlugin implements Listener {
    private record Ware(Material type, int amount, long buy, long sell) {}
    private static final List<Ware> SHOP = List.of(
            new Ware(Material.BREAD, 16, 80, 16), new Ware(Material.COOKED_BEEF, 16, 160, 32),
            new Ware(Material.OAK_LOG, 32, 160, 32), new Ware(Material.COBBLESTONE, 64, 128, 16),
            new Ware(Material.IRON_INGOT, 16, 320, 80), new Ware(Material.GOLD_INGOT, 16, 480, 112),
            new Ware(Material.DIAMOND, 1, 250, 80), new Ware(Material.ENDER_PEARL, 4, 200, 40),
            new Ware(Material.WHEAT, 64, 256, 64), new Ware(Material.ARROW, 64, 192, 32));

    private static final class Menu implements InventoryHolder {
        final boolean auction;
        final List<String> ids = new ArrayList<>();
        Inventory inv;
        Menu(boolean auction, String title) {
            this.auction = auction;
            inv = Bukkit.createInventory(this, 54, Component.text(title));
        }
        @Override public Inventory getInventory() { return inv; }
    }

    private PlanktonCore core;
    private File file;
    private YamlConfiguration data;
    private final Map<UUID, Long> rtpWait = new HashMap<>();
    private final Map<UUID, Long> combat = new HashMap<>();

    @Override public void onEnable() {
        core = (PlanktonCore) Bukkit.getPluginManager().getPlugin("PlanktonCore");
        getDataFolder().mkdirs();
        file = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(file);
        World w = new WorldCreator("smp").createWorld();
        w.getWorldBorder().setCenter(0, 0);
        w.getWorldBorder().setSize(6000);
        getServer().getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, () -> combat.entrySet().removeIf(en -> {
            if (en.getValue() > System.currentTimeMillis()) return false;
            Player p = Bukkit.getPlayer(en.getKey());
            if (p != null) p.removeMetadata("combat", this);
            return true;
        }), 20L, 20L);
    }

    private void save() {
        try { data.save(file); } catch (IOException e) { getLogger().severe(e.getMessage()); }
    }

    private static void msg(Player p, String s) { p.sendMessage(Component.text(s, NamedTextColor.GREEN)); }
    private static boolean inSmp(Player p) { return p.getWorld().getName().equals("smp"); }

    @Override public boolean onCommand(CommandSender s, Command c, String l, String[] a) {
        if (!(s instanceof Player p)) return true;
        String cmd = c.getName();
        if (combat.containsKey(p.getUniqueId())) { msg(p, "You are in combat."); return true; }
        if (cmd.equals("smp") || cmd.equals("spawn")) {
            Location last = data.getLocation("last." + p.getUniqueId());
            World w = Bukkit.getWorld("smp");
            p.teleport(cmd.equals("smp") && last != null ? last : w.getSpawnLocation());
            return true;
        }
        if (!inSmp(p)) { msg(p, "Use this in SMP."); return true; }
        switch (cmd) {
            case "rtp" -> rtp(p);
            case "sethome" -> { data.set("home." + p.getUniqueId(), p.getLocation()); save(); msg(p, "Home set."); }
            case "home" -> {
                Location h = data.getLocation("home." + p.getUniqueId());
                if (h == null) msg(p, "Use /sethome first."); else p.teleport(h);
            }
            case "shop" -> openShop(p);
            case "sell" -> sell(p);
            case "ah" -> {
                if (a.length == 2 && a[0].equals("sell")) list(p, a[1]); else openAuction(p);
            }
            case "bounty" -> bounty(p, a);
            default -> { }
        }
        return true;
    }

    private void rtp(Player p) {
        long now = System.currentTimeMillis();
        if (rtpWait.getOrDefault(p.getUniqueId(), 0L) > now) { msg(p, "Wait before using /rtp again."); return; }
        rtpWait.put(p.getUniqueId(), now + 30_000);
        World w = p.getWorld();
        int x = ThreadLocalRandom.current().nextInt(-2500, 2500);
        int z = ThreadLocalRandom.current().nextInt(-2500, 2500);
        msg(p, "Searching...");
        w.getChunkAtAsync(x >> 4, z >> 4).thenAccept(chunk -> Bukkit.getScheduler().runTask(this, () -> {
            if (!p.isOnline() || p.getWorld() != w || combat.containsKey(p.getUniqueId())) return;
            Block top = w.getHighestBlockAt(x, z);
            if (!top.getType().isSolid()) { rtpWait.remove(p.getUniqueId()); msg(p, "Bad spot, try /rtp again."); return; }
            p.teleport(top.getLocation().add(0.5, 1, 0.5));
        }));
    }

    private static ItemStack icon(ItemStack base, String... lines) {
        ItemStack item = base.clone();
        ItemMeta meta = item.getItemMeta();
        meta.lore(Arrays.stream(lines).map(x -> (Component) Component.text(x, NamedTextColor.YELLOW)).toList());
        item.setItemMeta(meta);
        return item;
    }

    private void openShop(Player p) {
        Menu m = new Menu(false, "Shop");
        for (int i = 0; i < SHOP.size(); i++) {
            Ware w = SHOP.get(i);
            m.inv.setItem(i, icon(new ItemStack(w.type(), w.amount()), "Buy: " + w.buy() + "$", "Sell: " + w.sell() + "$"));
        }
        p.openInventory(m.inv);
    }

    private void sell(Player p) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        for (Ware w : SHOP) {
            // only plain items, so enchanted or renamed ones are never sold by accident
            if (!hand.isSimilar(new ItemStack(w.type()))) continue;
            int packs = hand.getAmount() / w.amount();
            if (packs == 0) { msg(p, "You need at least " + w.amount()); return; }
            hand.setAmount(hand.getAmount() - packs * w.amount());
            core.addMoney(p.getName(), packs * w.sell());
            msg(p, "Sold for " + packs * w.sell() + "$");
            return;
        }
        msg(p, "The shop does not buy that.");
    }

    private void list(Player p, String priceText) {
        long price;
        try { price = Long.parseLong(priceText); } catch (NumberFormatException e) { msg(p, "/ah sell <price>"); return; }
        ItemStack hand = p.getInventory().getItemInMainHand();
        var section = data.getConfigurationSection("ah");
        int total = 0, mine = 0;
        if (section != null) for (String id : section.getKeys(false)) {
            total++;
            if (p.getName().equals(data.getString("ah." + id + ".seller"))) mine++;
        }
        if (price <= 0 || price > 1_000_000_000L || hand.getType().isAir() || mine >= 5 || total >= 54) {
            msg(p, "Cannot list that (max 5 per player).");
            return;
        }
        String id = UUID.randomUUID().toString();
        data.set("ah." + id + ".seller", p.getName());
        data.set("ah." + id + ".price", price);
        data.set("ah." + id + ".item", hand.clone());
        p.getInventory().setItemInMainHand(null);
        save();
        msg(p, "Listed for " + price + "$");
    }

    private void openAuction(Player p) {
        Menu m = new Menu(true, "Auction House");
        var section = data.getConfigurationSection("ah");
        if (section != null) for (String id : section.getKeys(false)) {
            if (m.ids.size() >= 54) break;
            m.inv.setItem(m.ids.size(), icon(data.getItemStack("ah." + id + ".item"),
                    "Price: " + data.getLong("ah." + id + ".price") + "$",
                    "Seller: " + data.getString("ah." + id + ".seller")));
            m.ids.add(id);
        }
        p.openInventory(m.inv);
    }

    @EventHandler public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    @EventHandler public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu m)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != m.inv || !inSmp(p)) return;
        int slot = e.getSlot();
        boolean space = p.getInventory().firstEmpty() != -1;
        if (!m.auction) {
            if (slot >= SHOP.size()) return;
            Ware w = SHOP.get(slot);
            if (!space || !core.takeMoney(p.getName(), w.buy())) { msg(p, "No money or no space."); return; }
            p.getInventory().addItem(new ItemStack(w.type(), w.amount()));
            return;
        }
        if (slot >= m.ids.size()) return;
        String path = "ah." + m.ids.get(slot);
        ItemStack item = data.getItemStack(path + ".item");
        String seller = data.getString(path + ".seller");
        if (item == null || seller == null) { msg(p, "Already sold."); return; }
        long price = data.getLong(path + ".price");
        boolean own = seller.equals(p.getName());
        if (!space || (!own && !core.takeMoney(p.getName(), price))) { msg(p, "No money or no space."); return; }
        data.set(path, null);
        save();
        if (!own) core.addMoney(seller, price);
        p.getInventory().addItem(item);
        p.closeInventory();
        msg(p, own ? "Listing cancelled." : "Bought!");
    }

    private void bounty(Player p, String[] a) {
        Player t = a.length == 2 ? Bukkit.getPlayerExact(a[0]) : null;
        long amount = 0;
        try { if (a.length == 2) amount = Long.parseLong(a[1]); } catch (NumberFormatException ignored) { }
        if (t == null || t == p || !core.takeMoney(p.getName(), amount)) { msg(p, "/bounty <player> <amount>"); return; }
        String key = "bounty." + t.getName().toLowerCase(Locale.ROOT);
        data.set(key, data.getLong(key) + amount);
        save();
        Bukkit.broadcast(Component.text("Bounty on " + t.getName() + ": " + data.getLong(key) + "$", NamedTextColor.GOLD));
    }

    @EventHandler public void onDeath(PlayerDeathEvent e) {
        Player dead = e.getEntity(), killer = dead.getKiller();
        if (!inSmp(dead)) return;
        combat.remove(dead.getUniqueId());
        dead.removeMetadata("combat", this);
        String key = "bounty." + dead.getName().toLowerCase(Locale.ROOT);
        long reward = data.getLong(key);
        if (killer == null || killer == dead || reward == 0) return;
        data.set(key, null);
        save();
        core.addMoney(killer.getName(), reward);
        msg(killer, "Bounty collected: " + reward + "$");
    }

    @EventHandler public void onRespawn(PlayerRespawnEvent e) {
        if (!inSmp(e.getPlayer())) return;
        Location h = data.getLocation("home." + e.getPlayer().getUniqueId());
        e.setRespawnLocation(h != null ? h : Bukkit.getWorld("smp").getSpawnLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        Object d = e.getDamager();
        if (d instanceof Projectile pr) d = pr.getShooter();
        if (!(e.getEntity() instanceof Player v) || !(d instanceof Player at) || v == at || !inSmp(v)) return;
        for (Player x : List.of(v, at)) {
            combat.put(x.getUniqueId(), System.currentTimeMillis() + 15_000);
            x.setMetadata("combat", new FixedMetadataValue(this, true));
        }
    }

    @EventHandler public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        if (combat.containsKey(p.getUniqueId())) p.setHealth(0); // combat log
        combat.remove(p.getUniqueId());
        p.removeMetadata("combat", this);
        if (inSmp(p) && !p.isDead()) { data.set("last." + p.getUniqueId(), p.getLocation()); save(); }
    }

    @EventHandler(ignoreCancelled = true) public void onLeave(PlayerTeleportEvent e) {
        if (e.getFrom().getWorld().getName().equals("smp") && !e.getTo().getWorld().getName().equals("smp")) {
            data.set("last." + e.getPlayer().getUniqueId(), e.getFrom());
            save();
        }
    }
}
