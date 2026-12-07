package local.hgmidroll;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import io.github.libxposed.api.XposedInterface.ExceptionMode;

final class PauseClearScreen {
    private static final String SERIES = "com.dragon.read.component.shortvideo.impl.";
    private static final int PLAYING = 1;
    private static final int PAUSED = 2;
    private static final long CONFIRM_PAUSE_MS = 250;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<Object> temporarilyRevealed = Collections.newSetFromMap(new WeakHashMap<>());
    private final WeakHashMap<Object, String> seriesIds = new WeakHashMap<>();
    private final SeriesPlaybackMemory memory;
    private final BooleanSupplier enabled;
    private final Consumer<String> log;
    private final Class<?> pageType;
    private final Class<?> fragmentType;
    private final Method stateChanged;
    private final Method setClearScreen;
    private final Method createContent;
    private final Field holderScope;
    private final Method seriesFragment;
    private final Method activity;
    private final Method adapter;
    private final Method currentHolder;
    private final Field clearScreen;
    private final Field fragmentSeriesId;
    private final Field isClear;
    private final Method videoEngine;
    private final Method playbackState;

    private Object automaticChange;
    private boolean failed;

    PauseClearScreen(ClassLoader loader, SeriesPlaybackMemory memory, BooleanSupplier enabled, Consumer<String> log)
            throws ReflectiveOperationException {
        this.memory = memory;
        this.enabled = enabled;
        this.log = log;
        pageType = loader.loadClass(SERIES + "ShortSeriesActivity");
        fragmentType = loader.loadClass(SERIES + "v2.ShortSeriesSingleFragment");
        Class<?> holder = loader.loadClass("gd5.a");
        Class<?> player = loader.loadClass("sc5.f");
        Class<?> clearScreenType = loader.loadClass("sc5.h");
        // The series holders dispatch through this override without calling the common base method.
        stateChanged = loader.loadClass("gd5.p0").getDeclaredMethod("l0", player, int.class);
        setClearScreen = clearScreenType.getDeclaredMethod("b", boolean.class);
        createContent = fragmentType.getDeclaredMethod("onCreateContent",
                LayoutInflater.class, ViewGroup.class, Bundle.class);
        holderScope = holder.getField("f");
        seriesFragment = holderScope.getType().getMethod("h");
        activity = fragmentType.getMethod("getActivity");
        adapter = fragmentType.getDeclaredMethod("Bi");
        currentHolder = adapter.getReturnType().getMethod("L0");
        clearScreen = fragmentType.getField("x1");
        fragmentSeriesId = fragmentType.getField("B");
        isClear = clearScreenType.getField("a");
        videoEngine = player.getMethod("getTTVideoEngine");
        playbackState = videoEngine.getReturnType().getMethod("getPlaybackState");
    }

    void install(MidrollModule module) {
        module.hook(createContent).setId("remember-clear-screen").setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object content = chain.proceed();
                    Object fragment = chain.getThisObject();
                    if (pageType.isInstance(activity.invoke(fragment))) {
                        Object mode = clearScreen.get(fragment);
                        String id = (String) fragmentSeriesId.get(fragment);
                        seriesIds.put(mode, id);
                        Boolean remembered = memory.clearScreen(id);
                        if (remembered != null && remembered != isClear.getBoolean(mode)) {
                            changeMode(mode, remembered);
                        }
                    }
                    return content;
                });
        module.hook(stateChanged).setId("pause-clear-screen").setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object result = chain.proceed();
                    int state = (int) chain.getArg(1);
                    if (state == PLAYING || state == PAUSED) {
                        Object holder = chain.getThisObject();
                        Object player = chain.getArg(0);
                        if (player != null) {
                            main.postDelayed(() -> apply(holder, player, state),
                                    state == PAUSED ? CONFIRM_PAUSE_MS : 0);
                        }
                    }
                    return result;
                });
        module.hook(setClearScreen).setId("pause-clear-screen-manual").setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object state = chain.getThisObject();
                    if (Looper.myLooper() == Looper.getMainLooper()) {
                        if (automaticChange != state) {
                            temporarilyRevealed.remove(state);
                            boolean requested = (boolean) chain.getArg(0);
                            if (isClear.getBoolean(state) != requested) {
                                memory.rememberClearScreen(seriesIds.get(state), requested);
                            }
                        }
                    } else {
                        main.post(() -> temporarilyRevealed.remove(state));
                    }
                    return chain.proceed();
                });
    }

    private void apply(Object holder, Object player, int state) {
        try {
            if (state == PAUSED && !enabled.getAsBoolean()) return;
            Object scope = holderScope.get(holder);
            Object fragment = scope == null ? null : seriesFragment.invoke(scope);
            if (!fragmentType.isInstance(fragment)) return;
            Object owner = activity.invoke(fragment);
            if (!(owner instanceof Activity page) || !pageType.isInstance(page)
                    || page.isFinishing() || page.isDestroyed()) return;
            if (currentHolder.invoke(adapter.invoke(fragment)) != holder) return;
            Object mode = clearScreen.get(fragment);

            // Let the current player state settle so a transient pause during a swipe does not expose the controls.
            if (state == PAUSED && page.hasWindowFocus() && isClear.getBoolean(mode)) {
                Object engine = videoEngine.invoke(player);
                if (engine != null && (int) playbackState.invoke(engine) == PAUSED) {
                    changeMode(mode, false);
                    temporarilyRevealed.add(mode);
                    log.accept("SHOW pause-clear-screen");
                }
            } else if (state == PLAYING && temporarilyRevealed.remove(mode) && !isClear.getBoolean(mode)) {
                changeMode(mode, true);
                log.accept("RESTORE pause-clear-screen");
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            if (!failed) {
                failed = true;
                Log.w(ModuleLogProvider.TAG, "Unable to update pause-clear-screen controls", error);
            }
        }
    }

    private void changeMode(Object mode, boolean clear) throws ReflectiveOperationException {
        automaticChange = mode;
        try {
            setClearScreen.invoke(mode, clear);
        } finally {
            automaticChange = null;
        }
    }
}
