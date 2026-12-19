package io.github.spechurkin.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Deep persistence boundary encapsulating SQLite WAL / libSQL-compatible schema,
 * migrations, and all SQL queries. Domain and UI layers never touch SQL directly.
 */
public final class StorageEngine implements AutoCloseable {
    private static final String MIGRATION_V1 = "/db/migrations/V1__init.sql";

    private final Path databasePath;
    private final String jdbcUrl;
    private final Object writeLock = new Object();

    public record StoredCharacter(
        String id,
        String systemId,
        String name,
        String player,
        String chronicle,
        String portraitId,
        String payloadJson,
        int schemaVersion,
        int revision,
        String createdAt,
        String updatedAt,
        String syncState
    ) {}

    public record CharacterSummaryRow(
        String id,
        String systemId,
        String name,
        String player,
        String chronicle,
        String portraitId,
        int revision,
        String updatedAt
    ) {}

    public record StoredMediaAsset(
        String id,
        String sha256,
        String mimeType,
        long byteSize,
        String localRelPath,
        String remoteUrl,
        String cacheState,
        String createdAt,
        String updatedAt
    ) {}

    public StorageEngine(Path databasePath) {
        this.databasePath = databasePath.toAbsolutePath().normalize();
        this.jdbcUrl = "jdbc:sqlite:" + this.databasePath;
        initialize();
    }

    private void initialize() {
        try {
            if (databasePath.getParent() != null) {
                Files.createDirectories(databasePath.getParent());
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to create database directory for " + databasePath, e);
        }

        synchronized (writeLock) {
            try (Connection conn = openConnection()) {
                try (Statement stmt = conn.createStatement()) {
                    stmt.execute("PRAGMA journal_mode=WAL;");
                    stmt.execute("PRAGMA foreign_keys=ON;");
                    stmt.execute("PRAGMA busy_timeout=5000;");
                    stmt.execute("""
                        CREATE TABLE IF NOT EXISTS schema_migrations (
                            version    INTEGER PRIMARY KEY,
                            applied_at TEXT NOT NULL
                        );
                        """);
                }
                applyMigrationIfNeeded(conn, 1, MIGRATION_V1);
            } catch (SQLException e) {
                throw new IllegalStateException("Failed to initialize SQLite database at " + databasePath, e);
            }
        }
    }

    private void applyMigrationIfNeeded(Connection conn, int version, String resourcePath) throws SQLException {
        try (PreparedStatement check = conn.prepareStatement("SELECT 1 FROM schema_migrations WHERE version = ?")) {
            check.setInt(1, version);
            try (ResultSet rs = check.executeQuery()) {
                if (rs.next()) {
                    return;
                }
            }
        }

        String sql = readResource(resourcePath);
        boolean previousAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            try (Statement stmt = conn.createStatement()) {
                for (String statement : splitSqlStatements(sql)) {
                    stmt.execute(statement);
                }
            }
            try (PreparedStatement insert = conn.prepareStatement(
                "INSERT INTO schema_migrations(version, applied_at) VALUES (?, ?)"
            )) {
                insert.setInt(1, version);
                insert.setString(2, Instant.now().toString());
                insert.executeUpdate();
            }
            conn.commit();
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(previousAutoCommit);
        }
    }

    private List<String> splitSqlStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : sql.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                continue;
            }
            current.append(line).append('\n');
            if (trimmed.endsWith(";")) {
                statements.add(current.toString());
                current.setLength(0);
            }
        }
        String tail = current.toString().trim();
        if (!tail.isEmpty()) {
            statements.add(tail);
        }
        return statements;
    }

    private String readResource(String path) {
        try (InputStream in = StorageEngine.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing SQL migration resource: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read SQL migration resource: " + path, e);
        }
    }

    private Connection openConnection() throws SQLException {
        Connection conn = DriverManager.getConnection(jdbcUrl);
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("PRAGMA foreign_keys=ON;");
            stmt.execute("PRAGMA busy_timeout=5000;");
        }
        return conn;
    }

    public StoredCharacter upsertCharacter(
        String id,
        String systemId,
        String name,
        String player,
        String chronicle,
        String portraitId,
        String payloadJson,
        int schemaVersion,
        String syncState
    ) {
        String now = Instant.now().toString();
        synchronized (writeLock) {
            try (Connection conn = openConnection()) {
                Optional<StoredCharacter> existing = findCharacterInternal(conn, id);
                int revision = existing.map(c -> c.revision() + 1).orElse(1);
                String createdAt = existing.map(StoredCharacter::createdAt).orElse(now);

                String sql = """
                    INSERT INTO characters (
                        id, system_id, name, player, chronicle, portrait_id,
                        payload_json, schema_version, revision, created_at, updated_at, deleted_at, sync_state
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, ?)
                    ON CONFLICT(id) DO UPDATE SET
                        system_id = excluded.system_id,
                        name = excluded.name,
                        player = excluded.player,
                        chronicle = excluded.chronicle,
                        portrait_id = excluded.portrait_id,
                        payload_json = excluded.payload_json,
                        schema_version = excluded.schema_version,
                        revision = excluded.revision,
                        updated_at = excluded.updated_at,
                        deleted_at = NULL,
                        sync_state = excluded.sync_state
                    """;
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setString(1, id);
                    ps.setString(2, systemId);
                    ps.setString(3, nullToEmpty(name));
                    ps.setString(4, nullToEmpty(player));
                    ps.setString(5, nullToEmpty(chronicle));
                    ps.setString(6, portraitId);
                    ps.setString(7, payloadJson);
                    ps.setInt(8, schemaVersion);
                    ps.setInt(9, revision);
                    ps.setString(10, createdAt);
                    ps.setString(11, now);
                    ps.setString(12, syncState);
                    ps.executeUpdate();
                }
                return new StoredCharacter(
                    id, systemId, nullToEmpty(name), nullToEmpty(player), nullToEmpty(chronicle),
                    portraitId, payloadJson, schemaVersion, revision, createdAt, now, syncState
                );
            } catch (SQLException e) {
                throw new IllegalStateException("Failed to upsert character " + id, e);
            }
        }
    }

    public Optional<StoredCharacter> findCharacter(String id) {
        try (Connection conn = openConnection()) {
            return findCharacterInternal(conn, id);
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to load character " + id, e);
        }
    }

    private Optional<StoredCharacter> findCharacterInternal(Connection conn, String id) throws SQLException {
        String sql = """
            SELECT id, system_id, name, player, chronicle, portrait_id,
                   payload_json, schema_version, revision, created_at, updated_at, sync_state
            FROM characters
            WHERE id = ? AND deleted_at IS NULL
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new StoredCharacter(
                    rs.getString("id"),
                    rs.getString("system_id"),
                    rs.getString("name"),
                    rs.getString("player"),
                    rs.getString("chronicle"),
                    rs.getString("portrait_id"),
                    rs.getString("payload_json"),
                    rs.getInt("schema_version"),
                    rs.getInt("revision"),
                    rs.getString("created_at"),
                    rs.getString("updated_at"),
                    rs.getString("sync_state")
                ));
            }
        }
    }

    public List<CharacterSummaryRow> listCharacters() {
        String sql = """
            SELECT id, system_id, name, player, chronicle, portrait_id, revision, updated_at
            FROM characters
            WHERE deleted_at IS NULL
            ORDER BY updated_at DESC
            """;
        List<CharacterSummaryRow> result = new ArrayList<>();
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new CharacterSummaryRow(
                    rs.getString("id"),
                    rs.getString("system_id"),
                    rs.getString("name"),
                    rs.getString("player"),
                    rs.getString("chronicle"),
                    rs.getString("portrait_id"),
                    rs.getInt("revision"),
                    rs.getString("updated_at")
                ));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to list characters", e);
        }
        return result;
    }

    public boolean softDeleteCharacter(String id) {
        String now = Instant.now().toString();
        synchronized (writeLock) {
            String sql = """
                UPDATE characters
                SET deleted_at = ?, updated_at = ?, revision = revision + 1, sync_state = 'DIRTY'
                WHERE id = ? AND deleted_at IS NULL
                """;
            try (Connection conn = openConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, now);
                ps.setString(2, now);
                ps.setString(3, id);
                return ps.executeUpdate() > 0;
            } catch (SQLException e) {
                throw new IllegalStateException("Failed to delete character " + id, e);
            }
        }
    }

    public void upsertMediaAsset(StoredMediaAsset asset) {
        synchronized (writeLock) {
            String sql = """
                INSERT INTO media_assets (
                    id, sha256, mime_type, byte_size, local_rel_path, remote_url, cache_state, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET
                    local_rel_path = excluded.local_rel_path,
                    remote_url = excluded.remote_url,
                    cache_state = excluded.cache_state,
                    updated_at = excluded.updated_at
                """;
            try (Connection conn = openConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, asset.id());
                ps.setString(2, asset.sha256());
                ps.setString(3, asset.mimeType());
                ps.setLong(4, asset.byteSize());
                ps.setString(5, asset.localRelPath());
                ps.setString(6, asset.remoteUrl());
                ps.setString(7, asset.cacheState());
                ps.setString(8, asset.createdAt());
                ps.setString(9, asset.updatedAt());
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("Failed to save media asset " + asset.id(), e);
            }
        }
    }

    public Optional<StoredMediaAsset> findMediaAssetById(String id) {
        return queryMediaAsset("SELECT * FROM media_assets WHERE id = ?", id);
    }

    public Optional<StoredMediaAsset> findMediaAssetBySha256(String sha256) {
        return queryMediaAsset("SELECT * FROM media_assets WHERE sha256 = ? LIMIT 1", sha256);
    }

    private Optional<StoredMediaAsset> queryMediaAsset(String sql, String param) {
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, param);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new StoredMediaAsset(
                    rs.getString("id"),
                    rs.getString("sha256"),
                    rs.getString("mime_type"),
                    rs.getLong("byte_size"),
                    rs.getString("local_rel_path"),
                    rs.getString("remote_url"),
                    rs.getString("cache_state"),
                    rs.getString("created_at"),
                    rs.getString("updated_at")
                ));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to query media asset", e);
        }
    }

    public Optional<String> getSetting(String key) {
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT value_json FROM app_settings WHERE key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getString("value_json")) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to read setting " + key, e);
        }
    }

    public void setSetting(String key, String valueJson) {
        String now = Instant.now().toString();
        synchronized (writeLock) {
            String sql = """
                INSERT INTO app_settings(key, value_json, updated_at)
                VALUES (?, ?, ?)
                ON CONFLICT(key) DO UPDATE SET
                    value_json = excluded.value_json,
                    updated_at = excluded.updated_at
                """;
            try (Connection conn = openConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, key);
                ps.setString(2, valueJson);
                ps.setString(3, now);
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("Failed to write setting " + key, e);
            }
        }
    }

    public Path databasePath() {
        return databasePath;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    @Override
    public void close() {
        // Connections are opened per operation with WAL + busy_timeout so no dangling handle leaks.
    }
}
