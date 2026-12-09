package net.arcane.board;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import io.papermc.paper.scoreboard.numbers.NumberFormat;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class ArcaneBoard extends JavaPlugin implements Listener {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private final Set<UUID> disabled = new HashSet<>();
    private final Map<UUID, Long> shards = new HashMap<>();
    private File shardFile;
    private Statistic playStat;
    private boolean papi;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        playStat = resolveStat("PLAY_TIME", "PLAY_ONE_MINUTE");
        papi = Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null;
        loadShards();
        Bukkit.getPluginManager().registerEvents(this, this);
        startTask();
        for (Player p : Bukkit.getOnlinePlayers()) create(p);
    }

    @Override
    public void onDisable() {
        saveShards();
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        }
        boards.clear();
    }

    private Statistic resolveStat(String... names) {
        for (String n : names) {
            try { return Statistic.valueOf(n); } catch (IllegalArgumentException ignored) { }
        }
        return null;
    }

    private void startTask() {
        long ticks = Math.max(5, getConfig().getLong("update-ticks", 20));
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!disabled.contains(p.getUniqueId())) update(p);
            }
        }, ticks, ticks);
    }

    // ---------- events ----------
    @EventHandler
    public void onJoin(PlayerJoinEvent e) { create(e.getPlayer()); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { boards.remove(e.getPlayer().getUniqueId()); }

    // ---------- board ----------
    private void create(Player p) {
        if (disabled.contains(p.getUniqueId())) return;
        Scoreboard sb = Bukkit.getScoreboardManager().getNewScoreboard();
        Component title = MM.deserialize(getConfig().getString("title", "<bold>ARCANE"));
        Objective obj = sb.registerNewObjective("arcane", Criteria.DUMMY, title);
        obj.setDisplaySlot(DisplaySlot.SIDEBAR);
        obj.numberFormat(NumberFormat.blank()); // hide red score numbers

        List<String> lines = getConfig().getStringList("lines");
        int size = Math.min(lines.size(), 15);
        for (int i = 0; i < size; i++) {
            String entry = "\u00A7" + Integer.toHexString(i) + "\u00A7r"; // unique invisible entry
            Team t = sb.registerNewTeam("line" + i);
            t.addEntry(entry);
            obj.getScore(entry).setScore(size - i);
        }
        boards.put(p.getUniqueId(), sb);
        p.setScoreboard(sb);
        update(p);
    }

    private void update(Player p) {
        Scoreboard sb = boards.get(p.getUniqueId());
        if (sb == null) { create(p); return; }
        List<String> lines = getConfig().getStringList("lines");
        int size = Math.min(lines.size(), 15);
        TagResolver res = resolver(p);
        for (int i = 0; i < size; i++) {
            Team t = sb.getTeam("line" + i);
            if (t == null) continue;
            String raw = lines.get(i);
            t.prefix(raw.isEmpty() ? Component.empty()
                    : MM.deserialize(raw, res).decoration(TextDecoration.ITALIC, false));
        }
    }

    private TagResolver resolver(Player p) {
        int max = getConfig().getInt("max-players-override", -1);
        if (max < 0) max = Bukkit.getMaxPlayers();
        return TagResolver.resolver(
                Placeholder.component("rank", rank(p)),
                Placeholder.unparsed("player", p.getName()),
                Placeholder.unparsed("bal", String.format(Locale.US, "%,.2f", balance(p))),
                Placeholder.unparsed("kills", String.valueOf(stat(p, Statistic.PLAYER_KILLS))),
                Placeholder.unparsed("deaths", String.valueOf(stat(p, Statistic.DEATHS))),
                Placeholder.unparsed("shards", shardsText(p)),
                Placeholder.unparsed("playtime", playtime(p)),
                Placeholder.unparsed("online", String.valueOf(Bukkit.getOnlinePlayers().size())),
                Placeholder.unparsed("max", String.valueOf(max)),
                Placeholder.unparsed("ping", String.valueOf(p.getPing()))
        );
    }

    // ---------- data providers ----------
    private Component rank(Player p) {
        String ph = getConfig().getString("rank-placeholder", "");
        if (!ph.isEmpty() && papi) {
            String out = papi(p, ph).replace('&', '\u00A7');
            if (!out.isBlank()) return LegacyComponentSerializer.legacySection().deserialize(out);
        }
        ConfigurationSection ranks = getConfig().getConfigurationSection("ranks");
        if (ranks != null) {
            for (String key : ranks.getKeys(false)) {
                if (p.hasPermission("arcane.rank." + key)) return MM.deserialize(ranks.getString(key, key));
            }
        }
        return MM.deserialize(getConfig().getString("default-rank", "<gray>Member"));
    }

    @SuppressWarnings("unchecked")
    private double balance(Player p) {
        try {
            Class<Object> eco = (Class<Object>) Class.forName("net.milkbowl.vault.economy.Economy");
            RegisteredServiceProvider<Object> rsp = getServer().getServicesManager().getRegistration(eco);
            if (rsp == null) return 0;
            Object provider = rsp.getProvider();
            return (Double) eco.getMethod("getBalance", OfflinePlayer.class).invoke(provider, p);
        } catch (Throwable t) {
            return 0;
        }
    }

    private int stat(Player p, Statistic s) {
        try { return p.getStatistic(s); } catch (Throwable t) { return 0; }
    }

    private String playtime(Player p) {
        if (playStat == null) return "0m";
        long seconds = stat(p, playStat) / 20L;
        long d = seconds / 86400, h = (seconds % 86400) / 3600, m = (seconds % 3600) / 60;
        if (d > 0) return d + "d " + h + "h";
        if (h > 0) return h + "h " + m + "m";
        return m + "m";
    }

    private String shardsText(Player p) {
        String ph = getConfig().getString("shards-placeholder", "");
        if (!ph.isEmpty() && papi) return papi(p, ph);
        return String.format(Locale.US, "%,d", shards.getOrDefault(p.getUniqueId(), 0L));
    }

    private String papi(Player p, String s) {
        try {
            Class<?> c = Class.forName("me.clip.placeholderapi.PlaceholderAPI");
            return (String) c.getMethod("setPlaceholders", Player.class, String.class).invoke(null, p, s);
        } catch (Throwable t) {
            return s;
        }
    }

    // ---------- shards storage ----------
    private void loadShards() {
        shardFile = new File(getDataFolder(), "shards.yml");
        shards.clear();
        if (!shardFile.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(shardFile);
        for (String k : y.getKeys(false)) {
            try { shards.put(UUID.fromString(k), y.getLong(k)); } catch (IllegalArgumentException ignored) { }
        }
    }

    private void saveShards() {
        YamlConfiguration y = new YamlConfiguration();
        shards.forEach((u, v) -> y.set(u.toString(), v));
        try { y.save(shardFile); } catch (IOException e) { getLogger().warning("Could not save shards.yml: " + e.getMessage()); }
    }

    /** Public API for other plugins. */
    public long getShards(UUID u) { return shards.getOrDefault(u, 0L); }
    public void setShards(UUID u, long amount) { shards.put(u, Math.max(0, amount)); saveShards(); }

    // ---------- commands ----------
    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (cmd.getName().equalsIgnoreCase("arcaneboard")) {
            if (a.length == 1 && a[0].equalsIgnoreCase("reload") && s.hasPermission("arcane.admin")) {
                reloadConfig();
                Bukkit.getScheduler().cancelTasks(this);
                startTask();
                boards.clear();
                for (Player p : Bukkit.getOnlinePlayers()) create(p);
                s.sendMessage(Component.text("ArcaneBoard reloaded.", NamedTextColor.LIGHT_PURPLE));
            } else if (a.length == 1 && a[0].equalsIgnoreCase("toggle") && s instanceof Player p) {
                if (disabled.remove(p.getUniqueId())) create(p);
                else {
                    disabled.add(p.getUniqueId());
                    boards.remove(p.getUniqueId());
                    p.setScoreboard(Bukkit.getScoreboardManager().getNewScoreboard());
                }
            } else {
                s.sendMessage(Component.text("/arcaneboard <reload|toggle>", NamedTextColor.GRAY));
            }
            return true;
        }

        // /shards
        if (a.length == 0) {
            if (s instanceof Player p) s.sendMessage(Component.text("Shards: " + getShards(p.getUniqueId()), NamedTextColor.AQUA));
            return true;
        }
        if (!s.hasPermission("arcane.admin") || a.length != 3) {
            s.sendMessage(Component.text("/shards <give|take|set> <player> <amount>", NamedTextColor.GRAY));
            return true;
        }
        OfflinePlayer t = Bukkit.getOfflinePlayer(a[1]);
        long amt;
        try { amt = Long.parseLong(a[2]); } catch (NumberFormatException e) {
            s.sendMessage(Component.text("Invalid amount.", NamedTextColor.RED));
            return true;
        }
        long cur = getShards(t.getUniqueId());
        switch (a[0].toLowerCase()) {
            case "give" -> setShards(t.getUniqueId(), cur + amt);
            case "take" -> setShards(t.getUniqueId(), cur - amt);
            case "set" -> setShards(t.getUniqueId(), amt);
            default -> { s.sendMessage(Component.text("Unknown action.", NamedTextColor.RED)); return true; }
        }
        s.sendMessage(Component.text(a[1] + " now has " + getShards(t.getUniqueId()) + " shards.", NamedTextColor.AQUA));
        return true;
    }
}
