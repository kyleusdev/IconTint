package io.icontint;

/**
 * Pure ARGB pixel tinting math with zero Android dependencies.
 *
 * Handles:
 *  - Transparent-background glyphs (white, dark, flat-colored, multi-tone)
 *  - Solid light plates (inverted cleanly without edge-shadow frame artifacts)
 *  - Saturated gradient plates with white glyphs (e.g. Instagram, WhatsApp) via
 *    saturation-aware whiteness separation so bright yellow/orange corners don't glow
 *  - Small logos (< 5% area) using 0.4% / 99.6% histogram percentiles
 *  - Transparent alpha-cutout output for Liquid Glass icon modes
 */
public final class Tint {
    private Tint() {}

    public static final class Stats {
        public final double avgLum;           // 0..255 alpha-weighted luminance
        public final double coverage;         // 0..1 visible viewport alpha coverage
        public final double borderCoverage;   // 0..1 perimeter alpha coverage
        public final int borderLum;           // 0..255, or -1 if perimeter is transparent
        public final int borderAvgSat;        // 0..255 average saturation along border
        public final int borderWhitenessP90;  // 0..255 90th percentile whiteness along border
        public final double whiteRatio;       // 0..1 fraction of viewport pixels that are near-white
        public final int pLo;                 // ~0.4% percentile luminance (inner viewport)
        public final int pHi;                 // ~99.6% percentile luminance (inner viewport)
        public final int centerSpan;          // contrast span in central 55% of viewport
        public final long alphaWeight;
        public final boolean solidBackground;
        public final boolean whiteGlyphOnColor;
        public final boolean invert;

        Stats(double avgLum, double coverage, double borderCoverage, int borderLum,
              int borderAvgSat, int borderWhitenessP90, double whiteRatio,
              int pLo, int pHi, int centerSpan, long alphaWeight,
              boolean solidBackground, boolean whiteGlyphOnColor, boolean invert) {
            this.avgLum = avgLum;
            this.coverage = coverage;
            this.borderCoverage = borderCoverage;
            this.borderLum = borderLum;
            this.borderAvgSat = borderAvgSat;
            this.borderWhitenessP90 = borderWhitenessP90;
            this.whiteRatio = whiteRatio;
            this.pLo = pLo;
            this.pHi = pHi;
            this.centerSpan = centerSpan;
            this.alphaWeight = alphaWeight;
            this.solidBackground = solidBackground;
            this.whiteGlyphOnColor = whiteGlyphOnColor;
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

    /** HSV saturation in [0..255]. */
    public static int sat(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        int max = Math.max(r, Math.max(g, b));
        if (max == 0) return 0;
        int min = Math.min(r, Math.min(g, b));
        return ((max - min) * 255) / max;
    }

    /**
     * Achromatic whiteness score in [0..255]: high for pure white/light-gray,
     * strongly suppressed for saturated bright colors (yellow/orange/green gradients).
     */
    public static int whiteness(int argb) {
        int l = lum(argb);
        int s = sat(argb);
        return (l * (255 - (s * 190) / 255)) / 255;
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

    /**
     * Returns true when a foreground layer carries virtually no inner visual detail
     * (flat solid plate or edge-only frame) so the caller should fall back to compositing
     * the full AdaptiveIconDrawable (background + foreground).
     */
    public static boolean isFlatOrEmptyForeground(Stats s) {
        if (s.alphaWeight == 0) return true;
        if (s.solidBackground && (s.pHi - s.pLo) < 16) return true;
        if (s.solidBackground && s.centerSpan < 14) return true;
        return false;
    }

    /** Analyzes an ARGB pixel grid to determine background type, contrast range, and inversion. */
    public static Stats analyze(int[] px, int width, int height, boolean adaptiveLayer) {
        if (px == null || px.length == 0 || width <= 0 || height <= 0) {
            return new Stats(0, 0, 0, -1, 0, 0, 0, 0, 255, 0, 0, false, false, false);
        }

        // For 108dp adaptive layers, inspect the visible 72dp viewport [1/6 .. 5/6].
        int insetX = adaptiveLayer ? (width / 6) : 0;
        int insetY = adaptiveLayer ? (height / 6) : 0;
        int vx0 = insetX;
        int vy0 = insetY;
        int vx1 = Math.max(vx0 + 1, width - insetX);
        int vy1 = Math.max(vy0 + 1, height - insetY);
        int vw = vx1 - vx0;
        int vh = vy1 - vy0;
        int borderBand = Math.max(2, Math.min(vw, vh) / 12);

        // Inner safe box (excludes extreme outer 5% edge shadow/clipping fringe for histogram)
        int fringeX = Math.max(1, vw / 20);
        int fringeY = Math.max(1, vh / 20);
        int ix0 = vx0 + fringeX, ix1 = Math.max(ix0 + 1, vx1 - fringeX);
        int iy0 = vy0 + fringeY, iy1 = Math.max(iy0 + 1, vy1 - fringeY);

        // Center 55% box to detect frame-only / hollow foregrounds
        int cMarginX = (vw * 22) / 100;
        int cMarginY = (vh * 22) / 100;
        int cx0 = vx0 + cMarginX, cx1 = Math.max(cx0 + 1, vx1 - cMarginX);
        int cy0 = vy0 + cMarginY, cy1 = Math.max(cy0 + 1, vy1 - cMarginY);

        long totalWeight = 0;
        long totalLumSum = 0;
        long vpWeight = 0;
        long vpPixels = (long) vw * vh;
        long whiteWeight = 0;

        long borderWeight = 0;
        long borderLumSum = 0;
        long borderSatSum = 0;
        long borderPixels = 0;
        long[] borderWhiteHist = new long[256];

        long[] hist = new long[256];
        long histWeight = 0;

        long[] centerHist = new long[256];
        long centerWeight = 0;

        for (int y = 0; y < height; y++) {
            int row = y * width;
            boolean inVy = (y >= vy0 && y < vy1);
            boolean nearY = inVy && (y < vy0 + borderBand || y >= vy1 - borderBand);
            boolean inIy = (y >= iy0 && y < iy1);
            boolean inCy = (y >= cy0 && y < cy1);

            for (int x = 0; x < width; x++) {
                int c = px[row + x];
                int a = c >>> 24;
                boolean inVp = inVy && (x >= vx0 && x < vx1);
                boolean onBorder = inVp && (nearY || x < vx0 + borderBand || x >= vx1 - borderBand);
                if (onBorder) borderPixels++;
                if (a == 0) continue;

                int l = lum(c);
                int s = sat(c);
                totalWeight += a;
                totalLumSum += (long) l * a;

                if (inVp) {
                    vpWeight += a;
                    if (a >= 128 && l >= 225 && s <= 46) {
                        whiteWeight += a;
                    }
                }
                if (inIy && x >= ix0 && x < ix1 && a >= 32) {
                    hist[l] += a;
                    histWeight += a;
                }
                if (inCy && x >= cx0 && x < cx1 && a >= 32) {
                    centerHist[l] += a;
                    centerWeight += a;
                }
                if (onBorder) {
                    borderWeight += a;
                    borderLumSum += (long) l * a;
                    borderSatSum += (long) s * a;
                    borderWhiteHist[whiteness(c)] += a;
                }
            }
        }

        if (totalWeight == 0) {
            return new Stats(0, 0, 0, -1, 0, 0, 0, 0, 255, 0, 0, false, false, false);
        }

        if (histWeight == 0) {
            for (int c : px) {
                int a = c >>> 24;
                if (a > 0) {
                    hist[lum(c)] += a;
                    histWeight += a;
                }
            }
        }

        // Tight 0.4% / 99.6% percentiles preserve thin/small logos occupying even 1% of the icon.
        int pLo = percentile(hist, histWeight, 0.004);
        int pHi = percentile(hist, histWeight, 0.996);

        int centerSpan = 0;
        if (centerWeight > 0) {
            int cLo = percentile(centerHist, centerWeight, 0.005);
            int cHi = percentile(centerHist, centerWeight, 0.995);
            centerSpan = cHi - cLo;
        }

        double avgLum = totalLumSum / (double) totalWeight;
        double coverage = vpPixels > 0 ? (vpWeight / (255.0 * vpPixels)) : 0.0;
        double borderCoverage = borderPixels > 0 ? (borderWeight / (255.0 * borderPixels)) : 0.0;
        double whiteRatio = vpPixels > 0 ? (whiteWeight / (255.0 * vpPixels)) : 0.0;
        int borderLum = borderWeight > 0 ? (int) (borderLumSum / borderWeight) : -1;
        int borderAvgSat = borderWeight > 0 ? (int) (borderSatSum / borderWeight) : 0;
        int borderWhitenessP90 = borderWeight > 0 ? percentile(borderWhiteHist, borderWeight, 0.90) : 0;

        boolean solidBackground = coverage > 0.55 && borderCoverage >= 0.45;
        boolean whiteGlyphOnColor = false;
        boolean invert;

        if (solidBackground) {
            // Detect colored/gradient background with a distinct white glyph on top
            // (e.g. Instagram rainbow + white camera, WhatsApp green + white phone, Telegram blue + white plane).
            // A white glyph occupies a modest fraction (1.5%..36%), whereas a white background (like dm / banks)
            // has whiteRatio >= 0.36 or low-saturation bright border.
            boolean hasWhiteGlyph = (whiteRatio >= 0.015 && whiteRatio < 0.36);
            boolean coloredBorder = (borderAvgSat >= 58 && borderWhitenessP90 < 185);
            whiteGlyphOnColor = hasWhiteGlyph && coloredBorder;

            if (whiteGlyphOnColor) {
                invert = false;
            } else if (whiteRatio >= 0.36) {
                // Large white background (e.g. dm, white-card banks, calendar) -> invert so white turns dark/glass.
                invert = true;
            } else {
                boolean brightGlyphOnMidBg = (borderLum >= 0 && borderLum < 205 && pHi > borderLum + 35);
                invert = (borderLum >= 205) || (avgLum > 153.0 && !brightGlyphOnMidBg);
            }
        } else {
            // Glyph on transparent background: invert dark glyphs so they stand out.
            invert = avgLum < 89.25;
        }

        return new Stats(avgLum, coverage, borderCoverage, borderLum, borderAvgSat,
                borderWhitenessP90, whiteRatio, pLo, pHi, centerSpan, totalWeight,
                solidBackground, whiteGlyphOnColor, invert);
    }

    /** Convenience helper used for live/animated drawables. */
    public static boolean shouldInvert(int[] px, int width, int height, boolean adaptiveLayer) {
        return analyze(px, width, height, adaptiveLayer).invert;
    }

    /**
     * Recolors ARGB pixels in place.
     *
     * @param transparentPlate When true (Liquid Glass modes), solid-plate background pixels
     *                         fade cleanly to transparent alpha so the glass backdrop & wallpaper
     *                         shine through even on full-bleed icons like Instagram or dm.
     */
    public static void apply(int[] px, int width, int height, int dark, int tint,
                             boolean adaptiveLayer, boolean transparentPlate) {
        Stats s = analyze(px, width, height, adaptiveLayer);
        if (s.alphaWeight == 0) return;

        if (s.solidBackground && s.whiteGlyphOnColor) {
            applyWhiteGlyphSeparation(px, s, dark, tint, transparentPlate);
            return;
        }

        int lo = s.invert ? (255 - s.pHi) : s.pLo;
        int hi = s.invert ? (255 - s.pLo) : s.pHi;

        if (s.solidBackground && !s.invert && s.borderLum >= 0 && s.borderLum < hi - 30) {
            lo = Math.max(lo, s.borderLum);
        }

        int span = hi - lo;

        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int a = c >>> 24;
            if (a == 0) continue;

            int raw = lum(c);
            int l = s.invert ? (255 - raw) : raw;
            int outL;

            if (s.solidBackground) {
                if (span < 16) {
                    outL = 0;
                } else {
                    outL = clamp255(((l - lo) * 255) / span);
                }
            } else {
                // Glyph on transparent background
                if (span <= 0) {
                    outL = 255;
                } else if (span < 35) {
                    outL = clamp255(235 + ((l - lo) * 20) / span);
                } else {
                    int t = clamp255(((l - lo) * 255) / span);
                    int minOut = (lo < 35) ? 18 : 68;
                    outL = minOut + (t * (255 - minOut)) / 255;
                }
            }

            if (transparentPlate && s.solidBackground) {
                // Smooth alpha cutout: background plate becomes transparent glass, glyph stays solid tint.
                int cutAlpha = (a * smoothCutout(outL)) / 255;
                if (cutAlpha == 0) {
                    px[i] = 0;
                } else {
                    int colorL = Math.min(255, 110 + (outL * 145) / 255);
                    px[i] = (cutAlpha << 24) | mix(dark, tint, colorL);
                }
            } else {
                px[i] = (a << 24) | mix(dark, tint, outL);
            }
        }
    }

    /**
     * Separates a crisp white glyph from a saturated single-color or rainbow gradient background
     * (e.g. Instagram yellow-to-purple gradient + white camera) with zero bright corner bleed.
     */
    private static void applyWhiteGlyphSeparation(int[] px, Stats s, int dark, int tint,
                                                  boolean transparentPlate) {
        int floor = Math.max(108, Math.min(205, s.borderWhitenessP90 + 18));
        int span = Math.max(24, 252 - floor);

        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int a = c >>> 24;
            if (a == 0) continue;

            int wScore = whiteness(c);
            int outL = clamp255(((wScore - floor) * 255) / span);

            if (transparentPlate) {
                int cutAlpha = (a * smoothCutout(outL)) / 255;
                if (cutAlpha == 0) {
                    px[i] = 0;
                } else {
                    px[i] = (cutAlpha << 24) | (tint & 0xFFFFFF);
                }
            } else {
                px[i] = (a << 24) | mix(dark, tint, outL);
            }
        }
    }

    /** Standard opaque-plate overload. */
    public static void apply(int[] px, int width, int height, int dark, int tint, boolean adaptiveLayer) {
        apply(px, width, height, dark, tint, adaptiveLayer, false);
    }

    /** Backwards-compatible overload assuming square non-adaptive bitmap. */
    public static void apply(int[] px, int dark, int tint) {
        int side = (int) Math.round(Math.sqrt(px.length));
        if (side * side == px.length) {
            apply(px, side, side, dark, tint, false, false);
        } else {
            apply(px, px.length, 1, dark, tint, false, false);
        }
    }

    /** Maps background noise [0..14] to 0 alpha and ramps [14..220] smoothly to 255 alpha. */
    private static int smoothCutout(int outL) {
        if (outL <= 14) return 0;
        if (outL >= 220) return 255;
        return ((outL - 14) * 255) / (220 - 14);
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

    /** Computes a subtle dark background subtly tinted by the chosen hue. */
    public static int tintedBackgroundFor(int tintRgb) {
        return mix(0x141416, tintRgb & 0xFFFFFF, 26);
    }

    /** Computes a brighter luminous glyph shade for colored translucent glass backgrounds. */
    public static int luminousGlyphForGlass(int tintRgb) {
        return mix(tintRgb & 0xFFFFFF, 0xFFFFFF, 118);
    }

    private static int percentile(long[] hist, long total, double frac) {
        if (total <= 0) return 0;
        long target = (long) Math.floor(total * frac);
        long acc = 0;
        for (int i = 0; i < 256; i++) {
            acc += hist[i];
            if (acc > target) return i;
        }
        return 255;
    }

    private static int clamp255(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }
}
