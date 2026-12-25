package io.icontint;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RotateDrawable;
import android.os.Build;
import java.util.Locale;

/**
 * Shared Drawable tinting engine used both inside One UI Home (via Hook)
 * and inside SettingsActivity for accurate real-time icon previews.
 */
public final class IconTinter {
    public static final int DEFAULT_SIZE = 432;
    private static final int MIN_RENDER_SIZE = 192;
    private static final int SAMPLE_SIZE = 64;

    private IconTinter() {}

    /** Tag interface to prevent sequential double-tinting (e.g. getIcon -> semGetDrawableForIconTray). */
    public interface TintedMarker {}

    public static final class TintedAdaptiveIconDrawable extends AdaptiveIconDrawable implements TintedMarker {
        public TintedAdaptiveIconDrawable(Drawable bg, Drawable fg) {
            super(bg, fg);
        }
    }

    public static final class TintedBitmapDrawable extends BitmapDrawable implements TintedMarker {
        public TintedBitmapDrawable(Resources res, Bitmap bitmap) {
            super(res, bitmap);
        }
    }

    public static boolean isAlreadyTinted(Drawable d) {
        return d instanceof TintedMarker;
    }

    /** Checks recursively if a Drawable already contains a previously tinted child. */
    public static boolean containsTintedMarker(Drawable d) {
        return containsTintedMarker(d, 0);
    }

    private static boolean containsTintedMarker(Drawable d, int depth) {
        if (d == null || depth > 4) return false;
        if (d instanceof TintedMarker) return true;
        if (Build.VERSION.SDK_INT >= 23 && d instanceof DrawableWrapper) {
            return containsTintedMarker(((DrawableWrapper) d).getDrawable(), depth + 1);
        }
        if (Build.VERSION.SDK_INT >= 26 && d instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable aid = (AdaptiveIconDrawable) d;
            if (containsTintedMarker(aid.getForeground(), depth + 1)) return true;
            if (Build.VERSION.SDK_INT >= 33 && containsTintedMarker(aid.getMonochrome(), depth + 1)) return true;
        }
        if (d instanceof LayerDrawable) {
            LayerDrawable ld = (LayerDrawable) d;
            int n = ld.getNumberOfLayers();
            for (int i = 0; i < n; i++) {
                if (containsTintedMarker(ld.getDrawable(i), depth + 1)) return true;
            }
        }
        return false;
    }

    /**
     * Detects live/dynamic icons (ticking Clock hands, live Calendar, animated drawables)
     * so we tint them via GPU ColorFilter instead of freezing them into a static Bitmap.
     */
    public static boolean isDynamicDrawable(Drawable d) {
        return isDynamicDrawable(d, 0);
    }

    private static boolean isDynamicDrawable(Drawable d, int depth) {
        if (d == null || depth > 4) return false;
        if (d instanceof Animatable || d instanceof RotateDrawable) return true;

        String name = d.getClass().getName().toLowerCase(Locale.ROOT);
        if (name.contains("clock") || name.contains("calendar")
                || name.contains("liveicon") || name.contains("dynamicicon")) {
            return true;
        }

        if (Build.VERSION.SDK_INT >= 23 && d instanceof DrawableWrapper) {
            return isDynamicDrawable(((DrawableWrapper) d).getDrawable(), depth + 1);
        }
        if (d instanceof LayerDrawable) {
            LayerDrawable ld = (LayerDrawable) d;
            int n = ld.getNumberOfLayers();
            for (int i = 0; i < n; i++) {
                if (isDynamicDrawable(ld.getDrawable(i), depth + 1)) return true;
            }
        }
        return false;
    }

    /**
     * Tints any Drawable into iPhone-style dark background + colored glyph.
     * Never throws; returns original `src` on unexpected failures.
     */
    public static Drawable tint(Drawable src, int bgRgb, int tintRgb, int targetSize, StringBuilder modeOut) {
        if (src == null || src instanceof TintedMarker) return src;
        int bg = bgRgb & 0xFFFFFF;
        int tint = tintRgb & 0xFFFFFF;
        int size = targetSize > 0 ? targetSize : DEFAULT_SIZE;

        if (Build.VERSION.SDK_INT >= 26 && src instanceof AdaptiveIconDrawable) {
            return tintAdaptive((AdaptiveIconDrawable) src, bg, tint, size, modeOut);
        }

        if (containsTintedMarker(src)) return src;

        if (isDynamicDrawable(src)) {
            boolean invert = detectInvert(src, false);
            appendMode(modeOut, "live-drawable" + (invert ? ":inv" : ""));
            return LiveTintDrawable.luminance(src, bg, tint, invert);
        }

        int renderSize = chooseRegularSize(src, size);
        Bitmap bmp = render(src, renderSize);
        if (bmp == null) return src;

        int[] px = new int[renderSize * renderSize];
        bmp.getPixels(px, 0, renderSize, 0, 0, renderSize, renderSize);
        if (!Tint.hasVisiblePixels(px)) {
            bmp.recycle();
            return src;
        }

        Tint.apply(px, renderSize, renderSize, bg, tint, false);
        bmp.setPixels(px, 0, renderSize, 0, 0, renderSize, renderSize);
        appendMode(modeOut, "bitmap-" + renderSize);
        return new TintedBitmapDrawable(Resources.getSystem(), bmp);
    }

    private static Drawable tintAdaptive(AdaptiveIconDrawable icon, int bg, int tint,
                                         int size, StringBuilder modeOut) {
        Drawable darkBg = new ColorDrawable(0xFF000000 | bg);

        // If Samsung's semGetDrawableForIconTray wrapped our already-tinted foreground on top of
        // a light tray background, keep our tinted foreground untouched and just fix the background.
        Drawable existingFg = icon.getForeground();
        if (containsTintedMarker(existingFg)) {
            appendMode(modeOut, "adaptive-rebg");
            return new TintedAdaptiveIconDrawable(darkBg, existingFg);
        }

        // 1. Prefer monochrome layer on Android 13+ (API 33+)
        if (Build.VERSION.SDK_INT >= 33) {
            Drawable mono = icon.getMonochrome();
            if (mono != null) {
                if (isDynamicDrawable(mono)) {
                    appendMode(modeOut, "adaptive-mono-live");
                    return new TintedAdaptiveIconDrawable(darkBg, LiveTintDrawable.monochrome(mono, tint));
                }
                Bitmap fgBmp = render(mono, size);
                if (fgBmp != null) {
                    int[] px = new int[size * size];
                    fgBmp.getPixels(px, 0, size, 0, 0, size, size);
                    if (Tint.hasVisiblePixels(px)) {
                        if (Tint.isFullBleedOpaque(px, size, size, true)) {
                            // Guard against malformed opaque monochrome layers
                            Tint.apply(px, size, size, bg, tint, true);
                            fgBmp.setPixels(px, 0, size, 0, 0, size, size);
                            appendMode(modeOut, "adaptive-mono-luma");
                        } else {
                            new Canvas(fgBmp).drawColor(0xFF000000 | tint, PorterDuff.Mode.SRC_IN);
                            appendMode(modeOut, "adaptive-mono");
                        }
                        return new TintedAdaptiveIconDrawable(darkBg,
                                new TintedBitmapDrawable(Resources.getSystem(), fgBmp));
                    }
                    fgBmp.recycle();
                }
            }
        }

        // 2. Otherwise recolor foreground by luminance
        if (existingFg != null) {
            if (isDynamicDrawable(existingFg) || isDynamicDrawable(icon)) {
                boolean invert = detectInvert(existingFg, true);
                appendMode(modeOut, "adaptive-fg-live" + (invert ? ":inv" : ""));
                return new TintedAdaptiveIconDrawable(darkBg,
                        LiveTintDrawable.luminance(existingFg, bg, tint, invert));
            }
            Bitmap fgBmp = render(existingFg, size);
            if (fgBmp != null) {
                int[] px = new int[size * size];
                fgBmp.getPixels(px, 0, size, 0, 0, size, size);
                if (Tint.hasVisiblePixels(px)) {
                    Tint.apply(px, size, size, bg, tint, true);
                    fgBmp.setPixels(px, 0, size, 0, 0, size, size);
                    appendMode(modeOut, "adaptive-fg");
                    return new TintedAdaptiveIconDrawable(darkBg,
                            new TintedBitmapDrawable(Resources.getSystem(), fgBmp));
                }
                fgBmp.recycle();
            }
        }

        // 3. Fallback if foreground was null or completely transparent: recolor background/full icon
        Drawable fallbackSrc = icon.getBackground() != null ? icon.getBackground() : icon;
        Bitmap bgBmp = render(fallbackSrc, size);
        if (bgBmp == null) return icon;
        int[] px = new int[size * size];
        bgBmp.getPixels(px, 0, size, 0, 0, size, size);
        if (!Tint.hasVisiblePixels(px)) {
            bgBmp.recycle();
            return icon;
        }
        Tint.apply(px, size, size, bg, tint, true);
        bgBmp.setPixels(px, 0, size, 0, 0, size, size);
        appendMode(modeOut, "adaptive-fallback");
        return new TintedAdaptiveIconDrawable(darkBg,
                new TintedBitmapDrawable(Resources.getSystem(), bgBmp));
    }

    private static boolean detectInvert(Drawable d, boolean adaptiveLayer) {
        Bitmap sample = render(d, SAMPLE_SIZE);
        if (sample == null) return false;
        try {
            int[] px = new int[SAMPLE_SIZE * SAMPLE_SIZE];
            sample.getPixels(px, 0, SAMPLE_SIZE, 0, 0, SAMPLE_SIZE, SAMPLE_SIZE);
            return Tint.shouldInvert(px, SAMPLE_SIZE, SAMPLE_SIZE, adaptiveLayer);
        } finally {
            sample.recycle();
        }
    }

    private static int chooseRegularSize(Drawable d, int maxSize) {
        int iw = d.getIntrinsicWidth();
        int ih = d.getIntrinsicHeight();
        int natural = Math.max(iw, ih);
        if (natural <= 0) return maxSize;
        if (natural < MIN_RENDER_SIZE) return MIN_RENDER_SIZE;
        return Math.min(natural, maxSize);
    }

    /**
     * Thread-safe, HARDWARE-bitmap-safe rendering into a mutable ARGB_8888 Bitmap.
     */
    static Bitmap render(Drawable d, int size) {
        if (d == null || size <= 0) return null;

        // Avoid IllegalStateException when drawing a HARDWARE-backed BitmapDrawable on a software Canvas.
        if (d instanceof BitmapDrawable) {
            Bitmap srcBmp = ((BitmapDrawable) d).getBitmap();
            if (srcBmp != null && srcBmp.getConfig() != null && "HARDWARE".equals(srcBmp.getConfig().name())) {
                Bitmap sw = srcBmp.copy(Bitmap.Config.ARGB_8888, false);
                if (sw != null) {
                    try {
                        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                        Canvas c = new Canvas(out);
                        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                        c.drawBitmap(sw, null, new Rect(0, 0, size, size), p);
                        return out;
                    } finally {
                        sw.recycle();
                    }
                }
            }
        }

        // Clone via ConstantState when possible so we don't mutate bounds of a Drawable
        // concurrently drawn on another thread (e.g. folder preview vs home grid).
        Drawable target = d;
        boolean cloned = false;
        try {
            Drawable.ConstantState cs = d.getConstantState();
            if (cs != null) {
                Drawable copy = cs.newDrawable();
                if (copy != null) {
                    target = copy;
                    cloned = true;
                }
            }
        } catch (Throwable ignored) {
        }

        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Rect oldBounds = cloned ? null : new Rect(target.getBounds());
        try {
            target.setBounds(0, 0, size, size);
            target.draw(canvas);
        } finally {
            if (!cloned && oldBounds != null) {
                target.setBounds(oldBounds);
            }
        }
        return out;
    }

    private static void appendMode(StringBuilder sb, String text) {
        if (sb != null) {
            sb.setLength(0);
            sb.append(text);
        }
    }
}
