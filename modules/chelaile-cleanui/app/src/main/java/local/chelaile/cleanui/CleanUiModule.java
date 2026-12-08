package local.chelaile.cleanui;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.app.Instrumentation;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.LinearLayout;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

public final class CleanUiModule extends XposedModule {
    private static final String TAG = "ChelaileCleanUi";
    private final Map<View, Boolean> watchedWindows = new WeakHashMap<>();

    @Override
    public void onPackageReady(PackageReadyParam param) {
        if (!Feature.TARGET.equals(param.getPackageName()) || !param.isFirstPackage()
                || !Feature.TARGET.equals(Application.getProcessName())) {
            return;
        }

        try {
            Method onCreate = Instrumentation.class.getMethod("callApplicationOnCreate", Application.class);
            hook(onCreate).intercept(chain -> {
                Application application = (Application) chain.getArg(0);
                if (Feature.TARGET.equals(application.getPackageName())) {
                    installWindowHooks(application);
                }
                return chain.proceed();
            });
        } catch (ReflectiveOperationException | RuntimeException error) {
            log(Log.ERROR, TAG, "Could not register version check", error);
        }
    }

    private void installWindowHooks(Application application) {
        try {
            long versionCode = application.getPackageManager().getPackageInfo(Feature.TARGET, 0).getLongVersionCode();
            if (versionCode != Feature.TARGET_VERSION) {
                log(Log.INFO, TAG, "Skipping unsupported version code " + versionCode);
                return;
            }

            Set<Feature> features = readFeatures();
            log(Log.INFO, TAG, "Enabled features: " + features);
            if (features.isEmpty()) return;

            Method onResume = Instrumentation.class.getMethod("callActivityOnResume", Activity.class);
            hook(onResume).intercept(chain -> {
                Object result = chain.proceed();
                Activity activity = (Activity) chain.getArg(0);
                watchAfterAttach(activity.getWindow(), null, features);
                return result;
            });
            if (features.contains(Feature.ADS)) {
                hook(Dialog.class.getMethod("show")).intercept(chain -> {
                    Object result = chain.proceed();
                    Dialog dialog = (Dialog) chain.getThisObject();
                    watchAfterAttach(dialog.getWindow(), dialog, features);
                    return result;
                });
            }
            log(Log.INFO, TAG, "Window hooks installed for version code " + versionCode);
        } catch (ReflectiveOperationException | PackageManager.NameNotFoundException | RuntimeException error) {
            log(Log.ERROR, TAG, "Could not install window hooks", error);
        }
    }

    private Set<Feature> readFeatures() {
        try {
            return Feature.enabledIn(getRemotePreferences(Feature.PREFERENCE_GROUP).getAll());
        } catch (RuntimeException error) {
            log(Log.WARN, TAG, "Unable to read settings; applying defaults", error);
            return Feature.enabledIn(Collections.emptyMap());
        }
    }

    private void watchAfterAttach(Window window, Dialog dialog, Set<Feature> features) {
        if (window != null) {
            View root = window.getDecorView();
            if (root.isAttachedToWindow()) {
                watchWindow(root, dialog, features);
            } else {
                root.post(() -> watchWindow(root, dialog, features));
            }
        }
    }

    private synchronized void watchWindow(View root, Dialog dialog, Set<Feature> features) {
        if (!root.isAttachedToWindow() || !Feature.TARGET.equals(root.getContext().getPackageName())
                || watchedWindows.put(root, true) != null) {
            return;
        }
        WindowRules rules = new WindowRules(root, dialog, features);
        ViewTreeObserver.OnGlobalLayoutListener layoutListener = rules::apply;
        root.getViewTreeObserver().addOnGlobalLayoutListener(layoutListener);
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View view) {
                view.getViewTreeObserver().addOnGlobalLayoutListener(layoutListener);
                rules.apply();
            }

            @Override
            public void onViewDetachedFromWindow(View view) {
                view.getViewTreeObserver().removeOnGlobalLayoutListener(layoutListener);
                rules.scheduledButtons.clear();
            }
        });
        rules.apply();
    }

    private static final class WindowRules {
        private static final String SDK_RENDER = "com.ygkj.chelaile.clladsdk.internal.render.";
        private static final String APP_AD_CONTAINER = "dev.xesam.chelaile.app.ad.data.AdContainer";
        private static final String STATION_AD_WRAPPER = "dev.xesam.chelaile.app.ad.view.StationBottomAdLayout";
        private static final String[] AD_SLOTS = {
            "banner_home_fg", "cll_act_time_table_ad_layout", "cll_ad_card_banner",
            "cll_ad_floating_layer_banner",
            "cll_ad_line_bottom_left_small_picture", "cll_ad_line_bottom_single_picture",
            "cll_card_banner", "cll_floating_layer_banner", "cll_float_ad_layout",
            "cll_history_ad_container", "cll_home_ad", "cll_home_ad_layout",
            "cll_home_header_promotion", "cll_item_transit_ad",
            "cll_mine_banner_view", "cll_stations_bottom_ad_container",
            "cll_stations_top_ad_container", "cll_time_table_ad_layout", "cll_text_link",
            "cll_layout_ad_text_link", "layout_ad_text_link", "cll_top_float_ad_layout"
        };
        private static final String[] INTERSTITIALS = {
            "cll_interstitial_ad", "cll_interstitial_ad_c", "cll_interstitial_ad_d", "cll_interstitial_ad_gray"
        };
        private static final String[] INTERSTITIAL_CLOSE = {"cll_interstitial_close", "cll_ad_close"};
        private static final String[] TAB_AD_CLOSE = {"cll_tab_ad_close"};
        private static final String[] SPLASH_SKIP = {
            "cll_splash_skip_1", "cll_splash_ad_skip", "cll_splash_skip", "cll_splash_skip_bottom"
        };
        private static final String[] KEEP_TABS = {
            "cll_mod_tabs_first_layout", "cll_mod_tabs_second_layout", "cll_mod_tabs_fourth_layout"
        };

        private final View root;
        private final Dialog dialog;
        private final Set<Feature> features;
        private final Map<String, Integer> ids = new HashMap<>();
        private final Set<Integer> adIds = new HashSet<>();
        private final Map<View, Boolean> scheduledButtons = new WeakHashMap<>();

        WindowRules(View root, Dialog dialog, Set<Feature> features) {
            this.root = root;
            this.dialog = dialog;
            this.features = features;
            if (features.contains(Feature.ADS)) {
                for (String name : AD_SLOTS) {
                    int id = idOf(name);
                    if (id != 0) {
                        adIds.add(id);
                    }
                }
            }
        }

        void apply() {
            if (features.contains(Feature.ADS)) hideAds();
            if (features.contains(Feature.DISCOVER)) fitBottomTabs();

            if (find("cll_line_detail_refresh_parent") != null) {
                if (features.contains(Feature.LINE_RECOMMENDATIONS)) hide(find("cll_feed_main_layout"));
                if (features.contains(Feature.FEEDBACK)) {
                    hide(find("cll_feed_back_float"));
                    hide(find("cll_line_detail_feed_back_layout"));
                }
            }
        }

        private void hideAds() {
            // Run close actions before hiding any of their parent containers.
            View splash = find("cll_splash_ad_view");
            if (splash != null && splash.isShown()) {
                clickCloseButton(root, SPLASH_SKIP);
                if (splash.getAlpha() != 0f) {
                    splash.setAlpha(0f);
                }
            }
            closeInterstitial();
            clickCloseButton(root, TAB_AD_CLOSE);
            hideAdSlots(root, false);
        }

        private void closeInterstitial() {
            for (String name : INTERSTITIALS) {
                View ad = find(name);
                if (ad == null || !ad.isShown()) {
                    continue;
                }
                View host = ad.getParent() instanceof View parent && parent.getId() == idOf("cll_ad_container")
                        ? parent : ad;
                if (clickCloseButton(host, INTERSTITIAL_CLOSE)) {
                    return;
                }
                if (dialog != null && dialog.isShowing()) {
                    if (scheduledButtons.put(host, true) == null) {
                        // Only dismiss a dialog whose visible content was identified as an interstitial.
                        dialog.dismiss();
                    }
                } else {
                    hide(host);
                }
                return;
            }
        }

        private void hideAdSlots(View view, boolean inPageContent) {
            if (view.getVisibility() == View.GONE) {
                return;
            }
            int id = view.getId();
            if (id == idOf("cll_splash_ad_view")) {
                return;
            }
            boolean inContent = inPageContent || id == idOf("ry_home_fg")
                    || id == idOf("cll_line_detail_widgets_container");
            String className = view.getClass().getName();
            if (adIds.contains(id) || APP_AD_CONTAINER.equals(className)
                    || STATION_AD_WRAPPER.equals(className)
                    || className.startsWith(SDK_RENDER + "express.widget.")
                    || (inContent && id == idOf("cll_ad_container"))) {
                hide(view);
                return;
            }
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    hideAdSlots(group.getChildAt(i), inContent);
                }
            }
        }

        private void fitBottomTabs() {
            if (!(find("cll_mod_main_tabs") instanceof LinearLayout tabs)) {
                return;
            }
            View discover = find("cll_mod_tabs_three_layout");
            if (discover == null || discover.getParent() != tabs) {
                return;
            }
            String label = String.valueOf(discover.getContentDescription());
            if (!label.equals("发现") && !label.equals("發現") && !label.equalsIgnoreCase("Discover")) {
                return;
            }
            for (String name : KEEP_TABS) {
                View tab = find(name);
                if (tab == null || tab.getParent() != tabs
                        || !(tab.getLayoutParams() instanceof LinearLayout.LayoutParams)) {
                    return;
                }
            }
            hide(discover);
            if (tabs.getWeightSum() != 3f) {
                tabs.setWeightSum(3f);
                tabs.requestLayout();
            }
            for (String name : KEEP_TABS) {
                View tab = find(name);
                LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) tab.getLayoutParams();
                if (params.width != 0 || params.weight != 1f) {
                    params.width = 0;
                    params.weight = 1f;
                    tab.setLayoutParams(params);
                }
            }
        }

        private boolean clickCloseButton(View container, String[] names) {
            for (String name : names) {
                int id = idOf(name);
                View button = id == 0 ? null : container.findViewById(id);
                if (button == null) {
                    continue;
                }
                if (!button.isShown()) {
                    scheduledButtons.remove(button);
                    continue;
                }
                if (button.isEnabled() && button.hasOnClickListeners()) {
                    if (scheduledButtons.put(button, true) == null) {
                        button.post(() -> {
                            if (!button.isShown() || !button.isEnabled() || !button.performClick()) {
                                scheduledButtons.remove(button);
                            }
                        });
                    }
                    return true;
                }
            }
            return false;
        }

        private View find(String name) {
            int id = idOf(name);
            return id == 0 ? null : root.findViewById(id);
        }

        private int idOf(String name) {
            return ids.computeIfAbsent(name, key -> {
                Resources resources = root.getResources();
                return resources.getIdentifier(key, "id", Feature.TARGET);
            });
        }

        private static void hide(View view) {
            if (view != null && view.getVisibility() != View.GONE) {
                view.setVisibility(View.GONE);
            }
        }
    }
}
