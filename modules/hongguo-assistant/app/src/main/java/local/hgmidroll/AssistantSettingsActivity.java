package local.hgmidroll;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BulletSpan;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import local.xposed.ui.ModuleActivity;
import local.xposed.ui.ModuleUi;
import local.xposed.ui.R.drawable;

public final class AssistantSettingsActivity extends ModuleActivity {
    private static final int ALLOW_UPDATE_INSTALL = 31;
    private static final int EXPORT_SETTINGS = 32;
    private static final int IMPORT_SETTINGS = 33;
    private static final long UPDATE_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L;
    private static final Executor UPDATE_IO = Executors.newSingleThreadExecutor();
    private static final Executor BACKUP_IO = Executors.newSingleThreadExecutor();
    private static final String REPOSITORY = "https://github.com/LeonardoNorskog/xposed-modules";
    private static final String RELEASES = REPOSITORY + "/releases";
    private static long lastUpdateCheck = -UPDATE_CHECK_INTERVAL_MS;

    private final Map<FilterPreference, Switch> switches = new EnumMap<>(FilterPreference.class);
    private final Map<PlaybackPreference, TextView> playbackRows = new EnumMap<>(PlaybackPreference.class);
    private final Map<PlaybackPreference, List<Button>> chips = new EnumMap<>(PlaybackPreference.class);
    private final Runnable connectionChanged = this::refreshControls;
    private final SharedPreferences.OnSharedPreferenceChangeListener legacyChanged = (prefs, key) -> {
        if (ModuleLogProvider.LOGS.equals(key)) {
            refreshLogs();
        } else {
            refreshControls();
        }
    };
    private AssistantApplication assistant;
    private ModuleUi ui;
    private Screen screen = Screen.HOME;
    private PackageInfo host;
    private ImageView homeGlyph;
    private TextView homeTitle;
    private TextView homeDetail;
    private TextView saveStatus;
    private TextView logText;
    private Dialog updateDialog;
    private Popup activePopup;
    private LinearLayout updateContent;
    private TextView updateSummary;
    private View exportSettings;
    private View importSettings;
    private Switch hideLauncher;
    private TextView playbackSummary;
    private TextView appearanceSummary;
    private GitHubUpdates updates;
    private File pendingInstall;
    private GitHubUpdates.Release availableUpdate;
    private UpdatePhase updatePhase = UpdatePhase.READY;
    private String updateMessage;
    private String browserFallback;
    private boolean updateBusy;
    private boolean refreshing;
    private boolean saving;
    private boolean saveFailed;

    private enum Screen {
        HOME(Tab.HOME), SETTINGS(Tab.SETTINGS), ABOUT(Tab.ABOUT), ADS("广告过滤"), PLAYBACK("播放"),
        APPEARANCE("界面"), CONTROLS("互动控件"), BACKUP("配置备份"), LOGS("运行日志");

        final String title;
        final Tab tab;

        Screen(String title) {
            this.title = title;
            this.tab = null;
        }

        Screen(Tab tab) {
            this.title = null;
            this.tab = tab;
        }
    }

    private enum Popup {
        UPDATES("检查更新"), RELEASE_NOTES("更新说明");

        final String title;

        Popup(String title) {
            this.title = title;
        }
    }

    private enum UpdatePhase {
        READY("检查新版", drawable.ui_refresh_cw),
        CHECKING("正在检查更新…", drawable.ui_refresh_cw),
        CURRENT("当前已是最新版", drawable.ui_check),
        MIRROR_CURRENT("备用源暂无新版", drawable.ui_info),
        AVAILABLE("发现新版", drawable.ui_download),
        DOWNLOADING("正在下载安装包…", drawable.ui_download),
        INSTALLING("安装更新", drawable.ui_download),
        FAILED("暂时无法更新", drawable.ui_info);

        final String title;
        final int icon;

        UpdatePhase(String title, int icon) {
            this.title = title;
            this.icon = icon;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        assistant = (AssistantApplication) getApplication();
        ui = ui();
        updates = new GitHubUpdates(this);
        Popup restoredPopup = null;
        if (savedInstanceState != null) {
            String fileName = savedInstanceState.getString("pending_update");
            if (fileName != null) {
                pendingInstall = new File(new File(getCacheDir(), "updates"), fileName);
            }
            String savedScreen = savedInstanceState.getString("screen", Screen.HOME.name());
            if ("UPDATES".equals(savedScreen) || "RELEASE_NOTES".equals(savedScreen)) {
                screen = Screen.ABOUT;
                restoredPopup = Popup.valueOf(savedScreen);
            } else {
                screen = Screen.valueOf(savedScreen);
                String savedPopup = savedInstanceState.getString("update_popup");
                if (savedPopup != null) restoredPopup = Popup.valueOf(savedPopup);
            }
            restoreUpdateState(savedInstanceState);
        }
        host = installedHost();
        show(screen);
        if (restoredPopup != null) showUpdatePopup(restoredPopup);
    }

    @Override
    protected void onStart() {
        super.onStart();
        assistant.addConnectionListener(connectionChanged);
        ModuleLogProvider.local(this).registerOnSharedPreferenceChangeListener(legacyChanged);
        assistant.checkShizuConnection();
        assistant.refreshFrameworkScope();
        PackageInfo installed = installedHost();
        boolean changed = installed == null ? host != null
                : host == null || installed.getLongVersionCode() != host.getLongVersionCode();
        host = installed;
        if (changed && screen == Screen.HOME) show(Screen.HOME);
        else refreshControls();
        refreshLogs();
        if (pendingInstall == null
                && SystemClock.elapsedRealtime() - lastUpdateCheck >= UPDATE_CHECK_INTERVAL_MS) {
            checkForUpdates();
        }
    }

    @Override
    protected void onStop() {
        ModuleLogProvider.local(this).unregisterOnSharedPreferenceChangeListener(legacyChanged);
        assistant.removeConnectionListener(connectionChanged);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (updateDialog != null) updateDialog.dismiss();
        super.onDestroy();
    }

    private PackageInfo installedHost() {
        try {
            return getPackageManager().getPackageInfo(FilterPreference.HOST_PACKAGE, 0);
        } catch (PackageManager.NameNotFoundException missing) {
            return null;
        }
    }

    private boolean hostSupported() {
        return host != null && host.getLongVersionCode() == FilterPreference.HOST_VERSION;
    }

    @Override
    protected void onTabSelected(Tab tab) {
        show(switch (tab) {
            case HOME -> Screen.HOME;
            case SETTINGS -> Screen.SETTINGS;
            case ABOUT -> Screen.ABOUT;
        });
    }

    private void show(Screen target) {
        screen = target;
        switches.clear();
        playbackRows.clear();
        chips.clear();
        homeTitle = homeDetail = saveStatus = logText = updateSummary = null;
        homeGlyph = null;
        playbackSummary = appearanceSummary = null;
        exportSettings = importSettings = null;
        hideLauncher = null;
        Screen parent = target == Screen.LOGS ? Screen.ABOUT : Screen.SETTINGS;
        LinearLayout body = target.tab != null ? showTab(target.tab)
                : showDetail(target.title, () -> show(parent));
        switch (target) {
            case HOME -> home(body);
            case SETTINGS -> settings(body);
            case ABOUT -> about(body);
            case ADS -> ads(body);
            case PLAYBACK -> playback(body);
            case APPEARANCE -> appearance(body);
            case CONTROLS -> controls(body);
            case BACKUP -> backup(body);
            case LOGS -> logs(body);
        }
        if (target != Screen.LOGS) {
            saveStatus = ui.caption(body, "");
            saveStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        }
        refreshControls();
    }

    private void home(LinearLayout body) {
        ModuleUi.StatusCard status = ui.statusCard(body, drawable.ui_check, "", "");
        homeGlyph = status.icon;
        homeTitle = status.title;
        homeDetail = status.detail;

        String supported = "支持 " + FilterPreference.HOST_VERSION_NAME;
        String versionText = hostSupported() ? host.versionName
                : host == null ? supported : "当前 " + host.versionName + " · " + supported;
        ui.compatibilityCard(body, "红果免费短剧", versionText,
                host == null ? "未安装" : hostSupported() ? "已适配" : "未适配");

        ui.section(body, "总开关控制");
        LinearLayout main = ui.card(body);
        switchRow(main, FilterPreference.MODULE_ENABLED, "切换后重开红果");
        hideLauncher = ui.toggle(main, "隐藏桌面图标", "从 LSPosed 的模块设置可再次打开");
        hideLauncher.setOnCheckedChangeListener((button, hide) -> {
            if (!refreshing) changeLauncher(hide);
        });
    }

    private void settings(LinearLayout body) {
        pageCard(body, drawable.ui_funnel, Screen.ADS, "中插、推荐流和开屏广告");
        playbackSummary = (TextView) pageCard(body, drawable.ui_play, Screen.PLAYBACK, "").getTag();
        appearanceSummary = (TextView) pageCard(body, drawable.ui_panels_top_left, Screen.APPEARANCE, "").getTag();
        pageCard(body, drawable.ui_sliders_horizontal, Screen.CONTROLS, "透明度和按钮显隐");
        pageCard(body, drawable.ui_database, Screen.BACKUP, "导入和导出设置");
    }

    private LinearLayout pageCard(LinearLayout body, int icon, Screen target, String detail) {
        return ui.action(ui.card(body), icon, target.title, detail, () -> show(target));
    }

    private void ads(LinearLayout body) {
        switchRow(ui.card(body), FilterPreference.MASTER, null);
        LinearLayout filters = ui.card(body);
        switchRow(filters, FilterPreference.PORTRAIT, null);
        switchRow(filters, FilterPreference.LANDSCAPE, null);
        switchRow(filters, FilterPreference.FEED, null);
        switchRow(filters, FilterPreference.SPLASH, null);
    }

    private void playback(LinearLayout body) {
        chipCard(body, PlaybackPreference.SPEED);
        chipCard(body, PlaybackPreference.QUALITY);
        switchRow(ui.card(body), FilterPreference.REMEMBER_SERIES, null);
        ui.caption(body, "默认倍速和画质在下次切集时应用。按剧记忆优先使用手动选择。");
    }

    private void appearance(LinearLayout body) {
        LinearLayout options = ui.card(body);
        switchRow(options, FilterPreference.HIDE_MALL, "返回红果时生效");
        switchRow(options, FilterPreference.HIDE_PLAYER_RECORD_OVERLAY, "修改后重开红果");
        switchRow(options, FilterPreference.DEFAULT_CLEAR_SCREEN, null);
        switchRow(options, FilterPreference.CLEAR_SCREEN_DANMAKU, "竖屏切集或重新进入清屏时生效");
        switchRow(options, FilterPreference.PAUSE_CLEAR_SCREEN, null);
    }

    private void controls(LinearLayout body) {
        chipCard(body, PlaybackPreference.CONTROLS_OPACITY);
        LinearLayout buttons = ui.card(body);
        for (PlaybackPreference preference : new PlaybackPreference[]{
                PlaybackPreference.FAVORITE_DISPLAY, PlaybackPreference.COMMENTS_DISPLAY,
                PlaybackPreference.LIKES_DISPLAY, PlaybackPreference.SHARE_DISPLAY}) {
            LinearLayout row = ui.action(buttons, 0, preference.title, "", true,
                    () -> choosePlayback(preference));
            playbackRows.put(preference, (TextView) row.getTag());
        }
    }

    private void backup(LinearLayout body) {
        exportSettings = ui.action(ui.card(body), drawable.ui_upload, "导出设置", "保存为 JSON 文件",
                () -> chooseBackupFile(true));
        importSettings = ui.action(ui.card(body), drawable.ui_download, "导入设置", "从备份恢复设置",
                () -> chooseBackupFile(false));
        ui.caption(body, "导入前会预览将更改的设置。");
    }

    private void about(LinearLayout body) {
        ui.versionCard(body, getString(R.string.app_name),
                getString(R.string.installed_version, BuildConfig.VERSION_NAME));

        LinearLayout links = ui.card(body);
        LinearLayout updateRow = ui.action(links, drawable.ui_refresh_cw, "检查更新",
                updateSummaryText(), this::openUpdates);
        updateSummary = (TextView) updateRow.getTag();
        updateSummary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ui.action(links, drawable.ui_file_text, "更新说明", null, () -> showUpdatePopup(Popup.RELEASE_NOTES));
        ui.action(links, drawable.ui_github, "GitHub 仓库", null, () -> openLink(REPOSITORY));
        ui.section(body, "诊断");
        pageCard(body, drawable.ui_file_text, Screen.LOGS, "查看规则挂载和命中记录");
    }

    private void openLink(String address) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(address)));
        } catch (ActivityNotFoundException unavailable) {
            backupMessage("此设备没有可打开链接的应用。");
        }
    }

    private void releaseNotes(LinearLayout body) {
        ui.versionCard(body, getString(R.string.app_name),
                getString(R.string.installed_version, BuildConfig.VERSION_NAME));
        addNotesCard(body, getString(R.string.release_notes));
    }

    private void addNotesCard(LinearLayout body, String notes) {
        SpannableStringBuilder formatted = new SpannableStringBuilder();
        for (String line : notes.split("\\n", -1)) {
            if (formatted.length() > 0) formatted.append('\n');
            if (line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ")) {
                int start = formatted.length();
                formatted.append(line.substring(2));
                if (formatted.length() > start) {
                    formatted.setSpan(new BulletSpan(ui.dp(7), ui.textColor(), ui.dp(2)),
                            start, formatted.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            } else {
                formatted.append(line);
            }
        }
        TextView content = ui.text(formatted, 15, ui.textColor(), false);
        content.setLineSpacing(ui.dp(7), 1f);
        ui.padding(content, 18, 17);
        ui.add(ui.card(body), content, 0);
    }

    private void logs(LinearLayout body) {
        logText = ui.text("", 13, ui.textColor(), false);
        logText.setTypeface(Typeface.MONOSPACE);
        logText.setTextIsSelectable(true);
        logText.setLineSpacing(ui.dp(5), 1f);
        ui.padding(logText, 16, 16);
        ui.add(ui.card(body), logText, 0);
        refreshLogs();
    }

    private void refreshLogs() {
        if (logText == null) return;
        String entries = ModuleLogProvider.local(this).getString(ModuleLogProvider.LOGS, "");
        logText.setText(entries.isEmpty() ? "暂无运行日志。启动红果后再查看。" : entries);
    }

    private void switchRow(LinearLayout group, FilterPreference flag, String detail) {
        Switch control = ui.toggle(group, flag.title, detail);
        switches.put(flag, control);
        control.setOnCheckedChangeListener((button, checked) -> {
            if (refreshing) return;
            beginSave();
            assistant.save(flag, checked, saved -> {
                onSettingSaved(saved);
                if (saved && flag == FilterPreference.MODULE_ENABLED) backupMessage("请重开红果应用设置。");
            });
        });
    }

    private void chipCard(LinearLayout body, PlaybackPreference preference) {
        LinearLayout card = ui.card(body);
        ui.padding(card, 15, 15);
        TextView title = ui.text(preference.title, 17, ui.textColor(), true);
        title.setAccessibilityHeading(true);
        ui.add(card, title, 12);
        ViewGroup group = ui.chipGroup();
        List<Button> options = new ArrayList<>();
        chips.put(preference, options);
        for (PlaybackPreference.Option option : preference.options) {
            Button chip = ui.chip(option.label);
            chip.setOnClickListener(view -> savePlayback(preference, option));
            options.add(chip);
            group.addView(chip);
        }
        ui.add(card, group, 0);
    }

    private void choosePlayback(PlaybackPreference preference) {
        if (saving || !assistant.supportsPlaybackSettings()) return;
        List<String> labels = new ArrayList<>(preference.options.size());
        for (PlaybackPreference.Option option : preference.options) labels.add(option.label);
        ui.chooseOption(preference.title, labels, preference.options.indexOf(assistant.value(preference)),
                index -> savePlayback(preference, preference.options.get(index)));
    }

    private void savePlayback(PlaybackPreference preference, PlaybackPreference.Option choice) {
        if (saving || choice == assistant.value(preference)) return;
        beginSave();
        assistant.save(preference, choice, this::onSettingSaved);
    }

    private void beginSave() {
        saving = true;
        saveFailed = false;
        refreshControls();
    }

    private void onSettingSaved(boolean saved) {
        saving = false;
        saveFailed = !saved;
        if (!isDestroyed()) refreshControls();
    }

    private ComponentName launcherComponent() {
        return new ComponentName(this, getPackageName() + ".AssistantLauncher");
    }

    private boolean launcherHidden() {
        return getPackageManager().getComponentEnabledSetting(launcherComponent())
                == PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
    }

    private boolean canHideLauncher() {
        return assistant.isConnected() && assistant.frameworkName().toLowerCase(Locale.ROOT).contains("lsposed");
    }

    private void changeLauncher(boolean hide) {
        if (hide && !canHideLauncher()) {
            refreshControls();
            return;
        }
        try {
            getPackageManager().setComponentEnabledSetting(launcherComponent(), hide
                    ? PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
        } catch (RuntimeException error) {
            Log.w(ModuleLogProvider.TAG, "Unable to change launcher visibility", error);
            backupMessage("无法修改桌面图标状态。");
        }
        refreshControls();
    }

    private void refreshControls() {
        boolean connected = assistant.isConnected();
        boolean filtersOn = assistant.value(FilterPreference.MASTER);
        boolean moduleOn = assistant.value(FilterPreference.MODULE_ENABLED);
        boolean remote = assistant.supportsPlaybackSettings() && !saving;
        refreshing = true;
        for (var entry : switches.entrySet()) {
            FilterPreference flag = entry.getKey();
            Switch control = entry.getValue();
            if (!saving) control.setChecked(assistant.value(flag));
            enable(control, connected && !saving && (!flag.requiresAdFilter() || filtersOn));
        }
        if (hideLauncher != null) {
            boolean hidden = launcherHidden();
            hideLauncher.setChecked(hidden);
            enable(hideLauncher, hidden || canHideLauncher());
        }
        refreshing = false;
        for (var entry : playbackRows.entrySet()) {
            TextView value = entry.getValue();
            value.setText(assistant.value(entry.getKey()).label);
            enable((View) value.getParent(), remote);
        }
        for (var entry : chips.entrySet()) {
            PlaybackPreference preference = entry.getKey();
            PlaybackPreference.Option selected = assistant.value(preference);
            for (int i = 0; i < entry.getValue().size(); i++) {
                Button chip = entry.getValue().get(i);
                ui.markChip(chip, preference.options.get(i) == selected);
                enable(chip, remote);
            }
        }
        enable(exportSettings, remote);
        enable(importSettings, remote);
        if (updateSummary != null) updateSummary.setText(updateSummaryText());
        if (saveStatus != null) {
            saveStatus.setText(saving ? "正在保存…" : saveFailed ? "保存失败，请重试。" : "");
            saveStatus.setVisibility(saving || saveFailed ? View.VISIBLE : View.GONE);
        }
        if (homeTitle != null) refreshHomeStatus(connected, moduleOn);
        if (playbackSummary != null) {
            String speed = assistant.value(PlaybackPreference.SPEED).label;
            playbackSummary.setText("倍速" + speed + " · " + assistant.value(PlaybackPreference.QUALITY).label);
            appearanceSummary.setText("默认清屏" + state(FilterPreference.DEFAULT_CLEAR_SCREEN)
                    + " · 清屏弹幕" + state(FilterPreference.CLEAR_SCREEN_DANMAKU));
        }
    }

    private void refreshHomeStatus(boolean connected, boolean moduleOn) {
        Boolean scoped = assistant.hostInScope();
        boolean active = connected && moduleOn && Boolean.TRUE.equals(scoped) && hostSupported();
        homeGlyph.setImageResource(active ? drawable.ui_check : drawable.ui_info);
        if (!connected) {
            homeTitle.setText("等待框架连接");
            homeDetail.setText("请在 LSPosed 中启用红果助手。");
        } else if (!moduleOn) {
            homeTitle.setText("模块已暂停");
            homeDetail.setText(assistant.frameworkName() + " 已连接");
        } else if (Boolean.FALSE.equals(scoped)) {
            homeTitle.setText("尚未勾选红果");
            homeDetail.setText("请在模块作用域中勾选红果免费短剧。");
        } else {
            homeTitle.setText(active ? "模块已激活" : "框架已连接");
            homeDetail.setText(assistant.frameworkName() + " 已连接");
        }
    }

    private String state(FilterPreference flag) {
        return assistant.value(flag) ? "已开启" : "已关闭";
    }

    private static void enable(View view, boolean enabled) {
        if (view != null) {
            view.setEnabled(enabled);
            view.setAlpha(enabled ? 1f : 0.5f);
        }
    }

    private String updateTitle() {
        return updatePhase == UpdatePhase.AVAILABLE && availableUpdate != null
                ? "发现新版 " + availableUpdate.version : updatePhase.title;
    }

    private String updateSummaryText() {
        return updatePhase == UpdatePhase.READY ? "版本与安装包" : updateTitle();
    }

    private void openUpdates() {
        showUpdatePopup(Popup.UPDATES);
        if (availableUpdate == null) checkForUpdates();
    }

    private void showUpdatePopup(Popup popup) {
        if (updateDialog != null) updateDialog.dismiss();
        updateContent = null;
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        if (popup == Popup.UPDATES) {
            updateContent = body;
            renderUpdateContent();
        } else {
            releaseNotes(body);
        }
        Dialog shown = ui.showDialog(popup.title, body);
        activePopup = popup;
        updateDialog = shown;
        shown.setOnDismissListener(dialog -> {
            if (updateDialog != shown) return;
            updateDialog = null;
            updateContent = null;
            activePopup = null;
        });
    }

    private void renderUpdateContent() {
        if (updateContent == null) return;
        updateContent.removeAllViews();
        String installedVersion = getString(R.string.installed_version, BuildConfig.VERSION_NAME);
        ui.statusCard(updateContent, updatePhase.icon, updateTitle(),
                updateMessage == null ? installedVersion : updateMessage);

        if (availableUpdate != null && !availableUpdate.notes.isEmpty()) {
            ui.section(updateContent, "更新说明");
            addNotesCard(updateContent, availableUpdate.notes);
        }
        if (updateBusy) return;

        LinearLayout actions = ui.card(updateContent);
        if (availableUpdate != null) {
            ui.action(actions, drawable.ui_download, "下载并安装", null, this::downloadUpdate);
        }
        ui.action(actions, drawable.ui_refresh_cw,
                updatePhase == UpdatePhase.READY ? "检查更新" : "重新检查", null, this::checkForUpdates);
        if (browserFallback != null) {
            ui.action(actions, drawable.ui_github, "浏览器下载", null, () -> openLink(browserFallback));
        }
    }

    private void checkForUpdates() {
        if (updateBusy) return;
        lastUpdateCheck = SystemClock.elapsedRealtime();
        availableUpdate = null;
        browserFallback = null;
        runUpdateTask(UpdatePhase.CHECKING, updates::check, result -> {
            availableUpdate = result.release;
            if (availableUpdate != null) {
                browserFallback = GitHubUpdates.downloadAddress(availableUpdate);
                setUpdateStatus(UpdatePhase.AVAILABLE, null);
            } else if (result.fromMirror) {
                browserFallback = RELEASES;
                setUpdateStatus(UpdatePhase.MIRROR_CURRENT, "备用清单可能有缓存，可用浏览器核对。");
            } else {
                setUpdateStatus(UpdatePhase.CURRENT, null);
            }
        }, RELEASES);
    }

    private void downloadUpdate() {
        GitHubUpdates.Release release = availableUpdate;
        if (release == null) return;
        runUpdateTask(UpdatePhase.DOWNLOADING, () -> updates.download(release), this::installUpdate,
                GitHubUpdates.downloadAddress(release));
    }

    private <T> void runUpdateTask(UpdatePhase phase, Callable<T> work, Consumer<T> completed,
                                   String fallback) {
        if (updateBusy) return;
        updateBusy = true;
        setUpdateStatus(phase, null);
        UPDATE_IO.execute(() -> {
            try {
                T result = work.call();
                runOnUiThread(() -> {
                    updateBusy = false;
                    if (!isFinishing() && !isDestroyed()) completed.accept(result);
                });
            } catch (Exception error) {
                Log.w(ModuleLogProvider.TAG, "GitHub update failed", error);
                String failure = error instanceof GitHubUpdates.UpdateException
                        ? error.getMessage() : phase == UpdatePhase.CHECKING
                        ? "暂时无法读取更新清单，可以使用浏览器下载。"
                        : "无法下载或校验安装包，请重试。";
                runOnUiThread(() -> {
                    updateBusy = false;
                    if (isFinishing() || isDestroyed()) return;
                    browserFallback = fallback;
                    setUpdateStatus(UpdatePhase.FAILED, failure);
                });
            }
        });
    }

    private void setUpdateStatus(UpdatePhase phase, String message) {
        updatePhase = phase;
        updateMessage = message;
        if (updateSummary != null) updateSummary.setText(updateSummaryText());
        renderUpdateContent();
    }

    private void installUpdate(File apk) {
        if (!apk.isFile()) {
            setUpdateStatus(UpdatePhase.FAILED, "更新文件已不可用。请重新下载。");
            return;
        }
        try {
            if (!getPackageManager().canRequestPackageInstalls()) {
                pendingInstall = apk;
                setUpdateStatus(UpdatePhase.INSTALLING, "请允许红果助手安装应用。");
                startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.fromParts("package", getPackageName(), null)), ALLOW_UPDATE_INSTALL);
                return;
            }
            Uri content = UpdateFileProvider.uri(this, apk);
            Intent install = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(content, UpdateFileProvider.APK_TYPE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(install);
            setUpdateStatus(UpdatePhase.INSTALLING, "安装包已校验，请在系统安装器中确认。");
        } catch (ActivityNotFoundException | IllegalArgumentException | SecurityException error) {
            pendingInstall = null;
            setUpdateStatus(UpdatePhase.FAILED, "无法打开 Android 安装器。");
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (pendingInstall != null) state.putString("pending_update", pendingInstall.getName());
        state.putString("screen", screen.name());
        if (activePopup != null) state.putString("update_popup", activePopup.name());
        UpdatePhase stablePhase = switch (updatePhase) {
            case CHECKING -> UpdatePhase.READY;
            case DOWNLOADING -> UpdatePhase.AVAILABLE;
            default -> updatePhase;
        };
        state.putString("update_phase", stablePhase.name());
        state.putString("update_message", updateMessage);
        state.putString("update_browser", browserFallback);
        if (availableUpdate != null) {
            state.putString("update_version", availableUpdate.version);
            state.putString("update_digest", availableUpdate.digest);
            state.putLong("update_size", availableUpdate.size);
            state.putString("update_notes", availableUpdate.notes);
        }
    }

    private void restoreUpdateState(Bundle state) {
        updatePhase = UpdatePhase.valueOf(state.getString("update_phase", UpdatePhase.READY.name()));
        updateMessage = state.getString("update_message");
        String version = state.getString("update_version");
        if (version != null) {
            availableUpdate = new GitHubUpdates.Release(version, state.getString("update_digest"),
                    state.getLong("update_size"), state.getString("update_notes", ""));
        }
        if (state.getString("update_browser") != null) {
            browserFallback = availableUpdate == null ? RELEASES : GitHubUpdates.downloadAddress(availableUpdate);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == EXPORT_SETTINGS || requestCode == IMPORT_SETTINGS) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                handleBackupFile(data.getData(), requestCode == EXPORT_SETTINGS);
            }
            return;
        }
        if (requestCode != ALLOW_UPDATE_INSTALL || pendingInstall == null) return;
        File apk = pendingInstall;
        pendingInstall = null;
        if (getPackageManager().canRequestPackageInstalls()) {
            installUpdate(apk);
        } else {
            setUpdateStatus(UpdatePhase.FAILED, "安装权限未开启。");
        }
    }

    private void chooseBackupFile(boolean export) {
        Intent picker = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(export ? "application/json" : "*/*");
        if (export) picker.putExtra(Intent.EXTRA_TITLE, "HongguoAssistant-settings.json");
        try {
            startActivityForResult(picker, export ? EXPORT_SETTINGS : IMPORT_SETTINGS);
        } catch (ActivityNotFoundException error) {
            backupMessage("系统文件选择器不可用");
        }
    }

    private void handleBackupFile(Uri file, boolean export) {
        Map<String, Object> snapshot = export ? SettingsBackup.snapshot(assistant) : null;
        BACKUP_IO.execute(() -> {
            try {
                if (export) {
                    try (OutputStream output = getContentResolver().openOutputStream(file, "wt")) {
                        if (output == null) throw new IOException("Cannot open backup");
                        SettingsBackup.write(output, snapshot);
                    }
                    runOnUiThread(() -> backupMessage("设置已导出"));
                } else {
                    try (InputStream input = getContentResolver().openInputStream(file)) {
                        if (input == null) throw new IOException("Cannot open backup");
                        Map<String, Object> values = SettingsBackup.read(input);
                        runOnUiThread(() -> confirmImport(values));
                    }
                }
            } catch (Exception error) {
                Log.w(ModuleLogProvider.TAG, "Settings backup failed", error);
                runOnUiThread(() -> backupMessage(export ? "导出失败，请重试" : "无法读取红果助手设置备份"));
            }
        });
    }

    private void confirmImport(Map<String, Object> values) {
        if (isFinishing() || isDestroyed()) return;
        StringBuilder changes = new StringBuilder();
        for (FilterPreference flag : FilterPreference.values()) {
            if (values.get(flag.key) instanceof Boolean value && value != assistant.value(flag)) {
                changes.append(flag.title).append(" → ")
                        .append(value ? "开启" : "关闭").append('\n');
            }
        }
        for (PlaybackPreference preference : PlaybackPreference.values()) {
            if (values.get(preference.key) instanceof String value && !value.equals(assistant.value(preference).value)) {
                changes.append(preference.title).append(" → ")
                        .append(preference.selected(value).label).append('\n');
            }
        }
        if (changes.length() == 0) {
            backupMessage("备份与当前设置一致");
            return;
        }
        new AlertDialog.Builder(this).setTitle("应用以下设置")
                .setMessage(changes.toString().trim())
                .setNegativeButton("取消", null)
                .setPositiveButton("应用", (dialog, which) -> {
                    beginSave();
                    assistant.saveAll(values, saved -> {
                        onSettingSaved(saved);
                        backupMessage(saved ? "设置已导入" : "导入失败，请重试");
                    });
                }).show();
    }

    private void backupMessage(String message) {
        if (!isFinishing() && !isDestroyed()) Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
