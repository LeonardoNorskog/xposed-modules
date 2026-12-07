package local.hgmidroll;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.app.Instrumentation;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.error.HookFailedError;

public final class MidrollModule extends XposedModule {
    private static final String TAG = ModuleLogProvider.TAG;
    private static final String HOST_PACKAGE = FilterPreference.HOST_PACKAGE;
    private static final long HOST_VERSION = 74732;
    private static final int RULE_COUNT = 8;
    private static final String APP_GATE = "com.dragon.read.reader.ad.experiment.ExperimentUtil";
    private static final String SDK_MODELS = "com.bytedance.tomato.onestop.seriesad.sdk.";
    private static final int SDK_SCENE_ARG = 5;
    // MainFragmentActivity assigns this ID to the shopping tab before adding it to BottomTabBarLayout.
    private static final int BOTTOM_MALL_ID = 0x7f110886;
    // The FrameLayout containing the dedicated Compose share panel in the supported host version.
    private static final int VIDEO_SHARE_CONTENT_ID = 0x7f111275;
    private static final String SHARE_SETTINGS_TAG = "local.hgmidroll.share.settings";

    private final AtomicBoolean initialized = new AtomicBoolean();
    private final Executor diagnostics = new ThreadPoolExecutor(
            0, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private volatile Application application;
    private SharedPreferences legacySettings;
    private SharedPreferences remoteSettings;
    private volatile Bundle shizuSettings;

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        String message = "LOAD process=" + param.getProcessName();
        Log.i(TAG, message);
        log(Log.INFO, TAG, message);
        if (param.isSystemServer()) {
            return;
        }

        try {
            installBootstrap();
            Log.i(TAG, "READY bootstrap package=" + HOST_PACKAGE);
        } catch (ReflectiveOperationException | HookFailedError | LinkageError | RuntimeException error) {
            Log.w(TAG, "SKIP bootstrap unable_to_hook", error);
        }
    }

    private void installBootstrap() throws NoSuchMethodException {
        Method startup = Instrumentation.class.getMethod("callApplicationOnCreate", Application.class);
        hook(startup).setId("bootstrap").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (chain.getArg(0) instanceof Application app
                    && HOST_PACKAGE.equals(app.getPackageName())
                    && HOST_PACKAGE.equals(Application.getProcessName())
                    && initialized.compareAndSet(false, true)) {
                initialize(app);
            }
            return chain.proceed();
        });
    }

    @Override
    public boolean onHotReloading(HotReloadingParam param) {
        Application current = application;
        if (current == null) return false;
        param.setSavedInstanceState(current);
        return true;
    }

    @Override
    public void onHotReloaded(HotReloadedParam param) {
        if (!(param.getSavedInstanceState() instanceof Application app)
                || !HOST_PACKAGE.equals(param.getProcessName())) {
            throw new IllegalStateException("Missing host state for reload");
        }
        try {
            installBootstrap();
        } catch (NoSuchMethodException error) {
            throw new IllegalStateException("Missing bootstrap hook", error);
        }
        initialized.set(true);
        if (initialize(app) != RULE_COUNT) throw new IllegalStateException("Could not replace all hooks");
    }

    private int initialize(Application app) {
        application = app;
        PackageInfo info;
        try {
            info = app.getPackageManager().getPackageInfo(HOST_PACKAGE, 0);
        } catch (PackageManager.NameNotFoundException | RuntimeException error) {
            note(Log.WARN, "SKIP rules unable_to_read_host_version");
            return 0;
        }

        long version = info.getLongVersionCode();
        note(Log.INFO, "HOST version=" + info.versionName + " code=" + version);
        if (version != HOST_VERSION) {
            note(Log.WARN, "SKIP rules unsupported_version expected=" + HOST_VERSION);
            return 0;
        }

        legacySettings = app.getSharedPreferences(FilterPreference.LEGACY_GROUP, Context.MODE_PRIVATE);
        publishLegacySettings();
        try {
            remoteSettings = getRemotePreferences(FilterPreference.REMOTE_GROUP);
        } catch (RuntimeException error) {
            try {
                connectShizuConfig(app);
            } catch (RuntimeException unavailable) {
                note(Log.WARN, "FALLBACK config remote_preferences_unavailable");
            }
        }
        ClassLoader loader = app.getClassLoader();
        int installed = 0;
        installed += hookAppGate(loader, "z0", "app-portrait", FilterPreference.PORTRAIT) ? 1 : 0;
        installed += hookAppGate(loader, "y0", "app-landscape", FilterPreference.LANDSCAPE) ? 1 : 0;
        installed += hookSdkGate(loader) ? 1 : 0;
        installed += hookRecommendFeed(loader) ? 1 : 0;
        installed += hookBottomMall(loader) ? 1 : 0;
        installed += hookPlayerRecordOverlay(loader) ? 1 : 0;
        installed += hookDefaultClearScreen(loader) ? 1 : 0;
        installed += hookShareSettings(loader) ? 1 : 0;
        note(installed == RULE_COUNT ? Log.INFO : Log.WARN,
                "SUMMARY installed=" + installed + "/" + RULE_COUNT + " host_code=" + version);
        return installed;
    }

    private boolean hookShareSettings(ClassLoader loader) {
        String rule = "share-settings";
        try {
            Class<?> panelType = Class.forName("com.dragon.read.kmp.share.panel.v0", false, loader);
            Class<?> videoShareType = Class.forName(
                    "com.dragon.read.kmp.share.business.series.y0", false, loader);
            Class<?> wrappedPanelType = Class.forName("tg6.b2", false, loader);
            Method show = panelType.getDeclaredMethod("show");
            Field shareData = panelType.getField("b");
            Field panel = panelType.getField("a");
            Field wrappedPanel = wrappedPanelType.getField("a");
            AtomicInteger shown = new AtomicInteger();
            AtomicInteger opened = new AtomicInteger();
            hook(show).setId(rule).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                Object wrapper = chain.getThisObject();
                if (!videoShareType.isInstance(shareData.get(wrapper))) return result;

                // The legacy Compose path wraps the same dialog in an adapter.
                Object content = panel.get(wrapper);
                if (wrappedPanelType.isInstance(content)) content = wrappedPanel.get(content);
                if (content instanceof Dialog dialog && dialog.isShowing()
                        && dialog.findViewById(VIDEO_SHARE_CONTENT_ID) instanceof FrameLayout container
                        && container.findViewWithTag(SHARE_SETTINGS_TAG) == null) {
                    addShareSettings(container, dialog, rule, opened);
                    logHit("SHOW", rule, shown);
                }
                return result;
            });
            note(Log.INFO, "INSTALLED " + rule);
            return true;
        } catch (ReflectiveOperationException | HookFailedError | LinkageError | RuntimeException error) {
            note(Log.WARN, "SKIP " + rule + " unable_to_hook");
            Log.w(TAG, rule + " hook", error);
            return false;
        }
    }

    private void addShareSettings(FrameLayout container, Dialog dialog, String rule, AtomicInteger opened) {
        Context context = container.getContext();
        float density = context.getResources().getDisplayMetrics().density;
        Button entry = new Button(context, null, 0);
        entry.setTag(SHARE_SETTINGS_TAG);
        entry.setText("红果助手");
        entry.setTextSize(14);
        entry.setTextColor(0xff8a360d);
        entry.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        entry.setGravity(Gravity.CENTER);

        GradientDrawable pill = new GradientDrawable();
        pill.setColor(0xffffefe5);
        pill.setCornerRadius(16 * density);
        RippleDrawable ripple = new RippleDrawable(ColorStateList.valueOf(0x228a360d), pill, null);
        int inset = Math.round(8 * density);
        entry.setBackground(new InsetDrawable(ripple, 0, inset, 0, inset));
        entry.setPaddingRelative(Math.round(12 * density), 0, Math.round(12 * density), 0);
        entry.setMinimumHeight(Math.round(48 * density));
        entry.setOnClickListener(view -> {
            Intent settings = new Intent().setClassName(
                    BuildConfig.APPLICATION_ID, AssistantSettingsActivity.class.getName());
            try {
                context.startActivity(settings);
            } catch (ActivityNotFoundException | SecurityException error) {
                note(Log.WARN, "SKIP " + rule + " unable_to_open_settings");
                Toast.makeText(context, "无法打开红果助手", Toast.LENGTH_SHORT).show();
                return;
            }
            logHit("OPEN", rule, opened);
            dialog.dismiss();
        });

        // Place the shortcut in the header beside 分享至, above the first row of share targets.
        FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        position.topMargin = Math.round(15 * density);
        position.setMarginEnd(Math.round(16 * density));
        container.addView(entry, position);
    }

    private boolean hookBottomMall(ClassLoader loader) {
        String rule = "bottom-mall";
        try {
            Class<?> barType = Class.forName("com.dragon.read.widget.BottomTabBarLayout", false, loader);
            Method measure = barType.getDeclaredMethod("onMeasure", int.class, int.class);
            if (!ViewGroup.class.isAssignableFrom(barType) || measure.getReturnType() != void.class) {
                note(Log.WARN, "SKIP " + rule + " unexpected_signature");
                return false;
            }
            boolean hide = preferenceEnabled(FilterPreference.HIDE_MALL, shizuSettings);
            AtomicInteger hits = new AtomicInteger();
            hook(measure).setId(rule).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (hide && chain.getThisObject() instanceof ViewGroup bar) {
                    View mall = bar.findViewById(BOTTOM_MALL_ID);
                    if (mall != null && mall.getParent() == bar && mall.getVisibility() != View.GONE) {
                        // Both of the host's layout paths divide the row between its visible tabs.
                        mall.setVisibility(View.GONE);
                        logHit("HIDE", rule, hits);
                    }
                }
                return chain.proceed();
            });
            note(Log.INFO, "INSTALLED " + rule + " enabled=" + hide);
            return true;
        } catch (ReflectiveOperationException | HookFailedError | LinkageError | RuntimeException error) {
            note(Log.WARN, "SKIP " + rule + " unable_to_hook");
            Log.w(TAG, rule + " hook", error);
            return false;
        }
    }

    private boolean hookPlayerRecordOverlay(ClassLoader loader) {
        String rule = "player-record-overlay";
        try {
            Class<?> watermark = Class.forName("jd5.i", false, loader);
            Class<?> recordType = Class.forName("gd5.s0$c", false, loader);
            Method render = watermark.getDeclaredMethod("b", recordType, boolean.class);
            Constructor<?> model = recordType.getConstructor(String.class, String.class);
            if (render.getReturnType() != void.class) {
                note(Log.WARN, "SKIP " + rule + " unexpected_signature");
                return false;
            }
            boolean hide = preferenceEnabled(FilterPreference.HIDE_PLAYER_RECORD_OVERLAY, shizuSettings);
            // This state contains the record number and optional AI image used by this overlay.
            Object emptyRecord = model.newInstance("", null);
            AtomicInteger hits = new AtomicInteger();
            hook(render).setId(rule).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (hide && chain.getArg(0) != null) {
                    Object result = chain.proceed(new Object[]{emptyRecord, chain.getArg(1)});
                    logHit("HIDE", rule, hits);
                    return result;
                }
                return chain.proceed();
            });
            note(Log.INFO, "INSTALLED " + rule + " enabled=" + hide);
            return true;
        } catch (ReflectiveOperationException | HookFailedError | LinkageError | RuntimeException error) {
            note(Log.WARN, "SKIP " + rule + " unable_to_hook");
            Log.w(TAG, rule + " hook", error);
            return false;
        }
    }

    private boolean hookDefaultClearScreen(ClassLoader loader) {
        String rule = "default-clear-screen";
        try {
            Class<?> seriesPage = Class.forName(
                    "com.dragon.read.component.shortvideo.impl.ShortSeriesActivity", false, loader);
            Method onCreate = seriesPage.getDeclaredMethod("onCreate", Bundle.class);
            if (!Activity.class.isAssignableFrom(seriesPage) || onCreate.getReturnType() != void.class) {
                note(Log.WARN, "SKIP " + rule + " unexpected_signature");
                return false;
            }

            boolean enabled = preferenceEnabled(FilterPreference.DEFAULT_CLEAR_SCREEN, shizuSettings);
            AtomicInteger hits = new AtomicInteger();
            hook(onCreate).setId(rule).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (enabled && chain.getThisObject() instanceof Activity page) {
                    Intent launch = page.getIntent();
                    if (launch != null) {
                        // The player reads this default when its dedicated series page is initialized.
                        launch.putExtra("key_default_immersive_mode", true);
                        logHit("APPLY", rule, hits);
                    }
                }
                return chain.proceed();
            });
            note(Log.INFO, "INSTALLED " + rule + " enabled=" + enabled);
            return true;
        } catch (ReflectiveOperationException | HookFailedError | LinkageError | RuntimeException error) {
            note(Log.WARN, "SKIP " + rule + " unable_to_hook");
            Log.w(TAG, rule + " hook", error);
            return false;
        }
    }

    private boolean hookAppGate(ClassLoader loader, String name, String rule, FilterPreference feature) {
        try {
            Method gate = Class.forName(APP_GATE, false, loader).getDeclaredMethod(name);
            if (!Modifier.isStatic(gate.getModifiers()) || gate.getReturnType() != boolean.class) {
                note(Log.WARN, "SKIP " + rule + " unexpected_signature");
                return false;
            }
            AtomicInteger blocked = new AtomicInteger();
            AtomicInteger originalOff = new AtomicInteger();
            hook(gate).setId(rule).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (!filters(feature)) {
                    return chain.proceed();
                }
                boolean originalEnabled = Boolean.TRUE.equals(chain.proceed());
                if (originalEnabled) {
                    logHit("BLOCK", rule, blocked);
                } else {
                    logHit("ORIGINAL_OFF", rule, originalOff);
                }
                return false;
            });
            note(Log.INFO, "INSTALLED " + rule + " ExperimentUtil#" + name);
            return true;
        } catch (ReflectiveOperationException | HookFailedError | LinkageError | RuntimeException error) {
            note(Log.WARN, "SKIP " + rule + " unable_to_hook");
            Log.w(TAG, rule + " hook", error);
            return false;
        }
    }

    private boolean hookSdkGate(ClassLoader loader) {
        try {
            Class<?> sceneClass = Class.forName(
                    SDK_MODELS + "api.core.model.SeriesAdScene", false, loader);
            Class<?> reasonClass = Class.forName(
                    SDK_MODELS + "core.model.SeriesAdRequestReason", false, loader);
            Class<?> verdictClass = Class.forName("ts1.a", false, loader);
            Method gate = Class.forName("xs1.a", false, loader).getDeclaredMethod("b",
                    Class.forName(SDK_MODELS + "api.core.host.a", false, loader),
                    Class.forName("zr1.a", false, loader), boolean.class,
                    Class.forName("et1.d", false, loader), Class.forName("et1.g", false, loader),
                    sceneClass, reasonClass);
            if (!sceneClass.isEnum() || !Modifier.isStatic(gate.getModifiers())
                    || gate.getReturnType() != verdictClass) {
                note(Log.WARN, "SKIP sdk-midroll unexpected_signature");
                return false;
            }

            Constructor<?> disabled = verdictClass.getConstructor(
                    boolean.class, String.class, String.class, String.class);
            AtomicInteger portraitHits = new AtomicInteger();
            AtomicInteger landscapeHits = new AtomicInteger();
            AtomicBoolean constructionErrorLogged = new AtomicBoolean();
            hook(gate).setId("sdk-midroll").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (!(chain.getArg(SDK_SCENE_ARG) instanceof Enum<?> scene)) {
                    return chain.proceed();
                }

                boolean portrait = "PORTRAIT_INSTREAM".equals(scene.name());
                if (!portrait && !"LANDSCAPE_INSTREAM".equals(scene.name())) {
                    return chain.proceed();
                }
                if (!filters(portrait ? FilterPreference.PORTRAIT : FilterPreference.LANDSCAPE)) {
                    return chain.proceed();
                }

                Object verdict;
                try {
                    // The SDK uses this verdict when its own mid-roll switch is off.
                    verdict = disabled.newInstance(false, "switch_disabled", "SWITCH_DISABLED",
                            "短剧中插广告总开关未开启");
                } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                    if (constructionErrorLogged.compareAndSet(false, true)) {
                        note(Log.WARN, "FALLBACK sdk-midroll unable_to_create_verdict");
                        Log.w(TAG, "sdk-midroll verdict", error);
                    }
                    return chain.proceed();
                }
                logHit("BLOCK", portrait ? "sdk-portrait" : "sdk-landscape",
                        portrait ? portraitHits : landscapeHits);
                return verdict;
            });
            note(Log.INFO, "INSTALLED sdk-midroll xs1.a#b");
            return true;
        } catch (ReflectiveOperationException | HookFailedError | LinkageError | RuntimeException error) {
            note(Log.WARN, "SKIP sdk-midroll unable_to_hook");
            Log.w(TAG, "sdk-midroll hook", error);
            return false;
        }
    }

    private boolean hookRecommendFeed(ClassLoader loader) {
        try {
            // This provider schedules only the single-column recommendation feed's ad slots.
            Class<?> provider = Class.forName("d83.b", false, loader);
            Method request = provider.getDeclaredMethod("u", int.class);
            Class<?> controllerType = Class.forName("lv4.h", false, loader);
            Field controller = provider.getField("a");
            Method clearAds = Class.forName("v73.c", false, loader)
                    .getDeclaredMethod("a", controllerType);
            if (request.getReturnType() != void.class || controller.getType() != controllerType
                    || !Modifier.isStatic(clearAds.getModifiers()) || clearAds.getReturnType() != int.class) {
                note(Log.WARN, "SKIP recommendation-feed unexpected_signature");
                return false;
            }

            Set<Object> cleaned = Collections.synchronizedSet(
                    Collections.newSetFromMap(new WeakHashMap<>()));
            AtomicBoolean cleanupErrorLogged = new AtomicBoolean();
            AtomicBoolean bypassLogged = new AtomicBoolean();
            AtomicInteger hits = new AtomicInteger();
            hook(request).setId("recommendation-feed").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object currentFeed = controller.get(chain.getThisObject());
                if (!filters(FilterPreference.FEED)) {
                    cleaned.remove(currentFeed);
                    if (bypassLogged.compareAndSet(false, true)) {
                        note(Log.INFO, "PASS recommendation-feed filter_disabled");
                    }
                    return chain.proceed();
                }
                bypassLogged.set(false);
                if (currentFeed != null && cleaned.add(currentFeed)) {
                    try {
                        // Reuse the host's removal of OneStopAdModel items and pending ad requests.
                        int removed = (Integer) clearAds.invoke(null, currentFeed);
                        note(Log.INFO, "FEED_CACHE removed=" + removed);
                    } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                        if (cleanupErrorLogged.compareAndSet(false, true)) {
                            note(Log.WARN, "FALLBACK recommendation-feed unable_to_clear_cache");
                            Log.w(TAG, "recommendation-feed cache", error);
                        }
                    }
                }
                logHit("BLOCK", "recommendation-feed", hits);
                return null;
            });
            note(Log.INFO, "INSTALLED recommendation-feed d83.b#u");
            return true;
        } catch (ReflectiveOperationException | HookFailedError | LinkageError | RuntimeException error) {
            note(Log.WARN, "SKIP recommendation-feed unable_to_hook");
            Log.w(TAG, "recommendation-feed hook", error);
            return false;
        }
    }

    private boolean filters(FilterPreference flag) {
        Bundle snapshot = shizuSettings;
        return preferenceEnabled(FilterPreference.MASTER, snapshot) && preferenceEnabled(flag, snapshot);
    }

    private boolean preferenceEnabled(FilterPreference flag, Bundle snapshot) {
        if (snapshot != null) {
            return snapshot.getBoolean(flag.key, legacySettings.getBoolean(flag.key, true));
        }
        return flag.read(remoteSettings, legacySettings);
    }

    private void connectShizuConfig(Application app) {
        Bundle initial = ShizuModuleConfig.read(app);
        ContentObserver observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
            @Override
            public void onChange(boolean selfChange) {
                diagnostics.execute(() -> {
                    try {
                        shizuSettings = ShizuModuleConfig.read(app);
                    } catch (RuntimeException error) {
                        Log.w(TAG, "Unable to refresh ShizuPosed module config", error);
                    }
                });
            }
        };
        app.getContentResolver().registerContentObserver(ShizuModuleConfig.URI, false, observer);
        shizuSettings = initial;
        observer.onChange(false);
        note(Log.INFO, "CONFIG connected=ShizuPosed");
    }

    private void publishLegacySettings() {
        Bundle values = new Bundle();
        for (FilterPreference flag : FilterPreference.values()) {
            if (legacySettings.contains(flag.key)) {
                values.putBoolean(flag.key, legacySettings.getBoolean(flag.key, true));
            }
        }
        if (!values.isEmpty()) {
            sendDiagnostic(ModuleLogProvider.LEGACY, null, values);
        }
    }

    private void note(int priority, String message) {
        Log.println(priority, TAG, message);
        sendDiagnostic(ModuleLogProvider.APPEND, message, null);
    }

    private void sendDiagnostic(String method, String message, Bundle extras) {
        diagnostics.execute(() -> {
            try {
                application.getContentResolver().call(ModuleLogProvider.URI, method, message, extras);
            } catch (RuntimeException ignored) {
                // The same hook messages are available through logcat.
            }
        });
    }

    private void logHit(String outcome, String rule, AtomicInteger hits) {
        int count = hits.incrementAndGet();
        if (count <= 5 || count % 100 == 0) {
            note(Log.INFO, outcome + " " + rule + " hits=" + count);
        }
    }
}
