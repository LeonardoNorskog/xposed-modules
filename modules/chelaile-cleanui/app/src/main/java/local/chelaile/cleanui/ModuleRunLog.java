package local.chelaile.cleanui;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Locale;

/** Recent settings-app events. All callers run on the main thread. */
final class ModuleRunLog {
    private static final int CAPACITY = 40;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);
    private static final ArrayDeque<String> entries = new ArrayDeque<>(CAPACITY);

    private ModuleRunLog() {}

    static void add(String message) {
        if (entries.size() == CAPACITY) entries.removeFirst();
        entries.addLast(LocalTime.now().format(TIME) + "  " + message);
    }

    static String entries() {
        return String.join("\n", entries);
    }
}
