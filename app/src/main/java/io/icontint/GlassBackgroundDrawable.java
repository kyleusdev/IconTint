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
 * Renders iOS 18 Custom Solid Dark / iOS 26 Liquid Glass icon backgrounds with true
 * alpha translucency, convex frosted sheen, caustic bounce, and Fresnel specular rim.
 *
 * Respects user-selected custom background colors (`mBgRgb`) in both Solid and Dark Glass modes.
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

        // 1. Translucent glass / solid custom background body
        canvas.drawRect(b, mBasePaint);

        // 2. Convex upper-left frosted sheen + lower-right refracted caustic bounce
        if (isGlassStyle() && mRimPct > 0) {
            canvas.drawRect(b, mSheenPaint);
            canvas.drawRect(b, mBouncePaint);
        }

        // 3. Diagonal Fresnel specular glass rim aligned to Samsung One UI's 72dp squircle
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

        float rimStroke = Math.max(1.4f, minV * (isGlassStyle() ? 0.032f : 0.015f));
        buildSquirclePath(mSquirclePath, vx + rimStroke * 0.55f, vy + rimStroke * 0.55f,
                vw - rimStroke * 1.1f, vh - rimStroke * 1.1f);
        buildSquirclePath(mInnerPath, vx + rimStroke * 1.65f, vy + rimStroke * 1.65f,
                vw - rimStroke * 3.3f, vh - rimStroke * 3.3f);

        float alphaScale = mAlpha / 255f;
        float rimF = (mRimPct / 100f) * alphaScale;

        int topCol, midCol, botCol;
        if (mStyle == Config.STYLE_AMOLED) {
            topCol = 0xFF000000;
            midCol = 0xFF000000;
            botCol = 0xFF000000;
        } else if (mStyle == Config.STYLE_DARK) {
            // Custom solid color (default #1C1C1E) with gentle iOS depth gradient
            int hi = Tint.mix(mBgRgb, 0xFFFFFF, 14);
            int lo = Tint.mix(mBgRgb, 0x000000, 22);
            int a = Math.round(255 * alphaScale);
            topCol = argb(a, hi);
            midCol = argb(a, mBgRgb);
            botCol = argb(a, lo);
        } else if (mStyle == Config.STYLE_GLASS_CLEAR) {
            // iOS 26 Clear Liquid Glass: luminous crystal-clear frosted wash letting wallpaper shine through
            int glassHi = Tint.mix(0xFFFFFF, mBgRgb, 28);
            int glassMid = Tint.mix(0xE6EAF2, mBgRgb, 36);
            int glassLo = Tint.mix(0x1E222B, mBgRgb, 55);
            int aTop = Math.round(255 * (mOpacityPct / 100f) * 1.15f * alphaScale);
            int aMid = Math.round(255 * (mOpacityPct / 100f) * 0.72f * alphaScale);
            int aBot = Math.round(255 * (mOpacityPct / 100f) * 0.92f * alphaScale);
            topCol = argb(clamp(aTop, 14, 220), glassHi);
            midCol = argb(clamp(aMid, 10, 195), glassMid);
            botCol = argb(clamp(aBot, 14, 215), glassLo);
        } else if (mStyle == Config.STYLE_GLASS_TINTED) {
            // Stained translucent colored Liquid Glass using the chosen tint color
            int gTop = Tint.mix(mBgRgb, mTintRgb, 145);
            int gMid = Tint.mix(mBgRgb, mTintRgb, 108);
            int gBot = Tint.mix(Tint.mix(mBgRgb, 0x000000, 60), mTintRgb, 82);
            int aTop = Math.round(255 * (mOpacityPct / 100f) * 1.12f * alphaScale);
            int aMid = Math.round(255 * (mOpacityPct / 100f) * 0.88f * alphaScale);
            int aBot = Math.round(255 * (mOpacityPct / 100f) * 1.05f * alphaScale);
            topCol = argb(clamp(aTop, 22, 238), gTop);
            midCol = argb(clamp(aMid, 18, 228), gMid);
            botCol = argb(clamp(aBot, 22, 240), gBot);
        } else {
            // STYLE_GLASS_DARK: smoky translucent dark glass tinted with the user's chosen background color
            int gTop = Tint.mix(mBgRgb, 0xFFFFFF, 26);
            int gMid = mBgRgb;
            int gBot = Tint.mix(mBgRgb, 0x000000, 48);
            int aTop = Math.round(255 * (mOpacityPct / 100f) * 1.06f * alphaScale);
            int aMid = Math.round(255 * (mOpacityPct / 100f) * 0.88f * alphaScale);
            int aBot = Math.round(255 * (mOpacityPct / 100f) * 1.04f * alphaScale);
            topCol = argb(clamp(aTop, 26, 242), gTop);
            midCol = argb(clamp(aMid, 22, 232), gMid);
            botCol = argb(clamp(aBot, 26, 244), gBot);
        }

        mBasePaint.setShader(new LinearGradient(
                vx, vy, vx + vw, vy + vh,
                new int[] { topCol, midCol, botCol },
                new float[] { 0f, 0.48f, 1f },
                Shader.TileMode.CLAMP));

        // Upper-left frosted glass convex sheen
        int sheenColor = (mStyle == Config.STYLE_GLASS_TINTED)
                ? Tint.mix(mTintRgb, 0xFFFFFF, 180)
                : 0xFFFFFF;
        int sheenAlpha = Math.round((mStyle == Config.STYLE_GLASS_CLEAR ? 105f : 64f) * rimF);
        mSheenPaint.setShader(new RadialGradient(
                vx + vw * 0.22f, vy + vh * 0.14f, Math.max(1f, minV * 0.72f),
                new int[] {
                    argb(clamp(sheenAlpha, 0, 175), sheenColor),
                    argb(clamp(sheenAlpha / 3, 0, 68), sheenColor),
                    0x00000000
                },
                new float[] { 0f, 0.45f, 1f },
                Shader.TileMode.CLAMP));

        // Bottom-right internal caustic light bounce
        int bounceColor = (mStyle == Config.STYLE_GLASS_TINTED)
                ? Tint.mix(mTintRgb, 0xFFFFFF, 140)
                : Tint.mix(0xFFFFFF, mBgRgb, 40);
        int bounceAlpha = Math.round((mStyle == Config.STYLE_GLASS_CLEAR ? 68f : 44f) * rimF);
        mBouncePaint.setShader(new RadialGradient(
                vx + vw * 0.82f, vy + vh * 0.84f, Math.max(1f, minV * 0.58f),
                new int[] { argb(clamp(bounceAlpha, 0, 130), bounceColor), 0x00000000 },
                new float[] { 0f, 1f },
                Shader.TileMode.CLAMP));

        // Dual-corner diagonal Fresnel specular rim (authentic iOS 26 Liquid Glass highlight)
        int rimHiColor = (mStyle == Config.STYLE_GLASS_TINTED)
                ? Tint.mix(mTintRgb, 0xFFFFFF, 195)
                : 0xFFFFFF;
        int rimLoColor = (mStyle == Config.STYLE_GLASS_TINTED)
                ? Tint.mix(mTintRgb, 0xFFFFFF, 150)
                : 0xE8EEF8;

        float hiPeak = (mStyle == Config.STYLE_DARK) ? 42f
                : (mStyle == Config.STYLE_GLASS_CLEAR ? 245f : 200f);
        float midDip = (mStyle == Config.STYLE_DARK) ? 10f
                : (mStyle == Config.STYLE_GLASS_CLEAR ? 55f : 38f);
        float brPeak = (mStyle == Config.STYLE_DARK) ? 24f
                : (mStyle == Config.STYLE_GLASS_CLEAR ? 185f : 135f);

        mRimPaint.setStrokeWidth(rimStroke);
        mRimPaint.setShader(new LinearGradient(
                vx, vy, vx + vw, vy + vh,
                new int[] {
                    argb(clamp(Math.round(hiPeak * rimF), 0, 250), rimHiColor),
                    argb(clamp(Math.round(midDip * rimF), 0, 130), rimLoColor),
                    argb(clamp(Math.round(brPeak * rimF), 0, 225), rimLoColor)
                },
                new float[] { 0f, 0.50f, 1f },
                Shader.TileMode.CLAMP));

        // Subtle inner dark edge for physical glass thickness
        mInnerRimPaint.setStrokeWidth(Math.max(1f, rimStroke * 0.6f));
        int innerDark = Math.round((isGlassStyle() ? 48f : 22f) * rimF);
        mInnerRimPaint.setColor(argb(clamp(innerDark, 0, 85), 0x000000));
    }

    /** Smooth Samsung One UI squircle contour using 4 symmetric cubic Bezier arcs. */
    public static void buildSquirclePath(Path path, float x, float y, float w, float h) {
        path.reset();
        float cx = x + w * 0.5f;
        float cy = y + h * 0.5f;
        float rx = w * 0.5f;
        float ry = h * 0.5f;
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
