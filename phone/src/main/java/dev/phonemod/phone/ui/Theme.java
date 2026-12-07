package dev.phonemod.phone.ui;

import dev.phonemod.phone.data.Settings;

/** Colours for the current light/dark setting. */
public final class Theme {
    public static final int BLUE = 0xFF0A84FF;
    public static final int GREEN = 0xFF30D158;
    public static final int RED = 0xFFFF3B30;
    public static final int ORANGE = 0xFFFF9F0A;
    public static final int GREY_BUBBLE_LIGHT = 0xFFE9E9EB;
    public static final int GREY_BUBBLE_DARK = 0xFF26252A;

    private Theme() {}

    public static boolean dark() { return Settings.get().darkMode; }

    public static int bg() { return dark() ? 0xFF000000 : 0xFFFFFFFF; }
    public static int bg2() { return dark() ? 0xFF1C1C1E : 0xFFF2F2F7; }
    public static int card() { return dark() ? 0xFF1C1C1E : 0xFFFFFFFF; }
    public static int text() { return dark() ? 0xFFFFFFFF : 0xFF000000; }
    public static int sub() { return dark() ? 0xFF8E8E93 : 0xFF8A8A8E; }
    public static int line() { return dark() ? 0xFF38383A : 0xFFD8D8DC; }
    public static int field() { return dark() ? 0xFF1C1C1E : 0xFFEEEEF0; }
    public static int bubbleOther() { return dark() ? GREY_BUBBLE_DARK : GREY_BUBBLE_LIGHT; }
    public static int bubbleOtherText() { return text(); }
}
