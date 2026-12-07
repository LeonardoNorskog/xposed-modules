package local.hgmidroll;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.function.BooleanSupplier;

final class SeriesPlaybackMemory {
    private final SharedPreferences stored;
    private final BooleanSupplier enabled;

    SeriesPlaybackMemory(Context host, BooleanSupplier enabled) {
        stored = host.getSharedPreferences("local.hgmidroll.series", Context.MODE_PRIVATE);
        this.enabled = enabled;
    }

    boolean isEnabled() {
        return enabled.getAsBoolean();
    }

    String playback(PlaybackPreference preference, String seriesId) {
        if (!isEnabled() || !validId(seriesId)) return "";
        return preference.selected(stored.getString(preference.key + "/" + seriesId, "")).value;
    }

    void remember(PlaybackPreference preference, String seriesId, int value) {
        if (!isEnabled() || !validId(seriesId)) return;
        String selected = preference.selected(String.valueOf(value)).value;
        if (!selected.isEmpty()) {
            stored.edit().putString(preference.key + "/" + seriesId, selected).apply();
        }
    }

    Boolean clearScreen(String seriesId) {
        if (!isEnabled() || !validId(seriesId)) return null;
        String value = stored.getString("clear/" + seriesId, "");
        return switch (value) {
            case "true" -> true;
            case "false" -> false;
            default -> null;
        };
    }

    void rememberClearScreen(String seriesId, boolean clear) {
        if (isEnabled() && validId(seriesId)) {
            stored.edit().putString("clear/" + seriesId, Boolean.toString(clear)).apply();
        }
    }

    private static boolean validId(String seriesId) {
        return seriesId != null && !seriesId.isEmpty() && seriesId.length() <= 128;
    }
}
