-- V1__init.sql (SQLite / libSQL / Turso compatible)

CREATE TABLE IF NOT EXISTS characters
(
    id
        TEXT
        PRIMARY
            KEY,
    system_id
        TEXT
        NOT
            NULL,
    name
        TEXT
        NOT
            NULL
        DEFAULT
            '',
    player
        TEXT
        NOT
            NULL
        DEFAULT
            '',
    chronicle
        TEXT
        NOT
            NULL
        DEFAULT
            '',
    portrait_id
        TEXT,
    payload_json
        TEXT
        NOT
            NULL,
    schema_version
        INTEGER
        NOT
            NULL
        DEFAULT
            1,
    revision
        INTEGER
        NOT
            NULL
        DEFAULT
            1,
    created_at
        TEXT
        NOT
            NULL,
    updated_at
        TEXT
        NOT
            NULL,
    deleted_at
        TEXT,
    sync_state
        TEXT
        NOT
            NULL
        DEFAULT
            'LOCAL',
    FOREIGN
        KEY
        (
         portrait_id
            ) REFERENCES media_assets
        (
         id
            ) ON DELETE SET NULL
);

CREATE INDEX IF NOT EXISTS idx_characters_active
    ON characters (deleted_at, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_characters_system
    ON characters (system_id) WHERE deleted_at IS NULL;

CREATE TABLE IF NOT EXISTS custom_sheets
(
    id
        TEXT
        PRIMARY
            KEY,
    title
        TEXT
        NOT
            NULL,
    base_skin_id
        TEXT
        NOT
            NULL
        DEFAULT
            'custom',
    manifest_json
        TEXT
        NOT
            NULL,
    revision
        INTEGER
        NOT
            NULL
        DEFAULT
            1,
    created_at
        TEXT
        NOT
            NULL,
    updated_at
        TEXT
        NOT
            NULL,
    deleted_at
        TEXT,
    sync_state
        TEXT
        NOT
            NULL
        DEFAULT
            'LOCAL'
);

CREATE TABLE IF NOT EXISTS media_assets
(
    id
        TEXT
        PRIMARY
            KEY,
    sha256
        TEXT
        NOT
            NULL,
    mime_type
        TEXT
        NOT
            NULL,
    byte_size
        INTEGER
        NOT
            NULL,
    local_rel_path
        TEXT,
    remote_url
        TEXT,
    cache_state
        TEXT
        NOT
            NULL
        DEFAULT
            'LOCAL',
    created_at
        TEXT
        NOT
            NULL,
    updated_at
        TEXT
        NOT
            NULL
);

CREATE INDEX IF NOT EXISTS idx_media_sha256 ON media_assets (sha256);

CREATE TABLE IF NOT EXISTS app_settings
(
    key
        TEXT
        PRIMARY
            KEY,
    value_json
        TEXT
        NOT
            NULL,
    updated_at
        TEXT
        NOT
            NULL
);
