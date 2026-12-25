package io.icontint;

import de.robv.android.xposed.XSharedPreferences;
import java.lang.reflect.Method;

/**
 * Unified configuration reader for both system properties (`debug.icontint.*`)
 * and LSPosed XSharedPreferences (persisted across reboots by SettingsActivity).
 *
 * Styles:
 *   0 = dark         (iOS 18 Dark #1C1C1E)
 *   1 = glass_dark   (iOS 26 Dark Liquid Glass)
 *   2 = glass_clear  (iOS 26 Clear Liquid Glass)
 *   3 = glass_tinted (Colored Translucent Liquid Glass)
 *   4 = amoled       (Pure Black #000000)
 */
public final class Config {
    public static final String MODULE_PACKAGE = "io.icontint";
    public static final String PREF_NAME = "icontint_prefs";

    public static final String PROP_COLOR = "debug.icontint.color";
    public static final String PROP_BG = "debug.icontint.bg";
    public static final String PROP_ENABLED = "debug.icontint.enabled";
    public static final String PROP_AUTO_WALLPAPER = "debug.icontint.wallpaper";
    public static final String PROP_STYLE = "debug.icontint.style";
    public static final String PROP_ALPHA = "debug.icontint.alpha";
    public static final String PROP_RIM = "debug.icontint.rim";
    public static final String PROP_REV = "debug.icontint.rev";

    public static final String KEY_COLOR = "color";
    public static final String KEY_BG = "bg";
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

    private static volatile Method sSysPropGet;
    private static volatile boolean sSysPropResolved;
    private static volatile XSharedPreferences sPrefs;
    private static volatile android.content.Context sAppContext;

    public static void attachContext(android.content.Context ctx) {
        if (ctx != null) {
            sAppContext = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        }
    }

    private Config() {}

    public static int defaultOpacityForStyle(int style) {
        if (style == STYLE_GLASS_CLEAR) return 28;
        if (style == STYLE_GLASS_TINTED) return 48;
        if (style == STYLE_GLASS_DARK) return 58;
        return 100;
    }

    public static int defaultRimForStyle(int style) {
        if (style == STYLE_GLASS_CLEAR) return 95;
        if (style == STYLE_GLASS_DARK || style == STYLE_GLASS_TINTED) return 85;
        if (style == STYLE_DARK) return 35;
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

    public static int parseStyle(String raw, int fallback) {
        if (raw == null || raw.isEmpty()) return fallback;
        String s = raw.trim().toLowerCase();
        if ("0".equals(s) || "dark".equals(s) || "iphone".equals(s)) return STYLE_DARK;
        if ("1".equals(s) || "glass_dark".equals(s) || "dark_glass".equals(s)) return STYLE_GLASS_DARK;
        if ("2".equals(s) || "glass_clear".equals(s) || "clear".equals(s) || "glass".equals(s)) return STYLE_GLASS_CLEAR;
        if ("3".equals(s) || "glass_tinted".equals(s) || "tinted_glass".equals(s)) return STYLE_GLASS_TINTED;
        if ("4".equals(s) || "amoled".equals(s) || "black".equals(s)) return STYLE_AMOLED;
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
        public final boolean autoWallpaper;
        public final int tint;
        public final int bg;
        public final int style;
        public final int opacityPct;
        public final int rimPct;
        public final String signature;

        public Snapshot(boolean enabled, boolean autoWallpaper, int tint, int bg, int style,
                        int opacityPct, int rimPct, String rev) {
            this.enabled = enabled;
            this.autoWallpaper = autoWallpaper;
            this.tint = tint & 0xFFFFFF;
            this.bg = bg & 0xFFFFFF;
            this.style = style;
            this.opacityPct = opacityPct;
            this.rimPct = rimPct;
            this.signature = "v3|" + (enabled ? "1" : "0")
                    + "|" + (autoWallpaper ? "W" : "M")
                    + "|" + style
                    + "|" + opacityPct
                    + "|" + rimPct
                    + "|" + Tint.formatHex(this.tint)
                    + "|" + Tint.formatHex(this.bg)
                    + "|" + (rev == null ? "" : rev);
        }

        public Snapshot(boolean enabled, int tint, int bg, int style,
                        int opacityPct, int rimPct, String rev) {
            this(enabled, false, tint, bg, style, opacityPct, rimPct, rev);
        }

        public boolean isGlass() {
            return isGlassStyle(style);
        }
    }

    /** Reads the active tint configuration inside the hooked launcher process. */
    public static Snapshot readForHook() {
        XSharedPreferences prefs = getPrefs();
        boolean prefEnabled = true;
        boolean prefAutoWp = false;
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
                prefAutoWp = prefs.getBoolean(KEY_AUTO_WALLPAPER, false);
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

        boolean autoWp = prefAutoWp;
        String propAuto = getSystemProp(PROP_AUTO_WALLPAPER);
        if ("1".equals(propAuto) || "true".equalsIgnoreCase(propAuto) || "on".equalsIgnoreCase(propAuto)) {
            autoWp = true;
        } else if ("0".equals(propAuto) || "false".equalsIgnoreCase(propAuto) || "off".equalsIgnoreCase(propAuto)) {
            autoWp = false;
        }
        if ("auto".equalsIgnoreCase(propColor) || "wallpaper".equalsIgnoreCase(propColor)) {
            autoWp = true;
        } else if (Tint.parseHexColor(propColor, -1) >= 0) {
            // Explicit manual 6-digit hex in `debug.icontint.color` always takes priority
            autoWp = false;
        }

        int manualTint = Tint.parseHexColor(propColor, prefColor);
        int tint = autoWp ? WallpaperColorExtractor.resolveAccent(sAppContext, manualTint) : manualTint;
        int bg = Tint.parseHexColor(getSystemProp(PROP_BG), prefBg);
        int style = parseStyle(getSystemProp(PROP_STYLE), prefStyle);
        int fallbackAlpha = prefAlpha >= 10 ? prefAlpha : defaultOpacityForStyle(style);
        int fallbackRim = prefRim >= 0 ? prefRim : defaultRimForStyle(style);
        int alpha = parseIntClamped(getSystemProp(PROP_ALPHA), fallbackAlpha, 10, 100);
        int rim = parseIntClamped(getSystemProp(PROP_RIM), fallbackRim, 0, 100);

        String propRev = getSystemProp(PROP_REV);
        String rev = (propRev != null && !propRev.isEmpty()) ? propRev : prefRev;

        return new Snapshot(enabled, autoWp, tint, bg, style, alpha, rim, rev);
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
