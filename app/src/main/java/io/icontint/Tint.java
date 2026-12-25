package io.icontint;

/**
 * Pure ARGB pixel tinting math with zero Android dependencies.
 *
 * Maps icon luminance into [darkBg .. tint] while preserving alpha, automatically
 * inverting dark glyphs on transparent backgrounds and solid light plates.
 */
public final class Tint {
    private Tint() {}

    public static final class Stats {
        public final double avgLum;         // 0..255 alpha-weighted luminance
        public final double coverage;       // 0..1 viewport alpha coverage
        public final double borderCoverage; // 0..1 perimeter alpha coverage
        public final int borderLum;         // 0..255, or -1 if perimeter is transparent
        public final int p05;               // 5th percentile luminance
        public final int p95;               // 95th percentile luminance
        public final long alphaWeight;
        public final boolean solidBackground;
        public final boolean invert;

        Stats(double avgLum, double coverage, double borderCoverage, int borderLum,
              int p05, int p95, long alphaWeight, boolean solidBackground, boolean invert) {
            this.avgLum = avgLum;
            this.coverage = coverage;
            this.borderCoverage = borderCoverage;
            this.borderLum = borderLum;
            this.p05 = p05;
            this.p95 = p95;
            this.alphaWeight = alphaWeight;
            this.solidBackground = solidBackground;
            this.invert = invert;
        }
    }

    /** Rec.709 integer luminance in [0..255]. */
    public static int lum(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        return (r * 54 + g * 183 + b * 19) >> 8;
    }

    /** True if the pixel buffer contains meaningful non-transparent pixels. */
    public static boolean hasVisiblePixels(int[] px) {
        long weight = 0;
        for (int c : px) {
            weight += (c >>> 24);
            if (weight >= 255L * 8L) return true;
        }
        return false;
    }

    /**
     * Checks whether a monochrome layer is actually a full-bleed opaque image
     * rather than an alpha-cutout glyph.
     */
    public static boolean isFullBleedOpaque(int[] px, int width, int height, boolean adaptiveLayer) {
        Stats s = analyze(px, width, height, adaptiveLayer);
        return s.alphaWeight > 0 && s.coverage > 0.90 && s.borderCoverage > 0.85;
    }

    /** Analyzes an ARGB pixel grid to determine background type, contrast range, and inversion. */
    public static Stats analyze(int[] px, int width, int height, boolean adaptiveLayer) {
        if (px == null || px.length == 0 || width <= 0 || height <= 0) {
            return new Stats(0, 0, 0, -1, 0, 255, 0, false, false);
        }

        // For 108dp adaptive icon layers, measure viewport coverage inside the visible 72dp region.
        int insetX = adaptiveLayer ? (width / 6) : 0;
        int insetY = adaptiveLayer ? (height / 6) : 0;
        int vx0 = insetX;
        int vy0 = insetY;
        int vx1 = Math.max(vx0 + 1, width - insetX);
        int vy1 = Math.max(vy0 + 1, height - insetY);
        int vw = vx1 - vx0;
        int vh = vy1 - vy0;
        int borderBand = Math.max(2, Math.min(vw, vh) / 12);

        long totalWeight = 0;
        long totalLumSum = 0;
        long vpWeight = 0;
        long vpPixels = (long) vw * vh;

        long borderWeight = 0;
        long borderLumSum = 0;
        long borderPixels = 0;

        long[] hist = new long[256];
        long histWeight = 0;

        for (int y = 0; y < height; y++) {
            int row = y * width;
            boolean inVy = (y >= vy0 && y < vy1);
            boolean nearY = inVy && (y < vy0 + borderBand || y >= vy1 - borderBand);
            for (int x = 0; x < width; x++) {
                int c = px[row + x];
                int a = c >>> 24;
                boolean inVp = inVy && (x >= vx0 && x < vx1);
                boolean onBorder = inVp && (nearY || x < vx0 + borderBand || x >= vx1 - borderBand);
                if (onBorder) {
                    borderPixels++;
                }
                if (a == 0) continue;

                int l = lum(c);
                totalWeight += a;
                totalLumSum += (long) l * a;

                if (inVp) {
                    vpWeight += a;
                    if (a >= 32) {
                        hist[l] += a;
                        histWeight += a;
                    }
                }
                if (onBorder) {
                    borderWeight += a;
                    borderLumSum += (long) l * a;
                }
            }
        }

        if (totalWeight == 0) {
            return new Stats(0, 0, 0, -1, 0, 255, 0, false, false);
        }

        // Fallback histogram if all viewport pixels were very faint or outside center.
        if (histWeight == 0) {
            for (int c : px) {
                int a = c >>> 24;
                if (a > 0) {
                    hist[lum(c)] += a;
                    histWeight += a;
                }
            }
        }

        int p05 = percentile(hist, histWeight, 0.05);
        int p95 = percentile(hist, histWeight, 0.95);

        double avgLum = totalLumSum / (double) totalWeight;
        double coverage = vpPixels > 0 ? (vpWeight / (255.0 * vpPixels)) : 0.0;
        double borderCoverage = borderPixels > 0 ? (borderWeight / (255.0 * borderPixels)) : 0.0;
        int borderLum = borderWeight > 0 ? (int) (borderLumSum / borderWeight) : -1;

        boolean solidBackground = coverage > 0.55 && borderCoverage >= 0.45;
        boolean invert;
        if (solidBackground) {
            // White/light solid plate -> invert so the plate blends into dark background.
            // Colored solid plate with a brighter white glyph on top -> do NOT invert.
            boolean brightGlyphOnColoredBg = (borderLum >= 0 && borderLum < 205 && p95 > borderLum + 35);
            invert = (borderLum >= 205) || (avgLum > 153.0 && !brightGlyphOnColoredBg);
        } else {
            // Dark glyph on transparent background -> invert so glyph stands out on #1C1C1E.
            invert = avgLum < 89.25;
        }

        return new Stats(avgLum, coverage, borderCoverage, borderLum,
                p05, p95, totalWeight, solidBackground, invert);
    }

    /** Convenience helper used for live/animated drawables. */
    public static boolean shouldInvert(int[] px, int width, int height, boolean adaptiveLayer) {
        return analyze(px, width, height, adaptiveLayer).invert;
    }

    /** Recolors ARGB pixels in place: black/bg maps to dark, glyph highlights map to tint. */
    public static void apply(int[] px, int width, int height, int dark, int tint, boolean adaptiveLayer) {
        Stats s = analyze(px, width, height, adaptiveLayer);
        if (s.alphaWeight == 0) return;

        int lo = s.invert ? (255 - s.p95) : s.p05;
        int hi = s.invert ? (255 - s.p05) : s.p95;

        // For non-inverted colored solid backgrounds (e.g. green/blue squircle + white glyph),
        // anchor the dark floor near the border luminance so the plate drops cleanly to #1C1C1E.
        if (s.solidBackground && !s.invert && s.borderLum >= 0 && s.borderLum < hi - 30) {
            lo = Math.max(lo, s.borderLum);
        }

        int span = hi - lo;

        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int a = c & 0xFF000000;
            if (a == 0) continue;

            int raw = lum(c);
            int l = s.invert ? (255 - raw) : raw;
            int outL;

            if (s.solidBackground) {
                if (span < 20) {
                    // Uniform solid block without internal contrast
                    outL = 24;
                } else {
                    int t = ((l - lo) * 255) / span;
                    outL = clamp255(t);
                }
            } else {
                // Glyph on transparent background
                if (span <= 0) {
                    // Completely flat glyph (white/black/single color) -> exact chosen tint.
                    outL = 255;
                } else if (span < 35) {
                    // Subtle single-color shading -> lift cleanly to [235..255].
                    outL = clamp255(235 + ((l - lo) * 20) / span);
                } else {
                    int t = clamp255(((l - lo) * 255) / span);
                    // Preserve genuine black cutouts (e.g. camera lens), lift mid-tone colored parts
                    // (e.g. YouTube red body or Google arcs) so they don't vanish into #1C1C1E.
                    int minOut = (lo < 35) ? 18 : 68;
                    outL = minOut + (t * (255 - minOut)) / 255;
                }
            }

            px[i] = a | mix(dark, tint, outL);
        }
    }

    /** Backwards-compatible overload assuming square non-adaptive bitmap. */
    public static void apply(int[] px, int dark, int tint) {
        int side = (int) Math.round(Math.sqrt(px.length));
        if (side * side == px.length) {
            apply(px, side, side, dark, tint, false);
        } else {
            apply(px, px.length, 1, dark, tint, false);
        }
    }

    /** Linear RGB interpolation between 24-bit colors a (t=0) and b (t=255). */
    public static int mix(int a, int b, int t) {
        t = clamp255(t);
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = ar + ((br - ar) * t) / 255;
        int g = ag + ((bg - ag) * t) / 255;
        int bl = ab + ((bb - ab) * t) / 255;
        return (r << 16) | (g << 8) | bl;
    }

    /** Strictly parses a 6-digit hex color (optional leading '#'), returning fallback on any error. */
    public static int parseHexColor(String raw, int fallback) {
        if (raw == null) return fallback;
        String s = raw.trim();
        if (s.startsWith("#")) s = s.substring(1).trim();
        if (s.length() != 6) return fallback;
        int val = 0;
        for (int i = 0; i < 6; i++) {
            int d = Character.digit(s.charAt(i), 16);
            if (d < 0) return fallback;
            val = (val << 4) | d;
        }
        return val & 0xFFFFFF;
    }

    /** Formats a 24-bit RGB integer as 6 uppercase hex digits (e.g. "0A84FF"). */
    public static String formatHex(int rgb) {
        char[] hex = "0123456789ABCDEF".toCharArray();
        char[] out = new char[6];
        int v = rgb & 0xFFFFFF;
        for (int i = 5; i >= 0; i--) {
            out[i] = hex[v & 0xF];
            v >>>= 4;
        }
        return new String(out);
    }

    /** Computes a subtle dark background subtly tinted by the chosen hue (~10% mix over #141416). */
    public static int tintedBackgroundFor(int tintRgb) {
        return mix(0x141416, tintRgb & 0xFFFFFF, 26);
    }

    private static int percentile(long[] hist, long total, double frac) {
        long target = (long) (total * frac);
        long acc = 0;
        for (int i = 0; i < 256; i++) {
            acc += hist[i];
            if (acc >= target) return i;
        }
        return 255;
    }

    private static int clamp255(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }
}
