package local.hgmidroll;

import android.content.SharedPreferences;

enum FilterPreference {
    MASTER("ad_filter"),
    PORTRAIT("portrait_midroll"),
    LANDSCAPE("landscape_midroll"),
    FEED("recommendation_feed"),
    SPLASH("splash_ads", false),
    HIDE_MALL("hide_bottom_mall"),
    HIDE_PLAYER_RECORD_OVERLAY("hide_player_record_overlay"),
    DEFAULT_CLEAR_SCREEN("default_clear_screen"),
    PAUSE_CLEAR_SCREEN("pause_clear_screen", false),
    CLEAR_SCREEN_DANMAKU("clear_screen_danmaku", false),
    REMEMBER_SERIES("remember_series_playback", false);

    static final String HOST_PACKAGE = "com.phoenix.read";
    static final String REMOTE_GROUP = "filters";
    static final String LEGACY_GROUP = "local.hgmidroll.preferences";

    final String key;
    final boolean defaultValue;

    FilterPreference(String key) {
        this(key, true);
    }

    FilterPreference(String key, boolean defaultValue) {
        this.key = key;
        this.defaultValue = defaultValue;
    }

    boolean requiresAdFilter() {
        return this == PORTRAIT || this == LANDSCAPE || this == FEED || this == SPLASH;
    }

    boolean read(SharedPreferences remote, SharedPreferences legacy) {
        if (remote != null && remote.contains(key)) {
            return remote.getBoolean(key, defaultValue);
        }
        return legacy.getBoolean(key, defaultValue);
    }
}
