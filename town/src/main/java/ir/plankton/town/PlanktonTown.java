package ir.plankton.town;

import ir.plankton.core.PlanktonCore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.*;

public final class PlanktonTown extends JavaPlugin implements Listener {
    private enum Rule {
        LIGHT("Stay in the light", "In this town, the dark is hungry."),
        GROUND("Keep off the ground", "In this town, the grass remembers your feet."),
        TOGETHER("Stay together", "In this town, nobody who walks alone comes back."),
        MUSIC("Move only with music", "In this town, when the music stops, so do you.");
        final String name, story;
        Rule(String name, String story) { this.name = name; this.story = story; }
    }
    private enum State { WAITING, STORY, PLAY }

    private final Set<UUID> queue = new LinkedHashSet<>(), alive = new HashSet<>(), hunters = new HashSet<>();
    private final Map<UUID, Integer> danger = new HashMap<>();
    private final Map<UUID, Location> lastSpot = new HashMap<>();
    private PlanktonCore core;
    private World world;
    private State state = State.WAITING;
    private Rule rule;
    private int time = 15, tick;
    private boolean music = true;

    @Override public void onEnable() {
        core = (PlanktonCore) Bukkit.getPluginManager().getPlugin("PlanktonCore");
        world = new WorldCreator("town").type(WorldType.FLAT).generateStructures(false).createWorld();
        world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
        world.setGameRule(GameRule.DO_MOB_SPAWNING, false);
        world.setTime(18000);
        build();
        getServer().getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, this::step, 10L, 10L); // twice a second
        board("-", 0);
    }

    private void build() {
        int y = world.getHighestBlockYAt(0, 0);
        if (world.getBlockAt(0, y, 0).getType() == Material.SMOOTH_STONE) return;
        for (int x = -24; x <= 24; x++)
            for (int z = -24; z <= 24; z++) {
                if (Math.abs(x) == 24 || Math.abs(z) == 24)
                    for (int h = 1; h <= 8; h++) world.getBlockAt(x, y + h, z).setType(Material.BARRIER);
                else if (Math.abs(x) <= 1 || Math.abs(z) <= 1) world.getBlockAt(x, y, z).setType(Material.STONE_BRICKS);
            }
        for (int[] h : new int[][]{{-14, -14}, {10, -14}, {-14, 10}, {10, 10}}) {
            for (int dx = 0; dx < 5; dx++)
                for (int dz = 0; dz < 5; dz++) {
                    world.getBlockAt(h[0] + dx, y + 3, h[1] + dz).setType(Material.OAK_PLANKS);
                    if ((dx == 0 || dx == 4) && (dz == 0 || dz == 4))
                        for (int k = 1; k < 3; k++) world.getBlockAt(h[0] + dx, y + k, h[1] + dz).setType(Material.OAK_LOG);
                }
            world.getBlockAt(h[0] + 2, y + 3, h[1] + 2).setType(Material.GLOWSTONE);
            // steps up to the roof
            world.getBlockAt(h[0] - 2, y + 1, h[1]).setType(Material.OAK_PLANKS);
            world.getBlockAt(h[0] - 1, y + 2, h[1]).setType(Material.OAK_PLANKS);
        }
        for (int v = -18; v <= 18; v += 9) {
            world.getBlockAt(v, y + 1, 3).setType(Material.SEA_LANTERN);
            world.getBlockAt(3, y + 1, v).setType(Material.SEA_LANTERN);
        }
        world.getBlockAt(0, y, 0).setType(Material.SMOOTH_STONE);
        world.setSpawnLocation(0, y + 1, 0);
    }

    private List<Player> online(Set<UUID> ids) {
        return ids.stream().map(Bukkit::getPlayer).filter(Objects::nonNull).toList();
    }

    private void board(String ruleName, int seconds) {
        core.placeholders.put("rule", ruleName);
        core.placeholders.put("alive", String.valueOf(alive.size()));
        core.placeholders.put("time", seconds + "s");
    }

    private void tell(String title, String sub) {
        for (Player p : online(queue)) {
            p.showTitle(Title.title(Component.text(title, NamedTextColor.GOLD), Component.text(sub, NamedTextColor.WHITE)));
            p.sendMessage(Component.text("[Narrator] " + title + " " + sub, NamedTextColor.GRAY));
            p.playSound(p.getLocation(), Sound.BLOCK_BELL_USE, 1f, 0.6f);
        }
    }

    private void step() {
        boolean second = ++tick % 2 == 0;
        if (state == State.WAITING) {
            if (queue.size() < 2) { time = 15; if (second) board("Waiting", 0); return; }
            if (!second) return;
            board("Starting", time);
            for (Player p : online(queue)) p.sendActionBar(Component.text("Round in " + time + "s", NamedTextColor.GREEN));
            if (--time > 0) return;
            rule = Rule.values()[new Random().nextInt(Rule.values().length)];
            state = State.STORY;
            time = 8;
            alive.addAll(queue);
            for (Player p : online(queue)) p.teleport(world.getSpawnLocation().add(0.5, 0, 0.5));
            tell(rule.story, rule.name);
        } else if (state == State.STORY) {
            if (!second || --time > 0) return;
            state = State.PLAY;
            time = 90;
            music = true;
            lastSpot.clear();
            tell("Go!", rule.name);
        } else {
            play(second);
        }
    }

    private void play(boolean second) {
        boolean changed = false;
        if (second) {
            time--;
            if (rule == Rule.MUSIC && time % 6 == 0) {
                music = !music;
                lastSpot.clear();
            }
        }
        for (Player p : online(alive)) {
            boolean bad = switch (rule) {
                case LIGHT -> p.getLocation().getBlock().getLightFromBlocks() < 8;
                case GROUND -> p.getLocation().getY() < world.getSpawnLocation().getY() + 0.5;
                case TOGETHER -> online(alive).stream()
                        .noneMatch(o -> o != p && o.getLocation().distanceSquared(p.getLocation()) < 36);
                case MUSIC -> {
                    Location before = lastSpot.put(p.getUniqueId(), p.getLocation());
                    yield !music && before != null && before.distanceSquared(p.getLocation()) > 0.04;
                }
            };
            if (rule == Rule.MUSIC && music) p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, 1.2f);
            // 8 half-seconds of danger means caught, moving in silence counts triple
            int level = Math.max(0, danger.getOrDefault(p.getUniqueId(), 0) + (bad ? (rule == Rule.MUSIC ? 3 : 1) : -1));
            danger.put(p.getUniqueId(), level);
            String bar = "■".repeat(Math.min(8, level)) + "□".repeat(Math.max(0, 8 - level));
            p.sendActionBar(Component.text((rule == Rule.MUSIC ? (music ? "♪ MOVE " : "✋ FREEZE ") : "Danger ") + bar,
                    bad ? NamedTextColor.RED : NamedTextColor.GREEN));
            if (level >= 8) { caught(p); changed = true; }
        }
        board(rule.name, time);
        if (changed || alive.isEmpty() || time <= 0) checkEnd();
    }

    private void caught(Player p) {
        if (!alive.remove(p.getUniqueId())) return;
        hunters.add(p.getUniqueId());
        p.getInventory().setHelmet(new ItemStack(Material.CARVED_PUMPKIN));
        p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, PotionEffect.INFINITE_DURATION, 0));
        p.sendMessage(Component.text("You were caught! Hit the others to catch them.", NamedTextColor.RED));
    }

    private void checkEnd() {
        if (state != State.PLAY || (time > 0 && !alive.isEmpty() && queue.size() > 1)) return;
        for (Player p : online(alive)) core.addCoins(p.getName(), 25);
        for (Player p : online(hunters)) core.addCoins(p.getName(), alive.isEmpty() ? 10 : 2);
        tell(alive.isEmpty() ? "The town wins." : "Dawn has come.", alive.size() + " survived");
        online(queue).forEach(this::reset);
        Location back = Bukkit.getWorld("lobby_town").getSpawnLocation();
        for (Player p : online(queue)) if (p.getWorld().equals(world)) p.teleport(back);
        alive.clear();
        hunters.clear();
        danger.clear();
        state = State.WAITING;
        time = 15;
    }

    private void reset(Player p) {
        p.getInventory().setHelmet(null);
        p.removePotionEffect(PotionEffectType.GLOWING);
    }

    private void leave(Player p) {
        if (!queue.remove(p.getUniqueId())) return;
        alive.remove(p.getUniqueId());
        hunters.remove(p.getUniqueId());
        danger.remove(p.getUniqueId());
        reset(p);
        if (state != State.WAITING && queue.size() < 2) { if (state == State.STORY) alive.clear(); time = 0; state = State.PLAY; rule = rule == null ? Rule.LIGHT : rule; checkEnd(); }
    }

    @Override public boolean onCommand(CommandSender s, Command c, String l, String[] a) {
        if (!(s instanceof Player p) || a.length != 1) return false;
        if (a[0].equals("leave")) { leave(p); p.performCommand("lobby"); return true; }
        if (!p.getWorld().getName().startsWith("town") && !p.getWorld().getName().equals("lobby_town")) {
            if (p.hasMetadata("combat")) return true;
            p.teleport(Bukkit.getWorld("lobby_town").getSpawnLocation());
        }
        if (queue.add(p.getUniqueId())) p.sendMessage(Component.text("Joined. Waiting for the round.", NamedTextColor.GREEN));
        return true;
    }

    @EventHandler public void onWorld(PlayerChangedWorldEvent e) {
        String now = e.getPlayer().getWorld().getName();
        if (!now.equals("town") && !now.equals("lobby_town")) leave(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST) public void onQuit(PlayerQuitEvent e) { leave(e.getPlayer()); }

    @EventHandler public void onDamage(EntityDamageEvent e) {
        if (!e.getEntity().getWorld().equals(world)) return;
        e.setCancelled(true);
        if (state == State.PLAY && e instanceof EntityDamageByEntityEvent hit
                && hit.getDamager() instanceof Player h && e.getEntity() instanceof Player v
                && hunters.contains(h.getUniqueId()) && alive.contains(v.getUniqueId())) {
            caught(v);
            checkEnd();
        }
    }

    @EventHandler public void onFood(FoodLevelChangeEvent e) {
        if (e.getEntity().getWorld().equals(world)) e.setCancelled(true);
    }
}
