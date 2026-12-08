package local.xposed.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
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
import android.view.Window;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.List;
import java.util.function.IntConsumer;

public final class ModuleUi {
    private static final int GLASS = 0x82fffafa;
    private static final int EDGE = 0xcfffffff;
    private static final int GAP = 8;

    final Context context;
    final ModulePalette theme;

    ModuleUi(Context context) {
        this.context = context;
        theme = ModulePalette.fromAccent(context.getColor(R.color.module_ui_accent));
    }

    public int dp(float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    int contentWidth() {
        return dp(Math.min(560, context.getResources().getConfiguration().screenWidthDp));
    }

    public int textColor() {
        return theme.text;
    }

    GradientDrawable pageBackground() {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{theme.pageStart, theme.pageMiddle, theme.pageEnd});
    }

    GradientDrawable rounded(int color, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(dp(1), stroke);
        return shape;
    }

    RippleDrawable ripple(int fill, int radius, int stroke) {
        return new RippleDrawable(ColorStateList.valueOf(theme.ripple), rounded(fill, radius, stroke),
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

    public void padding(View view, int horizontal, int vertical) {
        view.setPaddingRelative(dp(horizontal), dp(vertical), dp(horizontal), dp(vertical));
    }

    public TextView text(CharSequence content, int size, int color, boolean bold) {
        TextView label = new TextView(context);
        label.setText(content);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setIncludeFontPadding(false);
        if (bold) label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return label;
    }

    public TextView section(LinearLayout parent, String title) {
        TextView heading = text(title, 14, theme.secondary, true);
        heading.setAccessibilityHeading(true);
        padding(heading, 10, 5);
        add(parent, heading, 7);
        return heading;
    }

    public void add(LinearLayout parent, View child, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(bottom);
        parent.addView(child, params);
    }

    void glass(View panel, int radius) {
        panel.setBackground(rounded(GLASS, radius, EDGE));
        panel.setClipToOutline(true);
        panel.setElevation(dp(2));
        panel.setOutlineSpotShadowColor(ModulePalette.alpha(theme.shadow, 0x33));
        panel.setOutlineAmbientShadowColor(ModulePalette.alpha(theme.shadow, 0x33));
    }

    public LinearLayout card(LinearLayout parent) {
        LinearLayout card = column();
        glass(card, 20);
        add(parent, card, 14);
        return card;
    }

    void divider(LinearLayout parent) {
        View line = new View(context);
        line.setBackgroundColor(theme.divider);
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
        ImageView tile = icon(resource, theme.accent);
        tile.setBackground(rounded(theme.selectedFill, 13, 0));
        padding(tile, size == 40 ? 9 : 7, size == 40 ? 9 : 7);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(size), dp(size));
        params.setMarginEnd(dp(13));
        row.addView(tile, params);
        return tile;
    }

    public TextView caption(LinearLayout parent, String message) {
        TextView caption = text(message, 13, theme.secondary, false);
        caption.setLineSpacing(dp(3), 1f);
        padding(caption, 4, 3);
        add(parent, caption, 12);
        return caption;
    }

    public LinearLayout action(LinearLayout card, int symbol, String title, String detail, Runnable open) {
        return action(card, symbol, title, detail, false, open);
    }

    public LinearLayout action(LinearLayout card, int symbol, String title, String detail, boolean inline, Runnable open) {
        if (card.getChildCount() > 0) divider(card);
        LinearLayout target = row();
        padding(target, 16, detail == null || inline ? 12 : 14);
        target.setMinimumHeight(dp(detail == null || inline ? 56 : 76));
        if (symbol != 0) iconTile(target, symbol, detail == null ? 32 : 40);
        LinearLayout labels = column();
        labels.addView(text(title, 17, theme.text, true));
        target.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (detail != null) {
            TextView subtitle = text(detail, 13, theme.secondary, false);
            if (inline) {
                target.addView(subtitle);
            } else {
                subtitle.setPadding(0, dp(5), 0, 0);
                labels.addView(subtitle);
            }
            target.setTag(subtitle);
        }
        ImageView arrow = icon(R.drawable.ui_chevron_right, theme.secondary);
        LinearLayout.LayoutParams arrowSize = new LinearLayout.LayoutParams(dp(18), dp(18));
        arrowSize.setMarginStart(dp(10));
        target.addView(arrow, arrowSize);
        target.setBackground(ripple(0, 16, 0));
        target.setOnClickListener(view -> open.run());
        target.setFocusable(true);
        add(card, target, 0);
        return target;
    }

    public Switch toggle(LinearLayout card, String title, String detail) {
        if (card.getChildCount() > 0) divider(card);
        Switch control = new Switch(context);
        if (detail == null) {
            control.setText(title);
        } else {
            SpannableString text = new SpannableString(title + "\n" + detail);
            int start = title.length() + 1;
            text.setSpan(new RelativeSizeSpan(0.79f), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new ForegroundColorSpan(theme.secondary), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            control.setText(text);
        }
        control.setTextColor(theme.text);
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
                new int[]{theme.switchOn, theme.switchOff}));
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

    public Button chip(String title) {
        Button chip = new Button(context);
        chip.setAllCaps(false);
        chip.setText(title);
        chip.setTextSize(14);
        chip.setIncludeFontPadding(false);
        chip.setTextColor(theme.text);
        chip.setMinimumWidth(dp(54));
        chip.setMinimumHeight(dp(44));
        chip.setMinWidth(dp(54));
        chip.setMinHeight(dp(44));
        chip.setGravity(Gravity.CENTER);
        chip.setStateListAnimator(null);
        padding(chip, 11, 5);
        return chip;
    }

    public void markChip(Button chip, boolean selected) {
        chip.setSelected(selected);
        chip.setTextColor(selected ? theme.accent : theme.text);
        chip.setBackground(ripple(selected ? theme.selectedFill : 0x32ffffff, 15, EDGE));
        chip.setTypeface(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL);
    }

    Tab tab(int symbol, String title, Runnable open) {
        LinearLayout item = column();
        item.setGravity(Gravity.CENTER);
        item.setMinimumHeight(dp(53));
        padding(item, 4, 6);
        ImageView icon = icon(symbol, theme.secondary);
        item.addView(icon, new LinearLayout.LayoutParams(dp(23), dp(23)));
        TextView label = text(title, 12, theme.secondary, true);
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

    static final class Tab {
        final LinearLayout item;
        final ImageView icon;
        final TextView label;

        Tab(LinearLayout item, ImageView icon, TextView label) {
            this.item = item;
            this.icon = icon;
            this.label = label;
        }
    }

    public static final class StatusCard {
        public final ImageView icon;
        public final TextView title;
        public final TextView detail;

        private StatusCard(ImageView icon, TextView title, TextView detail) {
            this.icon = icon;
            this.title = title;
            this.detail = detail;
        }
    }

    public StatusCard statusCard(LinearLayout parent, int icon, String title, String detail) {
        return summaryCard(parent, icon, title, detail, 21, 17, 19);
    }

    public void versionCard(LinearLayout parent, String title, String version) {
        summaryCard(parent, R.drawable.ui_info, title, version, 19, 16, 17);
    }

    private StatusCard summaryCard(LinearLayout parent, int icon, String title, String detail,
                                   int titleSize, int horizontalPadding, int verticalPadding) {
        LinearLayout content = row();
        padding(content, horizontalPadding, verticalPadding);
        ImageView tile = iconTile(content, icon, 40);
        LinearLayout labels = column();
        TextView heading = text(title, titleSize, theme.text, true);
        TextView subtitle = text(detail, 14, theme.secondary, false);
        subtitle.setPadding(0, dp(5), 0, 0);
        labels.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        labels.addView(heading);
        labels.addView(subtitle);
        content.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        add(card(parent), content, 0);
        return new StatusCard(tile, heading, subtitle);
    }

    public void compatibilityCard(LinearLayout parent, String app, String version, String status) {
        LinearLayout content = row();
        padding(content, 17, 16);
        LinearLayout labels = column();
        labels.addView(text(app, 19, theme.text, true));
        TextView versionLabel = text(version, 15, theme.secondary, false);
        versionLabel.setPadding(0, dp(5), 0, 0);
        labels.addView(versionLabel);
        content.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView badge = text(status, 13, theme.accent, true);
        badge.setBackground(rounded(theme.selectedFill, 18, 0));
        padding(badge, 10, 6);
        content.addView(badge);
        add(card(parent), content, 0);
    }

    public ViewGroup chipGroup() {
        return new ChipFlow();
    }

    public Dialog showDialog(String title, View content) {
        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(true);

        LinearLayout panel = column();
        panel.setBackground(rounded(theme.sheet, 24, EDGE));
        padding(panel, 14, 12);
        LinearLayout header = row();
        header.setPaddingRelative(dp(5), 0, 0, 0);
        TextView heading = text(title, 21, theme.text, true);
        heading.setAccessibilityHeading(true);
        header.addView(heading, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button close = chip(context.getString(R.string.module_ui_close));
        markChip(close, false);
        close.setOnClickListener(view -> dialog.dismiss());
        header.addView(close, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));
        add(panel, header, 10);

        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        add(panel, scroll, 0);
        dialog.setContentView(panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setGravity(Gravity.CENTER);
        }
        dialog.show();
        if (window != null) {
            window.setLayout(Math.min(contentWidth() - dp(32), dp(440)), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return dialog;
    }

    public void chooseOption(String title, List<String> options, int selected, IntConsumer onChoose) {
        Dialog dialog = new Dialog(context);
        LinearLayout panel = column();
        panel.setBackground(rounded(theme.sheet, 25, 0));
        panel.setPadding(dp(14), dp(15), dp(14), dp(12));
        View handle = new View(context);
        handle.setBackground(rounded(theme.sheetHandle, 3, 0));
        LinearLayout.LayoutParams grip = new LinearLayout.LayoutParams(dp(39), dp(4));
        grip.gravity = Gravity.CENTER_HORIZONTAL;
        grip.bottomMargin = dp(13);
        panel.addView(handle, grip);
        TextView heading = text(title, 21, theme.text, true);
        heading.setAccessibilityHeading(true);
        padding(heading, 9, 6);
        add(panel, heading, 8);
        LinearLayout choices = column();
        choices.setBackground(rounded(GLASS, 16, 0xffffffff));
        for (int i = 0; i < options.size(); i++) {
            if (i != 0) divider(choices);
            RadioButton item = new RadioButton(context);
            item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            item.setText(options.get(i));
            item.setTextSize(16);
            item.setTextColor(theme.text);
            Drawable mark = item.getButtonDrawable().mutate();
            item.setButtonDrawable((Drawable) null);
            mark.setTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                    new int[]{theme.accent, theme.secondary}));
            item.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, mark, null);
            item.setChecked(i == selected);
            item.setMinHeight(dp(49));
            item.setBackground(ripple(0, 13, 0));
            padding(item, 12, 7);
            int option = i;
            item.setOnClickListener(view -> {
                dialog.dismiss();
                onChoose.accept(option);
            });
            add(choices, item, 0);
        }
        ScrollView list = new ScrollView(context);
        list.addView(choices);
        add(panel, list, 0);
        dialog.setContentView(panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        }
        dialog.show();
        if (window != null) {
            int width = contentWidth();
            int available = dp(Math.max(180, context.getResources().getConfiguration().screenHeightDp - 48));
            panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            window.setLayout(width, Math.min(available, panel.getMeasuredHeight()));
        }
    }

    private final class ChipFlow extends ViewGroup {
        ChipFlow() {
            super(ModuleUi.this.context);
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
