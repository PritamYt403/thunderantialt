package io.github.pritamgaming.thunderantialt;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.*;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

public final class ThunderAntiAltPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private Database database;
    private VpnChecker vpnChecker;
    private FileConfiguration messages;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    @Override public void onEnable() {
        saveDefaultConfig();
        saveResource("messages.yml", false);
        messages = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(new File(getDataFolder(), "messages.yml"));
        try {
            database = new Database(this);
            vpnChecker = new VpnChecker(this);
            database.open();
            if (getConfig().getBoolean("storage.backup-on-start", true)) database.backup();
        } catch (Exception ex) {
            getLogger().severe("Could not initialize SQLite: " + ex.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        Objects.requireNonNull(getCommand("taantialt")).setExecutor(this);
        Objects.requireNonNull(getCommand("taantialt")).setTabCompleter(this);
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("ThunderAntiAlt enabled. Offline-mode identity checks require trusted authentication/admin linking.");
    }

    @Override public void onDisable() {
        if (database != null) database.close();
    }

    private String msg(String key) {
        String prefix = messages.getString("prefix", "&8[&5ThunderAntiAlt&8] &r");
        return ChatColor.translateAlternateColorCodes('&', prefix + messages.getString("messages." + key, "&cMissing message: " + key));
    }
    private void send(CommandSender sender, String key) { sender.sendMessage(msg(key)); }
    private void send(CommandSender sender, String key, Map<String, String> replacements) {
        String value = msg(key);
        for (Map.Entry<String, String> entry : replacements.entrySet()) value = value.replace(entry.getKey(), entry.getValue());
        sender.sendMessage(value);
    }
    private boolean admin(CommandSender sender) {
        if (sender.hasPermission(getConfig().getString("permissions.admin", "thunderantialt.admin"))) return true;
        send(sender, "no-permission"); return false;
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGH)
    public void onAsyncPreLogin(AsyncPlayerPreLoginEvent event) {
        if (!getConfig().getBoolean("vpn-protection.enabled", true)) return;
        String ip = event.getAddress() == null ? "" : event.getAddress().getHostAddress();
        if (ip.isBlank()) return;

        if (getConfig().getStringList("vpn-protection.whitelisted-ips").contains(ip)
                || getConfig().getStringList("vpn-protection.whitelisted-uuids").contains(event.getUniqueId().toString())) {
            return;
        }

        try {
            VpnChecker.Result result = vpnChecker.check(ip);
            if (result.blocked()) {
                event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                        msg("vpn-blocked").replace("%type%", result.type()));
            }
        } catch (Exception ex) {
            getLogger().warning("VPN reputation lookup failed: " + ex.getMessage());
            if (getConfig().getString("vpn-protection.fail-mode", "DENY").equalsIgnoreCase("DENY")) {
                event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, msg("vpn-check-failed"));
            }
        }
    }

    @EventHandler
    public void onLogin(PlayerLoginEvent event) {
        if (!getConfig().getBoolean("authentication.require-bloodmoon-police", true)) return;
        Plugin auth = Bukkit.getPluginManager().getPlugin("BloodMoonPolice");
        if (auth == null || !auth.isEnabled()) {
            event.disallow(PlayerLoginEvent.Result.KICK_OTHER, msg("auth-plugin-required"));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        final int[] ticks = {0};
        Bukkit.getScheduler().runTaskTimer(this, task -> {
            if (!player.isOnline()) { task.cancel(); return; }
            ticks[0]++;
            if (isBloodMoonAuthenticated(uuid)) {
                task.cancel();
                try {
                    Database.Account account = database.registerFirstSeen(uuid, player.getName());
                    Database.Owner owner = database.owner(account.ownerId());
                    if (owner == null) {
                        player.kickPlayer(msg("storage-error"));
                        return;
                    }
                    if (isMainBanned(owner)) {
                        player.kickPlayer(msg("linked-main-banned"));
                        return;
                    }
                    List<Database.Account> linked = database.accounts(owner.id());
                    int slot = -1;
                    for (int i = 0; i < linked.size(); i++) {
                        if (linked.get(i).uuid().equals(uuid)) { slot = i; break; }
                    }
                    if (slot >= owner.limit()) {
                        player.kickPlayer(msg("limit-reached")
                                .replace("%limit%", String.valueOf(owner.limit()))
                                .replace("%count%", String.valueOf(linked.size())));
                    }
                } catch (SQLException ex) {
                    getLogger().severe("Post-auth account check failed: " + ex.getMessage());
                    player.kickPlayer(msg("storage-error"));
                }
                return;
            }
            if (ticks[0] >= 60 * 20) {
                task.cancel();
                if (player.isOnline()) player.kickPlayer(msg("authentication-timeout"));
            }
        }, 1L, 1L);
    }

    private boolean isBloodMoonAuthenticated(UUID uuid) {
        Plugin auth = Bukkit.getPluginManager().getPlugin("BloodMoonPolice");
        if (auth == null || !auth.isEnabled()) return false;
        try {
            Object manager = auth.getClass().getMethod("getAuthManager").invoke(auth);
            Object result = manager.getClass().getMethod("isAuthenticated", UUID.class).invoke(manager, uuid);
            return Boolean.TRUE.equals(result);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            getLogger().warning("Could not read BloodMoonPolice authentication state: " + ex.getMessage());
            return false;
        }
    }

    private boolean isMainBanned(Database.Owner owner) {
        if (Bukkit.getBanList(org.bukkit.BanList.Type.NAME).isBanned(owner.mainName())) return true;
        return false;
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) { send(sender, "usage"); return true; }
        if (args[0].equalsIgnoreCase("reload")) {
            if (!admin(sender)) return true;
            reloadConfig();
            messages = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(new File(getDataFolder(), "messages.yml"));
            send(sender, "reloaded"); return true;
        }
        if (args[0].equalsIgnoreCase("list")) {
            if (!admin(sender)) return true;
            if (args.length != 2) { send(sender, "usage-list"); return true; }
            try {
                Database.Owner owner = database.findOwner(args[1]);
                if (owner == null) { send(sender, "player-not-found"); return true; }
                List<Database.Account> accounts = database.accounts(owner.id());
                sender.sendMessage(msg("list-header").replace("%player%", owner.mainName()));
                sender.sendMessage(color("&7Main ID: &f" + owner.id()));
                sender.sendMessage(color("&7First joined: &f" + DATE.format(Instant.ofEpochMilli(owner.firstSeen()))));
                sender.sendMessage(color("&7Account limit: &f" + owner.limit() + " &8| &7Total: &f" + accounts.size()));
                for (Database.Account a : accounts) sender.sendMessage(color("&8- &f" + a.name() + " &7(" + a.uuid() + ")"));
            } catch (SQLException ex) { send(sender, "storage-error"); getLogger().warning(ex.getMessage()); }
            return true;
        }
        if (args[0].equalsIgnoreCase("limit")) {
            if (!admin(sender)) return true;
            if (args.length != 4 || !args[1].equalsIgnoreCase("set")) { send(sender, "usage-limit"); return true; }
            try {
                int limit = Integer.parseInt(args[3]);
                if (limit < 1 || limit > 100) { send(sender, "invalid-limit"); return true; }
                Database.Owner owner = database.findOwner(args[2]);
                if (owner == null) { send(sender, "player-not-found"); return true; }
                database.setLimit(owner.id(), limit);
                send(sender, "limit-updated", Map.of("%player%", owner.mainName(), "%limit%", String.valueOf(limit)));
            } catch (NumberFormatException ex) { send(sender, "invalid-number"); }
              catch (SQLException ex) { send(sender, "storage-error"); getLogger().warning(ex.getMessage()); }
            return true;
        }
        if (args[0].equalsIgnoreCase("link")) {
            if (!admin(sender)) return true;
            if (args.length != 3) { send(sender, "usage-link"); return true; }
            try {
                Database.Owner main = database.findOwner(args[1]);
                Database.Owner alt = database.findOwner(args[2]);
                if (main == null || alt == null) { send(sender, "player-not-found"); return true; }
                database.link(main.id(), alt.id());
                send(sender, "linked", Map.of("%alt%", alt.mainName(), "%main%", main.mainName()));
            } catch (SQLException ex) { send(sender, "storage-error"); getLogger().warning(ex.getMessage()); }
            return true;
        }
        if (args[0].equalsIgnoreCase("unlink")) {
            if (!admin(sender)) return true;
            if (args.length != 2) { send(sender, "usage-unlink"); return true; }
            try {
                Database.Owner owner = database.findOwner(args[1]);
                if (owner == null) { send(sender, "player-not-found"); return true; }
                database.unlink(owner.id());
                send(sender, "unlinked", Map.of("%player%", owner.mainName()));
            } catch (SQLException ex) { send(sender, "storage-error"); getLogger().warning(ex.getMessage()); }
            return true;
        }
        send(sender, "usage"); return true;
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(getConfig().getString("permissions.admin", "thunderantialt.admin"))) return Collections.emptyList();
        if (args.length == 1) return Arrays.asList("reload", "list", "limit", "link", "unlink").stream().filter(s -> s.startsWith(args[0].toLowerCase())).collect(Collectors.toList());
        if (args.length == 2 && (args[0].equalsIgnoreCase("list") || args[0].equalsIgnoreCase("unlink"))) return onlineNames(args[1]);
        if (args.length == 2 && args[0].equalsIgnoreCase("limit")) return List.of("set");
        if (args.length == 3 && (args[0].equalsIgnoreCase("limit") || args[0].equalsIgnoreCase("link"))) return onlineNames(args[2]);
        if (args.length == 4 && args[0].equalsIgnoreCase("limit")) return List.of("1", "2", "3", "5", "10");
        return Collections.emptyList();
    }
    private List<String> onlineNames(String prefix) { return Bukkit.getOnlinePlayers().stream().map(Player::getName).filter(n -> n.toLowerCase().startsWith(prefix.toLowerCase())).toList(); }
    private String color(String text) { return ChatColor.translateAlternateColorCodes('&', text); }
}
