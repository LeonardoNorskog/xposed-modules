package local.hgmidroll;

import android.view.View;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedInterface.ExceptionMode;

final class ClearScreenDanmaku {
    private static final String SERIES = "com.dragon.read.component.shortvideo.impl.";

    private final BooleanSupplier enabled;
    private final Consumer<String> log;
    private final AtomicInteger visibleHits = new AtomicInteger();
    private final ThreadLocal<Boolean> allowDanmaku = new ThreadLocal<>();
    private final Class<?> pageType;
    private final Class<?> fragmentType;
    private final Method clearScreenChanged;
    private final Method updateRenderer;
    private final Method updateVisibility;
    private final Method visibilityController;
    private final Method renderer;
    private final Method rendererView;
    private final Field selected;
    private final Field dependency;
    private final Method isLandscape;
    private final Method holderScope;
    private final Method seriesFragment;
    private final Method activity;
    private final Method isClearScreen;
    private final Method[] nativeOptions;

    ClearScreenDanmaku(ClassLoader loader, BooleanSupplier enabled, Consumer<String> log)
            throws ReflectiveOperationException {
        this.enabled = enabled;
        this.log = log;
        pageType = loader.loadClass(SERIES + "ShortSeriesActivity");
        fragmentType = loader.loadClass(SERIES + "v2.ShortSeriesSingleFragment");
        Class<?> agency = loader.loadClass(SERIES + "inject.view.DanmakuViewInjectAgency");
        Class<?> visibility = loader.loadClass("g55.f0");
        Class<?> service = loader.loadClass("com.dragon.read.component.biz.impl.community.service.p1");
        clearScreenChanged = agency.getDeclaredMethod("R2", boolean.class, boolean.class);
        updateRenderer = agency.getDeclaredMethod("N", String.class, boolean.class, boolean.class, boolean.class);
        updateVisibility = visibility.getDeclaredMethod("c", String.class, boolean.class);
        visibilityController = agency.getMethod("i0");
        renderer = agency.getMethod("R");
        rendererView = renderer.getReturnType().getMethod("getView");
        selected = agency.getField("t");
        dependency = visibility.getField("a");
        isLandscape = dependency.getType().getMethod("isLandScape");
        holderScope = dependency.getType().getMethod("b");
        seriesFragment = holderScope.getReturnType().getMethod("h");
        activity = fragmentType.getMethod("getActivity");
        isClearScreen = fragmentType.getMethod("X");
        nativeOptions = new Method[] {
                service.getDeclaredMethod("i"),
                service.getDeclaredMethod("F"),
                service.getDeclaredMethod("e")
        };
    }

    void install(MidrollModule module) {
        // Supply the display options only while the series renderer handles a clear-screen event.
        for (Method option : nativeOptions) {
            module.hook(option).setId("clear-screen-danmaku-" + option.getName())
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept(chain -> Boolean.TRUE.equals(allowDanmaku.get()) ? true : chain.proceed());
        }
        module.hook(clearScreenChanged).setId("clear-screen-danmaku-mode")
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object agency = chain.getThisObject();
                    if (!(boolean) chain.getArg(0) || !enabled.getAsBoolean()
                            || !inSeriesClearScreen(visibilityController.invoke(agency))) {
                        return chain.proceed();
                    }
                    if (selected.getBoolean(agency) && renderer.invoke(agency) == null) {
                        updateRenderer.invoke(agency, "assistant_clear_screen", true, false, true);
                    }
                    Object result = withDanmakuAllowed(chain);
                    logVisibleRenderer(agency);
                    return result;
                });
        module.hook(updateRenderer).setId("clear-screen-danmaku-renderer")
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object agency = chain.getThisObject();
                    if (!(boolean) chain.getArg(1) || !enabled.getAsBoolean()
                            || !inSeriesClearScreen(visibilityController.invoke(agency))) {
                        return chain.proceed();
                    }
                    Object result = withDanmakuAllowed(chain);
                    logVisibleRenderer(agency);
                    return result;
                });
        module.hook(updateVisibility).setId("clear-screen-danmaku-visibility")
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    if (enabled.getAsBoolean() && inSeriesClearScreen(chain.getThisObject())) {
                        return withDanmakuAllowed(chain);
                    }
                    return chain.proceed();
                });
    }

    private boolean inSeriesClearScreen(Object visibility) throws ReflectiveOperationException {
        Object holder = dependency.get(visibility);
        if ((boolean) isLandscape.invoke(holder)) return false;
        Object scope = holderScope.invoke(holder);
        Object fragment = scope == null ? null : seriesFragment.invoke(scope);
        return fragmentType.isInstance(fragment)
                && pageType.isInstance(activity.invoke(fragment))
                && (boolean) isClearScreen.invoke(fragment);
    }

    private Object withDanmakuAllowed(Chain chain) throws Throwable {
        if (Boolean.TRUE.equals(allowDanmaku.get())) return chain.proceed();
        allowDanmaku.set(true);
        try {
            return chain.proceed();
        } finally {
            allowDanmaku.remove();
        }
    }

    private void logVisibleRenderer(Object agency) throws ReflectiveOperationException {
        if (!selected.getBoolean(agency)) return;
        Object instance = renderer.invoke(agency);
        if (instance != null && rendererView.invoke(instance) instanceof View view
                && view.getAlpha() > 0f && view.isShown()) {
            int hits = visibleHits.incrementAndGet();
            if (hits <= 5 || hits % 100 == 0) {
                log.accept("SHOW clear-screen-danmaku hits=" + hits);
            }
        }
    }
}
