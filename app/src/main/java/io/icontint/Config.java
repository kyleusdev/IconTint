package io.icontint;

import de.robv.android.xposed.XSharedPreferences;
import java.lang.reflect.Method;

/**
 * Unified configuration reader for both system properties (debug.icontint.*)
 * and LSPosed XSharedPreferences (persisted across reboots by the Settings UI).
 *
 * Precedence:
 *   1. Live system property (`debug.icontint.color` / `debug.icontint.bg` / `debug.icontint.enabled`)
 *   2. LSPosed XSharedPreferences saved by SettingsActivity
 *   3. Built-in defaults: tint = 0A84FF, bg = 1C1C1E, enabled = true
 */
public final class Config {
    public static final String MODULE_PACKAGE = "io.icontint";
    public static final String PREF_NAME = "icontint_prefs";

    public static final String PROP_COLOR = "debug.icontint.color";
    public static final String PROP_BG = "debug.icontint.bg";
    public static final String PROP_ENABLED = "debug.icontint.enabled";
    public static final String PROP_REV = "debug.icontint.rev";

    public static final String KEY_COLOR = "color";
    public static final String KEY_BG = "bg";
    public static final String KEY_BG_MODE = "bg_mode";
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_REV = "rev";

    public static final int DEFAULT_TINT = 0x0A84FF;
    public static final int DEFAULT_BG = 0x1C1C1E;

    public static final int BG_MODE_IPHONE = 0; // #1C1C1E
    public static final int BG_MODE_AMOLED = 1; // #000000
    public static final int BG_MODE_TINTED = 2; // subtle dark tinted bg

    private static volatile Method sSysPropGet;
    private static volatile boolean sSysPropResolved;
    private static volatile XSharedPreferences sPrefs;

    private Config() {}

    public static final class Snapshot {
        public final boolean enabled;
        public final int tint;
        public final int bg;
        public final String signature;

        Snapshot(boolean enabled, int tint, int bg, String rev) {
            this.enabled = enabled;
            this.tint = tint & 0xFFFFFF;
            this.bg = bg & 0xFFFFFF;
            this.signature = "v2|" + (enabled ? "1" : "0")
                    + "|" + Tint.formatHex(this.tint)
                    + "|" + Tint.formatHex(this.bg)
                    + "|" + (rev == null ? "" : rev);
        }
    }

    /** Reads the active tint configuration inside the hooked launcher process. */
    public static Snapshot readForHook() {
        XSharedPreferences prefs = getPrefs();
        boolean prefEnabled = true;
        int prefColor = DEFAULT_TINT;
        int prefBg = DEFAULT_BG;
        String prefRev = "";

        if (prefs != null) {
            try {
                if (prefs.hasFileChanged()) {
                    prefs.reload();
                }
                prefEnabled = prefs.getBoolean(KEY_ENABLED, true);
                prefColor = Tint.parseHexColor(prefs.getString(KEY_COLOR, null), DEFAULT_TINT);
                prefBg = Tint.parseHexColor(prefs.getString(KEY_BG, null), DEFAULT_BG);
                prefRev = String.valueOf(prefs.getLong(KEY_REV, 0L));
            } catch (Throwable ignored) {
            }
        }

        // System properties take priority when explicitly set (including via `su -c setprop`)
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
        int tint = Tint.parseHexColor(propColor, prefColor);
        int bg = Tint.parseHexColor(getSystemProp(PROP_BG), prefBg);
        String propRev = getSystemProp(PROP_REV);
        String rev = (propRev != null && !propRev.isEmpty()) ? propRev : prefRev;

        return new Snapshot(enabled, tint, bg, rev);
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
