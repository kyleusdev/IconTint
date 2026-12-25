package io.icontint;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;

/**
 * Live tinting wrapper for dynamic/animated icons (Clock hands, Calendar date,
 * AnimatedVectorDrawable, RotateDrawable layers).
 *
 * Uses GPU-accelerated ColorFilter rather than rasterizing to a static Bitmap,
 * so live clock hands and dynamic updates continue running smoothly.
 */
public final class LiveTintDrawable extends DrawableWrapper
        implements IconTinter.TintedMarker, Animatable {

    private final ColorFilter mTintFilter;
    private final boolean mMonochrome;
    private final int mBgRgb;
    private final int mTintRgb;
    private final boolean mInvert;

    private LiveTintDrawable(Drawable wrapped, ColorFilter filter,
                             boolean monochrome, int bgRgb, int tintRgb, boolean invert) {
        super(wrapped);
        mTintFilter = filter;
        mMonochrome = monochrome;
        mBgRgb = bgRgb;
        mTintRgb = tintRgb;
        mInvert = invert;
        if (wrapped != null) {
            wrapped.setColorFilter(filter);
        }
    }

    public static LiveTintDrawable monochrome(Drawable wrapped, int tintRgb) {
        ColorFilter cf = new PorterDuffColorFilter(0xFF000000 | (tintRgb & 0xFFFFFF), PorterDuff.Mode.SRC_IN);
        return new LiveTintDrawable(wrapped, cf, true, 0, tintRgb & 0xFFFFFF, false);
    }

    public static LiveTintDrawable luminance(Drawable wrapped, int bgRgb, int tintRgb, boolean invert) {
        ColorFilter cf = buildLuminanceFilter(bgRgb, tintRgb, invert);
        return new LiveTintDrawable(wrapped, cf, false, bgRgb & 0xFFFFFF, tintRgb & 0xFFFFFF, invert);
    }

    /**
     * Exact affine Rec.709 luminance-to-tint ColorMatrix:
     *   normal:   out_c = bg_c   + (tint_c - bg_c) * lum / 255
     *   inverted: out_c = tint_c + (bg_c - tint_c) * lum / 255
     * Alpha passes through unchanged (1.0 * A).
     */
    public static ColorMatrixColorFilter buildLuminanceFilter(int bgRgb, int tintRgb, boolean invert) {
        float lr = 0.2126f;
        float lg = 0.7152f;
        float lb = 0.0722f;

        float br = (bgRgb >> 16) & 0xFF;
        float bg = (bgRgb >> 8) & 0xFF;
        float bb = bgRgb & 0xFF;

        float tr = (tintRgb >> 16) & 0xFF;
        float tg = (tintRgb >> 8) & 0xFF;
        float tb = tintRgb & 0xFF;

        float sr = (invert ? (br - tr) : (tr - br)) / 255f;
        float sg = (invert ? (bg - tg) : (tg - bg)) / 255f;
        float sb = (invert ? (bb - tb) : (tb - bb)) / 255f;

        float or = invert ? tr : br;
        float og = invert ? tg : bg;
        float ob = invert ? tb : bb;

        float[] m = new float[] {
            sr * lr, sr * lg, sr * lb, 0f, or,
            sg * lr, sg * lg, sg * lb, 0f, og,
            sb * lr, sb * lg, sb * lb, 0f, ob,
            0f,      0f,      0f,      1f, 0f
        };
        return new ColorMatrixColorFilter(new ColorMatrix(m));
    }

    @Override
    public void draw(Canvas canvas) {
        Drawable d = getDrawable();
        if (d != null) {
            // Re-lock filter in case a live clock/calendar drawable resets its paint on tick.
            d.setColorFilter(mTintFilter);
        }
        super.draw(canvas);
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        // Keep our tint filter active even if launcher clears color filter.
        super.setColorFilter(colorFilter != null ? colorFilter : mTintFilter);
    }

    @Override
    public void start() {
        Drawable d = getDrawable();
        if (d instanceof Animatable) ((Animatable) d).start();
    }

    @Override
    public void stop() {
        Drawable d = getDrawable();
        if (d instanceof Animatable) ((Animatable) d).stop();
    }

    @Override
    public boolean isRunning() {
        Drawable d = getDrawable();
        return d instanceof Animatable && ((Animatable) d).isRunning();
    }

    @Override
    public ConstantState getConstantState() {
        Drawable d = getDrawable();
        ConstantState inner = d != null ? d.getConstantState() : null;
        if (inner == null) return null;
        return new LiveTintState(inner, mMonochrome, mBgRgb, mTintRgb, mInvert);
    }

    private static final class LiveTintState extends ConstantState {
        private final ConstantState mInner;
        private final boolean mMonochrome;
        private final int mBgRgb;
        private final int mTintRgb;
        private final boolean mInvert;

        LiveTintState(ConstantState inner, boolean monochrome, int bgRgb, int tintRgb, boolean invert) {
            mInner = inner;
            mMonochrome = monochrome;
            mBgRgb = bgRgb;
            mTintRgb = tintRgb;
            mInvert = invert;
        }

        @Override
        public Drawable newDrawable() {
            return wrap(mInner.newDrawable());
        }

        @Override
        public Drawable newDrawable(Resources res) {
            return wrap(mInner.newDrawable(res));
        }

        @Override
        public int getChangingConfigurations() {
            return mInner.getChangingConfigurations();
        }

        private Drawable wrap(Drawable cloned) {
            return mMonochrome
                    ? LiveTintDrawable.monochrome(cloned, mTintRgb)
                    : LiveTintDrawable.luminance(cloned, mBgRgb, mTintRgb, mInvert);
        }
    }
}
