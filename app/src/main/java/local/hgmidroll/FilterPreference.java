package local.hgmidroll;

import android.content.SharedPreferences;

enum FilterPreference {
    MASTER("ad_filter"),
    PORTRAIT("portrait_midroll"),
    LANDSCAPE("landscape_midroll"),
    FEED("recommendation_feed"),
    HIDE_MALL("hide_bottom_mall"),
    HIDE_PLAYER_RECORD_OVERLAY("hide_player_record_overlay"),
    DEFAULT_CLEAR_SCREEN("default_clear_screen");

    static final String HOST_PACKAGE = "com.phoenix.read";
    static final String REMOTE_GROUP = "filters";
    static final String LEGACY_GROUP = "local.hgmidroll.preferences";

    final String key;

    FilterPreference(String key) {
        this.key = key;
    }

    boolean requiresAdFilter() {
        return this == PORTRAIT || this == LANDSCAPE || this == FEED;
    }

    boolean read(SharedPreferences remote, SharedPreferences legacy) {
        if (remote != null && remote.contains(key)) {
            return remote.getBoolean(key, true);
        }
        return legacy.getBoolean(key, true);
    }
}
