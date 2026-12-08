package local.hgmidroll;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.ScrollView;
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

public final class AssistantSettingsActivity extends Activity {
    private static final int ALLOW_UPDATE_INSTALL = 31;
    private static final int EXPORT_SETTINGS = 32;
    private static final int IMPORT_SETTINGS = 33;
    private static final int BOTTOM_BAR_MARGIN = 10;
    private static final long UPDATE_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L;
    private static final Executor UPDATE_IO = Executors.newSingleThreadExecutor();
    private static final Executor BACKUP_IO = Executors.newSingleThreadExecutor();
    private static final String REPOSITORY = "https://github.com/LeonardoNorskog/xposed-modules";
    private static final String RELEASES = REPOSITORY + "/releases?q=hongguo-assistant&expanded=true";
    private static long lastUpdateCheck = -UPDATE_CHECK_INTERVAL_MS;

    private final Map<FilterPreference, Switch> switches = new EnumMap<>(FilterPreference.class);
    private final Map<PlaybackPreference, TextView> playbackRows = new EnumMap<>(PlaybackPreference.class);
    private final Map<PlaybackPreference, List<Button>> chips = new EnumMap<>(PlaybackPreference.class);
    private final Map<Screen, Integer> tabScrollPositions = new EnumMap<>(Screen.class);
    private final Runnable connectionChanged = this::refreshControls;
    private final SharedPreferences.OnSharedPreferenceChangeListener legacyChanged = (prefs, key) -> {
        if (ModuleLogProvider.LOGS.equals(key)) {
            refreshLogs();
        } else {
            refreshControls();
        }
    };
    private AssistantApplication assistant;
    private AssistantUi ui;
    private Screen screen = Screen.HOME;
    private LinearLayout page;
    private AssistantTabBar bottomBar;
    private ScrollView scroll;
    private Runnable backRegistration;
    private PackageInfo host;
    private ImageView homeGlyph;
    private TextView homeTitle;
    private TextView homeDetail;
    private TextView saveStatus;
    private TextView logText;
    private TextView updateStatus;
    private View checkUpdates;
    private View exportSettings;
    private View importSettings;
    private Switch hideLauncher;
    private TextView playbackSummary;
    private TextView appearanceSummary;
    private GitHubUpdates updates;
    private File pendingInstall;
    private String updateMessage;
    private boolean updateBusy;
    private boolean refreshing;
    private boolean saving;
    private boolean saveFailed;

    private enum Screen {
        HOME("主页", 0), SETTINGS("设置", 1), ABOUT("关于", 2), ADS("广告过滤"), PLAYBACK("播放"),
        APPEARANCE("界面"), CONTROLS("互动控件"), BACKUP("配置备份"), LOGS("运行日志");

        final String title;
        final int tabIndex;

        Screen(String title) {
            this(title, -1);
        }

        Screen(String title, int tabIndex) {
            this.title = title;
            this.tabIndex = tabIndex;
        }

        boolean isTab() {
            return tabIndex >= 0;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        assistant = (AssistantApplication) getApplication();
        ui = new AssistantUi(this);
        updates = new GitHubUpdates(this);
        if (savedInstanceState != null) {
            String fileName = savedInstanceState.getString("pending_update");
            if (fileName != null) {
                pendingInstall = new File(new File(getCacheDir(), "updates"), fileName);
            }
            screen = Screen.valueOf(savedInstanceState.getString("screen", Screen.HOME.name()));
            updateMessage = savedInstanceState.getString("update_message");
        }
        host = installedHost();
        FrameLayout root = new FrameLayout(this);
        root.setBackground(ui.pageBackground());
        page = ui.column();
        root.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addBottomBar(root);
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        setContentView(root);
        show(screen);
        if (savedInstanceState != null) {
            int position = savedInstanceState.getInt("scroll");
            scrollToPosition(position);
        }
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
            checkForUpdates(false);
        }
    }

    @Override
    protected void onStop() {
        ModuleLogProvider.local(this).unregisterOnSharedPreferenceChangeListener(legacyChanged);
        assistant.removeConnectionListener(connectionChanged);
        super.onStop();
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

    private int contentWidth() {
        return ui.dp(Math.min(560, getResources().getConfiguration().screenWidthDp));
    }

    private void show(Screen target) {
        Screen previous = screen;
        if (scroll != null && previous.isTab()) {
            tabScrollPositions.put(previous, scroll.getScrollY());
        }
        screen = target;
        switches.clear();
        playbackRows.clear();
        chips.clear();
        homeTitle = homeDetail = saveStatus = logText = updateStatus = null;
        homeGlyph = null;
        playbackSummary = appearanceSummary = null;
        checkUpdates = exportSettings = importSettings = null;
        hideLauncher = null;
        page.removeAllViews();
        LinearLayout header = ui.row();
        header.setPaddingRelative(ui.dp(target.isTab() ? 24 : 10), ui.dp(14), ui.dp(22), ui.dp(12));
        if (!target.isTab()) {
            ImageView back = ui.icon(R.drawable.ui_chevron_left, AssistantUi.TEXT);
            back.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            back.setContentDescription("返回");
            ui.padding(back, 10, 10);
            back.setBackground(ui.ripple(0, 14, 0));
            back.setOnClickListener(view -> goBack());
            back.setFocusable(true);
            LinearLayout.LayoutParams button = new LinearLayout.LayoutParams(ui.dp(46), ui.dp(46));
            button.setMarginEnd(ui.dp(4));
            header.addView(back, button);
        }
        TextView title = ui.text(target.title, 27, AssistantUi.TEXT, true);
        title.setMinHeight(ui.dp(44));
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setAccessibilityHeading(true);
        header.addView(title);
        page.addView(header, centeredContent());

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body = ui.column();
        body.setPaddingRelative(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(16));
        scroll.addView(body, new FrameLayout.LayoutParams(
                contentWidth(), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
        page.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        bottomBar.setVisibility(target.isTab() ? View.VISIBLE : View.GONE);
        if (target.isTab()) bottomBar.select(target.tabIndex, previous.isTab() && previous != target);
        updateScrollPadding();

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
        updateBackRegistration();
        refreshControls();
        if (target.isTab()) scrollToPosition(tabScrollPositions.getOrDefault(target, 0));
    }

    private LinearLayout.LayoutParams centeredContent() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                contentWidth(), ViewGroup.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.CENTER_HORIZONTAL;
        return params;
    }

    private void addBottomBar(FrameLayout root) {
        bottomBar = new AssistantTabBar(ui);
        addTab(Screen.HOME, R.drawable.ui_house);
        addTab(Screen.SETTINGS, R.drawable.ui_settings);
        addTab(Screen.ABOUT, R.drawable.ui_info);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                contentWidth() - ui.dp(32), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        params.bottomMargin = ui.dp(BOTTOM_BAR_MARGIN);
        root.addView(bottomBar, params);
        bottomBar.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> updateScrollPadding());
    }

    private void addTab(Screen tab, int icon) {
        bottomBar.addTab(icon, tab.title, () -> {
            if (screen != tab) show(tab);
        });
    }

    private void updateScrollPadding() {
        if (scroll == null) return;
        int padding = screen.isTab()
                ? Math.max(ui.dp(61), bottomBar.getHeight()) + ui.dp(BOTTOM_BAR_MARGIN) : 0;
        if (scroll.getPaddingBottom() != padding) scroll.setPadding(0, 0, 0, padding);
    }

    private void scrollToPosition(int position) {
        ScrollView currentScroll = scroll;
        if (position != 0) currentScroll.post(() -> currentScroll.scrollTo(0, position));
    }

    private void goBack() {
        show(screen == Screen.LOGS ? Screen.ABOUT : Screen.SETTINGS);
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (screen.isTab()) super.onBackPressed();
        else goBack();
    }

    private void updateBackRegistration() {
        if (backRegistration != null) {
            backRegistration.run();
            backRegistration = null;
        }
        if (Build.VERSION.SDK_INT >= 33 && !screen.isTab()) {
            android.window.OnBackInvokedCallback callback = this::goBack;
            var dispatcher = getOnBackInvokedDispatcher();
            dispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            backRegistration = () -> dispatcher.unregisterOnBackInvokedCallback(callback);
        }
    }

    private void home(LinearLayout body) {
        LinearLayout connection = ui.row();
        ui.padding(connection, 17, 19);
        homeGlyph = ui.iconTile(connection, R.drawable.ui_check, 40);
        LinearLayout labels = ui.column();
        homeTitle = ui.text("", 21, AssistantUi.TEXT, true);
        homeDetail = ui.text("", 14, AssistantUi.SECONDARY, false);
        homeDetail.setPadding(0, ui.dp(5), 0, 0);
        labels.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        labels.addView(homeTitle);
        labels.addView(homeDetail);
        connection.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        ui.add(ui.card(body), connection, 0);

        LinearLayout compatibility = ui.row();
        ui.padding(compatibility, 17, 16);
        LinearLayout hostLabels = ui.column();
        hostLabels.addView(ui.text("红果免费短剧", 19, AssistantUi.TEXT, true));
        String supported = "支持 " + FilterPreference.HOST_VERSION_NAME;
        String versionText = hostSupported() ? host.versionName
                : host == null ? supported : "当前 " + host.versionName + " · " + supported;
        TextView version = ui.text(versionText, 15, AssistantUi.SECONDARY, false);
        version.setPadding(0, ui.dp(5), 0, 0);
        hostLabels.addView(version);
        compatibility.addView(hostLabels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView badge = ui.text(host == null ? "未安装" : hostSupported() ? "已适配" : "未适配",
                13, AssistantUi.ACCENT, true);
        badge.setBackground(ui.rounded(AssistantUi.APRICOT, 18, 0));
        ui.padding(badge, 10, 6);
        compatibility.addView(badge);
        ui.add(ui.card(body), compatibility, 0);

        ui.section(body, "总开关控制");
        LinearLayout main = ui.card(body);
        switchRow(main, FilterPreference.MODULE_ENABLED, "切换后重开红果");
        hideLauncher = ui.toggle(main, "隐藏桌面图标", "从 LSPosed 的模块设置可再次打开");
        hideLauncher.setOnCheckedChangeListener((button, hide) -> {
            if (!refreshing) changeLauncher(hide);
        });
    }

    private void settings(LinearLayout body) {
        pageCard(body, R.drawable.ui_funnel, Screen.ADS, "中插、推荐流和开屏广告");
        playbackSummary = (TextView) pageCard(body, R.drawable.ui_play, Screen.PLAYBACK, "").getTag();
        appearanceSummary = (TextView) pageCard(body, R.drawable.ui_panels_top_left, Screen.APPEARANCE, "").getTag();
        pageCard(body, R.drawable.ui_sliders_horizontal, Screen.CONTROLS, "透明度和按钮显隐");
        pageCard(body, R.drawable.ui_database, Screen.BACKUP, "导入和导出设置");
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
        exportSettings = ui.action(ui.card(body), R.drawable.ui_upload, "导出设置", "保存为 JSON 文件",
                () -> chooseBackupFile(true));
        importSettings = ui.action(ui.card(body), R.drawable.ui_download, "导入设置", "从备份恢复设置",
                () -> chooseBackupFile(false));
        ui.caption(body, "导入前会预览将更改的设置。");
    }

    private void about(LinearLayout body) {
        LinearLayout version = ui.row();
        ui.padding(version, 16, 17);
        ui.iconTile(version, R.drawable.ui_info, 40);
        LinearLayout labels = ui.column();
        labels.addView(ui.text(getString(R.string.app_name), 19, AssistantUi.TEXT, true));
        TextView versionLabel = ui.text(getString(R.string.installed_version, BuildConfig.VERSION_NAME),
                14, AssistantUi.SECONDARY, false);
        versionLabel.setPadding(0, ui.dp(5), 0, 0);
        labels.addView(versionLabel);
        version.addView(labels);
        ui.add(ui.card(body), version, 0);

        LinearLayout links = ui.card(body);
        checkUpdates = ui.action(links, R.drawable.ui_refresh_cw, "检查更新", null, () -> checkForUpdates(true));
        ui.action(links, R.drawable.ui_file_text, "更新说明", null, this::showReleaseNotes);
        ui.action(links, R.drawable.ui_github, "GitHub 仓库", null, () -> openLink(REPOSITORY));
        updateStatus = ui.caption(body, updateMessage);
        updateStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ui.section(body, "诊断");
        pageCard(body, R.drawable.ui_file_text, Screen.LOGS, "查看规则挂载和命中记录");
    }

    private void openLink(String address) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(address)));
        } catch (ActivityNotFoundException unavailable) {
            backupMessage("此设备没有可打开链接的应用。");
        }
    }

    private void showReleaseNotes() {
        new AlertDialog.Builder(this)
                .setTitle("更新说明 · " + BuildConfig.VERSION_NAME)
                .setMessage(R.string.release_notes)
                .setPositiveButton("关闭", null)
                .show();
    }

    private void logs(LinearLayout body) {
        logText = ui.text("", 13, AssistantUi.TEXT, false);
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
        TextView title = ui.text(preference.title, 17, AssistantUi.TEXT, true);
        title.setAccessibilityHeading(true);
        ui.add(card, title, 12);
        AssistantUi.ChipFlow group = ui.new ChipFlow();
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
        Dialog dialog = new Dialog(this);
        LinearLayout panel = ui.column();
        panel.setBackground(ui.rounded(AssistantUi.CREAM, 25, 0));
        panel.setPadding(ui.dp(14), ui.dp(15), ui.dp(14), ui.dp(12));
        View handle = new View(this);
        handle.setBackground(ui.rounded(0xffc2aaa1, 3, 0));
        LinearLayout.LayoutParams grip = new LinearLayout.LayoutParams(ui.dp(39), ui.dp(4));
        grip.gravity = Gravity.CENTER_HORIZONTAL;
        grip.bottomMargin = ui.dp(13);
        panel.addView(handle, grip);
        TextView title = ui.text(preference.title, 21, AssistantUi.TEXT, true);
        title.setAccessibilityHeading(true);
        ui.padding(title, 9, 6);
        ui.add(panel, title, 8);
        LinearLayout choices = ui.column();
        choices.setBackground(ui.rounded(AssistantUi.GLASS, 16, 0xffffffff));
        PlaybackPreference.Option selected = assistant.value(preference);
        for (PlaybackPreference.Option option : preference.options) {
            if (choices.getChildCount() > 0) ui.divider(choices);
            RadioButton item = new RadioButton(this);
            item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            item.setText(option.label);
            item.setTextSize(16);
            item.setTextColor(AssistantUi.TEXT);
            Drawable mark = item.getButtonDrawable().mutate();
            item.setButtonDrawable((Drawable) null);
            mark.setTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                    new int[]{AssistantUi.ACCENT, AssistantUi.SECONDARY}));
            item.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, mark, null);
            item.setChecked(option == selected);
            item.setMinHeight(ui.dp(49));
            item.setBackground(ui.ripple(0, 13, 0));
            ui.padding(item, 12, 7);
            item.setOnClickListener(view -> {
                dialog.dismiss();
                savePlayback(preference, option);
            });
            ui.add(choices, item, 0);
        }
        ScrollView list = new ScrollView(this);
        list.addView(choices);
        ui.add(panel, list, 0);
        dialog.setContentView(panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        }
        dialog.show();
        if (window != null) {
            int available = ui.dp(Math.max(180, getResources().getConfiguration().screenHeightDp - 48));
            panel.measure(View.MeasureSpec.makeMeasureSpec(contentWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            window.setLayout(contentWidth(), Math.min(available, panel.getMeasuredHeight()));
        }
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
        enable(checkUpdates, !updateBusy);
        if (updateStatus != null) {
            updateStatus.setText(updateMessage);
            updateStatus.setVisibility(updateMessage == null ? View.GONE : View.VISIBLE);
        }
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
        homeGlyph.setImageResource(active ? R.drawable.ui_check : R.drawable.ui_info);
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

    private void checkForUpdates(boolean manual) {
        if (updateBusy) return;
        lastUpdateCheck = SystemClock.elapsedRealtime();
        runUpdateTask("正在检查更新…", updates::check, this::showUpdateResult, manual ? RELEASES : null);
    }

    private void showUpdateResult(GitHubUpdates.Release release) {
        if (release == null) {
            showUpdateStatus("当前已是最新版。");
            return;
        }
        String title = "发现新版 " + release.version;
        showUpdateStatus(title);
        String browserDownload = GitHubUpdates.downloadAddress(release);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(release.notes.isEmpty() ? "可下载并覆盖安装红果助手。" : release.notes)
                .setNeutralButton("浏览器下载", (dialog, which) -> openLink(browserDownload))
                .setNegativeButton("稍后", null)
                .setPositiveButton("下载并安装", (dialog, which) ->
                        runUpdateTask("正在下载安装包…", () -> updates.download(release), this::installUpdate,
                                browserDownload))
                .show();
    }

    private <T> void runUpdateTask(String message, Callable<T> work, Consumer<T> completed,
                                   String browserFallback) {
        if (updateBusy) return;
        updateBusy = true;
        showUpdateStatus(message);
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
                        ? error.getMessage() : "更新操作失败。";
                runOnUiThread(() -> {
                    updateBusy = false;
                    if (isFinishing() || isDestroyed()) return;
                    showUpdateStatus(failure);
                    if (browserFallback != null) {
                        new AlertDialog.Builder(this)
                                .setTitle("暂时无法更新")
                                .setMessage(failure)
                                .setNegativeButton("关闭", null)
                                .setPositiveButton("浏览器下载", (dialog, which) -> openLink(browserFallback))
                                .show();
                    }
                });
            }
        });
    }

    private void showUpdateStatus(String message) {
        updateMessage = message;
        refreshControls();
    }

    private void installUpdate(File apk) {
        if (!apk.isFile()) {
            showUpdateStatus("更新文件已不可用。请重新下载。");
            return;
        }
        try {
            if (!getPackageManager().canRequestPackageInstalls()) {
                pendingInstall = apk;
                showUpdateStatus("请允许红果助手安装应用。");
                startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.fromParts("package", getPackageName(), null)), ALLOW_UPDATE_INSTALL);
                return;
            }
            Uri content = UpdateFileProvider.uri(this, apk);
            Intent install = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(content, UpdateFileProvider.APK_TYPE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(install);
            showUpdateStatus("安装包已校验，请在系统安装器中确认。");
        } catch (ActivityNotFoundException | IllegalArgumentException | SecurityException error) {
            pendingInstall = null;
            showUpdateStatus("无法打开 Android 安装器。");
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (pendingInstall != null) state.putString("pending_update", pendingInstall.getName());
        state.putString("screen", screen.name());
        state.putInt("scroll", scroll.getScrollY());
        state.putString("update_message", updateMessage);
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
            showUpdateStatus("安装权限未开启。");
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
