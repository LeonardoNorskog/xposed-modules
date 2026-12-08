package local.xposed.ui;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

final class ModuleTabBar extends LinearLayout {
    private final ModuleUi ui;
    private final List<ModuleUi.Tab> tabs = new ArrayList<>(3);
    private final ArgbEvaluator colors = new ArgbEvaluator();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pill = new RectF();
    private ValueAnimator animation;
    private float position;
    private float stretch;
    private int selected = -1;

    ModuleTabBar(ModuleUi ui) {
        super(ui.context);
        this.ui = ui;
        setOrientation(HORIZONTAL);
        setWillNotDraw(false);
        setBaselineAligned(false);
        ui.padding(this, 4, 4);
        setBackground(ui.rounded(ui.theme.tabSurface, 32, 0xeaffffff));
        setClipToOutline(true);
        setElevation(ui.dp(3));
        setOutlineAmbientShadowColor(ModulePalette.alpha(ui.theme.shadow, 0x33));
        setOutlineSpotShadowColor(ModulePalette.alpha(ui.theme.shadow, 0x44));
    }

    void addTab(int icon, String label, Runnable open) {
        ModuleUi.Tab tab = ui.tab(icon, label, open);
        tabs.add(tab);
        addView(tab.item, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
    }

    void select(int index, boolean animate) {
        if (selected == index && animate) return;
        selected = index;
        for (int i = 0; i < tabs.size(); i++) tabs.get(i).item.setSelected(i == index);

        if (animation != null) animation.cancel();
        if (!animate || !isLaidOut() || !ValueAnimator.areAnimatorsEnabled()) {
            position = index;
            stretch = 0;
            refreshFrame();
            return;
        }

        float start = position;
        float initialStretch = stretch;
        float change = index - start;
        float maxStretch = Math.min(0.16f, Math.abs(change) * 0.12f);
        animation = ValueAnimator.ofFloat(0, 1);
        animation.setDuration(290);
        animation.setInterpolator(new PathInterpolator(0.22f, 0.82f, 0.24f, 1f));
        animation.addUpdateListener(value -> {
            float time = (float) value.getAnimatedValue();
            position = start + change * time;
            stretch = initialStretch * (1 - time) + maxStretch * 4 * time * (1 - time);
            refreshFrame();
        });
        animation.start();
    }

    private void refreshFrame() {
        for (int i = 0; i < tabs.size(); i++) {
            ModuleUi.Tab tab = tabs.get(i);
            float emphasis = Math.max(0, 1 - Math.abs(position - i) * 1.6f);
            int color = (int) colors.evaluate(emphasis, ui.theme.secondary, ui.theme.accent);
            tab.icon.setImageTintList(ColorStateList.valueOf(color));
            tab.label.setTextColor(color);
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (selected < 0) return;
        int from = Math.min((int) position, tabs.size() - 1);
        int to = Math.min(from + 1, tabs.size() - 1);
        LinearLayout left = tabs.get(from).item;
        LinearLayout right = tabs.get(to).item;
        float fraction = position - from;
        float center = left.getLeft() + left.getWidth() / 2f;
        center += fraction * ((right.getLeft() + right.getWidth() / 2f) - center);
        float halfWidth = left.getWidth() * (0.46f + stretch / 2);
        pill.set(Math.max(getPaddingLeft(), center - halfWidth), getPaddingTop(),
                Math.min(getWidth() - getPaddingRight(), center + halfWidth),
                getHeight() - getPaddingBottom());
        float radius = pill.height() / 2;
        paint.setColor(ui.theme.tabIndicator);
        canvas.drawRoundRect(pill, radius, radius, paint);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animation != null) animation.cancel();
        super.onDetachedFromWindow();
    }
}
