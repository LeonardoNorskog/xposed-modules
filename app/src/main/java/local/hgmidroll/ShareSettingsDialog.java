package local.hgmidroll;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.os.ResultReceiver;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

final class ShareSettingsDialog extends AlertDialog {
    private static final int CONNECT_RETRIES = 6;
    private static final int REQUEST_TIMEOUT_MS = 8000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor io;
    private final View hostDecor;
    private final View.OnAttachStateChangeListener hostWindow = new View.OnAttachStateChangeListener() {
        @Override
        public void onViewAttachedToWindow(View view) {}

        @Override
        public void onViewDetachedFromWindow(View view) {
            dismiss();
        }
    };
    private final Map<FilterPreference, Switch> switches = new EnumMap<>(FilterPreference.class);
    private final TextView status;
    private Bundle values;
    private int requestId;
    private boolean updatingControls;

    ShareSettingsDialog(Activity activity, Executor io) {
        super(activity, isDark(activity)
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert);
        this.io = io;
        hostDecor = activity.getWindow().getDecorView();
        Context context = getContext();
        setTitle("红果助手");
        setCanceledOnTouchOutside(false);
        setButton(BUTTON_POSITIVE, "完成", (dialog, button) -> dialog.dismiss());

        ScrollView scroll = new ScrollView(context);
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24), 0, dp(24), dp(8));
        scroll.addView(body);

        status = new TextView(context);
        status.setPadding(0, dp(4), 0, dp(8));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(status);
        addGroup(body, "广告过滤", FilterPreference.AD_OPTIONS);
        addGroup(body, "界面", FilterPreference.APPEARANCE_OPTIONS);

        TextView restart = new TextView(context);
        restart.setText("界面设置在重启红果后生效");
        restart.setTextSize(13);
        restart.setAlpha(0.8f);
        restart.setPadding(0, dp(6), 0, dp(4));
        body.addView(restart);
        setView(scroll);
    }

    @Override
    protected void onStart() {
        super.onStart();
        hostDecor.addOnAttachStateChangeListener(hostWindow);
        getButton(BUTTON_POSITIVE).setTextColor(isDark(getContext()) ? 0xffffa26e : 0xffa63e12);
        request(null, false, CONNECT_RETRIES);
    }

    @Override
    protected void onStop() {
        hostDecor.removeOnAttachStateChangeListener(hostWindow);
        requestId++;
        main.removeCallbacksAndMessages(null);
        super.onStop();
    }

    private void addGroup(LinearLayout body, String title, List<FilterPreference> flags) {
        Context context = getContext();
        TextView heading = new TextView(context);
        heading.setText(title);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setTextSize(15);
        heading.setAccessibilityHeading(true);
        heading.setPadding(0, dp(10), 0, dp(4));
        body.addView(heading);

        for (FilterPreference flag : flags) {
            Switch control = new Switch(context);
            control.setText(flag.title);
            control.setTextSize(16);
            control.setMinHeight(dp(48));
            control.setSwitchPadding(dp(12));
            control.setThumbTintList(new ColorStateList(
                    new int[][]{{-android.R.attr.state_enabled}, {android.R.attr.state_checked}, {}},
                    new int[]{0xff838386, isDark(context) ? 0xffffaa78 : 0xffb84d22, 0xff8b8b90}));
            control.setTrackTintList(new ColorStateList(
                    new int[][]{{android.R.attr.state_checked}, {}},
                    new int[]{0xffee7132, isDark(context) ? 0xff6c6c70 : 0xffa3a3a7}));
            control.setOnCheckedChangeListener((button, enabled) -> {
                if (!updatingControls) request(flag, enabled, 0);
            });
            switches.put(flag, control);
            body.addView(control, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private void request(FilterPreference flag, boolean enabled, int retries) {
        int current = ++requestId;
        render(false, flag == null ? "正在读取设置…" : "正在保存…");
        Runnable timeout = () -> {
            requestId++;
            render(false, "等待设置服务超时，请关闭后重试");
        };
        ResultReceiver reply = new ResultReceiver(main) {
            @Override
            protected void onReceiveResult(int resultCode, Bundle data) {
                if (current != requestId || !isShowing()) return;
                main.removeCallbacks(timeout);
                values = data;
                boolean connected = data != null && data.getBoolean(ModuleLogProvider.CONNECTED);
                if (flag == null && data != null && !connected && retries > 0) {
                    main.postDelayed(() -> request(null, false, retries - 1), 350);
                    return;
                }
                String message;
                if (data == null) {
                    message = "无法连接设置服务，请关闭后重试";
                } else if (!connected) {
                    message = "设置服务未连接，请关闭后重试";
                } else {
                    message = resultCode == Activity.RESULT_OK ? "" : "保存失败，请重试";
                }
                render(connected, message);
            }
        };
        main.postDelayed(timeout, REQUEST_TIMEOUT_MS);
        io.execute(() -> {
            Bundle args = new Bundle();
            args.putParcelable(ModuleLogProvider.REPLY, remoteReceiver(reply));
            args.putBoolean(ModuleLogProvider.ENABLED, enabled);
            try {
                Bundle accepted = getContext().getContentResolver().call(ModuleLogProvider.URI,
                        flag == null ? ModuleLogProvider.READ_SETTINGS : ModuleLogProvider.WRITE_SETTING,
                        flag == null ? null : flag.key, args);
                if (accepted == null) reply.send(Activity.RESULT_CANCELED, null);
            } catch (RuntimeException error) {
                Log.w(ModuleLogProvider.TAG, "Settings panel could not reach the module", error);
                reply.send(Activity.RESULT_CANCELED, null);
            }
        });
    }

    private static ResultReceiver remoteReceiver(ResultReceiver local) {
        // Send the framework type so the provider can unmarshal it with Android's class loader.
        Parcel parcel = Parcel.obtain();
        try {
            local.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return ResultReceiver.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
    }

    private void render(boolean connected, String message) {
        status.setText(message);
        status.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
        boolean master = values != null && values.getBoolean(FilterPreference.MASTER.key);
        updatingControls = true;
        for (var entry : switches.entrySet()) {
            FilterPreference flag = entry.getKey();
            Switch control = entry.getValue();
            control.setChecked(values != null && values.getBoolean(flag.key));
            control.setEnabled(connected && (!flag.requiresAdFilter() || master));
        }
        updatingControls = false;
    }

    private static boolean isDark(Context context) {
        return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private int dp(int value) {
        return Math.round(value * getContext().getResources().getDisplayMetrics().density);
    }
}
