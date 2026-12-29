package ir.plankton.core;

import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Statistic;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.*;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class PlanktonCore extends JavaPlugin implements Listener {
    enum Rank {
        BUBBLE("&7Bubble", "7"), SHRIMP("&dShrimp", "6"), DOLPHIN("&bDolphin", "5"),
        SHARK("&9Shark", "4"), LEVIATHAN("&5Leviathan", "3"), STAFF("&aStaff", "2"), OWNER("&cOwner", "1");
        final String label, order;
        Rank(String label, String order) { this.label = label; this.order = order; }
    }

    private final Map<String, Rank> ranks = new ConcurrentHashMap<>();
    private final Map<String, Long> money = new HashMap<>();
    private final Map<String, Long> coins = new HashMap<>();
    /** extra scoreboard placeholders set by other plugins, e.g. rule, alive, time */
    public final Map<String, String> placeholders = new ConcurrentHashMap<>();
    private File file;

    public long money(String name) { return money.getOrDefault(key(name), 0L); }
    public void addMoney(String name, long amount) { money.merge(key(name), amount, Long::sum); save(); }
    public boolean takeMoney(String name, long amount) {
        if (amount <= 0 || money(name) < amount) return false;
        addMoney(name, -amount);
        return true;
    }
    public void addCoins(String name, long amount) {
        coins.merge(key(name), amount, Long::sum);
        money.putIfAbsent(key(name), getConfig().getLong("start-money"));
        save();
    }

    @Override public void onEnable() {
        saveDefaultConfig();
        file = new File(getDataFolder(), "data.yml");
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        if (y.isConfigurationSection("players")) {
            for (String n : y.getConfigurationSection("players").getKeys(false)) {
                coins.put(n, y.getLong("players." + n + ".coins"));
                money.put(n, y.getLong("players." + n + ".money"));
                ranks.put(n, Rank.valueOf(y.getString("players." + n + ".rank", "BUBBLE")));
            }
        }
        getServer().getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, this::refresh, 20L, 20L);
    }

    @Override public void onDisable() { save(); }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        money.forEach((n, m) -> {
            y.set("players." + n + ".money", m);
            y.set("players." + n + ".coins", coins.getOrDefault(n, 0L));
            y.set("players." + n + ".rank", rank(n).name());
        });
        try { y.save(file); } catch (IOException e) { getLogger().severe("Save failed: " + e.getMessage()); }
    }

    private static String key(String name) { return name.toLowerCase(Locale.ROOT); }
    private Rank rank(String name) { return ranks.getOrDefault(key(name), Rank.BUBBLE); }
    private static Component color(String s) { return LegacyComponentSerializer.legacyAmpersand().deserialize(s); }

    @EventHandler public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        money.putIfAbsent(key(p.getName()), getConfig().getLong("start-money"));
        p.setScoreboard(Bukkit.getScoreboardManager().getNewScoreboard());
        e.joinMessage(color("&8[&a+&8] " + rank(p.getName()).label + " &f" + p.getName()));
        save();
    }

    @EventHandler public void onChat(AsyncChatEvent e) {
        String prefix = rank(e.getPlayer().getName()).label + " &f" + e.getPlayer().getName() + " &8» &r";
        e.renderer((source, displayName, message, viewer) -> color(prefix).append(message));
    }

    private void refresh() {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            Scoreboard board = viewer.getScoreboard();
            Objective old = board.getObjective("pk");
            if (old != null) old.unregister();
            Objective o = board.registerNewObjective("pk", Criteria.DUMMY, color("&a&lPlanktonCraft"));
            o.setDisplaySlot(DisplaySlot.SIDEBAR);
            o.numberFormat(NumberFormat.blank());

            List<String> lines = getConfig().getStringList("scoreboards." + viewer.getWorld().getName());
            if (lines.isEmpty()) lines = getConfig().getStringList("scoreboards.default");
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i)
                        .replace("{rank}", rank(viewer.getName()).label)
                        .replace("{money}", String.valueOf(money.getOrDefault(key(viewer.getName()), 0L)))
                        .replace("{online}", String.valueOf(Bukkit.getOnlinePlayers().size()))
                        .replace("{kills}", String.valueOf(viewer.getStatistic(Statistic.PLAYER_KILLS)))
                        .replace("{deaths}", String.valueOf(viewer.getStatistic(Statistic.DEATHS)));
                line = line.replace("{coins}", String.valueOf(coins.getOrDefault(key(viewer.getName()), 0L)));
                for (var x : placeholders.entrySet()) line = line.replace("{" + x.getKey() + "}", x.getValue());
                Score score = o.getScore("line" + i);
                score.setScore(lines.size() - i);
                score.customName(color(line));
            }

            // rank above the head and tab sorting
            for (Player target : Bukkit.getOnlinePlayers()) {
                Rank r = rank(target.getName());
                Team team = board.getTeam(r.order + r.name());
                if (team == null) {
                    team = board.registerNewTeam(r.order + r.name());
                    team.prefix(color(r.label + " "));
                }
                team.addEntry(target.getName());
            }

            viewer.playerListName(color(rank(viewer.getName()).label + " &f" + viewer.getName()));
            viewer.sendPlayerListHeaderAndFooter(color("&a&lPlanktonCraft\n"),
                    color("\n&7Online: &a" + Bukkit.getOnlinePlayers().size() + " &8| &7Ping: &a" + viewer.getPing() + "ms"));
        }
    }

    @Override public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (c.getName().equals("rank")) {
            if (a.length != 2) return false;
            try {
                ranks.put(key(a[0]), Rank.valueOf(a[1].toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ex) {
                s.sendMessage("Ranks: " + Arrays.toString(Rank.values()));
                return true;
            }
            money.putIfAbsent(key(a[0]), getConfig().getLong("start-money"));
            save();
            s.sendMessage(color("&aRank updated."));
            return true;
        }
        if (!(s instanceof Player p)) return true;
        String me = key(p.getName());
        if (c.getName().equals("balance")) {
            p.sendMessage(color("&aBalance: " + money.getOrDefault(me, 0L) + "$"));
            return true;
        }
        if (a.length != 2) return false;
        Player to = Bukkit.getPlayerExact(a[0]);
        long amount;
        try { amount = Long.parseLong(a[1]); } catch (NumberFormatException ex) { return false; }
        if (to == null || to == p || amount <= 0 || money.getOrDefault(me, 0L) < amount) {
            p.sendMessage(color("&cPayment failed."));
            return true;
        }
        money.merge(me, -amount, Long::sum);
        money.merge(key(to.getName()), amount, Long::sum);
        save();
        p.sendMessage(color("&aSent " + amount + "$ to " + to.getName()));
        to.sendMessage(color("&aYou got " + amount + "$ from " + p.getName()));
        return true;
    }
}
