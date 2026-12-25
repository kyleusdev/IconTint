package io.icontint;

import android.content.Context;
import de.robv.android.xposed.XSharedPreferences;
import java.lang.reflect.Method;

/**
 * Unified configuration reader for both system properties (`debug.icontint.*`)
 * and LSPosed XSharedPreferences (persisted across reboots by SettingsActivity).
 *
 * Background styles (`debug.icontint.style`):
 *   0 = dark         (Solid custom background, default #1C1C1E)
 *   1 = glass_dark   (iOS 26 Dark Liquid Glass — tinted with custom bg color)
 *   2 = glass_clear  (iOS 26 Clear Liquid Glass — crystal translucent)
 *   3 = glass_tinted (Colored Translucent Liquid Glass)
 *   4 = amoled       (Pure Black #000000)
 *
 * Glyph color modes (`debug.icontint.mode`):
 *   0 = tinted       (Monochrome/tinted in chosen color)
 *   1 = wallpaper    (Auto Material You color from live wallpaper)
 *   2 = original     (Native app brand colors on dark/custom/glass background, like iOS Dark)
 */
public final class Config {
    public static final String MODULE_PACKAGE = "io.icontint";
    public static final String PREF_NAME = "icontint_prefs";

    public static final String PROP_COLOR = "debug.icontint.color";
    public static final String PROP_BG = "debug.icontint.bg";
    public static final String PROP_ENABLED = "debug.icontint.enabled";
    public static final String PROP_MODE = "debug.icontint.mode";
    public static final String PROP_AUTO_WALLPAPER = "debug.icontint.wallpaper";
    public static final String PROP_STYLE = "debug.icontint.style";
    public static final String PROP_ALPHA = "debug.icontint.alpha";
    public static final String PROP_RIM = "debug.icontint.rim";
    public static final String PROP_REV = "debug.icontint.rev";

    public static final String KEY_COLOR = "color";
    public static final String KEY_BG = "bg";
    public static final String KEY_COLOR_MODE = "color_mode";
    public static final String KEY_AUTO_WALLPAPER = "auto_wallpaper";
    public static final String KEY_STYLE = "style";
    public static final String KEY_ALPHA = "alpha";
    public static final String KEY_RIM = "rim";
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_REV = "rev";

    public static final int DEFAULT_TINT = 0x0A84FF;
    public static final int DEFAULT_BG = 0x1C1C1E;

    public static final int STYLE_DARK = 0;
    public static final int STYLE_GLASS_DARK = 1;
    public static final int STYLE_GLASS_CLEAR = 2;
    public static final int STYLE_GLASS_TINTED = 3;
    public static final int STYLE_AMOLED = 4;

    public static final int COLOR_MODE_TINTED = 0;
    public static final int COLOR_MODE_WALLPAPER = 1;
    public static final int COLOR_MODE_ORIGINAL = 2;

    private static volatile Method sSysPropGet;
    private static volatile boolean sSysPropResolved;
    private static volatile XSharedPreferences sPrefs;
    private static volatile Context sAppContext;

    private Config() {}

    public static void attachContext(Context ctx) {
        if (ctx != null) {
            sAppContext = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        }
    }

    public static int defaultOpacityForStyle(int style) {
        if (style == STYLE_GLASS_CLEAR) return 26;
        if (style == STYLE_GLASS_TINTED) return 46;
        if (style == STYLE_GLASS_DARK) return 54;
        return 100;
    }

    public static int defaultRimForStyle(int style) {
        if (style == STYLE_GLASS_CLEAR) return 96;
        if (style == STYLE_GLASS_DARK || style == STYLE_GLASS_TINTED) return 86;
        if (style == STYLE_DARK) return 28;
        return 0;
    }

    public static boolean isGlassStyle(int style) {
        return style == STYLE_GLASS_DARK
                || style == STYLE_GLASS_CLEAR
                || style == STYLE_GLASS_TINTED;
    }

    public static String styleToName(int style) {
        switch (style) {
            case STYLE_GLASS_DARK: return "glass_dark";
            case STYLE_GLASS_CLEAR: return "glass_clear";
            case STYLE_GLASS_TINTED: return "glass_tinted";
            case STYLE_AMOLED: return "amoled";
            default: return "dark";
        }
    }

    public static String colorModeToName(int mode) {
        switch (mode) {
            case COLOR_MODE_WALLPAPER: return "wallpaper";
            case COLOR_MODE_ORIGINAL: return "original";
            default: return "tinted";
        }
    }

    public static int parseStyle(String raw, int fallback) {
        if (raw == null || raw.isEmpty()) return fallback;
        String s = raw.trim().toLowerCase();
        if ("0".equals(s) || "dark".equals(s) || "solid".equals(s) || "iphone".equals(s)) return STYLE_DARK;
        if ("1".equals(s) || "glass_dark".equals(s) || "dark_glass".equals(s)) return STYLE_GLASS_DARK;
        if ("2".equals(s) || "glass_clear".equals(s) || "clear".equals(s) || "glass".equals(s)) return STYLE_GLASS_CLEAR;
        if ("3".equals(s) || "glass_tinted".equals(s) || "tinted_glass".equals(s)) return STYLE_GLASS_TINTED;
        if ("4".equals(s) || "amoled".equals(s) || "black".equals(s)) return STYLE_AMOLED;
        return fallback;
    }

    public static int parseColorMode(String raw, int fallback) {
        if (raw == null || raw.isEmpty()) return fallback;
        String s = raw.trim().toLowerCase();
        if ("0".equals(s) || "tinted".equals(s) || "tint".equals(s)) return COLOR_MODE_TINTED;
        if ("1".equals(s) || "wallpaper".equals(s) || "auto".equals(s) || "monet".equals(s)) return COLOR_MODE_WALLPAPER;
        if ("2".equals(s) || "original".equals(s) || "color".equals(s) || "colorful".equals(s)) return COLOR_MODE_ORIGINAL;
        return fallback;
    }

    public static int parseIntClamped(String raw, int fallback, int min, int max) {
        if (raw == null || raw.isEmpty()) return fallback;
        try {
            int v = Integer.parseInt(raw.trim());
            return v < min ? min : (v > max ? max : v);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    public static final class Snapshot {
        public final boolean enabled;
        public final int colorMode;
        public final boolean autoWallpaper;
        public final int tint;
        public final int bg;
        public final int style;
        public final int opacityPct;
        public final int rimPct;
        public final String signature;

        public Snapshot(boolean enabled, int colorMode, int tint, int bg, int style,
                        int opacityPct, int rimPct, String rev) {
            this.enabled = enabled;
            this.colorMode = colorMode;
            this.autoWallpaper = (colorMode == COLOR_MODE_WALLPAPER);
            this.tint = tint & 0xFFFFFF;
            this.bg = bg & 0xFFFFFF;
            this.style = style;
            this.opacityPct = opacityPct;
            this.rimPct = rimPct;
            this.signature = "v11|" + (enabled ? "1" : "0")
                    + "|" + colorMode
                    + "|" + style
                    + "|" + opacityPct
                    + "|" + rimPct
                    + "|" + Tint.formatHex(this.tint)
                    + "|" + Tint.formatHex(this.bg)
                    + "|" + (rev == null ? "" : rev);
        }

        public Snapshot(boolean enabled, boolean autoWallpaper, int tint, int bg, int style,
                        int opacityPct, int rimPct, String rev) {
            this(enabled, autoWallpaper ? COLOR_MODE_WALLPAPER : COLOR_MODE_TINTED,
                    tint, bg, style, opacityPct, rimPct, rev);
        }

        public boolean isGlass() {
            return isGlassStyle(style);
        }

        public boolean isOriginalColors() {
            return colorMode == COLOR_MODE_ORIGINAL;
        }
    }

    /** Reads the active tint configuration inside the hooked launcher process. */
    public static Snapshot readForHook() {
        XSharedPreferences prefs = getPrefs();
        boolean prefEnabled = true;
        int prefColorMode = COLOR_MODE_TINTED;
        int prefColor = DEFAULT_TINT;
        int prefBg = DEFAULT_BG;
        int prefStyle = STYLE_DARK;
        int prefAlpha = -1;
        int prefRim = -1;
        String prefRev = "";

        if (prefs != null) {
            try {
                if (prefs.hasFileChanged()) {
                    prefs.reload();
                }
                prefEnabled = prefs.getBoolean(KEY_ENABLED, true);
                boolean legacyAuto = prefs.getBoolean(KEY_AUTO_WALLPAPER, false);
                prefColorMode = prefs.getInt(KEY_COLOR_MODE,
                        legacyAuto ? COLOR_MODE_WALLPAPER : COLOR_MODE_TINTED);
                prefColor = Tint.parseHexColor(prefs.getString(KEY_COLOR, null), DEFAULT_TINT);
                prefBg = Tint.parseHexColor(prefs.getString(KEY_BG, null), DEFAULT_BG);
                prefStyle = prefs.getInt(KEY_STYLE, STYLE_DARK);
                prefAlpha = prefs.getInt(KEY_ALPHA, -1);
                prefRim = prefs.getInt(KEY_RIM, -1);
                prefRev = String.valueOf(prefs.getLong(KEY_REV, 0L));
            } catch (Throwable ignored) {
            }
        }

        String propEnabled = getSystemProp(PROP_ENABLED);
        boolean enabled = prefEnabled;
        if ("0".equals(propEnabled) || "false".equalsIgnoreCase(propEnabled) || "off".equalsIgnoreCase(propEnabled)) {
            enabled = false;
        } else if ("1".equals(propEnabled) || "true".equalsIgnoreCase(propEnabled) || "on".equalsIgnoreCase(propEnabled)) {
            enabled = true;
        }

        String propColor = getSystemProp(PROP_COLOR);
        if ("off".equalsIgnoreCase(propColor) || "none".equalsIgnoreCase(propColor)) {
            enabled = false;
        }

        int colorMode = parseColorMode(getSystemProp(PROP_MODE), prefColorMode);
        String propAuto = getSystemProp(PROP_AUTO_WALLPAPER);
        if ("1".equals(propAuto) || "true".equalsIgnoreCase(propAuto)) {
            colorMode = COLOR_MODE_WALLPAPER;
        }
        if ("auto".equalsIgnoreCase(propColor) || "wallpaper".equalsIgnoreCase(propColor)) {
            colorMode = COLOR_MODE_WALLPAPER;
        } else if ("original".equalsIgnoreCase(propColor) || "colorful".equalsIgnoreCase(propColor)) {
            colorMode = COLOR_MODE_ORIGINAL;
        } else if (Tint.parseHexColor(propColor, -1) >= 0 && getSystemProp(PROP_MODE).isEmpty()) {
            // Explicit manual 6-digit hex in debug.icontint.color activates tinted mode
            colorMode = COLOR_MODE_TINTED;
        }

        int manualTint = Tint.parseHexColor(propColor, prefColor);
        int tint = (colorMode == COLOR_MODE_WALLPAPER)
                ? WallpaperColorExtractor.resolveAccent(sAppContext, manualTint)
                : manualTint;

        int bg = Tint.parseHexColor(getSystemProp(PROP_BG), prefBg);
        int style = parseStyle(getSystemProp(PROP_STYLE), prefStyle);
        int fallbackAlpha = prefAlpha >= 10 ? prefAlpha : defaultOpacityForStyle(style);
        int fallbackRim = prefRim >= 0 ? prefRim : defaultRimForStyle(style);
        int alpha = parseIntClamped(getSystemProp(PROP_ALPHA), fallbackAlpha, 10, 100);
        int rim = parseIntClamped(getSystemProp(PROP_RIM), fallbackRim, 0, 100);

        String propRev = getSystemProp(PROP_REV);
        String rev = (propRev != null && !propRev.isEmpty()) ? propRev : prefRev;

        return new Snapshot(enabled, colorMode, tint, bg, style, alpha, rim, rev);
    }

    /** Reads a system property via reflection without crashing on hidden-API or missing classes. */
    public static String getSystemProp(String key) {
        try {
            if (!sSysPropResolved) {
                sSysPropResolved = true;
                Class<?> sp = Class.forName("android.os.SystemProperties");
                sSysPropGet = sp.getMethod("get", String.class);
            }
            if (sSysPropGet != null) {
                Object v = sSysPropGet.invoke(null, key);
                return v instanceof String ? ((String) v).trim() : "";
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static XSharedPreferences getPrefs() {
        XSharedPreferences p = sPrefs;
        if (p != null) return p;
        synchronized (Config.class) {
            if (sPrefs == null) {
                try {
                    XSharedPreferences created = new XSharedPreferences(MODULE_PACKAGE, PREF_NAME);
                    created.makeWorldReadable();
                    created.reload();
                    sPrefs = created;
                } catch (Throwable ignored) {
                }
            }
            return sPrefs;
        }
    }
}
