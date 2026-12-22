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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Deep persistence boundary encapsulating SQLite WAL / libSQL-compatible schema, migrations, and
 * all SQL queries. Domain and UI layers never touch SQL directly.
 */
public final class StorageEngine implements AutoCloseable {

    private static final String MIGRATION_V1 = "/db/migrations/V1__init.sql";

    private final Path databasePath;
    private final String jdbcUrl;
    private final Object writeLock = new Object();

    public StorageEngine(Path databasePath) {
        this.databasePath = databasePath.toAbsolutePath().normalize();
        this.jdbcUrl = "jdbc:sqlite:" + this.databasePath;
        initialize();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private void initialize() {
        try {
            if (databasePath.getParent() != null) {
                Files.createDirectories(databasePath.getParent());
            }
        } catch (IOException e) {
            throw new IllegalStateException(
                    "Failed to create database directory for " + databasePath, e);
        }

        synchronized (writeLock) {
            try (Connection conn = openConnection()) {
                try (Statement stmt = conn.createStatement()) {
                    enableWal(stmt);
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
                throw new IllegalStateException(
                        "Failed to initialize SQLite database at " + databasePath, e);
            }
        }
    }

    private void enableWal(Statement statement) throws SQLException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (true) {
            try {
                statement.execute("PRAGMA journal_mode=WAL;");
                return;
            } catch (SQLException e) {
                if ((e.getErrorCode() & 0xff) != 5 || System.nanoTime() >= deadline) {
                    throw e;
                }
                try {
                    Thread.sleep(25);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new SQLException("Interrupted while enabling WAL", interrupted);
                }
            }
        }
    }

    private void applyMigrationIfNeeded(Connection conn, int version, String resourcePath)
            throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("BEGIN IMMEDIATE");
            try {
                boolean applied;
                try (PreparedStatement check = conn.prepareStatement(
                        "SELECT 1 FROM schema_migrations WHERE version = ?")) {
                    check.setInt(1, version);
                    try (ResultSet rs = check.executeQuery()) {
                        applied = rs.next();
                    }
                }
                if (!applied) {
                    String sql = readResource(resourcePath);
                    for (String statement : splitSqlStatements(sql)) {
                        stmt.execute(statement);
                    }
                    try (PreparedStatement insert = conn.prepareStatement(
                            "INSERT INTO schema_migrations(version, applied_at) VALUES (?, ?)")) {
                        insert.setInt(1, version);
                        insert.setString(2, Instant.now().toString());
                        insert.executeUpdate();
                    }
                }
                stmt.execute("COMMIT");
            } catch (SQLException | RuntimeException e) {
                try {
                    stmt.execute("ROLLBACK");
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }
                throw e;
            }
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
                String sql = """
                        INSERT INTO characters (
                            id, system_id, name, player, chronicle, portrait_id,
                            payload_json, schema_version, revision, created_at, updated_at,
                            deleted_at, sync_state
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, ?)
                        ON CONFLICT(id) DO UPDATE SET
                            system_id = excluded.system_id,
                            name = excluded.name,
                            player = excluded.player,
                            chronicle = excluded.chronicle,
                            portrait_id = excluded.portrait_id,
                            payload_json = excluded.payload_json,
                            schema_version = excluded.schema_version,
                            revision = characters.revision + 1,
                            updated_at = excluded.updated_at,
                            deleted_at = NULL,
                            sync_state = excluded.sync_state
                        WHERE characters.deleted_at IS NULL
                        RETURNING revision, created_at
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
                    ps.setInt(9, 1);
                    ps.setString(10, now);
                    ps.setString(11, now);
                    ps.setString(12, syncState);
                    try (ResultSet result = ps.executeQuery()) {
                        if (!result.next()) {
                            throw new IllegalStateException(
                                    "Cannot overwrite deleted character " + id);
                        }
                        return new StoredCharacter(
                                id, systemId, nullToEmpty(name), nullToEmpty(player),
                                nullToEmpty(chronicle), portraitId, payloadJson, schemaVersion,
                                result.getInt("revision"), result.getString("created_at"), now,
                                syncState
                        );
                    }
                }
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

    public void createInitialCharacter(String id, String systemId, String payloadJson,
            int schemaVersion) {
        String sql = """
                INSERT INTO characters (id, system_id, name, player, chronicle, portrait_id,
                    payload_json, schema_version, revision, created_at, updated_at,
                    deleted_at, sync_state)
                SELECT ?, ?, '', '', '', NULL, ?, ?, 1, ?, ?, NULL, 'DIRTY'
                WHERE NOT EXISTS (SELECT 1 FROM characters WHERE deleted_at IS NULL)
                """;
        String now = Instant.now().toString();
        synchronized (writeLock) {
            try (Connection conn = openConnection(); PreparedStatement ps = conn.prepareStatement(
                    sql)) {
                ps.setString(1, id);
                ps.setString(2, systemId);
                ps.setString(3, payloadJson);
                ps.setInt(4, schemaVersion);
                ps.setString(5, now);
                ps.setString(6, now);
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("Failed to create initial character", e);
            }
        }
    }

    public Optional<StoredCharacter> updateCharacterIfCurrent(StoredCharacter character) {
        String now = Instant.now().toString();
        String sql = """
                UPDATE characters SET system_id = ?, name = ?, player = ?, chronicle = ?,
                    portrait_id = ?, payload_json = ?, schema_version = ?,
                    revision = revision + 1, updated_at = ?, sync_state = ?
                WHERE id = ? AND revision = ? AND deleted_at IS NULL
                """;
        synchronized (writeLock) {
            try (Connection conn = openConnection(); PreparedStatement ps = conn.prepareStatement(
                    sql)) {
                ps.setString(1, character.systemId());
                ps.setString(2, nullToEmpty(character.name()));
                ps.setString(3, nullToEmpty(character.player()));
                ps.setString(4, nullToEmpty(character.chronicle()));
                ps.setString(5, character.portraitId());
                ps.setString(6, character.payloadJson());
                ps.setInt(7, character.schemaVersion());
                ps.setString(8, now);
                ps.setString(9, character.syncState());
                ps.setString(10, character.id());
                ps.setInt(11, character.revision());
                if (ps.executeUpdate() == 0) {
                    return Optional.empty();
                }
                return Optional.of(new StoredCharacter(character.id(), character.systemId(),
                        nullToEmpty(character.name()), nullToEmpty(character.player()),
                        nullToEmpty(character.chronicle()), character.portraitId(),
                        character.payloadJson(), character.schemaVersion(),
                        character.revision() + 1,
                        character.createdAt(), now, character.syncState()));
            } catch (SQLException e) {
                throw new IllegalStateException("Failed to update character " + character.id(), e);
            }
        }
    }

    private Optional<StoredCharacter> findCharacterInternal(Connection conn, String id)
            throws SQLException {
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
                    SET deleted_at = ?, updated_at = ?, revision = revision + 1,
                        sync_state = 'DIRTY'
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

    public StoredMediaAsset registerMediaAsset(StoredMediaAsset asset) {
        synchronized (writeLock) {
            String sql = """
                    INSERT INTO media_assets (
                        id, sha256, mime_type, byte_size, local_rel_path, remote_url, cache_state,
                        created_at, updated_at
                    ) SELECT ?, ?, ?, ?, ?, ?, ?, ?, ?
                    WHERE NOT EXISTS (SELECT 1 FROM media_assets WHERE sha256 = ?)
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
                ps.setString(10, asset.sha256());
                ps.executeUpdate();
                return findMediaAssetBySha256(asset.sha256())
                        .orElseThrow(() -> new IllegalStateException(
                                "Media asset disappeared after registration"));
            } catch (SQLException e) {
                throw new IllegalStateException("Failed to save media asset " + asset.id(), e);
            }
        }
    }

    public Optional<StoredMediaAsset> findMediaAssetById(String id) {
        return queryMediaAsset("SELECT * FROM media_assets WHERE id = ?", id);
    }

    public Optional<StoredMediaAsset> findMediaAssetBySha256(String sha256) {
        return queryMediaAsset(
                "SELECT * FROM media_assets WHERE sha256 = ? ORDER BY created_at, id LIMIT 1",
                sha256);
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
                PreparedStatement ps = conn.prepareStatement(
                        "SELECT value_json FROM app_settings WHERE key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getString("value_json")) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to read setting " + key, e);
        }
    }

    public Map<String, String> getSettings() {
        Map<String, String> settings = new LinkedHashMap<>();
        try (Connection conn = openConnection();
                Statement stmt = conn.createStatement();
                ResultSet rows = stmt.executeQuery("SELECT key, value_json FROM app_settings")) {
            while (rows.next()) {
                settings.put(rows.getString("key"), rows.getString("value_json"));
            }
            return settings;
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to read settings", e);
        }
    }

    public void setSettings(Map<String, String> values) {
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
                conn.setAutoCommit(false);
                try {
                    for (var entry : values.entrySet()) {
                        ps.setString(1, entry.getKey());
                        ps.setString(2, entry.getValue());
                        ps.setString(3, now);
                        ps.executeUpdate();
                    }
                    conn.commit();
                } catch (SQLException e) {
                    conn.rollback();
                    throw e;
                }
            } catch (SQLException e) {
                throw new IllegalStateException("Failed to write settings", e);
            }
        }
    }

    public void setSetting(String key, String valueJson) {
        setSettings(Map.of(key, valueJson));
    }

    public Path databasePath() {
        return databasePath;
    }

    @Override
    public void close() {
        // Connections are opened per operation with WAL + busy_timeout so no dangling handle leaks.
    }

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
    ) {

    }

    public record CharacterSummaryRow(
            String id,
            String systemId,
            String name,
            String player,
            String chronicle,
            String portraitId,
            int revision,
            String updatedAt
    ) {

    }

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
    ) {

    }
}
