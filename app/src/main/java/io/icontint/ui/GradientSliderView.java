package io.icontint.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

/**
 * Custom iOS-18-style pill gradient slider (supports full Hue rainbow or 2-stop gradient)
 * with zero external dependencies.
 */
public final class GradientSliderView extends View {
    public interface OnChangeListener {
        void onChanged(float value, boolean fromUser);
    }

    private static final int[] HUE_COLORS = new int[] {
        0xFFFF3B30, 0xFFFFCC00, 0xFF34C759, 0xFF00C7BE,
        0xFF0A84FF, 0xFFAF52DE, 0xFFFF2D55, 0xFFFF3B30
    };

    private final Paint mTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mThumbFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mThumbRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mThumbOuterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mTrackRect = new RectF();

    private final float mDensity;
    private boolean mRainbowMode;
    private int mStartColor = 0xFFEAEAEA;
    private int mEndColor = 0xFF0A84FF;
    private int mThumbColor = 0xFF0A84FF;
    private float mValue = 0.5f;
    private boolean mShaderDirty = true;
    private OnChangeListener mListener;

    public GradientSliderView(Context context) {
        super(context);
        mDensity = context.getResources().getDisplayMetrics().density;

        mBorderPaint.setStyle(Paint.Style.STROKE);
        mBorderPaint.setStrokeWidth(1f * mDensity);
        mBorderPaint.setColor(0x2EFFFFFF);

        mThumbRingPaint.setStyle(Paint.Style.STROKE);
        mThumbRingPaint.setStrokeWidth(3f * mDensity);
        mThumbRingPaint.setColor(Color.WHITE);

        mThumbOuterPaint.setStyle(Paint.Style.STROKE);
        mThumbOuterPaint.setStrokeWidth(1f * mDensity);
        mThumbOuterPaint.setColor(0x66000000);
    }

    public void setRainbowMode(boolean rainbow) {
        mRainbowMode = rainbow;
        mShaderDirty = true;
        invalidate();
    }

    public void setGradientColors(int startColor, int endColor) {
        mRainbowMode = false;
        mStartColor = startColor;
        mEndColor = endColor;
        mShaderDirty = true;
        invalidate();
    }

    public void setThumbColor(int color) {
        mThumbColor = color;
        invalidate();
    }

    public void setValue(float value) {
        float clamped = Math.max(0f, Math.min(1f, value));
        if (Math.abs(clamped - mValue) > 0.0001f) {
            mValue = clamped;
            invalidate();
        }
    }

    public float getValue() {
        return mValue;
    }

    public void setOnChangeListener(OnChangeListener listener) {
        mListener = listener;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredHeight = Math.round(44f * mDensity);
        int h = resolveSize(desiredHeight, heightMeasureSpec);
        int w = MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        mShaderDirty = true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float thumbRadius = 15f * mDensity;
        float trackHeight = 26f * mDensity;
        float padX = thumbRadius + 2f * mDensity;
        float left = padX;
        float right = Math.max(left + 1f, w - padX);
        float top = (h - trackHeight) * 0.5f;
        float bottom = top + trackHeight;
        float radius = trackHeight * 0.5f;

        mTrackRect.set(left, top, right, bottom);

        if (mShaderDirty) {
            mShaderDirty = false;
            if (mRainbowMode) {
                mTrackPaint.setShader(new LinearGradient(
                        left, 0f, right, 0f, HUE_COLORS, null, Shader.TileMode.CLAMP));
            } else {
                mTrackPaint.setShader(new LinearGradient(
                        left, 0f, right, 0f, mStartColor, mEndColor, Shader.TileMode.CLAMP));
            }
        }

        canvas.drawRoundRect(mTrackRect, radius, radius, mTrackPaint);
        canvas.drawRoundRect(mTrackRect, radius, radius, mBorderPaint);

        float cx = left + mValue * (right - left);
        float cy = h * 0.5f;

        mThumbFillPaint.setColor(0xFF000000 | (mThumbColor & 0xFFFFFF));
        canvas.drawCircle(cx, cy, thumbRadius - 1.5f * mDensity, mThumbFillPaint);
        canvas.drawCircle(cx, cy, thumbRadius - 1.5f * mDensity, mThumbRingPaint);
        canvas.drawCircle(cx, cy, thumbRadius + 0.5f * mDensity, mThumbOuterPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return false;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            updateFromX(event.getX());
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(false);
            }
            return true;
        }
        return super.onTouchEvent(event);
    }

    private void updateFromX(float x) {
        float padX = 17f * mDensity;
        float span = Math.max(1f, getWidth() - 2f * padX);
        float next = Math.max(0f, Math.min(1f, (x - padX) / span));
        if (Math.abs(next - mValue) > 0.0005f) {
            mValue = next;
            invalidate();
            if (mListener != null) {
                mListener.onChanged(mValue, true);
            }
        }
    }
}
