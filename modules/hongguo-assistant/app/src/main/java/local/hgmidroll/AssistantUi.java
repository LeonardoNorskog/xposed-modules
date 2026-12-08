package local.hgmidroll;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

final class AssistantUi {
    static final int TEXT = 0xff231a17;
    static final int SECONDARY = 0xff67524b;
    static final int ACCENT = 0xffa3390b;
    static final int AMBER = 0xffc04b05;
    static final int APRICOT = 0xffffddc4;
    static final int CREAM = 0xfffff4ee;
    static final int PAGE_START = 0xfffcf4ef;
    static final int PAGE_END = 0xfff9dcd3;
    static final int GLASS = 0x82fffafa;
    private static final int EDGE = 0xcfffffff;
    private static final int DIVIDER = 0x20675148;
    private static final int GAP = 8;

    final Context context;

    AssistantUi(Context context) {
        this.context = context;
    }

    int dp(float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    GradientDrawable pageBackground() {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{PAGE_START, 0xfffce9e2, PAGE_END});
    }

    GradientDrawable rounded(int color, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(dp(1), stroke);
        return shape;
    }

    RippleDrawable ripple(int fill, int radius, int stroke) {
        return new RippleDrawable(ColorStateList.valueOf(0x20903b18), rounded(fill, radius, stroke),
                rounded(0xffffffff, radius, 0));
    }

    LinearLayout column() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    LinearLayout row() {
        LinearLayout layout = new LinearLayout(context);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        layout.setBaselineAligned(false);
        return layout;
    }

    void padding(View view, int horizontal, int vertical) {
        view.setPaddingRelative(dp(horizontal), dp(vertical), dp(horizontal), dp(vertical));
    }

    TextView text(CharSequence content, int size, int color, boolean bold) {
        TextView label = new TextView(context);
        label.setText(content);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setIncludeFontPadding(false);
        if (bold) label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return label;
    }

    TextView section(LinearLayout parent, String title) {
        TextView heading = text(title, 14, SECONDARY, true);
        heading.setAccessibilityHeading(true);
        padding(heading, 10, 5);
        add(parent, heading, 7);
        return heading;
    }

    void add(LinearLayout parent, View child, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(bottom);
        parent.addView(child, params);
    }

    void glass(View panel, int radius) {
        panel.setBackground(rounded(GLASS, radius, EDGE));
        panel.setClipToOutline(true);
        panel.setElevation(dp(2));
        panel.setOutlineSpotShadowColor(0x337c2f13);
        panel.setOutlineAmbientShadowColor(0x337c2f13);
    }

    LinearLayout card(LinearLayout parent) {
        LinearLayout card = column();
        glass(card, 20);
        add(parent, card, 14);
        return card;
    }

    void divider(LinearLayout parent) {
        View line = new View(context);
        line.setBackgroundColor(DIVIDER);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        params.setMarginStart(dp(16));
        params.setMarginEnd(dp(16));
        parent.addView(line, params);
    }

    ImageView icon(int resource, int color) {
        ImageView icon = new ImageView(context);
        icon.setImageResource(resource);
        icon.setImageTintList(ColorStateList.valueOf(color));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return icon;
    }

    ImageView iconTile(LinearLayout row, int resource, int size) {
        ImageView tile = icon(resource, ACCENT);
        tile.setBackground(rounded(APRICOT, 13, 0));
        padding(tile, size == 40 ? 9 : 7, size == 40 ? 9 : 7);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(size), dp(size));
        params.setMarginEnd(dp(13));
        row.addView(tile, params);
        return tile;
    }

    TextView caption(LinearLayout parent, String message) {
        TextView caption = text(message, 13, SECONDARY, false);
        caption.setLineSpacing(dp(3), 1f);
        padding(caption, 4, 3);
        add(parent, caption, 12);
        return caption;
    }

    LinearLayout action(LinearLayout card, int symbol, String title, String detail, Runnable open) {
        return action(card, symbol, title, detail, false, open);
    }

    LinearLayout action(LinearLayout card, int symbol, String title, String detail, boolean inline, Runnable open) {
        if (card.getChildCount() > 0) divider(card);
        LinearLayout target = row();
        padding(target, 16, detail == null || inline ? 12 : 14);
        target.setMinimumHeight(dp(detail == null || inline ? 56 : 76));
        if (symbol != 0) iconTile(target, symbol, detail == null ? 32 : 40);
        LinearLayout labels = column();
        labels.addView(text(title, 17, TEXT, true));
        target.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (detail != null) {
            TextView subtitle = text(detail, 13, SECONDARY, false);
            if (inline) {
                target.addView(subtitle);
            } else {
                subtitle.setPadding(0, dp(5), 0, 0);
                labels.addView(subtitle);
            }
            target.setTag(subtitle);
        }
        ImageView arrow = icon(R.drawable.ui_chevron_right, SECONDARY);
        LinearLayout.LayoutParams arrowSize = new LinearLayout.LayoutParams(dp(18), dp(18));
        arrowSize.setMarginStart(dp(10));
        target.addView(arrow, arrowSize);
        target.setBackground(ripple(0, 16, 0));
        target.setOnClickListener(view -> open.run());
        target.setFocusable(true);
        add(card, target, 0);
        return target;
    }

    Switch toggle(LinearLayout card, String title, String detail) {
        if (card.getChildCount() > 0) divider(card);
        Switch control = new Switch(context);
        if (detail == null) {
            control.setText(title);
        } else {
            SpannableString text = new SpannableString(title + "\n" + detail);
            int start = title.length() + 1;
            text.setSpan(new RelativeSizeSpan(0.79f), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new ForegroundColorSpan(SECONDARY), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            control.setText(text);
        }
        control.setTextColor(TEXT);
        control.setTextSize(16);
        control.setGravity(Gravity.CENTER_VERTICAL);
        control.setSingleLine(false);
        control.setShowText(false);
        control.setSwitchPadding(dp(12));
        control.setMinimumHeight(dp(detail == null ? 60 : 74));
        padding(control, 16, 12);
        GradientDrawable track = rounded(0, 16, 0);
        track.setSize(dp(48), dp(26));
        int inset = dp(3);
        track.setPadding(inset, inset, inset, inset);
        track.setColor(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{AMBER, 0xffad9e98}));
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setSize(dp(20), dp(20));
        thumb.setColor(0xfffffcfa);
        control.setTrackTintList(null);
        control.setThumbTintList(null);
        control.setTrackDrawable(track);
        // Switch gives its thumb the full height of the track.
        control.setThumbDrawable(new InsetDrawable(thumb, 0, inset, 0, inset));
        control.setSwitchMinWidth(dp(48));
        control.setSplitTrack(false);
        control.setBackground(ripple(0, 16, 0));
        add(card, control, 0);
        return control;
    }

    Button chip(String title) {
        Button chip = new Button(context);
        chip.setAllCaps(false);
        chip.setText(title);
        chip.setTextSize(14);
        chip.setIncludeFontPadding(false);
        chip.setTextColor(TEXT);
        chip.setMinimumWidth(dp(54));
        chip.setMinimumHeight(dp(44));
        chip.setMinWidth(dp(54));
        chip.setMinHeight(dp(44));
        chip.setGravity(Gravity.CENTER);
        chip.setStateListAnimator(null);
        padding(chip, 11, 5);
        return chip;
    }

    void markChip(Button chip, boolean selected) {
        chip.setSelected(selected);
        chip.setTextColor(selected ? ACCENT : TEXT);
        chip.setBackground(ripple(selected ? APRICOT : 0x32ffffff, 15, EDGE));
        chip.setTypeface(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL);
    }

    Tab tab(int symbol, String title, Runnable open) {
        LinearLayout item = column();
        item.setGravity(Gravity.CENTER);
        item.setMinimumHeight(dp(53));
        padding(item, 4, 6);
        ImageView icon = icon(symbol, SECONDARY);
        item.addView(icon, new LinearLayout.LayoutParams(dp(23), dp(23)));
        TextView label = text(title, 12, SECONDARY, true);
        label.setPadding(0, dp(4), 0, 0);
        label.setGravity(Gravity.CENTER);
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        item.addView(label);
        item.setOnClickListener(view -> open.run());
        item.setContentDescription(title);
        item.setFocusable(true);
        item.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
        return new Tab(item, icon, label);
    }

    record Tab(LinearLayout item, ImageView icon, TextView label) {}

    final class ChipFlow extends ViewGroup {
        ChipFlow() {
            super(AssistantUi.this.context);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            int gap = dp(GAP);
            int used = 0;
            int height = 0;
            int line = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View chip = getChildAt(i);
                chip.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                if (used != 0 && used + chip.getMeasuredWidth() > width) {
                    height += line + gap;
                    used = line = 0;
                }
                used += chip.getMeasuredWidth() + gap;
                line = Math.max(line, chip.getMeasuredHeight());
            }
            setMeasuredDimension(width, resolveSize(height + line, heightSpec));
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int width = right - left;
            int gap = dp(GAP);
            boolean rtl = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            int used = 0;
            int y = 0;
            int line = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View chip = getChildAt(i);
                int w = chip.getMeasuredWidth();
                int h = chip.getMeasuredHeight();
                if (used != 0 && used + w > width) {
                    y += line + gap;
                    used = line = 0;
                }
                int x = rtl ? width - used - w : used;
                chip.layout(x, y, x + w, y + h);
                used += w + gap;
                line = Math.max(line, h);
            }
        }
    }
}
