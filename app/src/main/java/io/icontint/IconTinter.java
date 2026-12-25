package io.icontint;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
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

    /** Full config-aware tint entrypoint supporting both Dark and Liquid Glass styles. */
    public static Drawable tint(Drawable src, Config.Snapshot cfg, int targetSize, StringBuilder modeOut) {
        if (src == null || cfg == null || src instanceof TintedMarker) return src;
        int size = targetSize > 0 ? targetSize : DEFAULT_SIZE;
        int glyphTint = (cfg.style == Config.STYLE_GLASS_TINTED)
                ? Tint.luminousGlyphForGlass(cfg.tint)
                : cfg.tint;

        if (Build.VERSION.SDK_INT >= 26 && src instanceof AdaptiveIconDrawable) {
            return tintAdaptive((AdaptiveIconDrawable) src, cfg, glyphTint, size, modeOut);
        }

        if (containsTintedMarker(src)) return src;

        if (isDynamicDrawable(src)) {
            boolean invert = detectInvert(src, false);
            appendMode(modeOut, "live-drawable" + (invert ? ":inv" : ""));
            return LiveTintDrawable.luminance(src, cfg.bg, glyphTint, invert);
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

        boolean glass = cfg.isGlass();
        Tint.apply(px, renderSize, renderSize, cfg.bg, glyphTint, false, glass);
        bmp.setPixels(px, 0, renderSize, 0, 0, renderSize, renderSize);

        if (glass) {
            Bitmap composited = compositeRegularOnGlass(bmp, cfg, renderSize);
            bmp.recycle();
            appendMode(modeOut, "bitmap-glass-" + renderSize);
            return new TintedBitmapDrawable(Resources.getSystem(), composited);
        }

        appendMode(modeOut, "bitmap-" + renderSize);
        return new TintedBitmapDrawable(Resources.getSystem(), bmp);
    }

    /** Convenience overload for dark-mode tinting. */
    public static Drawable tint(Drawable src, int bgRgb, int tintRgb, int targetSize, StringBuilder modeOut) {
        Config.Snapshot snap = new Config.Snapshot(
                true, tintRgb, bgRgb, Config.STYLE_DARK, 100, 35, "");
        return tint(src, snap, targetSize, modeOut);
    }

    private static Drawable createBackgroundDrawable(Config.Snapshot cfg, boolean adaptive) {
        if (cfg.style == Config.STYLE_AMOLED) {
            return new ColorDrawable(0xFF000000);
        }
        if (cfg.style == Config.STYLE_DARK && cfg.rimPct == 0) {
            return new ColorDrawable(0xFF000000 | (cfg.bg & 0xFFFFFF));
        }
        return new GlassBackgroundDrawable(
                cfg.style, cfg.bg, cfg.tint, cfg.opacityPct, cfg.rimPct, adaptive);
    }

    private static Drawable tintAdaptive(AdaptiveIconDrawable icon, Config.Snapshot cfg,
                                         int glyphTint, int size, StringBuilder modeOut) {
        Drawable styledBg = createBackgroundDrawable(cfg, true);
        boolean glass = cfg.isGlass();

        // If Samsung's semGetDrawableForIconTray wrapped our already-tinted foreground on top of
        // a light tray background, preserve the tinted foreground and only swap the background.
        Drawable existingFg = icon.getForeground();
        if (containsTintedMarker(existingFg)) {
            appendMode(modeOut, "adaptive-rebg");
            return new TintedAdaptiveIconDrawable(styledBg, existingFg);
        }

        // 1. Prefer monochrome layer on Android 13+ (API 33+)
        if (Build.VERSION.SDK_INT >= 33) {
            Drawable mono = icon.getMonochrome();
            if (mono != null) {
                if (isDynamicDrawable(mono)) {
                    appendMode(modeOut, "adaptive-mono-live");
                    return new TintedAdaptiveIconDrawable(styledBg, LiveTintDrawable.monochrome(mono, glyphTint));
                }
                Bitmap fgBmp = render(mono, size);
                if (fgBmp != null) {
                    int[] px = new int[size * size];
                    fgBmp.getPixels(px, 0, size, 0, 0, size, size);
                    if (Tint.hasVisiblePixels(px)) {
                        if (Tint.isFullBleedOpaque(px, size, size, true)) {
                            Tint.Stats st = Tint.analyze(px, size, size, true);
                            if (!Tint.isFlatOrEmptyForeground(st)) {
                                Tint.apply(px, size, size, cfg.bg, glyphTint, true, glass);
                                fgBmp.setPixels(px, 0, size, 0, 0, size, size);
                                if (glass) fgBmp = addFloatingGlyphShadow(fgBmp);
                                appendMode(modeOut, "adaptive-mono-luma");
                                return new TintedAdaptiveIconDrawable(styledBg,
                                        new TintedBitmapDrawable(Resources.getSystem(), fgBmp));
                            }
                            fgBmp.recycle();
                        } else {
                            new Canvas(fgBmp).drawColor(0xFF000000 | glyphTint, PorterDuff.Mode.SRC_IN);
                            if (glass) fgBmp = addFloatingGlyphShadow(fgBmp);
                            appendMode(modeOut, "adaptive-mono");
                            return new TintedAdaptiveIconDrawable(styledBg,
                                    new TintedBitmapDrawable(Resources.getSystem(), fgBmp));
                        }
                    } else {
                        fgBmp.recycle();
                    }
                }
            }
        }

        // 2. Otherwise recolor foreground by luminance (falling back to full composite if
        //    foreground is empty, flat single-color, or border-only with logo on background).
        if (existingFg != null) {
            if (isDynamicDrawable(existingFg) || isDynamicDrawable(icon)) {
                boolean invert = detectInvert(existingFg, true);
                appendMode(modeOut, "adaptive-fg-live" + (invert ? ":inv" : ""));
                return new TintedAdaptiveIconDrawable(styledBg,
                        LiveTintDrawable.luminance(existingFg, cfg.bg, glyphTint, invert));
            }
            Bitmap fgBmp = render(existingFg, size);
            if (fgBmp != null) {
                int[] px = new int[size * size];
                fgBmp.getPixels(px, 0, size, 0, 0, size, size);
                Tint.Stats st = Tint.analyze(px, size, size, true);
                if (Tint.hasVisiblePixels(px) && !Tint.isFlatOrEmptyForeground(st)) {
                    Tint.apply(px, size, size, cfg.bg, glyphTint, true, glass);
                    fgBmp.setPixels(px, 0, size, 0, 0, size, size);
                    if (glass) fgBmp = addFloatingGlyphShadow(fgBmp);
                    appendMode(modeOut, glass ? "adaptive-fg-glass" : "adaptive-fg");
                    return new TintedAdaptiveIconDrawable(styledBg,
                            new TintedBitmapDrawable(Resources.getSystem(), fgBmp));
                }
                fgBmp.recycle();
            }
        }

        // 3. Fallback: composite full AdaptiveIconDrawable (background + foreground together)
        //    so apps that draw their real logo on `background` never turn into blank squares.
        Bitmap compBmp = renderCompositeAdaptive(icon, size);
        if (compBmp == null) return icon;
        int[] px = new int[size * size];
        compBmp.getPixels(px, 0, size, 0, 0, size, size);
        if (!Tint.hasVisiblePixels(px)) {
            compBmp.recycle();
            return icon;
        }
        Tint.apply(px, size, size, cfg.bg, glyphTint, true, glass);
        compBmp.setPixels(px, 0, size, 0, 0, size, size);
        if (glass) compBmp = addFloatingGlyphShadow(compBmp);
        appendMode(modeOut, "adaptive-composite");
        return new TintedAdaptiveIconDrawable(styledBg,
                new TintedBitmapDrawable(Resources.getSystem(), compBmp));
    }

    /** Renders both background and foreground of an AdaptiveIconDrawable onto one 108dp canvas. */
    private static Bitmap renderCompositeAdaptive(AdaptiveIconDrawable icon, int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Drawable bg = icon.getBackground();
        Drawable fg = icon.getForeground();
        if (bg != null) {
            Bitmap b = render(bg, size);
            if (b != null) {
                c.drawBitmap(b, 0f, 0f, null);
                b.recycle();
            }
        }
        if (fg != null) {
            Bitmap f = render(fg, size);
            if (f != null) {
                c.drawBitmap(f, 0f, 0f, null);
                f.recycle();
            }
        }
        return out;
    }

    /**
     * Adds a delicate floating drop-shadow behind the glyph in Liquid Glass modes
     * so clear/light icons stay crisp and legible over any wallpaper.
     */
    private static Bitmap addFloatingGlyphShadow(Bitmap glyph) {
        int w = glyph.getWidth();
        int h = glyph.getHeight();
        try {
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);

            float blur = Math.max(2f, w * 0.018f);
            float dy = Math.max(1f, h * 0.011f);
            Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
            sp.setColor(0x66000000);
            sp.setMaskFilter(new BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL));

            int[] offset = new int[2];
            Bitmap alphaBmp = glyph.extractAlpha(sp, offset);
            if (alphaBmp != null) {
                c.drawBitmap(alphaBmp, offset[0], offset[1] + dy, sp);
                alphaBmp.recycle();
            }
            c.drawBitmap(glyph, 0f, 0f, null);
            glyph.recycle();
            return out;
        } catch (Throwable ignored) {
            return glyph;
        }
    }

    /** Composites a regular (non-adaptive) tinted glyph onto a Liquid Glass tile. */
    private static Bitmap compositeRegularOnGlass(Bitmap glyph, Config.Snapshot cfg, int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Drawable glassBg = createBackgroundDrawable(cfg, false);
        glassBg.setBounds(0, 0, size, size);
        glassBg.draw(c);

        Bitmap shadowed = addFloatingGlyphShadow(glyph.copy(Bitmap.Config.ARGB_8888, true));
        c.drawBitmap(shadowed, 0f, 0f, null);
        shadowed.recycle();
        return out;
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

    /** Thread-safe, HARDWARE-bitmap-safe rendering into a mutable ARGB_8888 Bitmap. */
    static Bitmap render(Drawable d, int size) {
        if (d == null || size <= 0) return null;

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
