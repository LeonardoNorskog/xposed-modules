package local.hgmidroll;

import android.content.SharedPreferences;

import java.util.List;

enum FilterPreference {
    MASTER("ad_filter", "总开关"),
    PORTRAIT("portrait_midroll", "竖屏切集中插"),
    LANDSCAPE("landscape_midroll", "横屏切集中插"),
    FEED("recommendation_feed", "推荐页信息流广告"),
    HIDE_MALL("hide_bottom_mall", "隐藏底栏商城"),
    HIDE_PLAYER_RECORD_OVERLAY("hide_player_record_overlay", "隐藏播放器备案水印"),
    DEFAULT_CLEAR_SCREEN("default_clear_screen", "打开剧集时默认清屏");

    static final String HOST_PACKAGE = "com.phoenix.read";
    static final String REMOTE_GROUP = "filters";
    static final String LEGACY_GROUP = "local.hgmidroll.preferences";
    static final List<FilterPreference> AD_OPTIONS = List.of(MASTER, PORTRAIT, LANDSCAPE, FEED);
    static final List<FilterPreference> APPEARANCE_OPTIONS = List.of(
            HIDE_MALL, HIDE_PLAYER_RECORD_OVERLAY, DEFAULT_CLEAR_SCREEN);

    final String key;
    final String title;

    FilterPreference(String key, String title) {
        this.key = key;
        this.title = title;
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
