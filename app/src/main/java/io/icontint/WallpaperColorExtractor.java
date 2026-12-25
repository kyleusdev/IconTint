package io.icontint;

import android.app.WallpaperManager;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/**
 * Extracts Material You / dynamic accent colors directly from the live system wallpaper
 * with zero extra storage permissions required (uses WallpaperManager.getWallpaperColors
 * on Android 8.1+ and falls back to Android 12+ system_accent1_200 Monet palette).
 */
public final class WallpaperColorExtractor {
    private static final int FLAG_SYSTEM = 1; // WallpaperManager.FLAG_SYSTEM

    private static volatile int sCachedWallpaperAccent = -1;
    private static volatile boolean sListenerRegistered;

    private WallpaperColorExtractor() {}

    public interface OnAccentChangedListener {
        void onWallpaperAccentChanged(int newAccentRgb);
    }

    /** Returns the cached or freshly extracted dynamic wallpaper accent (24-bit RGB). */
    public static int resolveAccent(Context ctx, int fallbackRgb) {
        if (ctx != null) {
            int live = extractFromWallpaperManager(ctx);
            if (live >= 0) {
                sCachedWallpaperAccent = live;
                return live;
            }
        }
        if (sCachedWallpaperAccent >= 0) {
            return sCachedWallpaperAccent;
        }
        int monet = extractSystemMaterialYouAccent();
        if (monet >= 0) {
            return monet;
        }
        return fallbackRgb & 0xFFFFFF;
    }

    /**
     * Returns up to 3 candidate accent colors extracted from the current wallpaper +
     * system Material You palette for display as live swatches in SettingsActivity.
     */
    public static int[] extractPaletteSwatches(Context ctx) {
        List<Integer> out = new ArrayList<Integer>(4);
        if (ctx != null) {
            try {
                WallpaperManager wm = WallpaperManager.getInstance(ctx);
                Method m = WallpaperManager.class.getMethod("getWallpaperColors", int.class);
                Object wc = m.invoke(wm, FLAG_SYSTEM);
                if (wc != null) {
                    int[] raw = readThreeColors(wc);
                    for (int c : raw) {
                        if (c >= 0) {
                            addUnique(out, normalizeForDarkIcon(c));
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        int monet = extractSystemMaterialYouAccent();
        if (monet >= 0) {
            addUnique(out, monet);
        }
        int[] res = new int[out.size()];
        for (int i = 0; i < out.size(); i++) res[i] = out.get(i);
        return res;
    }

    /**
     * Registers a live WallpaperManager.OnColorsChangedListener inside One UI Home so
     * icon tint updates automatically whenever the user changes their wallpaper.
     */
    public static void registerLiveListener(Context ctx, final OnAccentChangedListener callback) {
        if (ctx == null || sListenerRegistered) return;
        sListenerRegistered = true;

        // Prime cache immediately
        resolveAccent(ctx, Config.DEFAULT_TINT);

        try {
            WallpaperManager wm = WallpaperManager.getInstance(ctx);
            Class<?> listenerCls = Class.forName("android.app.WallpaperManager$OnColorsChangedListener");
            Class<?> colorsCls = Class.forName("android.app.WallpaperColors");
            Method addMethod = WallpaperManager.class.getMethod(
                    "addOnColorsChangedListener", listenerCls, Handler.class);

            Object proxy = Proxy.newProxyInstance(
                    listenerCls.getClassLoader(),
                    new Class<?>[] { listenerCls },
                    new InvocationHandler() {
                        @Override
                        public Object invoke(Object p, Method method, Object[] args) {
                            if ("onColorsChanged".equals(method.getName()) && args != null && args.length >= 2) {
                                int which = args[1] instanceof Integer ? (Integer) args[1] : FLAG_SYSTEM;
                                if ((which & FLAG_SYSTEM) == 0) return null;
                                Object wc = args[0];
                                if (wc != null && colorsCls.isInstance(wc)) {
                                    int accent = pickBestFromWallpaperColors(wc);
                                    if (accent >= 0 && accent != sCachedWallpaperAccent) {
                                        sCachedWallpaperAccent = accent;
                                        if (callback != null) {
                                            callback.onWallpaperAccentChanged(accent);
                                        }
                                    }
                                }
                            }
                            return null;
                        }
                    });

            addMethod.invoke(wm, proxy, new Handler(Looper.getMainLooper()));
        } catch (Throwable ignored) {
        }
    }

    /** Reads Android 12+ system Material You Monet accent (`system_accent1_200`). */
    public static int extractSystemMaterialYouAccent() {
        try {
            Resources sys = Resources.getSystem();
            int id = sys.getIdentifier("system_accent1_200", "color", "android");
            if (id == 0) {
                id = sys.getIdentifier("system_accent1_300", "color", "android");
            }
            if (id != 0) {
                @SuppressWarnings("deprecation")
                int c = sys.getColor(id);
                return c & 0xFFFFFF;
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    private static int extractFromWallpaperManager(Context ctx) {
        try {
            WallpaperManager wm = WallpaperManager.getInstance(ctx);
            Method m = WallpaperManager.class.getMethod("getWallpaperColors", int.class);
            Object wc = m.invoke(wm, FLAG_SYSTEM);
            if (wc != null) {
                return pickBestFromWallpaperColors(wc);
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    private static int pickBestFromWallpaperColors(Object wc) {
        int[] raw = readThreeColors(wc);
        int best = -1;
        float bestScore = -1f;
        float[] hsv = new float[3];

        for (int i = 0; i < raw.length; i++) {
            int c = raw[i];
            if (c < 0) continue;
            Color.colorToHSV(0xFF000000 | c, hsv);
            // Prefer vibrant chromatic tones while giving primary color a natural weight boost.
            float weight = (i == 0) ? 1.15f : (i == 1 ? 1.0f : 0.90f);
            float chroma = hsv[1] * Math.max(0.25f, hsv[2]);
            float score = (0.15f + chroma) * weight;
            if (score > bestScore) {
                bestScore = score;
                best = c;
            }
        }
        return best >= 0 ? normalizeForDarkIcon(best) : -1;
    }

    private static int[] readThreeColors(Object wc) {
        int[] out = new int[] { -1, -1, -1 };
        String[] names = new String[] { "getPrimaryColor", "getSecondaryColor", "getTertiaryColor" };
        for (int i = 0; i < names.length; i++) {
            try {
                Object colorObj = wc.getClass().getMethod(names[i]).invoke(wc);
                if (colorObj != null) {
                    int argb = (Integer) colorObj.getClass().getMethod("toArgb").invoke(colorObj);
                    out[i] = argb & 0xFFFFFF;
                }
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    /**
     * Lifts a raw wallpaper swatch into a clean, Material-You-like luminous accent
     * guaranteed to read crisply on #1C1C1E and Liquid Glass backgrounds.
     */
    public static int normalizeForDarkIcon(int rgb) {
        float[] hsv = new float[3];
        Color.colorToHSV(0xFF000000 | (rgb & 0xFFFFFF), hsv);
        float h = hsv[0];
        float s = hsv[1];

        if (s < 0.11f) {
            // Truly monochrome/neutral wallpaper -> crisp frosted silver-white
            return Color.HSVToColor(new float[] { h, Math.min(s, 0.06f), 0.94f }) & 0xFFFFFF;
        }
        // Chromatic wallpaper -> Monet accent1_200/300 sweet spot (vibrant yet refined)
        float targetS = Math.max(0.42f, Math.min(0.78f, s * 0.95f));
        float targetV = 0.98f;
        return Color.HSVToColor(new float[] { h, targetS, targetV }) & 0xFFFFFF;
    }

    private static void addUnique(List<Integer> list, int rgb) {
        for (int existing : list) {
            int dr = Math.abs(((existing >> 16) & 255) - ((rgb >> 16) & 255));
            int dg = Math.abs(((existing >> 8) & 255) - ((rgb >> 8) & 255));
            int db = Math.abs((existing & 255) - (rgb & 255));
            if (dr + dg + db < 28) return;
        }
        list.add(rgb);
    }
}
