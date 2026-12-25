package io.icontint;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Renders iOS 18 Dark / iOS 26 Liquid Glass icon backgrounds inside either an
 * AdaptiveIconDrawable (108dp canvas with 72dp visible viewport) or a full-bounds tile.
 *
 * Translucent glass modes leave real alpha in the rendered pixels so One UI Home's
 * live wallpaper shines directly through every icon with Fresnel specular glass rims.
 */
public final class GlassBackgroundDrawable extends Drawable {
    private final int mStyle;
    private final int mBgRgb;
    private final int mTintRgb;
    private final int mOpacityPct;     // 10..100
    private final int mRimPct;         // 0..100
    private final boolean mAdaptive;   // true = 108dp adaptive layer (72dp visible viewport)

    private final Paint mBasePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mSheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mBouncePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mInnerRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mSquirclePath = new Path();
    private final Path mInnerPath = new Path();

    private int mLastW = -1;
    private int mLastH = -1;
    private int mAlpha = 255;

    public GlassBackgroundDrawable(int style, int bgRgb, int tintRgb,
                                   int opacityPct, int rimPct, boolean adaptive) {
        mStyle = style;
        mBgRgb = bgRgb & 0xFFFFFF;
        mTintRgb = tintRgb & 0xFFFFFF;
        mOpacityPct = clamp(opacityPct, 10, 100);
        mRimPct = clamp(rimPct, 0, 100);
        mAdaptive = adaptive;

        mRimPaint.setStyle(Paint.Style.STROKE);
        mInnerRimPaint.setStyle(Paint.Style.STROKE);
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        int w = b.width();
        int h = b.height();
        if (w <= 0 || h <= 0) return;

        if (w != mLastW || h != mLastH) {
            rebuildGeometry(b);
            mLastW = w;
            mLastH = h;
        }

        int save = canvas.save();
        if (!mAdaptive) {
            canvas.clipPath(mSquirclePath);
        }

        // 1. Base body (fills full adaptive canvas so any launcher icon mask stays gap-free)
        canvas.drawRect(b, mBasePaint);

        // 2. Frosted upper-left specular sheen & lower-right glass caustic bounce
        if (isGlassStyle() && mRimPct > 0) {
            canvas.drawRect(b, mSheenPaint);
            canvas.drawRect(b, mBouncePaint);
        }

        // 3. Fresnel specular glass bevel rim aligned to the visible 72dp One UI squircle
        if (mRimPct > 0 && (isGlassStyle() || mStyle == Config.STYLE_DARK)) {
            canvas.drawPath(mInnerPath, mInnerRimPaint);
            canvas.drawPath(mSquirclePath, mRimPaint);
        }

        canvas.restoreToCount(save);
    }

    private boolean isGlassStyle() {
        return mStyle == Config.STYLE_GLASS_DARK
                || mStyle == Config.STYLE_GLASS_CLEAR
                || mStyle == Config.STYLE_GLASS_TINTED;
    }

    private void rebuildGeometry(Rect b) {
        float w = b.width();
        float h = b.height();
        float insetX = mAdaptive ? (w / 6f) : 0f;
        float insetY = mAdaptive ? (h / 6f) : 0f;
        float vx = b.left + insetX;
        float vy = b.top + insetY;
        float vw = w - 2f * insetX;
        float vh = h - 2f * insetY;
        float minV = Math.min(vw, vh);

        // Build Samsung One UI squircle path (superellipse-like smooth contour)
        float rimStroke = Math.max(1.2f, minV * (isGlassStyle() ? 0.026f : 0.014f));
        buildSquirclePath(mSquirclePath, vx + rimStroke * 0.55f, vy + rimStroke * 0.55f,
                vw - rimStroke * 1.1f, vh - rimStroke * 1.1f);
        buildSquirclePath(mInnerPath, vx + rimStroke * 1.6f, vy + rimStroke * 1.6f,
                vw - rimStroke * 3.2f, vh - rimStroke * 3.2f);

        float alphaScale = mAlpha / 255f;
        float rimF = (mRimPct / 100f) * alphaScale;

        int topCol, midCol, botCol;
        if (mStyle == Config.STYLE_AMOLED) {
            topCol = 0xFF000000;
            midCol = 0xFF000000;
            botCol = 0xFF000000;
        } else if (mStyle == Config.STYLE_DARK) {
            // Subtle iOS 18 dark depth around #1C1C1E
            int hi = Tint.mix(mBgRgb, 0xFFFFFF, 10);
            int lo = Tint.mix(mBgRgb, 0x000000, 18);
            topCol = argb(Math.round(255 * alphaScale), hi);
            midCol = argb(Math.round(255 * alphaScale), mBgRgb);
            botCol = argb(Math.round(255 * alphaScale), lo);
        } else if (mStyle == Config.STYLE_GLASS_CLEAR) {
            // iOS 26 Clear Liquid Glass: translucent crystal wash infused gently with tint
            int glassTint = Tint.mix(0xFFFFFF, mTintRgb, 55);
            int glassLow = Tint.mix(0x16181F, mTintRgb, 36);
            int aTop = Math.round(255 * (mOpacityPct / 100f) * 1.25f * alphaScale);
            int aMid = Math.round(255 * (mOpacityPct / 100f) * 0.85f * alphaScale);
            int aBot = Math.round(255 * (mOpacityPct / 100f) * 1.05f * alphaScale);
            topCol = argb(clamp(aTop, 16, 230), glassTint);
            midCol = argb(clamp(aMid, 12, 210), Tint.mix(0xD8DCE6, mTintRgb, 40));
            botCol = argb(clamp(aBot, 16, 225), glassLow);
        } else if (mStyle == Config.STYLE_GLASS_TINTED) {
            // Colored translucent Liquid Glass infused with chosen hue
            int gTop = Tint.mix(0x1C1E26, mTintRgb, 130);
            int gMid = Tint.mix(0x12141A, mTintRgb, 95);
            int gBot = Tint.mix(0x0B0C10, mTintRgb, 70);
            int aTop = Math.round(255 * (mOpacityPct / 100f) * 1.12f * alphaScale);
            int aMid = Math.round(255 * (mOpacityPct / 100f) * 0.92f * alphaScale);
            int aBot = Math.round(255 * (mOpacityPct / 100f) * 1.08f * alphaScale);
            topCol = argb(clamp(aTop, 28, 240), gTop);
            midCol = argb(clamp(aMid, 24, 232), gMid);
            botCol = argb(clamp(aBot, 28, 242), gBot);
        } else {
            // STYLE_GLASS_DARK: iOS 26 smoky dark translucent glass
            int gTop = Tint.mix(0x282A30, mTintRgb, 22);
            int gMid = Tint.mix(0x18191E, mTintRgb, 14);
            int gBot = Tint.mix(0x0D0E12, mTintRgb, 10);
            int aTop = Math.round(255 * (mOpacityPct / 100f) * 1.08f * alphaScale);
            int aMid = Math.round(255 * (mOpacityPct / 100f) * 0.94f * alphaScale);
            int aBot = Math.round(255 * (mOpacityPct / 100f) * 1.06f * alphaScale);
            topCol = argb(clamp(aTop, 36, 245), gTop);
            midCol = argb(clamp(aMid, 30, 238), gMid);
            botCol = argb(clamp(aBot, 36, 246), gBot);
        }

        mBasePaint.setShader(new LinearGradient(
                vx, vy, vx + vw, vy + vh,
                new int[] { topCol, midCol, botCol },
                new float[] { 0f, 0.48f, 1f },
                Shader.TileMode.CLAMP));

        // Upper-left convex lens sheen
        int sheenColor = (mStyle == Config.STYLE_GLASS_TINTED)
                ? Tint.mix(mTintRgb, 0xFFFFFF, 165)
                : Tint.mix(0xFFFFFF, mTintRgb, 30);
        int sheenAlpha = Math.round((mStyle == Config.STYLE_GLASS_CLEAR ? 92f : 56f) * rimF);
        mSheenPaint.setShader(new RadialGradient(
                vx + vw * 0.24f, vy + vh * 0.16f, Math.max(1f, minV * 0.68f),
                new int[] {
                    argb(clamp(sheenAlpha, 0, 160), sheenColor),
                    argb(clamp(sheenAlpha / 3, 0, 60), sheenColor),
                    0x00000000
                },
                new float[] { 0f, 0.45f, 1f },
                Shader.TileMode.CLAMP));

        // Bottom-right refracted caustic bounce
        int bounceColor = Tint.mix(0xFFFFFF, mTintRgb, mStyle == Config.STYLE_GLASS_CLEAR ? 70 : 120);
        int bounceAlpha = Math.round((mStyle == Config.STYLE_GLASS_CLEAR ? 58f : 38f) * rimF);
        mBouncePaint.setShader(new RadialGradient(
                vx + vw * 0.80f, vy + vh * 0.84f, Math.max(1f, minV * 0.55f),
                new int[] { argb(clamp(bounceAlpha, 0, 120), bounceColor), 0x00000000 },
                new float[] { 0f, 1f },
                Shader.TileMode.CLAMP));

        // Diagonal Fresnel specular rim (bright top-left & bottom-right catchlights, subtle middle)
        int rimHiColor = (mStyle == Config.STYLE_GLASS_TINTED)
                ? Tint.mix(mTintRgb, 0xFFFFFF, 185)
                : Tint.mix(0xFFFFFF, mTintRgb, 28);
        int rimLoColor = Tint.mix(0xFFFFFF, mTintRgb, 85);

        float hiPeak = (mStyle == Config.STYLE_DARK) ? 46f
                : (mStyle == Config.STYLE_GLASS_CLEAR ? 225f : 178f);
        float midDip = (mStyle == Config.STYLE_DARK) ? 10f
                : (mStyle == Config.STYLE_GLASS_CLEAR ? 44f : 32f);
        float brPeak = (mStyle == Config.STYLE_DARK) ? 26f
                : (mStyle == Config.STYLE_GLASS_CLEAR ? 155f : 112f);

        mRimPaint.setStrokeWidth(rimStroke);
        mRimPaint.setShader(new LinearGradient(
                vx, vy, vx + vw, vy + vh,
                new int[] {
                    argb(clamp(Math.round(hiPeak * rimF), 0, 245), rimHiColor),
                    argb(clamp(Math.round(midDip * rimF), 0, 120), rimLoColor),
                    argb(clamp(Math.round(brPeak * rimF), 0, 210), rimLoColor)
                },
                new float[] { 0f, 0.52f, 1f },
                Shader.TileMode.CLAMP));

        // Subtle dark inner depth line right inside the specular rim for physical glass thickness
        mInnerRimPaint.setStrokeWidth(Math.max(1f, rimStroke * 0.7f));
        int innerDark = Math.round((isGlassStyle() ? 52f : 24f) * rimF);
        mInnerRimPaint.setColor(argb(clamp(innerDark, 0, 90), 0x000000));
    }

    /**
     * Smooth One UI squircle path approximated with 4 symmetric cubic Bezier corners
     * (matches Samsung One UI 7–9 icon superellipse contour cleanly).
     */
    public static void buildSquirclePath(Path path, float x, float y, float w, float h) {
        path.reset();
        float cx = x + w * 0.5f;
        float cy = y + h * 0.5f;
        float rx = w * 0.5f;
        float ry = h * 0.5f;
        // Superellipse tension factor: ~0.91 matches One UI squircle nicely
        float k = 0.90f;

        path.moveTo(cx, y);
        path.cubicTo(cx + rx * k, y, x + w, cy - ry * k, x + w, cy);
        path.cubicTo(x + w, cy + ry * k, cx + rx * k, y + h, cx, y + h);
        path.cubicTo(cx - rx * k, y + h, x, cy + ry * k, x, cy);
        path.cubicTo(x, cy - ry * k, cx - rx * k, y, cx, y);
        path.close();
    }

    @Override
    public void setAlpha(int alpha) {
        if (mAlpha != alpha) {
            mAlpha = clamp(alpha, 0, 255);
            mLastW = -1;
            invalidateSelf();
        }
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        mBasePaint.setColorFilter(colorFilter);
        mSheenPaint.setColorFilter(colorFilter);
        mRimPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return isGlassStyle() ? PixelFormat.TRANSLUCENT : PixelFormat.OPAQUE;
    }

    @Override
    public ConstantState getConstantState() {
        return new GlassState(mStyle, mBgRgb, mTintRgb, mOpacityPct, mRimPct, mAdaptive);
    }

    private static int argb(int a, int rgb) {
        return ((clamp(a, 0, 255)) << 24) | (rgb & 0xFFFFFF);
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private static final class GlassState extends ConstantState {
        private final int style, bgRgb, tintRgb, opacityPct, rimPct;
        private final boolean adaptive;

        GlassState(int style, int bgRgb, int tintRgb, int opacityPct, int rimPct, boolean adaptive) {
            this.style = style;
            this.bgRgb = bgRgb;
            this.tintRgb = tintRgb;
            this.opacityPct = opacityPct;
            this.rimPct = rimPct;
            this.adaptive = adaptive;
        }

        @Override
        public Drawable newDrawable() {
            return new GlassBackgroundDrawable(style, bgRgb, tintRgb, opacityPct, rimPct, adaptive);
        }

        @Override
        public Drawable newDrawable(Resources res) {
            return newDrawable();
        }

        @Override
        public int getChangingConfigurations() {
            return 0;
        }
    }
}
