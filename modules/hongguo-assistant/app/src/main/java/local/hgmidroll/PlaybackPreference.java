package local.hgmidroll;

import java.util.Arrays;
import java.util.List;

enum PlaybackPreference {
    SPEED("default_playback_speed", "默认倍速", Arrays.asList(
            new Option("", "跟随红果"), new Option("75", "0.75×"), new Option("100", "1.0×"),
            new Option("125", "1.25×"), new Option("150", "1.5×"), new Option("200", "2.0×"),
            new Option("300", "3.0×"))),
    QUALITY("default_playback_quality", "默认画质", Arrays.asList(
            new Option("", "跟随红果"), new Option("highest", "最高可用"),
            new Option("1080", "1080P"), new Option("720", "720P"), new Option("540", "540P"),
            new Option("480", "480P"), new Option("360", "360P"))),
    CONTROLS_OPACITY("player_controls_opacity", "整体透明度", Arrays.asList(
            new Option("100", "100%"), new Option("75", "75%"), new Option("50", "50%"),
            new Option("25", "25%"))),
    FAVORITE_DISPLAY("player_favorite_display", "收藏", buttonOptions()),
    COMMENTS_DISPLAY("player_comments_display", "评论", buttonOptions()),
    LIKES_DISPLAY("player_likes_display", "点赞", buttonOptions()),
    SHARE_DISPLAY("player_share_display", "分享", buttonOptions());

    private static List<Option> buttonOptions() {
        return Arrays.asList(new Option("", "跟随整体"), new Option("hidden", "隐藏"),
                new Option("100", "100%"), new Option("75", "75%"),
                new Option("50", "50%"), new Option("25", "25%"));
    }

    static final class Option {
        final String value;
        final String label;

        Option(String value, String label) {
            this.value = value;
            this.label = label;
        }
    }

    final String key;
    final String title;
    final List<Option> options;

    PlaybackPreference(String key, String title, List<Option> options) {
        this.key = key;
        this.title = title;
        this.options = options;
    }

    Option selected(Object value) {
        for (Option option : options) {
            if (option.value.equals(value)) return option;
        }
        return options.get(0);
    }
}
