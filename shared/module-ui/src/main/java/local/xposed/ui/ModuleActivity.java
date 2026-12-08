package local.xposed.ui;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/** Common page layout and navigation for a module's standalone settings. */
public abstract class ModuleActivity extends Activity {
    public enum Tab {
        HOME(R.string.module_ui_home, R.drawable.ui_house),
        SETTINGS(R.string.module_ui_settings, R.drawable.ui_settings),
        ABOUT(R.string.module_ui_about, R.drawable.ui_info);

        private final int title;
        private final int icon;

        Tab(int title, int icon) {
            this.title = title;
            this.icon = icon;
        }
    }

    private static final int BOTTOM_BAR_MARGIN = 10;
    private final Map<Tab, Integer> tabScrollPositions = new EnumMap<>(Tab.class);
    private ModuleUi ui;
    private LinearLayout page;
    private ModuleTabBar bottomBar;
    private ScrollView scroll;
    private Tab activeTab;
    private Runnable detailBack;
    private Runnable unregisterBack;
    private int restoredScroll;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new ModuleUi(this);
        restoredScroll = state == null ? -1 : state.getInt("scroll", -1);
        FrameLayout root = new FrameLayout(this);
        root.setBackground(ui.pageBackground());
        page = ui.column();
        root.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addBottomBar(root);
        applyWindowColors(root);
        setContentView(root);
    }

    @SuppressWarnings("deprecation")
    private void applyWindowColors(FrameLayout root) {
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        } else {
            getWindow().setStatusBarColor(ui.theme.statusBar);
            getWindow().setNavigationBarColor(ui.theme.navigationBar);
        }
    }

    protected final ModuleUi ui() {
        return ui;
    }

    /** Render the chosen tab with {@link #showTab(Tab)} and populate its body. */
    protected abstract void onTabSelected(Tab tab);

    protected final LinearLayout showTab(Tab tab) {
        return showPage(getString(tab.title), tab, null);
    }

    protected final LinearLayout showDetail(String title, Runnable onBack) {
        return showPage(title, null, Objects.requireNonNull(onBack));
    }

    private LinearLayout showPage(String name, Tab tab, Runnable onBack) {
        Tab previous = activeTab;
        if (scroll != null && previous != null) tabScrollPositions.put(previous, scroll.getScrollY());
        activeTab = tab;
        detailBack = onBack;
        page.removeAllViews();
        LinearLayout header = ui.row();
        header.setPaddingRelative(ui.dp(onBack == null ? 24 : 10), ui.dp(14), ui.dp(22), ui.dp(12));
        if (onBack != null) addBackButton(header, onBack);
        TextView title = ui.text(name, 27, ui.textColor(), true);
        title.setMinHeight(ui.dp(44));
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setAccessibilityHeading(true);
        header.addView(title);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ui.contentWidth(), ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(header, titleParams);

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body = ui.column();
        body.setPaddingRelative(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(16));
        scroll.addView(body, new FrameLayout.LayoutParams(
                ui.contentWidth(), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        bottomBar.setVisibility(tab == null ? View.GONE : View.VISIBLE);
        if (tab != null) bottomBar.select(tab.ordinal(), previous != null && previous != tab);
        updateScrollPadding();
        updateBackRegistration();

        int position = restoredScroll >= 0 ? restoredScroll : tabScrollPositions.getOrDefault(tab, 0);
        restoredScroll = -1;
        ScrollView current = scroll;
        if (position != 0) current.post(() -> current.scrollTo(0, position));
        return body;
    }

    private void addBackButton(LinearLayout header, Runnable onBack) {
        ImageView back = ui.icon(R.drawable.ui_chevron_left, ui.textColor());
        back.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        back.setContentDescription(getString(R.string.module_ui_back));
        ui.padding(back, 10, 10);
        back.setBackground(ui.ripple(0, 14, 0));
        back.setOnClickListener(view -> onBack.run());
        back.setFocusable(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ui.dp(46), ui.dp(46));
        params.setMarginEnd(ui.dp(4));
        header.addView(back, params);
    }

    private void addBottomBar(FrameLayout root) {
        bottomBar = new ModuleTabBar(ui);
        for (Tab tab : Tab.values()) {
            bottomBar.addTab(tab.icon, getString(tab.title), () -> {
                if (activeTab != tab) onTabSelected(tab);
            });
        }
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ui.contentWidth() - ui.dp(32), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        params.bottomMargin = ui.dp(BOTTOM_BAR_MARGIN);
        root.addView(bottomBar, params);
        bottomBar.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> updateScrollPadding());
    }

    private void updateScrollPadding() {
        if (scroll == null) return;
        int padding = activeTab == null
                ? 0 : Math.max(ui.dp(61), bottomBar.getHeight()) + ui.dp(BOTTOM_BAR_MARGIN);
        if (scroll.getPaddingBottom() != padding) scroll.setPadding(0, 0, 0, padding);
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (detailBack == null) super.onBackPressed();
        else detailBack.run();
    }

    private void updateBackRegistration() {
        clearBackRegistration();
        if (Build.VERSION.SDK_INT >= 33 && detailBack != null) {
            android.window.OnBackInvokedCallback callback = detailBack::run;
            var dispatcher = getOnBackInvokedDispatcher();
            dispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            unregisterBack = () -> dispatcher.unregisterOnBackInvokedCallback(callback);
        }
    }

    private void clearBackRegistration() {
        if (unregisterBack != null) unregisterBack.run();
        unregisterBack = null;
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (scroll != null) state.putInt("scroll", scroll.getScrollY());
    }

    @Override
    protected void onDestroy() {
        clearBackRegistration();
        super.onDestroy();
    }
}
