package local.chelaile.cleanui;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BulletSpan;
import android.util.Log;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import local.xposed.ui.ModuleUi;
import local.xposed.ui.R.drawable;

final class UpdateControls {
    private static final String TAG = "ChelaileUpdates";
    private static final int ALLOW_INSTALL = 400;
    private static final Executor UPDATE_IO = Executors.newSingleThreadExecutor();

    private enum Popup {
        UPDATES(R.string.update_check), RELEASE_NOTES(R.string.release_notes);

        final int title;

        Popup(int title) {
            this.title = title;
        }
    }

    private enum Phase {
        READY(R.string.update_ready, drawable.ui_refresh_cw),
        CHECKING(R.string.update_checking, drawable.ui_refresh_cw),
        CURRENT(R.string.update_current, drawable.ui_check),
        MIRROR_CURRENT(R.string.update_mirror_current, drawable.ui_info),
        AVAILABLE(R.string.update_found, drawable.ui_download),
        DOWNLOADING(R.string.update_downloading, drawable.ui_download),
        INSTALLING(R.string.update_installing, drawable.ui_download),
        FAILED(R.string.update_failed, drawable.ui_info);

        final int title;
        final int icon;

        Phase(int title, int icon) {
            this.title = title;
            this.icon = icon;
        }
    }

    private final Activity activity;
    private final ModuleUi ui;
    private final GitHubUpdates updates;
    private TextView summary;
    private Dialog dialog;
    private Popup activePopup;
    private Popup restoredPopup;
    private LinearLayout updateContent;
    private Phase phase = Phase.READY;
    private String message;
    private GitHubUpdates.Release availableUpdate;
    private File pendingInstall;

    UpdateControls(Activity activity, ModuleUi ui, Bundle saved) {
        this.activity = activity;
        this.ui = ui;
        updates = new GitHubUpdates(activity);
        if (saved != null) {
            phase = Phase.valueOf(saved.getString("update_phase", Phase.READY.name()));
            message = saved.getString("update_message");
            String version = saved.getString("update_version");
            if (version != null) {
                availableUpdate = new GitHubUpdates.Release(version, saved.getString("update_digest"),
                        saved.getLong("update_size"), saved.getString("update_notes", ""));
            }
            String popup = saved.getString("update_popup");
            if (popup != null) restoredPopup = Popup.valueOf(popup);
            String name = saved.getString("pending_update");
            if (GitHubUpdates.isApkName(name)) {
                pendingInstall = new File(GitHubUpdates.cacheDirectory(activity), name);
            }
        }
    }

    void addTo(LinearLayout body) {
        LinearLayout links = ui.card(body);
        LinearLayout checkRow = ui.action(links, drawable.ui_refresh_cw,
                activity.getString(R.string.update_check), summaryText(), () -> {
                    showPopup(Popup.UPDATES);
                    if (availableUpdate == null) check();
                });
        summary = (TextView) checkRow.getTag();
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ui.action(links, drawable.ui_file_text, activity.getString(R.string.release_notes),
                null, () -> showPopup(Popup.RELEASE_NOTES));
        ui.action(links, drawable.ui_github, activity.getString(R.string.github_repository),
                null, () -> openBrowser(GitHubUpdates.REPOSITORY));
    }

    void restorePopup() {
        if (restoredPopup == null) return;
        Popup popup = restoredPopup;
        restoredPopup = null;
        showPopup(popup);
    }

    void saveState(Bundle state) {
        if (activePopup != null) state.putString("update_popup", activePopup.name());
        if (pendingInstall != null) state.putString("pending_update", pendingInstall.getName());
        Phase stablePhase = switch (phase) {
            case CHECKING -> Phase.READY;
            case DOWNLOADING -> Phase.AVAILABLE;
            default -> phase;
        };
        state.putString("update_phase", stablePhase.name());
        state.putString("update_message", busy() ? null : message);
        if (availableUpdate != null) {
            state.putString("update_version", availableUpdate.version);
            state.putString("update_digest", availableUpdate.digest);
            state.putLong("update_size", availableUpdate.size);
            state.putString("update_notes", availableUpdate.notes);
        }
    }

    void onActivityResult(int requestCode) {
        if (requestCode != ALLOW_INSTALL || pendingInstall == null) return;
        File apk = pendingInstall;
        pendingInstall = null;
        if (activity.getPackageManager().canRequestPackageInstalls()) install(apk);
        else setStatus(Phase.FAILED, activity.getString(R.string.update_permission_denied));
    }

    void dismissPopup() {
        if (dialog != null) dialog.dismiss();
    }

    private void showPopup(Popup popup) {
        dismissPopup();
        updateContent = null;
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        if (popup == Popup.UPDATES) {
            updateContent = body;
            renderUpdateContent();
        } else {
            ui.versionCard(body, activity.getString(R.string.app_name), installedVersion());
            addNotesCard(body, activity.getString(R.string.release_notes_body));
        }
        Dialog shown = ui.showDialog(activity.getString(popup.title), body);
        dialog = shown;
        activePopup = popup;
        shown.setOnDismissListener(ignored -> {
            if (dialog != shown) return;
            dialog = null;
            activePopup = null;
            updateContent = null;
        });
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

    private void renderUpdateContent() {
        if (updateContent == null) return;
        updateContent.removeAllViews();
        ModuleUi.StatusCard status = ui.statusCard(updateContent, phase.icon, title(),
                message == null ? installedVersion() : message);
        status.title.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        if (availableUpdate != null && !availableUpdate.notes.isEmpty()) {
            ui.section(updateContent, activity.getString(R.string.release_notes));
            addNotesCard(updateContent, availableUpdate.notes);
        }
        if (busy()) return;

        LinearLayout actions = ui.card(updateContent);
        if (availableUpdate != null) {
            ui.action(actions, drawable.ui_download, activity.getString(R.string.update_download_and_install),
                    null, this::download);
        }
        int checkTitle = phase == Phase.READY ? R.string.update_check : R.string.update_check_again;
        ui.action(actions, drawable.ui_refresh_cw, activity.getString(checkTitle), null, this::check);
        if (availableUpdate != null) {
            String apk = GitHubUpdates.downloadAddress(availableUpdate);
            ui.action(actions, drawable.ui_github, activity.getString(R.string.update_browser_download),
                    null, () -> openBrowser(apk));
        } else if (phase == Phase.FAILED || phase == Phase.MIRROR_CURRENT) {
            ui.action(actions, drawable.ui_github, activity.getString(R.string.update_release_list),
                    null, () -> openBrowser(GitHubUpdates.RELEASES));
        }
    }

    private void check() {
        if (busy()) return;
        availableUpdate = null;
        runTask(Phase.CHECKING, updates::check, result -> {
            availableUpdate = result.release;
            if (availableUpdate != null) {
                setStatus(Phase.AVAILABLE, null);
            } else if (result.fromMirror) {
                setStatus(Phase.MIRROR_CURRENT, activity.getString(R.string.update_mirror_hint));
            } else {
                setStatus(Phase.CURRENT, null);
            }
        });
    }

    private void download() {
        GitHubUpdates.Release release = availableUpdate;
        if (release == null || busy()) return;
        runTask(Phase.DOWNLOADING, () -> updates.download(release), this::install);
    }

    private <T> void runTask(Phase working, Callable<T> work, Consumer<T> complete) {
        setStatus(working, null);
        UPDATE_IO.execute(() -> {
            try {
                T value = work.call();
                activity.runOnUiThread(() -> {
                    if (isOpen()) complete.accept(value);
                });
            } catch (Exception error) {
                if (!(error instanceof GitHubUpdates.NoReleaseException)) Log.w(TAG, "Update failed", error);
                String failure = error instanceof GitHubUpdates.UpdateException
                        || error instanceof GitHubUpdates.NoReleaseException ? error.getMessage()
                        : activity.getString(working == Phase.CHECKING
                                ? R.string.update_check_failed : R.string.update_download_failed);
                activity.runOnUiThread(() -> {
                    if (isOpen()) setStatus(Phase.FAILED, failure);
                });
            }
        });
    }

    private void install(File apk) {
        if (!apk.isFile()) {
            setStatus(Phase.FAILED, activity.getString(R.string.update_file_missing));
            return;
        }
        try {
            if (!activity.getPackageManager().canRequestPackageInstalls()) {
                pendingInstall = apk;
                setStatus(Phase.INSTALLING, activity.getString(R.string.update_permission_required));
                activity.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.fromParts("package", activity.getPackageName(), null)), ALLOW_INSTALL);
                return;
            }
            Intent intent = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(UpdateFileProvider.uri(activity, apk), UpdateFileProvider.APK_TYPE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(intent);
            setStatus(Phase.INSTALLING, activity.getString(R.string.update_verified));
        } catch (ActivityNotFoundException | IllegalArgumentException | SecurityException error) {
            pendingInstall = null;
            setStatus(Phase.FAILED, activity.getString(R.string.update_installer_unavailable));
        }
    }

    private void openBrowser(String address) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(address)));
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(activity, R.string.update_browser_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    private boolean isOpen() {
        return !activity.isFinishing() && !activity.isDestroyed();
    }

    private boolean busy() {
        return phase == Phase.CHECKING || phase == Phase.DOWNLOADING;
    }

    private String installedVersion() {
        return activity.getString(R.string.installed_version, BuildConfig.VERSION_NAME);
    }

    private String title() {
        if (phase == Phase.AVAILABLE && availableUpdate != null) {
            return activity.getString(R.string.update_found, availableUpdate.version);
        }
        return activity.getString(phase.title);
    }

    private String summaryText() {
        return phase == Phase.READY ? activity.getString(R.string.update_summary) : title();
    }

    private void setStatus(Phase next, String text) {
        phase = next;
        message = text;
        ModuleRunLog.add(text == null ? title() : text);
        if (summary != null) summary.setText(summaryText());
        renderUpdateContent();
    }
}
