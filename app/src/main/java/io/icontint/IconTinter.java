package io.icontint;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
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
 *
 * Supports:
 *  - Tinted mode (manual color)
 *  - Material You mode (auto wallpaper color)
 *  - Original Colors mode (native app brand colors on custom dark or Liquid Glass bg)
 *  - True translucent Liquid Glass via custom DST_IN-masked AdaptiveIconDrawable.draw()
 */
public final class IconTinter {
    public static final int DEFAULT_SIZE = 432;
    private static final int MIN_RENDER_SIZE = 192;
    private static final int SAMPLE_SIZE = 64;

    private IconTinter() {}

    /** Tag interface to prevent sequential double-tinting (e.g. getIcon -> semGetDrawableForIconTray). */
    public interface TintedMarker {}

    /**
     * Custom AdaptiveIconDrawable that supports TRUE translucent Liquid Glass backgrounds.
     *
     * Standard AOSP `AdaptiveIconDrawable.draw()` hardcodes `mCanvas.drawColor(Color.BLACK)`
     * behind the background layer, turning translucent glass pitch black. Here we render onto
     * a clean transparent layer and apply an anti-aliased `DST_IN` squircle mask from
     * `getIconMask()`, preserving real glass alpha so One UI Home's wallpaper shines through!
     */
    public static final class TintedAdaptiveIconDrawable extends AdaptiveIconDrawable implements TintedMarker {
        private final boolean mTranslucentGlass;
        private final Path mSquircleMask = new Path();
        private final Path mClearCorners = new Path();
        private final Paint mClearPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int mLastMaskW = -1;
        private int mLastMaskH = -1;

        public TintedAdaptiveIconDrawable(Drawable bg, Drawable fg, boolean translucentGlass) {
            super(bg, fg);
            mTranslucentGlass = translucentGlass;
            mClearPaint.setStyle(Paint.Style.FILL);
            mClearPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        }

        public TintedAdaptiveIconDrawable(Drawable bg, Drawable fg) {
            this(bg, fg, false);
        }

        @Override
        public void draw(Canvas canvas) {
            if (!mTranslucentGlass) {
                super.draw(canvas);
                return;
            }
            Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if (w <= 0 || h <= 0) return;

            if (w != mLastMaskW || h != mLastMaskH) {
                // Exact same squircle contour that GlassBackgroundDrawable uses for its Fresnel rim
                // so the outer cut and the glowing glass rim align to the sub-pixel with zero square corners!
                GlassBackgroundDrawable.buildSquirclePath(mSquircleMask, 0f, 0f, w, h);
                mClearCorners.reset();
                mClearCorners.addRect(-2f, -2f, w + 2f, h + 2f, Path.Direction.CW);
                mClearCorners.op(mSquircleMask, Path.Op.DIFFERENCE);
                mLastMaskW = w;
                mLastMaskH = h;
            }

            int save = canvas.saveLayer(b.left, b.top, b.right, b.bottom, null);
            canvas.translate(b.left, b.top);

            int padX = Math.round(w * 0.25f);
            int padY = Math.round(h * 0.25f);

            Drawable bg = getBackground();
            if (bg != null) {
                bg.setBounds(-padX, -padY, w + padX, h + padY);
                bg.draw(canvas);
            }
            Drawable fg = getForeground();
            if (fg != null) {
                fg.setBounds(-padX, -padY, w + padX, h + padY);
                fg.draw(canvas);
            }

            // Anti-aliased CLEAR of the 4 outer corner spandrels outside the squircle
            // (unlike drawPath+DST_IN, this reliably erases pixels outside the path on all Skia backends).
            canvas.drawPath(mClearCorners, mClearPaint);
            canvas.restoreToCount(save);
        }

        @Override
        public void setAlpha(int alpha) {
            if (mTranslucentGlass) {
                Drawable bg = getBackground();
                if (bg != null) bg.setAlpha(alpha);
                Drawable fg = getForeground();
                if (fg != null) fg.setAlpha(alpha);
                invalidateSelf();
            } else {
                super.setAlpha(alpha);
            }
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            if (mTranslucentGlass) {
                Drawable bg = getBackground();
                if (bg != null) bg.setColorFilter(colorFilter);
                Drawable fg = getForeground();
                if (fg != null) fg.setColorFilter(colorFilter);
                invalidateSelf();
            } else {
                super.setColorFilter(colorFilter);
            }
        }

        @Override
        public int getOpacity() {
            return mTranslucentGlass ? PixelFormat.TRANSLUCENT : super.getOpacity();
        }

        @Override
        public ConstantState getConstantState() {
            if (!mTranslucentGlass) {
                return super.getConstantState();
            }
            Drawable bg = getBackground();
            Drawable fg = getForeground();
            ConstantState bgState = bg != null ? bg.getConstantState() : null;
            ConstantState fgState = fg != null ? fg.getConstantState() : null;
            if (bgState == null && fgState == null) return super.getConstantState();
            return new TranslucentAdaptiveState(bgState, fgState);
        }

        private static final class TranslucentAdaptiveState extends ConstantState {
            private final ConstantState mBgState;
            private final ConstantState mFgState;

            TranslucentAdaptiveState(ConstantState bgState, ConstantState fgState) {
                mBgState = bgState;
                mFgState = fgState;
            }

            @Override
            public Drawable newDrawable() {
                Drawable bg = mBgState != null ? mBgState.newDrawable() : null;
                Drawable fg = mFgState != null ? mFgState.newDrawable() : null;
                return new TintedAdaptiveIconDrawable(bg, fg, true);
            }

            @Override
            public Drawable newDrawable(Resources res) {
                Drawable bg = mBgState != null ? mBgState.newDrawable(res) : null;
                Drawable fg = mFgState != null ? mFgState.newDrawable(res) : null;
                return new TintedAdaptiveIconDrawable(bg, fg, true);
            }

            @Override
            public int getChangingConfigurations() {
                return (mBgState != null ? mBgState.getChangingConfigurations() : 0)
                        | (mFgState != null ? mFgState.getChangingConfigurations() : 0);
            }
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

    /** Detects live/dynamic icons (Clock hands, Calendar, Animatable) so they stay live. */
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

    /** Full config-aware tint entrypoint supporting Tinted, Material You, Original Colors, and Liquid Glass. */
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
            if (cfg.isOriginalColors()) {
                appendMode(modeOut, "live-original");
                return src;
            }
            boolean invert = detectInvert(src, false);
            appendMode(modeOut, "live-drawable" + (invert ? ":inv" : ""));
            return LiveTintDrawable.luminance(src, cfg.bg, glyphTint, invert);
        }

        int iw = src.getIntrinsicWidth();
        int ih = src.getIntrinsicHeight();
        boolean isTinyBadge = (iw > 0 && ih > 0 && Math.max(iw, ih) <= 56);

        int renderSize = chooseRegularSize(src, size);
        Bitmap bmp = render(src, renderSize);
        if (bmp == null) return src;

        int[] px = new int[renderSize * renderSize];
        bmp.getPixels(px, 0, renderSize, 0, 0, renderSize, renderSize);
        if (!Tint.hasVisiblePixels(px)) {
            bmp.recycle();
            return src;
        }

        Tint.Stats st = Tint.analyze(px, renderSize, renderSize, false);
        boolean glass = cfg.isGlass();

        // Wrap full app-sized legacy Drawables into TintedAdaptiveIconDrawable on API 26+
        // so Samsung's semGetDrawableForIconTray NEVER adds a bright white tray frame around them.
        if (Build.VERSION.SDK_INT >= 26 && !isTinyBadge) {
            if (cfg.isOriginalColors()) {
                Tint.applyOriginalColors(px, null, renderSize, renderSize, cfg.bg, false);
            } else {
                Tint.apply(px, renderSize, renderSize, cfg.bg, glyphTint, false, true);
                Tint.fixBrightPlate(px, renderSize, renderSize, cfg.bg, glyphTint, false, true);
            }
            bmp.setPixels(px, 0, renderSize, 0, 0, renderSize, renderSize);

            Bitmap fgLayer = embedIntoAdaptiveLayer(bmp, size, st.solidBackground ? 0.1667f : 0.21f);
            bmp.recycle();
            if (glass) fgLayer = addFloatingGlyphShadow(fgLayer);

            Drawable styledBg = createBackgroundDrawable(cfg, true);
            appendMode(modeOut, cfg.isOriginalColors()
                    ? (glass ? "legacy-orig-glass" : "legacy-orig")
                    : (glass ? "legacy-adaptive-glass" : "legacy-adaptive"));
            return new TintedAdaptiveIconDrawable(
                    styledBg, new TintedBitmapDrawable(Resources.getSystem(), fgLayer), glass);
        }

        if (cfg.isOriginalColors()) {
            Tint.applyOriginalColors(px, null, renderSize, renderSize, cfg.bg, false);
        } else {
            Tint.apply(px, renderSize, renderSize, cfg.bg, glyphTint, false, false);
            Tint.fixBrightPlate(px, renderSize, renderSize, cfg.bg, glyphTint, false, false);
        }
        bmp.setPixels(px, 0, renderSize, 0, 0, renderSize, renderSize);
        appendMode(modeOut, "bitmap-" + renderSize);
        return new TintedBitmapDrawable(Resources.getSystem(), bmp);
    }

    /** Convenience overload for classic dark-mode tinting. */
    public static Drawable tint(Drawable src, int bgRgb, int tintRgb, int targetSize, StringBuilder modeOut) {
        Config.Snapshot snap = new Config.Snapshot(
                true, Config.COLOR_MODE_TINTED, tintRgb, bgRgb, Config.STYLE_DARK, 100, 28, "");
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

        Drawable existingFg = icon.getForeground();
        if (containsTintedMarker(existingFg)) {
            appendMode(modeOut, "adaptive-rebg");
            return new TintedAdaptiveIconDrawable(styledBg, existingFg, glass);
        }

        // Original Colors Mode (iOS 18 Dark Icons / Colorful Liquid Glass):
        // Keep app's own brand colors on custom dark or translucent glass background!
        if (cfg.isOriginalColors()) {
            return tintAdaptiveOriginalColors(icon, cfg, styledBg, glass, size, modeOut);
        }

        // 1. Prefer monochrome layer on Android 13+ (API 33+) for Tinted / Material You modes
        if (Build.VERSION.SDK_INT >= 33) {
            Drawable mono = icon.getMonochrome();
            if (mono != null) {
                if (isDynamicDrawable(mono)) {
                    appendMode(modeOut, "adaptive-mono-live");
                    return new TintedAdaptiveIconDrawable(styledBg, LiveTintDrawable.monochrome(mono, glyphTint), glass);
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
                                Tint.fixBrightPlate(px, size, size, cfg.bg, glyphTint, true, glass);
                                fgBmp.setPixels(px, 0, size, 0, 0, size, size);
                                if (glass) fgBmp = addFloatingGlyphShadow(fgBmp);
                                appendMode(modeOut, "adaptive-mono-luma");
                                return new TintedAdaptiveIconDrawable(styledBg,
                                        new TintedBitmapDrawable(Resources.getSystem(), fgBmp), glass);
                            }
                            fgBmp.recycle();
                        } else if (Tint.looksLikePlate(px, size, size)) {
                            fgBmp.recycle();
                        } else {
                            new Canvas(fgBmp).drawColor(0xFF000000 | glyphTint, PorterDuff.Mode.SRC_IN);
                            fixBrightPlate(fgBmp, cfg.bg, glyphTint, size, glass);
                            fgBmp.getPixels(px, 0, size, 0, 0, size, size);
                            if (!lostDetail(icon, px, glyphTint, size)) {
                                if (glass) fgBmp = addFloatingGlyphShadow(fgBmp);
                                appendMode(modeOut, "adaptive-mono");
                                return new TintedAdaptiveIconDrawable(styledBg,
                                        new TintedBitmapDrawable(Resources.getSystem(), fgBmp), glass);
                            }
                            fgBmp.recycle();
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
                        LiveTintDrawable.luminance(existingFg, cfg.bg, glyphTint, invert), glass);
            }
            Bitmap fgBmp = render(existingFg, size);
            if (fgBmp != null) {
                int[] px = new int[size * size];
                fgBmp.getPixels(px, 0, size, 0, 0, size, size);
                Tint.Stats st = Tint.analyze(px, size, size, true);
                if (Tint.hasVisiblePixels(px) && !Tint.isFlatOrEmptyForeground(st)) {
                    Tint.apply(px, size, size, cfg.bg, glyphTint, true, glass);
                    Tint.fixBrightPlate(px, size, size, cfg.bg, glyphTint, true, glass);
                    if (!lostDetail(icon, px, glyphTint, size)) {
                        fgBmp.setPixels(px, 0, size, 0, 0, size, size);
                        if (glass) fgBmp = addFloatingGlyphShadow(fgBmp);
                        appendMode(modeOut, glass ? "adaptive-fg-glass" : "adaptive-fg");
                        return new TintedAdaptiveIconDrawable(styledBg,
                                new TintedBitmapDrawable(Resources.getSystem(), fgBmp), glass);
                    }
                }
                fgBmp.recycle();
            }
        }

        // 3. Fallback: composite full AdaptiveIconDrawable (background + foreground together)
        Bitmap compBmp = renderCompositeAdaptive(icon, size);
        if (compBmp == null) return icon;
        int[] px = new int[size * size];
        compBmp.getPixels(px, 0, size, 0, 0, size, size);
        if (!Tint.hasVisiblePixels(px)) {
            compBmp.recycle();
            return icon;
        }
        Tint.apply(px, size, size, cfg.bg, glyphTint, true, glass);
        Tint.fixBrightPlate(px, size, size, cfg.bg, glyphTint, true, glass);
        compBmp.setPixels(px, 0, size, 0, 0, size, size);
        if (glass) compBmp = addFloatingGlyphShadow(compBmp);
        appendMode(modeOut, "adaptive-composite");
        return new TintedAdaptiveIconDrawable(styledBg,
                new TintedBitmapDrawable(Resources.getSystem(), compBmp), glass);
    }

    /**
     * Renders an AdaptiveIconDrawable in Original Colors mode:
     * keeps native brand colors on the foreground, or transfers background brand color/gradient
     * onto monochrome white glyphs (green Phone, blue Telegram, rainbow Instagram) over dark/glass bg.
     */
    private static Drawable tintAdaptiveOriginalColors(AdaptiveIconDrawable icon, Config.Snapshot cfg,
                                                       Drawable styledBg, boolean glass,
                                                       int size, StringBuilder modeOut) {
        Drawable existingFg = icon.getForeground();
        if (existingFg != null && (isDynamicDrawable(existingFg) || isDynamicDrawable(icon))) {
            appendMode(modeOut, "adaptive-orig-live");
            return new TintedAdaptiveIconDrawable(styledBg, existingFg, glass);
        }

        int[] bgPx = null;
        Drawable origBg = icon.getBackground();
        if (origBg != null) {
            Bitmap bgBmp = render(origBg, size);
            if (bgBmp != null) {
                bgPx = new int[size * size];
                bgBmp.getPixels(bgPx, 0, size, 0, 0, size, size);
                bgBmp.recycle();
            }
        }

        if (existingFg != null) {
            Bitmap fgBmp = render(existingFg, size);
            if (fgBmp != null) {
                int[] px = new int[size * size];
                fgBmp.getPixels(px, 0, size, 0, 0, size, size);
                Tint.Stats st = Tint.analyze(px, size, size, true);
                if (Tint.hasVisiblePixels(px) && !Tint.isFlatOrEmptyForeground(st)) {
                    Tint.applyOriginalColors(px, bgPx, size, size, cfg.bg, true);
                    fgBmp.setPixels(px, 0, size, 0, 0, size, size);
                    if (glass) fgBmp = addFloatingGlyphShadow(fgBmp);
                    appendMode(modeOut, glass ? "adaptive-orig-glass" : "adaptive-orig");
                    return new TintedAdaptiveIconDrawable(styledBg,
                            new TintedBitmapDrawable(Resources.getSystem(), fgBmp), glass);
                }
                fgBmp.recycle();
            }
        }

        // Composite fallback if foreground was empty/flat/frame-only
        Bitmap compBmp = renderCompositeAdaptive(icon, size);
        if (compBmp == null) return icon;
        int[] px = new int[size * size];
        compBmp.getPixels(px, 0, size, 0, 0, size, size);
        if (!Tint.hasVisiblePixels(px)) {
            compBmp.recycle();
            return icon;
        }
        Tint.applyOriginalColors(px, bgPx, size, size, cfg.bg, true);
        compBmp.setPixels(px, 0, size, 0, 0, size, size);
        if (glass) compBmp = addFloatingGlyphShadow(compBmp);
        appendMode(modeOut, glass ? "adaptive-orig-comp-glass" : "adaptive-orig-comp");
        return new TintedAdaptiveIconDrawable(styledBg,
                new TintedBitmapDrawable(Resources.getSystem(), compBmp), glass);
    }

    private static void fixBrightPlate(Bitmap b, int bgRgb, int tintRgb, int size, boolean glass) {
        int[] px = new int[size * size];
        b.getPixels(px, 0, size, 0, 0, size, size);
        if (Tint.fixBrightPlate(px, size, size, bgRgb, tintRgb, true, glass)) {
            b.setPixels(px, 0, size, 0, 0, size, size);
        }
    }

    private static boolean lostDetail(AdaptiveIconDrawable icon, int[] tinted, int tintRgb, int size) {
        Bitmap comp = renderCompositeAdaptive(icon, size);
        int[] compPx = new int[size * size];
        comp.getPixels(compPx, 0, size, 0, 0, size, size);
        comp.recycle();
        return Tint.lostDetail(tinted, compPx, size, size, tintRgb);
    }

    private static Bitmap embedIntoAdaptiveLayer(Bitmap src, int layerSize, float insetFraction) {
        Bitmap out = Bitmap.createBitmap(layerSize, layerSize, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        int pad = Math.round(layerSize * insetFraction);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        c.drawBitmap(src, null, new Rect(pad, pad, layerSize - pad, layerSize - pad), p);
        return out;
    }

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

    /** Adds a delicate floating drop-shadow behind the glyph in Liquid Glass modes. */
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
