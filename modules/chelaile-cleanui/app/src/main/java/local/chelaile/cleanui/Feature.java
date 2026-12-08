package local.chelaile.cleanui;

import java.util.EnumSet;
import java.util.Map;

enum Feature {
    ADS("hide_ads", R.string.feature_ads),
    DISCOVER("hide_discover", R.string.feature_discover),
    LINE_RECOMMENDATIONS("hide_line_recommendations", R.string.feature_line_recommendations),
    FEEDBACK("hide_feedback", R.string.feature_feedback);

    static final String TARGET = "com.ygkj.chelaile.standard";
    static final long TARGET_VERSION = 439;
    static final String PREFERENCE_GROUP = "clean_ui";

    final String key;
    final int title;
    Feature(String key, int title) {
        this.key = key;
        this.title = title;
    }

    static EnumSet<Feature> enabledIn(Map<String, ?> preferences) {
        EnumSet<Feature> enabled = EnumSet.allOf(Feature.class);
        for (Feature feature : values()) {
            if (Boolean.FALSE.equals(preferences.get(feature.key))) {
                enabled.remove(feature);
            }
        }
        return enabled;
    }
}
