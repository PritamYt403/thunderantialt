package io.github.pritamgaming.thunderantialt;

import org.bukkit.plugin.java.JavaPlugin;
import java.io.File;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

final class Database {
    record Account(UUID uuid, String name, UUID ownerId, long firstSeen) {}
    record Owner(UUID id, String mainName, int limit, long firstSeen) {}
    private final JavaPlugin plugin;
    private Connection connection;

    Database(JavaPlugin plugin) { this.plugin = plugin; }

    synchronized void open() throws Exception {
        File folder = new File(plugin.getDataFolder(), "data");
        if (!folder.exists() && !folder.mkdirs()) throw new IllegalStateException("Cannot create data folder");
        Class.forName("org.sqlite.JDBC");
        connection = DriverManager.getConnection("jdbc:sqlite:" + new File(folder, "accounts.db").getAbsolutePath());
        try (Statement s = connection.createStatement()) {
            s.execute("PRAGMA journal_mode=WAL");
            s.execute("PRAGMA synchronous=FULL");
            s.execute("PRAGMA foreign_keys=ON");
            s.execute("CREATE TABLE IF NOT EXISTS owners (owner_uuid TEXT PRIMARY KEY, main_name TEXT NOT NULL, account_limit INTEGER NOT NULL DEFAULT 1, first_seen INTEGER NOT NULL)");
            s.execute("CREATE TABLE IF NOT EXISTS accounts (uuid TEXT PRIMARY KEY, name TEXT NOT NULL, owner_uuid TEXT NOT NULL, first_seen INTEGER NOT NULL, FOREIGN KEY(owner_uuid) REFERENCES owners(owner_uuid))");
            s.execute("CREATE INDEX IF NOT EXISTS idx_accounts_owner ON accounts(owner_uuid)");
        }
    }

    synchronized Account registerFirstSeen(UUID uuid, String name) throws SQLException {
        Account existing = account(uuid);
        if (existing != null) {
            try (PreparedStatement p = connection.prepareStatement("UPDATE accounts SET name=? WHERE uuid=?")) {
                p.setString(1, name); p.setString(2, uuid.toString()); p.executeUpdate();
            }
            return new Account(uuid, name, existing.ownerId(), existing.firstSeen());
        }
        long now = System.currentTimeMillis();
        try (PreparedStatement p = connection.prepareStatement("INSERT INTO owners(owner_uuid,main_name,account_limit,first_seen) VALUES(?,?,?,?)")) {
            p.setString(1, uuid.toString()); p.setString(2, name); p.setInt(3, plugin.getConfig().getInt("default-account-limit", 1)); p.setLong(4, now); p.executeUpdate();
        }
        try (PreparedStatement p = connection.prepareStatement("INSERT INTO accounts(uuid,name,owner_uuid,first_seen) VALUES(?,?,?,?)")) {
            p.setString(1, uuid.toString()); p.setString(2, name); p.setString(3, uuid.toString()); p.setLong(4, now); p.executeUpdate();
        }
        return new Account(uuid, name, uuid, now);
    }

    synchronized Account account(UUID uuid) throws SQLException {
        try (PreparedStatement p = connection.prepareStatement("SELECT uuid,name,owner_uuid,first_seen FROM accounts WHERE uuid=?")) {
            p.setString(1, uuid.toString());
            try (ResultSet r = p.executeQuery()) { return r.next() ? new Account(UUID.fromString(r.getString(1)), r.getString(2), UUID.fromString(r.getString(3)), r.getLong(4)) : null; }
        }
    }

    synchronized Owner owner(UUID id) throws SQLException {
        try (PreparedStatement p = connection.prepareStatement("SELECT owner_uuid,main_name,account_limit,first_seen FROM owners WHERE owner_uuid=?")) {
            p.setString(1, id.toString());
            try (ResultSet r = p.executeQuery()) { return r.next() ? new Owner(UUID.fromString(r.getString(1)), r.getString(2), r.getInt(3), r.getLong(4)) : null; }
        }
    }

    synchronized Owner findOwner(String name) throws SQLException {
        try (PreparedStatement p = connection.prepareStatement("SELECT o.owner_uuid,o.main_name,o.account_limit,o.first_seen FROM owners o JOIN accounts a ON a.owner_uuid=o.owner_uuid WHERE a.name=? COLLATE NOCASE LIMIT 1")) {
            p.setString(1, name);
            try (ResultSet r = p.executeQuery()) { return r.next() ? new Owner(UUID.fromString(r.getString(1)), r.getString(2), r.getInt(3), r.getLong(4)) : null; }
        }
    }

    synchronized int accountCount(UUID owner) throws SQLException {
        try (PreparedStatement p = connection.prepareStatement("SELECT COUNT(*) FROM accounts WHERE owner_uuid=?")) {
            p.setString(1, owner.toString()); try (ResultSet r = p.executeQuery()) { return r.next() ? r.getInt(1) : 0; }
        }
    }

    synchronized List<Account> accounts(UUID owner) throws SQLException {
        List<Account> result = new ArrayList<>();
        try (PreparedStatement p = connection.prepareStatement("SELECT uuid,name,owner_uuid,first_seen FROM accounts WHERE owner_uuid=? ORDER BY first_seen")) {
            p.setString(1, owner.toString()); try (ResultSet r = p.executeQuery()) {
                while (r.next()) result.add(new Account(UUID.fromString(r.getString(1)), r.getString(2), UUID.fromString(r.getString(3)), r.getLong(4)));
            }
        }
        return result;
    }

    synchronized void setLimit(UUID owner, int limit) throws SQLException {
        try (PreparedStatement p = connection.prepareStatement("UPDATE owners SET account_limit=? WHERE owner_uuid=?")) {
            p.setInt(1, limit); p.setString(2, owner.toString()); p.executeUpdate();
        }
    }

    synchronized void link(UUID mainId, UUID altId) throws SQLException {
        if (mainId.equals(altId)) throw new SQLException("Main account cannot be linked to itself");
        Account main = account(mainId);
        Account alt = account(altId);
        if (main == null || alt == null) throw new SQLException("Account missing");
        UUID targetOwner = main.ownerId();
        try (PreparedStatement p = connection.prepareStatement("UPDATE accounts SET owner_uuid=? WHERE owner_uuid=?")) {
            p.setString(1, targetOwner.toString()); p.setString(2, alt.ownerId().toString()); p.executeUpdate();
        }
        try (PreparedStatement p = connection.prepareStatement("DELETE FROM owners WHERE owner_uuid=? AND owner_uuid<>?")) {
            p.setString(1, alt.ownerId().toString()); p.setString(2, targetOwner.toString()); p.executeUpdate();
        }
    }

    synchronized void unlink(UUID accountId) throws SQLException {
        Account account = account(accountId);
        if (account == null) return;
        UUID ownerId = account.ownerId();
        if (account.uuid().equals(ownerId)) throw new SQLException("Cannot unlink main account");
        long now = System.currentTimeMillis();
        try (PreparedStatement p = connection.prepareStatement("INSERT OR IGNORE INTO owners(owner_uuid,main_name,account_limit,first_seen) VALUES(?,?,?,?)")) {
            p.setString(1, account.uuid().toString()); p.setString(2, account.name()); p.setInt(3, plugin.getConfig().getInt("default-account-limit", 1)); p.setLong(4, account.firstSeen()); p.executeUpdate();
        }
        try (PreparedStatement p = connection.prepareStatement("UPDATE accounts SET owner_uuid=? WHERE uuid=?")) {
            p.setString(1, account.uuid().toString()); p.setString(2, account.uuid().toString()); p.executeUpdate();
        }
        if (accountCount(ownerId) == 0) try (PreparedStatement p = connection.prepareStatement("DELETE FROM owners WHERE owner_uuid=?")) {
            p.setString(1, ownerId.toString()); p.executeUpdate();
        }
    }

    synchronized void backup() throws Exception {
        try (Statement s = connection.createStatement()) { s.execute("PRAGMA wal_checkpoint(FULL)"); }
        File folder = new File(plugin.getDataFolder(), "backups");
        if (!folder.exists() && !folder.mkdirs()) return;
        String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault()).format(Instant.now());
        Files.copy(new File(plugin.getDataFolder(), "data/accounts.db").toPath(), new File(folder, "accounts-" + stamp + ".db").toPath(), StandardCopyOption.REPLACE_EXISTING);
        int keep = Math.max(1, plugin.getConfig().getInt("storage.backup-retention", 14));
        List<Path> backups;
        try (var stream = Files.list(folder.toPath())) { backups = stream.filter(p -> p.getFileName().toString().endsWith(".db")).sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed()).toList(); }
        for (int i = keep; i < backups.size(); i++) Files.deleteIfExists(backups.get(i));
    }

    synchronized void close() {
        if (connection != null) try { connection.close(); } catch (SQLException ex) { plugin.getLogger().warning(ex.getMessage()); }
    }
}
