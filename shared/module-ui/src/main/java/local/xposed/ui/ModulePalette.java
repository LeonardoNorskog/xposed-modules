package local.xposed.ui;

import android.graphics.Color;

final class ModulePalette {
    final int text, secondary, accent, switchOn, switchOff, selectedFill;
    final int sheet, sheetHandle, pageStart, pageMiddle, pageEnd;
    final int statusBar, navigationBar, tabSurface, tabIndicator;
    final int divider, ripple, shadow;

    private ModulePalette(int text, int secondary, int accent, int switchOn, int switchOff,
                          int selectedFill, int sheet, int sheetHandle, int pageStart, int pageMiddle,
                          int pageEnd, int statusBar, int navigationBar, int tabSurface,
                          int tabIndicator, int divider, int ripple, int shadow) {
        this.text = text;
        this.secondary = secondary;
        this.accent = accent;
        this.switchOn = switchOn;
        this.switchOff = switchOff;
        this.selectedFill = selectedFill;
        this.sheet = sheet;
        this.sheetHandle = sheetHandle;
        this.pageStart = pageStart;
        this.pageMiddle = pageMiddle;
        this.pageEnd = pageEnd;
        this.statusBar = statusBar;
        this.navigationBar = navigationBar;
        this.tabSurface = tabSurface;
        this.tabIndicator = tabIndicator;
        this.divider = divider;
        this.ripple = ripple;
        this.shadow = shadow;
    }

    private static final int WARM_ORANGE = 0xffa3390b;

    static ModulePalette fromAccent(int color) {
        color = alpha(color, 0xff);
        if (color == WARM_ORANGE) {
            return new ModulePalette(
                    0xff231a17, 0xff67524b, color, 0xffc04b05, 0xffad9e98, 0xffffddc4,
                    0xfffff4ee, 0xffc2aaa1, 0xfffcf4ef, 0xfffce9e2, 0xfff9dcd3,
                    0xfffcf1ea, 0xfff9dbcf, 0xc8fff7f2, 0xdefed9bf,
                    0x20675148, 0x20903b18, 0xff7c2f13);
        }
        int accent = color;
        while (Color.luminance(accent) > 0.16f) {
            accent = mix(accent, Color.BLACK, 0.12f);
        }
        int secondary = mix(0xff565254, accent, 0.24f);
        return new ModulePalette(
                mix(0xff211c20, accent, 0.17f), secondary, accent, accent,
                mix(0xffa8a3a3, accent, 0.10f), tint(color, 0.18f),
                tint(color, 0.05f), mix(0xffc4bec0, accent, 0.16f),
                tint(color, 0.045f), tint(color, 0.09f), tint(color, 0.15f),
                tint(color, 0.06f), tint(color, 0.15f),
                alpha(tint(color, 0.035f), 0xc8), alpha(tint(color, 0.21f), 0xde),
                alpha(secondary, 0x20), alpha(accent, 0x20), mix(accent, Color.BLACK, 0.25f));
    }

    private static int tint(int color, float amount) {
        return mix(Color.WHITE, color, amount);
    }

    static int alpha(int color, int opacity) {
        return (color & 0x00ffffff) | (opacity << 24);
    }

    private static int mix(int from, int to, float amount) {
        return Color.rgb(
                channel(Color.red(from), Color.red(to), amount),
                channel(Color.green(from), Color.green(to), amount),
                channel(Color.blue(from), Color.blue(to), amount));
    }

    private static int channel(int from, int to, float amount) {
        return Math.round(from + (to - from) * amount);
    }
}
