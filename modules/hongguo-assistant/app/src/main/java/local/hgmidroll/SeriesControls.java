package local.hgmidroll;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Function;

import io.github.libxposed.api.XposedInterface.ExceptionMode;

final class SeriesControls {
    // The tray and its four native button slots in the 74732 resource table.
    private static final int VIDEO_LIST = 0x7f1101e9;
    private static final int ACTION_TRAY = 0x7f112d13;
    private static final int[] BUTTONS = {0x7f11307b, 0x7f111206, 0x7f112337, 0x7f113037};
    private static final PlaybackPreference[] DISPLAY = {
            PlaybackPreference.FAVORITE_DISPLAY, PlaybackPreference.COMMENTS_DISPLAY,
            PlaybackPreference.LIKES_DISPLAY, PlaybackPreference.SHARE_DISPLAY
    };

    private final Function<PlaybackPreference, String> setting;
    private final Set<Activity> watched = Collections.newSetFromMap(new WeakHashMap<>());
    private final WeakHashMap<View, AppliedState> changed = new WeakHashMap<>();

    SeriesControls(Function<PlaybackPreference, String> setting) {
        this.setting = setting;
    }

    void install(MidrollModule module, ClassLoader loader) throws ReflectiveOperationException {
        Class<?> page = loader.loadClass("com.dragon.read.component.shortvideo.impl.ShortSeriesActivity");
        Method windowFocus = page.getDeclaredMethod("onWindowFocusChanged", boolean.class);
        module.hook(windowFocus).setId("series-controls").setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object result = chain.proceed();
                    if (Boolean.TRUE.equals(chain.getArg(0)) && chain.getThisObject() instanceof Activity activity) {
                        if (watched.add(activity)) {
                            activity.getWindow().getDecorView().getViewTreeObserver()
                                    .addOnGlobalLayoutListener(() -> refresh(activity));
                        }
                        refresh(activity);
                    }
                    return result;
                });
    }

    private void refresh(Activity activity) {
        float overall = Integer.parseInt(setting.apply(PlaybackPreference.CONTROLS_OPACITY)) / 100f;
        float[] opacity = new float[BUTTONS.length];
        boolean customized = false;
        for (int i = 0; i < DISPLAY.length; i++) {
            String value = setting.apply(DISPLAY[i]);
            opacity[i] = switch (value) {
                case "" -> overall;
                case "hidden" -> 0f;
                default -> Integer.parseInt(value) / 100f;
            };
            customized |= opacity[i] != 1f;
        }
        if (!customized && changed.isEmpty()) return;
        View videoList = activity.findViewById(VIDEO_LIST);
        if (videoList != null) refreshTrays(videoList, opacity);
    }

    private void refreshTrays(View view, float[] opacity) {
        if (view.getId() == ACTION_TRAY) {
            for (int i = 0; i < BUTTONS.length; i++) {
                View button = view.findViewById(BUTTONS[i]);
                if (button != null) apply(button, opacity[i] == 0f, opacity[i]);
            }
        } else if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                refreshTrays(group.getChildAt(i), opacity);
            }
        }
    }

    private void apply(View button, boolean hide, float opacity) {
        AppliedState state = changed.get(button);
        if (state == null) {
            if (!hide && opacity == 1f) return;
            state = new AppliedState(button.getAlpha());
            changed.put(button, state);
        }

        int visibility = button.getVisibility();
        if (visibility != View.GONE && hide) {
            state.originalVisibility = visibility;
            button.setVisibility(View.GONE);
        } else if (!hide && state.originalVisibility != null) {
            if (visibility == View.GONE) button.setVisibility(state.originalVisibility);
            state.originalVisibility = null;
        }

        float actual = button.getAlpha();
        if (actual != state.appliedAlpha) state.originalAlpha = actual;
        float next = state.originalAlpha * opacity;
        state.appliedAlpha = next;
        if (next != actual) button.setAlpha(next);

        if (!hide && opacity == 1f) changed.remove(button);
    }

    private static final class AppliedState {
        Integer originalVisibility;
        float originalAlpha;
        float appliedAlpha;

        AppliedState(float alpha) {
            originalAlpha = alpha;
            appliedAlpha = alpha;
        }
    }
}
