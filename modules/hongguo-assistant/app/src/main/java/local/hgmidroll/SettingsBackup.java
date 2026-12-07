package local.hgmidroll;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

final class SettingsBackup {
    private static final int MAX_BYTES = 64 * 1024;
    private static final String FORMAT = "hongguo-assistant-settings";

    private SettingsBackup() {}

    static Map<String, Object> snapshot(AssistantApplication assistant) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (FilterPreference flag : FilterPreference.values()) {
            values.put(flag.key, assistant.value(flag));
        }
        for (PlaybackPreference preference : PlaybackPreference.values()) {
            values.put(preference.key, assistant.value(preference).value);
        }
        return values;
    }

    static void write(OutputStream output, Map<String, Object> values) throws IOException, JSONException {
        JSONObject envelope = new JSONObject();
        envelope.put("format", FORMAT);
        envelope.put("version", 1);
        envelope.put("settings", new JSONObject(values));
        output.write((envelope.toString(2) + "\n").getBytes(StandardCharsets.UTF_8));
    }

    static Map<String, Object> read(InputStream input) throws IOException, JSONException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (bytes.size() + count > MAX_BYTES) throw new IOException("Settings backup too large");
            bytes.write(buffer, 0, count);
        }
        JSONObject envelope = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
        if (!FORMAT.equals(envelope.optString("format")) || !Integer.valueOf(1).equals(envelope.opt("version"))) {
            throw new JSONException("Unsupported settings backup");
        }
        JSONObject settings = envelope.getJSONObject("settings");
        Map<String, Object> values = new LinkedHashMap<>();
        for (FilterPreference flag : FilterPreference.values()) {
            if (!settings.has(flag.key)) continue;
            Object value = settings.get(flag.key);
            if (!(value instanceof Boolean)) throw new JSONException("Invalid setting " + flag.key);
            values.put(flag.key, value);
        }
        for (PlaybackPreference preference : PlaybackPreference.values()) {
            if (!settings.has(preference.key)) continue;
            Object value = settings.get(preference.key);
            if (!preference.selected(value).value.equals(value)) {
                throw new JSONException("Invalid setting " + preference.key);
            }
            values.put(preference.key, value);
        }
        if (values.isEmpty()) throw new JSONException("No supported settings");
        return values;
    }
}
