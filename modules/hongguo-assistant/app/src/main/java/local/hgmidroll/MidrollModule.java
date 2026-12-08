package local.hgmidroll;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.error.HookFailedError;

public final class MidrollModule extends XposedModule {
    private static final String TAG = ModuleLogProvider.TAG;
    private static final String HOST_PACKAGE = FilterPreference.HOST_PACKAGE;
    private static final long HOST_VERSION = FilterPreference.HOST_VERSION;
    private static final int RULE_COUNT = 13;
    private static final String APP_GATE = "com.dragon.read.reader.ad.experiment.ExperimentUtil";
    private static final String SDK_MODELS = "com.bytedance.tomato.onestop.seriesad.sdk.";
    private static final int SDK_SCENE_ARG = 5;
    // MainFragmentActivity assigns this ID to the shopping tab before adding it to BottomTabBarLayout.
    private static final int BOTTOM_MALL_ID = 0x7f110886;

    private final AtomicBoolean initialized = new AtomicBoolean();
    private final Executor diagnostics = new ThreadPoolExecutor(
            0, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private volatile Application application;
    private SharedPreferences legacySettings;
    private SharedPreferences remoteSettings;
    private SeriesPlaybackMemory seriesMemory;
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
        seriesMemory = new SeriesPlaybackMemory(app,
                () -> featureEnabled(FilterPreference.REMEMBER_SERIES));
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
        installed += hookClearScreenDanmaku(loader) ? 1 : 0;
        installed += hookPauseClearScreen(loader) ? 1 : 0;
        installed += hookSeriesControls(loader) ? 1 : 0;
        installed += hookSplashAd(loader) ? 1 : 0;
        installed += hookDefaultSpeed(loader) ? 1 : 0;
        installed += hookDefaultQuality(loader) ? 1 : 0;
        note(installed == RULE_COUNT ? Log.INFO : Log.WARN,
                "SUMMARY installed=" + installed + "/" + RULE_COUNT + " host_code=" + version);
        return installed;
    }

    private boolean hookBottomMall(ClassLoader loader) {
        String rule = "bottom-mall";
        try {
            Class<?> barType = Class.forName("com.dragon.read.widget.BottomTabBarLayout", false, loader);
            Class<?> homeType = Class.forName("com.dragon.read.pages.main.MainFragmentActivity", false, loader);
            Method measure = barType.getDeclaredMethod("onMeasure", int.class, int.class);
            Method windowFocus = homeType.getDeclaredMethod("onWindowFocusChanged", boolean.class);
            if (!ViewGroup.class.isAssignableFrom(barType) || measure.getReturnType() != void.class) {
                note(Log.WARN, "SKIP " + rule + " unexpected_signature");
                return false;
            }
            WeakHashMap<View, Integer> changedTabs = new WeakHashMap<>();
            AtomicInteger hidden = new AtomicInteger();
            AtomicInteger restored = new AtomicInteger();
            hook(measure).setId(rule).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (chain.getThisObject() instanceof ViewGroup bar) {
                    View mall = bar.findViewById(BOTTOM_MALL_ID);
                    if (mall != null && mall.getParent() == bar) {
                        applyMallVisibility(mall, changedTabs, hidden, restored);
                    }
                }
                return chain.proceed();
            });
            hook(windowFocus).setId(rule + "-resume").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (Boolean.TRUE.equals(chain.getArg(0)) && chain.getThisObject() instanceof Activity home) {
                    View mall = home.findViewById(BOTTOM_MALL_ID);
                    if (mall != null && barType.isInstance(mall.getParent())) {
                        applyMallVisibility(mall, changedTabs, hidden, restored);
                    }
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

    private void applyMallVisibility(View mall, WeakHashMap<View, Integer> changedTabs,
                                     AtomicInteger hidden, AtomicInteger restored) {
        int visibility = mall.getVisibility();
        if (featureEnabled(FilterPreference.HIDE_MALL)) {
            if (visibility != View.GONE) {
                changedTabs.put(mall, visibility);
                // Both of the host's layout paths divide the row between its visible tabs.
                mall.setVisibility(View.GONE);
                logHit("HIDE", "bottom-mall", hidden);
            }
            return;
        }
        Integer original = changedTabs.remove(mall);
        if (original != null && visibility == View.GONE) {
            mall.setVisibility(original);
            logHit("RESTORE", "bottom-mall", restored);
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
                if (hide && moduleEnabled(shizuSettings) && chain.getArg(0) != null) {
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

            AtomicInteger hits = new AtomicInteger();
            hook(onCreate).setId(rule).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (chain.getThisObject() instanceof Activity page) {
                    Intent launch = page.getIntent();
                    if (launch != null) {
                        Boolean saved = seriesMemory.clearScreen(launch.getStringExtra("short_series_id"));
                        if (saved != null) {
                            launch.putExtra("key_default_immersive_mode", saved.booleanValue());
                            logHit("REMEMBERED", rule + " value=" + saved, hits);
                        } else if (featureEnabled(FilterPreference.DEFAULT_CLEAR_SCREEN)) {
                            launch.putExtra("key_default_immersive_mode", true);
                            logHit("APPLY", rule, hits);
                        }
                    }
                }
                return chain.proceed();
            });
            note(Log.INFO, "INSTALLED " + rule);
            return true;
        } catch (ReflectiveOperationException | HookFailedError | LinkageError | RuntimeException error) {
            note(Log.WARN, "SKIP " + rule + " unable_to_hook");
            Log.w(TAG, rule + " hook", error);
            return false;
        }
    }

    private boolean hookClearScreenDanmaku(ClassLoader loader) {
        try {
            new ClearScreenDanmaku(loader,
                    () -> featureEnabled(FilterPreference.CLEAR_SCREEN_DANMAKU),
                    message -> note(Log.INFO, message)).install(this);
            note(Log.INFO, "INSTALLED clear-screen-danmaku");
            return true;
        } catch (ReflectiveOperationException | HookFailedError | LinkageError | RuntimeException error) {
            note(Log.WARN, "SKIP clear-screen-danmaku unable_to_hook");
            Log.w(TAG, "clear-screen-danmaku hook", error);
            return false;
        }
    }

    private boolean hookPauseClearScreen(ClassLoader loader) {
        try {
            new PauseClearScreen(loader, seriesMemory,
                    () -> featureEnabled(FilterPreference.PAUSE_CLEAR_SCREEN),
                    message -> note(Log.INFO, message)).install(this);
            note(Log.INFO, "INSTALLED pause-clear-screen");
            return true;
        } catch (ReflectiveOperationException | HookFailedError | LinkageError | RuntimeException error) {
            note(Log.WARN, "SKIP pause-clear-screen unable_to_hook");
            Log.w(TAG, "pause-clear-screen hook", error);
            return false;
        }
    }

    private boolean hookSeriesControls(ClassLoader loader) {
        try {
            new SeriesControls(this::playbackSetting).install(this, loader);
            note(Log.INFO, "INSTALLED series-controls");
            return true;
        } catch (ReflectiveOperationException | HookFailedError | LinkageError | RuntimeException error) {
            note(Log.WARN, "SKIP series-controls unable_to_hook");
            Log.w(TAG, "series-controls hook", error);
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

    private boolean hookSplashAd(ClassLoader loader) {
        String rule = "splash-ad";
        try {
            Class<?> helper = Class.forName("com.dragon.read.pages.splash.SplashHelper", false, loader);
            Class<?> single = Class.forName("io.reactivex.Single", false, loader);
            Class<?> error = Class.forName(
                    "com.dragon.read.base.http.exception.ErrorCodeException", false, loader);
            Method request = helper.getDeclaredMethod("a", Boolean.class);
            Method singleError = single.getMethod("error", Throwable.class);
            Constructor<?> noAdError = error.getConstructor(int.class, String.class);
            AtomicInteger hits = new AtomicInteger();
            AtomicInteger allowed = new AtomicInteger();
            hook(request).setId(rule).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (!filters(FilterPreference.SPLASH)) {
                    logHit("PASS", rule, allowed);
                    return chain.proceed();
                }
                // SplashHelper already reports error 21 when every launch ad source is empty.
                Object noAd = singleError.invoke(null, noAdError.newInstance(21, "无开屏广告"));
                logHit("SKIP_REQUEST", rule, hits);
                return noAd;
            });
            note(Log.INFO, "INSTALLED splash-ad SplashHelper#a");
            return true;
        } catch (ReflectiveOperationException | HookFailedError | LinkageError | RuntimeException error) {
            note(Log.WARN, "SKIP splash-ad unable_to_hook");
            Log.w(TAG, "splash-ad hook", error);
            return false;
        }
    }

    private boolean hookDefaultSpeed(ClassLoader loader) {
        String rule = "default-speed";
        try {
            Class<?> speed = Class.forName("sb5.w", false, loader);
            Method get = speed.getDeclaredMethod("a", String.class);
            Method change = speed.getDeclaredMethod("h", float.class, String.class);
            AtomicReference<String> manualAt = new AtomicReference<>();
            AtomicInteger hits = new AtomicInteger();
            hook(get).setId(rule).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                String remembered = seriesMemory.playback(PlaybackPreference.SPEED, (String) chain.getArg(0));
                String setting = remembered.isEmpty() ? playbackSetting(PlaybackPreference.SPEED) : remembered;
                if (setting.isEmpty() || (!seriesMemory.isEnabled() && setting.equals(manualAt.get()))) {
                    return chain.proceed();
                }
                float rate = Integer.parseInt(setting) / 100f;
                logHit(remembered.isEmpty() ? "APPLY" : "REMEMBERED", rule + " value=" + rate, hits);
                return rate;
            });
            hook(change).setId(rule + "-manual").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (!moduleEnabled(shizuSettings)) return chain.proceed();
                String setting = playbackSetting(PlaybackPreference.SPEED);
                String previous = manualAt.getAndSet(setting);
                float rate = (float) chain.getArg(0);
                seriesMemory.remember(PlaybackPreference.SPEED, (String) chain.getArg(1), Math.round(rate * 100));
                if (!setting.equals(previous)) note(Log.INFO, "MANUAL " + rule + " value=" + rate);
                return chain.proceed();
            });
            note(Log.INFO, "INSTALLED default-speed sb5.w#a");
            return true;
        } catch (ReflectiveOperationException | HookFailedError | LinkageError | RuntimeException error) {
            note(Log.WARN, "SKIP default-speed unable_to_hook");
            Log.w(TAG, "default-speed hook", error);
            return false;
        }
    }

    private boolean hookDefaultQuality(ClassLoader loader) {
        String rule = "default-quality";
        try {
            Class<?> quality = Class.forName("i15.q$a", false, loader);
            Class<?> resolution = Class.forName("com.ss.ttvideoengine.Resolution", false, loader);
            Class<?> model = Class.forName("com.ss.ttvideoengine.model.VideoModel", false, loader);
            Class<?> resolutions = Array.newInstance(resolution, 0).getClass();
            Method playback = quality.getDeclaredMethod("a", model, resolutions, String.class, int.class);
            Method preload = quality.getDeclaredMethod("c", model, resolutions, String.class, int.class);
            Method enabledResolutions = quality.getDeclaredMethod("b");
            Method remembered = quality.getDeclaredMethod("d", String.class);
            Class<?> player = loader.loadClass("sc5.y");
            Method changeResolution = player.getDeclaredMethod("Y", resolution);
            Method beforePlay = player.getDeclaredMethod("M", model);
            Method supported = model.getMethod("getSupportResolutions");
            Field boundVideo = player.getField("s");
            Field seriesId = boundVideo.getType().getField("seriesId");
            Field preparedResolution = player.getField("u");
            AtomicReference<String> manualAt = new AtomicReference<>();
            class QualityChoice {
                final Enum<?> resolution;
                final boolean preload;
                final boolean fromMemory;

                QualityChoice(Enum<?> resolution, boolean preload, boolean fromMemory) {
                    this.resolution = resolution;
                    this.preload = preload;
                    this.fromMemory = fromMemory;
                }
            }
            ThreadLocal<QualityChoice> currentChoice = new ThreadLocal<>();
            AtomicInteger hits = new AtomicInteger();
            AtomicInteger preloads = new AtomicInteger();
            for (Method selector : new Method[]{playback, preload}) {
                boolean isPreload = selector.equals(preload);
                String hookId = isPreload ? rule + "-preload" : rule;
                hook(selector).setId(hookId).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    String stored = seriesMemory.playback(PlaybackPreference.QUALITY, (String) chain.getArg(2));
                    String setting = activeQuality(stored, manualAt);
                    if (setting.isEmpty() || !(chain.getArg(1) instanceof Object[] available)
                            || available.length == 0) {
                        return chain.proceed();
                    }
                    Enum<?> choice = chooseResolution(setting, available, (List<?>) enabledResolutions.invoke(null));
                    if (choice == null) return chain.proceed();
                    QualityChoice previous = currentChoice.get();
                    currentChoice.set(new QualityChoice(choice, isPreload, !stored.isEmpty()));
                    try {
                        return chain.proceed();
                    } finally {
                        if (previous == null) currentChoice.remove();
                        else currentChoice.set(previous);
                    }
                });
            }
            hook(remembered).setId(rule + "-fallback").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                // This lookup follows offline playback and precedes cache and network defaults.
                QualityChoice choice = currentChoice.get();
                if (choice == null) return chain.proceed();
                logHit(choice.preload ? "PRELOAD" : choice.fromMemory ? "REMEMBERED" : "SELECT",
                        rule + " value=" + resolutionHeight(choice.resolution) + "P",
                        choice.preload ? preloads : hits);
                return choice.resolution;
            });
            hook(changeResolution).setId(rule + "-manual").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (moduleEnabled(shizuSettings) && chain.getArg(0) instanceof Enum<?> selected) {
                    manualAt.set(playbackSetting(PlaybackPreference.QUALITY));
                    Object video = boundVideo.get(chain.getThisObject());
                    if (video != null) {
                        seriesMemory.remember(PlaybackPreference.QUALITY, (String) seriesId.get(video),
                                resolutionHeight(selected));
                    }
                }
                return chain.proceed();
            });
            hook(beforePlay).setId(rule + "-prepared").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object instance = chain.getThisObject();
                Object prepared = preparedResolution.get(instance);
                Object source = chain.getArg(0);
                if (prepared == null || source == null) return chain.proceed();
                Object video = boundVideo.get(instance);
                String id = video == null ? null : (String) seriesId.get(video);
                String stored = seriesMemory.playback(PlaybackPreference.QUALITY, id);
                String setting = activeQuality(stored, manualAt);
                if (setting.isEmpty() || !(supported.invoke(source) instanceof Object[] available)) {
                    return chain.proceed();
                }
                Enum<?> requested = chooseResolution(setting, available, (List<?>) enabledResolutions.invoke(null));
                if (requested == null || prepared == requested) return chain.proceed();
                // A preloaded episode can otherwise skip the host's selection step and keep the old quality.
                preparedResolution.set(instance, null);
                try {
                    return chain.proceed();
                } finally {
                    if (preparedResolution.get(instance) == null) preparedResolution.set(instance, prepared);
                }
            });
            note(Log.INFO, "INSTALLED default-quality i15.q$a#a/c");
            return true;
        } catch (ReflectiveOperationException | HookFailedError | LinkageError | RuntimeException error) {
            note(Log.WARN, "SKIP default-quality unable_to_hook");
            Log.w(TAG, "default-quality hook", error);
            return false;
        }
    }

    private String activeQuality(String stored, AtomicReference<String> manualAt) {
        if (!stored.isEmpty()) return stored;
        String setting = playbackSetting(PlaybackPreference.QUALITY);
        return !seriesMemory.isEnabled() && setting.equals(manualAt.get()) ? "" : setting;
    }

    private static Enum<?> chooseResolution(String setting, Object[] available, List<?> enabled) {
        int maxHeight = "highest".equals(setting) ? Integer.MAX_VALUE : Integer.parseInt(setting);
        Enum<?> best = null;
        int bestHeight = 0;
        for (Object candidate : available) {
            if (!(candidate instanceof Enum<?> option) || !enabled.contains(option)) continue;
            int height = resolutionHeight(option);
            if (height > bestHeight && height <= maxHeight) {
                best = option;
                bestHeight = height;
            }
        }
        return best;
    }

    private static int resolutionHeight(Enum<?> resolution) {
        return switch (resolution.name()) {
            case "Standard" -> 360;
            case "High" -> 480;
            case "H_High" -> 540;
            case "SuperHigh" -> 720;
            case "ExtremelyHigh" -> 1080;
            default -> 0;
        };
    }

    private String playbackSetting(PlaybackPreference preference) {
        SharedPreferences settings = remoteSettings;
        if (settings == null || !moduleEnabled(shizuSettings)) return preference.selected(null).value;
        try {
            return preference.selected(settings.getString(preference.key, "")).value;
        } catch (ClassCastException error) {
            return preference.selected(null).value;
        }
    }

    private boolean filters(FilterPreference flag) {
        Bundle snapshot = shizuSettings;
        return moduleEnabled(snapshot) && preferenceEnabled(FilterPreference.MASTER, snapshot)
                && preferenceEnabled(flag, snapshot);
    }

    private boolean featureEnabled(FilterPreference flag) {
        Bundle snapshot = shizuSettings;
        return moduleEnabled(snapshot) && preferenceEnabled(flag, snapshot);
    }

    private boolean moduleEnabled(Bundle snapshot) {
        return preferenceEnabled(FilterPreference.MODULE_ENABLED, snapshot);
    }

    private boolean preferenceEnabled(FilterPreference flag, Bundle snapshot) {
        if (snapshot != null) {
            return snapshot.getBoolean(flag.key, legacySettings.getBoolean(flag.key, flag.defaultValue));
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
                values.putBoolean(flag.key, legacySettings.getBoolean(flag.key, flag.defaultValue));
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
