package local.hgmidroll;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.io.File;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class AssistantSettingsActivity extends Activity {
    static final String ACTION_OPEN_FROM_SHARE = "local.hgmidroll.action.OPEN_FROM_SHARE";
    static final String EXTRA_SHARE_ATTEMPT = "local.hgmidroll.extra.SHARE_ATTEMPT";
    private static final int ALLOW_UPDATE_INSTALL = 31;
    private static final long UPDATE_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L;
    private static final Executor UPDATE_IO = Executors.newSingleThreadExecutor();
    private static long lastUpdateCheck = -UPDATE_CHECK_INTERVAL_MS;
    private static final int BACKGROUND = 0xff141618;
    private static final int GROUP = 0xff222427;
    private static final int TEXT = 0xfff6f6f6;
    private static final int ORANGE = 0xfff98035;
    private static final int DIVIDER = 0xff424548;

    private final Map<FilterPreference, Switch> switches = new EnumMap<>(FilterPreference.class);
    private final Runnable connectionChanged = this::refreshControls;
    private final SharedPreferences.OnSharedPreferenceChangeListener legacyChanged =
            (prefs, key) -> {
                if (!ModuleLogProvider.LOGS.equals(key)) {
                    refreshControls();
                }
            };
    private AssistantApplication assistant;
    private TextView status;
    private TextView updateStatus;
    private GitHubUpdates updates;
    private File pendingInstall;
    private boolean updateBusy;
    private boolean refreshing;
    private boolean saving;
    private boolean saveFailed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        assistant = (AssistantApplication) getApplication();
        updates = new GitHubUpdates(this);
        String fileName = savedInstanceState == null ? null : savedInstanceState.getString("pending_update");
        if (fileName != null) {
            pendingInstall = new File(new File(getCacheDir(), "updates"), fileName);
        }
        Context context = this;
        LinearLayout page = column(context);
        page.setBackgroundColor(BACKGROUND);

        TextView title = label(context, getString(R.string.app_name), 20);
        title.setGravity(Gravity.CENTER);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setAccessibilityHeading(true);
        page.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 56)));

        ScrollView scroll = new ScrollView(context);
        LinearLayout body = column(context);
        int outerPadding = dp(context, 16);
        body.setPadding(outerPadding, outerPadding, outerPadding, outerPadding);
        scroll.addView(body);
        page.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        status = label(context, "", 13);
        status.setMinHeight(dp(context, 38));
        status.setTextColor(0xffbbbbbf);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(status);

        LinearLayout ads = group(body, "广告过滤");
        switchRow(ads, "总开关", FilterPreference.MASTER);
        switchRow(ads, "竖屏切集中插", FilterPreference.PORTRAIT);
        switchRow(ads, "横屏切集中插", FilterPreference.LANDSCAPE);
        switchRow(ads, "推荐页信息流广告", FilterPreference.FEED);

        LinearLayout appearance = group(body, "界面");
        switchRow(appearance, "隐藏底栏商城", FilterPreference.HIDE_MALL);
        switchRow(appearance, "隐藏播放器备案水印", FilterPreference.HIDE_PLAYER_RECORD_OVERLAY);
        switchRow(appearance, "打开剧集时默认清屏", FilterPreference.DEFAULT_CLEAR_SCREEN);
        TextView restart = label(context, "界面设置在重启红果后生效", 13);
        restart.setTextColor(0xffbbbbbf);
        appearance.addView(restart);

        LinearLayout diagnostics = group(body, "诊断");
        actionRow(diagnostics, "运行日志", () -> showLogs(context));

        LinearLayout updateGroup = group(body, "版本与更新");
        TextView version = label(context, getString(R.string.installed_version, BuildConfig.VERSION_NAME), 13);
        version.setTextColor(0xffbbbbbf);
        updateGroup.addView(version);
        actionRow(updateGroup, "检查更新", this::checkForUpdates);
        actionRow(updateGroup, "GitHub 授权", this::configureUpdateAccess);
        updateStatus = label(context, "", 13);
        updateStatus.setTextColor(0xffbbbbbf);
        updateStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        updateStatus.setVisibility(View.GONE);
        updateGroup.addView(updateStatus);

        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= 35) {
            page.setOnApplyWindowInsetsListener((view, insets) -> {
                var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        } else {
            window.setStatusBarColor(BACKGROUND);
            window.setNavigationBarColor(BACKGROUND);
        }
        View decor = window.getDecorView();
        decor.setSystemUiVisibility(decor.getSystemUiVisibility()
                & ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR));
        setContentView(page);
        refreshControls();
    }

    @Override
    protected void onStart() {
        super.onStart();
        assistant.addConnectionListener(connectionChanged);
        ModuleLogProvider.local(this).registerOnSharedPreferenceChangeListener(legacyChanged);
        assistant.checkShizuConnection();
        refreshControls();
        if (updates.hasToken() && pendingInstall == null
                && SystemClock.elapsedRealtime() - lastUpdateCheck >= UPDATE_CHECK_INTERVAL_MS) {
            checkForUpdates();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        Intent intent = getIntent();
        if (ACTION_OPEN_FROM_SHARE.equals(intent.getAction())) {
            long attemptId = intent.getLongExtra(EXTRA_SHARE_ATTEMPT, 0);
            intent.setAction(null);
            intent.removeExtra(EXTRA_SHARE_ATTEMPT);
            String message = "OPEN share-settings id=" + attemptId;
            Log.i(ModuleLogProvider.TAG, message);
            ModuleLogProvider.appendLocal(this, message);
        }
    }

    @Override
    protected void onStop() {
        ModuleLogProvider.local(this).unregisterOnSharedPreferenceChangeListener(legacyChanged);
        assistant.removeConnectionListener(connectionChanged);
        super.onStop();
    }

    private void refreshControls() {
        boolean connected = assistant.isConnected();
        boolean filtersOn = assistant.value(FilterPreference.MASTER);
        refreshing = true;
        for (var entry : switches.entrySet()) {
            FilterPreference flag = entry.getKey();
            Switch control = entry.getValue();
            control.setChecked(assistant.value(flag));
            boolean enabled = connected && !saving && (!flag.requiresAdFilter() || filtersOn);
            control.setEnabled(enabled);
            control.setAlpha(enabled ? 1f : 0.5f);
        }
        refreshing = false;

        if (saving) {
            status.setText("正在保存");
        } else if (!connected) {
            status.setText("等待框架连接，请在 LSPosed 中启用红果助手");
        } else if (saveFailed) {
            status.setText("保存失败，请重试");
        } else {
            status.setText("已连接 Xposed 框架");
        }
    }

    private void showLogs(Context context) {
        TextView logText = label(context, "", 13);
        logText.setTypeface(Typeface.MONOSPACE);
        String logs = ModuleLogProvider.local(this).getString(ModuleLogProvider.LOGS, "");
        logText.setText(logs.isEmpty() ? "暂无运行日志。启动红果后再查看。" : logs);
        ScrollView scroll = new ScrollView(context);
        scroll.addView(logText);
        TextView title = label(context, "运行日志", 18);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setAccessibilityHeading(true);
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setCustomTitle(title)
                .setView(scroll)
                .setPositiveButton("关闭", null)
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ORANGE);
    }

    private void checkForUpdates() {
        if (updateBusy) return;
        if (!updates.hasToken()) {
            configureUpdateAccess();
            return;
        }
        lastUpdateCheck = SystemClock.elapsedRealtime();
        runUpdateTask("正在检查更新…", () -> updates.check(updates.readToken()), this::showUpdateResult);
    }

    private void configureUpdateAccess() {
        if (updateBusy) return;
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint("github_pat_…");
        input.setSaveEnabled(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        LinearLayout body = column(this);
        body.addView(label(this, "填入仅限 hongguo-assistant 仓库、Contents 只读的 GitHub 细粒度令牌。令牌加密保存在本机。", 14));
        body.addView(input);
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle("GitHub 更新授权")
                .setView(body)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存并检查", (ignored, which) -> {
                    String token = input.getText().toString().trim();
                    if (!GitHubUpdates.isFineGrainedToken(token)) {
                        showUpdateStatus("请输入 GitHub 细粒度令牌。");
                        return;
                    }
                    lastUpdateCheck = SystemClock.elapsedRealtime();
                    runUpdateTask("正在验证 GitHub 授权…", () -> {
                        GitHubUpdates.Release release = updates.check(token);
                        updates.saveToken(token);
                        return release;
                    }, this::showUpdateResult);
                });
        if (updates.hasToken()) {
            dialog.setNeutralButton("清除授权", (ignored, which) ->
                    runUpdateTask("正在清除授权…", () -> {
                        updates.clearToken();
                        return null;
                    }, result -> showUpdateStatus("GitHub 授权已清除。")));
        }
        dialog.show();
    }

    private void showUpdateResult(GitHubUpdates.Release release) {
        if (release == null) {
            showUpdateStatus("当前已是最新版。");
            return;
        }
        String title = "发现新版 " + release.version;
        showUpdateStatus(title);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(release.notes.isEmpty() ? "可下载并覆盖安装红果助手。" : release.notes)
                .setNegativeButton("稍后", null)
                .setPositiveButton("下载并安装", (dialog, which) ->
                        runUpdateTask("正在下载安装包…", () -> updates.download(release), this::installUpdate))
                .show();
    }

    private <T> void runUpdateTask(String message, Callable<T> work, Consumer<T> completed) {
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
                String failure = error instanceof GitHubUpdates.UpdateException
                        ? error.getMessage() : "更新操作失败。请检查网络后重试。";
                runOnUiThread(() -> {
                    updateBusy = false;
                    if (!isFinishing() && !isDestroyed()) showUpdateStatus(failure);
                });
            }
        });
    }

    private void showUpdateStatus(String message) {
        updateStatus.setText(message);
        updateStatus.setVisibility(View.VISIBLE);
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
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != ALLOW_UPDATE_INSTALL || pendingInstall == null) return;
        File apk = pendingInstall;
        pendingInstall = null;
        if (getPackageManager().canRequestPackageInstalls()) {
            installUpdate(apk);
        } else {
            showUpdateStatus("安装权限未开启。");
        }
    }

    private static void actionRow(LinearLayout group, String title, Runnable action) {
        Context context = group.getContext();
        TextView row = label(context, title, 16);
        row.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, new Chevron(context), null);
        TypedValue selectable = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, selectable, true)) {
            row.setBackgroundResource(selectable.resourceId);
        }
        row.setOnClickListener(view -> action.run());
        addRow(group, row);
    }

    private static LinearLayout column(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private static LinearLayout group(LinearLayout body, String title) {
        Context context = body.getContext();
        LinearLayout group = column(context);
        GradientDrawable background = new GradientDrawable();
        background.setColor(GROUP);
        background.setCornerRadius(dp(context, 12));
        group.setBackground(background);
        group.setClipToOutline(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(context, 16);
        body.addView(group, params);
        TextView heading = label(context, title, 17);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setAccessibilityHeading(true);
        group.addView(heading);
        return group;
    }

    private void switchRow(LinearLayout group, String title, FilterPreference flag) {
        Context context = group.getContext();
        Switch row = new Switch(context);
        row.setText(title);
        row.setTextSize(16);
        row.setTextColor(TEXT);
        row.setSingleLine(false);
        GradientDrawable track = new GradientDrawable();
        track.setCornerRadius(dp(context, 12));
        track.setSize(dp(context, 44), dp(context, 24));
        track.setColor(new ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {android.R.attr.state_checked}, {}},
                new int[]{0xff424548, ORANGE, 0xff5c6064}));
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setSize(dp(context, 18), dp(context, 18));
        thumb.setColor(TEXT);
        row.setTrackTintList(null);
        row.setThumbTintList(null);
        row.setTrackDrawable(track);
        row.setThumbDrawable(new InsetDrawable(thumb, dp(context, 3)));
        row.setSwitchMinWidth(dp(context, 44));
        row.setSplitTrack(false);
        row.setOnCheckedChangeListener((button, enabled) -> {
            if (refreshing) {
                return;
            }
            saving = true;
            saveFailed = false;
            refreshControls();
            assistant.save(flag, enabled, saved -> {
                saving = false;
                saveFailed = !saved;
                if (!isDestroyed()) {
                    refreshControls();
                }
            });
        });
        switches.put(flag, row);
        addRow(group, row);
    }

    private static TextView label(Context context, String text, int sp) {
        TextView label = new TextView(context);
        label.setText(text);
        label.setTextSize(sp);
        label.setTextColor(TEXT);
        padRow(label);
        return label;
    }

    private static void addRow(LinearLayout group, TextView row) {
        Context context = group.getContext();
        View divider = new View(context);
        divider.setBackgroundColor(DIVIDER);
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        line.setMargins(dp(context, 16), 0, dp(context, 16), 0);
        group.addView(divider, line);
        padRow(row);
        group.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private static void padRow(TextView row) {
        Context context = row.getContext();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinHeight(dp(context, 53));
        row.setPadding(dp(context, 16), dp(context, 8), dp(context, 16), dp(context, 8));
    }

    private static int dp(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    private static final class Chevron extends Drawable {
        private final int size;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Chevron(Context context) {
            this.size = dp(context, 18);
            paint.setColor(0xff96999d);
            paint.setStrokeWidth(dp(context, 2));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public void draw(Canvas canvas) {
            float centerX = getBounds().exactCenterX();
            float centerY = getBounds().exactCenterY();
            float direction = size * 0.16f;
            float height = size * 0.29f;
            path.rewind();
            path.moveTo(centerX - direction, centerY - height);
            path.lineTo(centerX + direction, centerY);
            path.lineTo(centerX - direction, centerY + height);
            canvas.drawPath(path, paint);
        }

        @Override
        public int getIntrinsicWidth() {
            return size;
        }

        @Override
        public int getIntrinsicHeight() {
            return size;
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
