package local.xposed.sample;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.Switch;

import java.util.Arrays;
import java.util.List;

import local.xposed.ui.ModuleActivity;
import local.xposed.ui.ModuleUi;
import local.xposed.ui.R.drawable;

public final class SampleSettingsActivity extends ModuleActivity {
    private static final String SHOW_NOTE = "show_note";
    private static final String NOTE_LENGTH = "note_length";
    private static final List<String> NOTE_LENGTHS = Arrays.asList("简洁", "详细");
    private SharedPreferences settings;
    private Tab tab;
    private boolean inDetail;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        settings = getSharedPreferences("settings", MODE_PRIVATE);
        if (state != null && state.getBoolean("detail")) showSampleSettings();
        else onTabSelected(state == null ? Tab.HOME : Tab.valueOf(state.getString("tab", Tab.HOME.name())));
    }

    @Override
    protected void onTabSelected(Tab selected) {
        tab = selected;
        inDetail = false;
        LinearLayout body = showTab(selected);
        ModuleUi ui = ui();
        switch (selected) {
            case HOME -> {
                ui.statusCard(body, drawable.ui_info, getString(R.string.app_name),
                        "复制模板后配置模块作用域");
                if (settings.getBoolean(SHOW_NOTE, true)) {
                    ui.caption(body, noteLength() == 0 ? "示例说明已开启。"
                            : "这条说明由示例设置控制。切换开关或说明长度后，返回主页即可看到变化。");
                }
            }
            case SETTINGS -> ui.action(ui.card(body), drawable.ui_settings, "示例设置",
                    settings.getBoolean(SHOW_NOTE, true) ? "说明已显示 · " + NOTE_LENGTHS.get(noteLength()) : "说明已隐藏",
                    this::showSampleSettings);
            case ABOUT -> ui.versionCard(body, getString(R.string.app_name),
                    getString(R.string.installed_version, BuildConfig.VERSION_NAME));
        }
    }

    private int noteLength() {
        return Math.max(0, Math.min(settings.getInt(NOTE_LENGTH, 0), NOTE_LENGTHS.size() - 1));
    }

    private void showSampleSettings() {
        tab = Tab.SETTINGS;
        inDetail = true;
        LinearLayout body = showDetail("示例设置", () -> onTabSelected(Tab.SETTINGS));
        ModuleUi ui = ui();
        LinearLayout card = ui.card(body);
        Switch note = ui.toggle(card, "在主页显示说明", null);
        note.setChecked(settings.getBoolean(SHOW_NOTE, true));
        var length = ui.action(card, 0, "说明长度", NOTE_LENGTHS.get(noteLength()), true,
                () -> ui.chooseOption("说明长度", NOTE_LENGTHS, noteLength(), changed -> {
                    settings.edit().putInt(NOTE_LENGTH, changed).apply();
                    showSampleSettings();
                }));
        length.setEnabled(note.isChecked());
        length.setAlpha(note.isChecked() ? 1f : 0.5f);
        note.setOnCheckedChangeListener((view, enabled) -> {
            settings.edit().putBoolean(SHOW_NOTE, enabled).apply();
            length.setEnabled(enabled);
            length.setAlpha(enabled ? 1f : 0.5f);
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("tab", tab.name());
        state.putBoolean("detail", inDetail);
    }
}
