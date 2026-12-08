package local.hgmidroll;

import android.content.SharedPreferences;

enum FilterPreference {
    MODULE_ENABLED("module_enabled", "模块总开关"),
    MASTER("ad_filter", "广告过滤总开关"),
    PORTRAIT("portrait_midroll", "竖屏切集中插"),
    LANDSCAPE("landscape_midroll", "横屏切集中插"),
    FEED("recommendation_feed", "推荐页信息流广告"),
    SPLASH("splash_ads", "开屏广告", false),
    HIDE_MALL("hide_bottom_mall", "隐藏底栏商城"),
    HIDE_PLAYER_RECORD_OVERLAY("hide_player_record_overlay", "隐藏播放器备案水印"),
    DEFAULT_CLEAR_SCREEN("default_clear_screen", "打开剧集时默认清屏"),
    PAUSE_CLEAR_SCREEN("pause_clear_screen", "清屏时暂停后显示控件", false),
    CLEAR_SCREEN_DANMAKU("clear_screen_danmaku", "清屏时显示弹幕", false),
    REMEMBER_SERIES("remember_series_playback", "按剧记忆播放设置", false);

    static final String HOST_PACKAGE = "com.phoenix.read";
    static final long HOST_VERSION = 74732;
    static final String HOST_VERSION_NAME = "7.4.7.32";
    static final String REMOTE_GROUP = "filters";
    static final String LEGACY_GROUP = "local.hgmidroll.preferences";

    final String key;
    final String title;
    final boolean defaultValue;

    FilterPreference(String key, String title) {
        this(key, title, true);
    }

    FilterPreference(String key, String title, boolean defaultValue) {
        this.key = key;
        this.title = title;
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
