package android.graphics.drawable;

public class AdaptiveIconDrawable extends Drawable {
    public AdaptiveIconDrawable(Drawable backgroundDrawable, Drawable foregroundDrawable) {}
    public Drawable getBackground() { return null; }
    public Drawable getForeground() { return null; }
    public Drawable getMonochrome() { return null; }
    @Override public void draw(android.graphics.Canvas canvas) {}
    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(android.graphics.ColorFilter colorFilter) {}
    @Override public int getOpacity() { return 0; }
}
