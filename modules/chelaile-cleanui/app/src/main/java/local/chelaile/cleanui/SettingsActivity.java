package local.chelaile.cleanui;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

import local.xposed.ui.ModuleActivity;
import local.xposed.ui.ModuleUi;
import local.xposed.ui.R.drawable;

public final class SettingsActivity extends ModuleActivity {
    private Tab tab = Tab.HOME;
    private final Runnable settingsChanged = this::refreshPage;
    private SettingsApplication settings;
    private UpdateControls updates;
    private TextView logText;
    private boolean showingLogs;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        settings = (SettingsApplication) getApplication();
        updates = new UpdateControls(this, ui(), saved);
        if (saved != null) {
            tab = Tab.valueOf(saved.getString("tab", Tab.HOME.name()));
            showingLogs = saved.getBoolean("showing_logs");
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        settings.addListener(settingsChanged);
        if (showingLogs) showLogs();
        else onTabSelected(tab);
        settings.refreshScope();
        updates.restorePopup();
    }

    @Override
    protected void onStop() {
        settings.removeListener(settingsChanged);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        updates.dismissPopup();
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("tab", tab.name());
        state.putBoolean("showing_logs", showingLogs);
        updates.saveState(state);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        updates.onActivityResult(requestCode);
    }

    @Override
    protected void onTabSelected(Tab selected) {
        tab = selected;
        showingLogs = false;
        logText = null;
        LinearLayout body = showTab(selected);
        switch (selected) {
            case HOME -> showHome(body);
            case SETTINGS -> showSettings(body);
            case ABOUT -> showAbout(body);
        }
    }

    private void refreshPage() {
        if (logText != null) logText.setText(ModuleRunLog.entries());
        else onTabSelected(tab);
    }

    private void showHome(LinearLayout body) {
        boolean connected = settings.isConnected();
        Boolean scoped = settings.targetScoped();
        int detail = !connected ? R.string.connect_in_manager
                : scoped == null ? R.string.scope_unknown
                : scoped ? 0 : R.string.scope_missing;
        ModuleUi.StatusCard status = ui().statusCard(body,
                connected && Boolean.TRUE.equals(scoped) ? drawable.ui_check : drawable.ui_info,
                connected ? getString(R.string.framework_ready, settings.frameworkName())
                        : getString(R.string.framework_disconnected),
                detail == 0 ? "" : getString(detail));
        if (detail == 0) status.detail.setVisibility(View.GONE);
        showCompatibility(body);
        LinearLayout card = ui().card(body);
        ui().action(card, drawable.ui_sliders_horizontal, getString(R.string.feature_settings),
                null, () -> onTabSelected(Tab.SETTINGS));
        showLauncherToggle(card);
    }

    private void showLauncherToggle(LinearLayout card) {
        PackageManager packages = getPackageManager();
        ComponentName launcher = new ComponentName(this, getPackageName() + ".SettingsLauncher");
        boolean hidden = packages.getComponentEnabledSetting(launcher)
                == PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        boolean editable = hidden || canHideLauncher();
        int detail = hidden ? R.string.hide_launcher_detail : editable ? 0 : R.string.hide_launcher_connect_hint;
        Switch toggle = ui().toggle(card, getString(R.string.hide_launcher), detail == 0 ? null : getString(detail));
        toggle.setChecked(hidden);
        toggle.setEnabled(editable);
        toggle.setOnCheckedChangeListener((view, hide) -> {
            if (hide && !canHideLauncher()) {
                onTabSelected(Tab.HOME);
                return;
            }
            try {
                packages.setComponentEnabledSetting(launcher, hide
                        ? PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
            } catch (RuntimeException error) {
                Log.w("ChelaileSettings", "Unable to change launcher visibility", error);
                Toast.makeText(this, R.string.hide_launcher_failed, Toast.LENGTH_SHORT).show();
            }
            onTabSelected(Tab.HOME);
        });
    }

    private boolean canHideLauncher() {
        String name = settings.frameworkName();
        if (!settings.isConnected() || name == null) return false;
        String normalized = name.toLowerCase(Locale.ROOT);
        return normalized.contains("lsposed") || normalized.contains("vector");
    }

    private void showSettings(LinearLayout body) {
        ModuleUi ui = ui();
        LinearLayout card = ui.card(body);
        for (Feature feature : Feature.values()) {
            Switch toggle = ui.toggle(card, getString(feature.title), null);
            toggle.setChecked(settings.isEnabled(feature));
            toggle.setEnabled(settings.canEdit(feature));
            toggle.setOnCheckedChangeListener((view, enabled) -> {
                view.setEnabled(false);
                settings.save(feature, enabled, saved -> {
                    if (!saved && !isFinishing() && !isDestroyed()) {
                        Toast.makeText(this, R.string.save_failed, Toast.LENGTH_SHORT).show();
                    }
                });
            });
        }
        ui.caption(body, getString(settings.isConnected() ? R.string.restart_hint : R.string.reconnect_hint));
    }

    private void showAbout(LinearLayout body) {
        ModuleUi ui = ui();
        ui.versionCard(body, getString(R.string.app_name),
                getString(R.string.installed_version, BuildConfig.VERSION_NAME));
        updates.addTo(body);
        ui.section(body, getString(R.string.diagnostics));
        ui.action(ui.card(body), drawable.ui_file_text, getString(R.string.runtime_log),
                getString(R.string.runtime_log_summary), this::showLogs);
    }

    private void showLogs() {
        showingLogs = true;
        LinearLayout body = showDetail(getString(R.string.runtime_log), () -> onTabSelected(Tab.ABOUT));
        ModuleUi ui = ui();
        logText = ui.text(ModuleRunLog.entries(), 13, ui.textColor(), false);
        logText.setTypeface(Typeface.MONOSPACE);
        logText.setTextIsSelectable(true);
        logText.setLineSpacing(ui.dp(5), 1f);
        ui.padding(logText, 16, 16);
        ui.add(ui.card(body), logText, 0);
    }

    private void showCompatibility(LinearLayout body) {
        int status = R.string.missing;
        try {
            PackageInfo host = getPackageManager().getPackageInfo(Feature.TARGET, 0);
            status = host.getLongVersionCode() == Feature.TARGET_VERSION ? R.string.compatible : R.string.unsupported;
        } catch (PackageManager.NameNotFoundException ignored) {
            // A settings app can be installed before its target app.
        }
        ui().compatibilityCard(body, getString(R.string.target_name), getString(R.string.target_version),
                getString(status));
    }
}
