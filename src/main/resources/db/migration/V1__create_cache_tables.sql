CREATE TABLE IF NOT EXISTS friends (
    user_steam_id   VARCHAR(20) NOT NULL,
    friend_steam_id VARCHAR(20) NOT NULL,
    relationship    VARCHAR(50),
    friend_since    BIGINT,
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_steam_id, friend_steam_id)
);

CREATE TABLE IF NOT EXISTS friend_cache (
    user_steam_id VARCHAR(20) PRIMARY KEY,
    fetched_at    TIMESTAMP
);

CREATE TABLE IF NOT EXISTS player_summaries (
    steam_id        VARCHAR(20) PRIMARY KEY,
    persona_name    VARCHAR(255),
    avatar_full     TEXT,
    persona_state   INTEGER NOT NULL DEFAULT 0,
    game_extra_info VARCHAR(255),
    game_id         VARCHAR(50),
    updated_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS recently_played_games (
    steam_id         VARCHAR(20) NOT NULL,
    app_id           BIGINT NOT NULL,
    name             VARCHAR(255),
    playtime_2weeks  INTEGER,
    playtime_forever INTEGER,
    img_icon_url     VARCHAR(255),
    updated_at       TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (steam_id, app_id)
);

CREATE TABLE IF NOT EXISTS recent_games_cache (
    steam_id   VARCHAR(20) PRIMARY KEY,
    fetched_at TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_friends_user            ON friends(user_steam_id);
CREATE INDEX IF NOT EXISTS idx_player_updated          ON player_summaries(updated_at);
CREATE INDEX IF NOT EXISTS idx_recent_games_steam      ON recently_played_games(steam_id);