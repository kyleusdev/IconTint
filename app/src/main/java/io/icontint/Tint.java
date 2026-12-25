package io.icontint;

/**
 * Pure ARGB pixel tinting math with zero Android dependencies.
 *
 * Handles:
 *  - Transparent-background glyphs (white, dark, flat-colored, shaded 3D with gamma lift)
 *  - Solid backgrounds of ANY brightness via universal background-vs-logo polarity
 *    (`borderLum > mid` -> invert so Rust+/Faceit/Camera/Rossmann/white plates never turn bright gray)
 *  - Saturated gradient plates with white glyphs (Instagram) without breaking uniform-bg
 *    multi-color badges (Lidl Plus)
 *  - Light pastel/white backgrounds with colored waves (`dm`) via `lightRatio`
 *  - Small logos (< 5% area) using 0.4% / 99.6% histogram percentiles
 *  - Transparent alpha-cutout output for true translucent Liquid Glass modes
 */
public final class Tint {
    private Tint() {}

    public static final class Stats {
        public final double avgLum;           // 0..255 alpha-weighted luminance
        public final double coverage;         // 0..1 visible viewport alpha coverage
        public final double borderCoverage;   // 0..1 perimeter alpha coverage
        public final int borderLum;           // 0..255, or -1 if perimeter is transparent
        public final int borderLumP10;        // 10th percentile border luminance
        public final int borderLumP90;        // 90th percentile border luminance
        public final int borderAvgSat;        // 0..255 average saturation along border
        public final int borderWhitenessP90;  // 0..255 90th percentile whiteness along border
        public final double whiteRatio;       // 0..1 fraction of viewport pixels near pure white
        public final double lightRatio;       // 0..1 fraction of viewport pixels bright (>= 195)
        public final int pLo;                 // ~0.4% percentile luminance (inner viewport)
        public final int pHi;                 // ~99.6% percentile luminance (inner viewport)
        public final int p94;                 // 94th percentile luminance (for 3D shaded glyphs)
        public final int centerSpan;          // contrast span in central 55% of viewport
        public final long alphaWeight;
        public final boolean solidBackground;
        public final boolean whiteGlyphOnGradient;
        public final boolean invert;

        Stats(double avgLum, double coverage, double borderCoverage, int borderLum,
              int borderLumP10, int borderLumP90, int borderAvgSat, int borderWhitenessP90,
              double whiteRatio, double lightRatio, int pLo, int pHi, int p94, int centerSpan,
              long alphaWeight, boolean solidBackground, boolean whiteGlyphOnGradient, boolean invert) {
            this.avgLum = avgLum;
            this.coverage = coverage;
            this.borderCoverage = borderCoverage;
            this.borderLum = borderLum;
            this.borderLumP10 = borderLumP10;
            this.borderLumP90 = borderLumP90;
            this.borderAvgSat = borderAvgSat;
            this.borderWhitenessP90 = borderWhitenessP90;
            this.whiteRatio = whiteRatio;
            this.lightRatio = lightRatio;
            this.pLo = pLo;
            this.pHi = pHi;
            this.p94 = p94;
            this.centerSpan = centerSpan;
            this.alphaWeight = alphaWeight;
            this.solidBackground = solidBackground;
            this.whiteGlyphOnGradient = whiteGlyphOnGradient;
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

    /** Checks whether a monochrome layer is actually a full-bleed opaque image. */
    public static boolean isFullBleedOpaque(int[] px, int width, int height, boolean adaptiveLayer) {
        Stats s = analyze(px, width, height, adaptiveLayer);
        return s.alphaWeight > 0 && s.coverage > 0.90 && s.borderCoverage > 0.85;
    }

    /**
     * Returns true when a foreground layer carries virtually no inner visual detail
     * (flat solid plate or edge-only frame) so the caller should composite the full icon.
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
            return new Stats(0, 0, 0, -1, 0, 0, 0, 0, 0, 0, 0, 255, 255, 0, 0, false, false, false);
        }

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
        long lightWeight = 0;

        long borderWeight = 0;
        long borderLumSum = 0;
        long borderSatSum = 0;
        long borderPixels = 0;
        long[] borderLumHist = new long[256];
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
                    if (a >= 128 && l >= 195) {
                        lightWeight += a;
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
                    borderLumHist[l] += a;
                    borderWhiteHist[whiteness(c)] += a;
                }
            }
        }

        if (totalWeight == 0) {
            return new Stats(0, 0, 0, -1, 0, 0, 0, 0, 0, 0, 0, 255, 255, 0, 0, false, false, false);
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

        int pLo = percentile(hist, histWeight, 0.004);
        int pHi = percentile(hist, histWeight, 0.996);
        int p94 = percentile(hist, histWeight, 0.94);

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
        double lightRatio = vpPixels > 0 ? (lightWeight / (255.0 * vpPixels)) : 0.0;
        int borderLum = borderWeight > 0 ? (int) (borderLumSum / borderWeight) : -1;
        int borderLumP10 = borderWeight > 0 ? percentile(borderLumHist, borderWeight, 0.10) : 0;
        int borderLumP90 = borderWeight > 0 ? percentile(borderLumHist, borderWeight, 0.90) : 0;
        int borderAvgSat = borderWeight > 0 ? (int) (borderSatSum / borderWeight) : 0;
        int borderWhitenessP90 = borderWeight > 0 ? percentile(borderWhiteHist, borderWeight, 0.90) : 0;

        boolean solidBackground = coverage > 0.55 && borderCoverage >= 0.45;
        boolean whiteGlyphOnGradient = false;
        boolean invert;

        if (solidBackground) {
            // 1. Saturated BRIGHT GRADIENT background + distinct white glyph (e.g. Instagram):
            //    Strictly require a real luminance gradient along the border so uniform colored icons
            //    with multi-color badges (like Lidl Plus on uniform blue) keep all colored inner parts.
            boolean hasGradientBorder = (borderLumP90 - borderLumP10) >= 38 && borderLumP90 >= 100;
            boolean hasWhiteGlyph = (whiteRatio >= 0.015 && whiteRatio < 0.36);
            boolean coloredBorder = (borderAvgSat >= 90 && borderWhitenessP90 < 185);
            whiteGlyphOnGradient = hasGradientBorder && hasWhiteGlyph && coloredBorder;

            if (whiteGlyphOnGradient) {
                invert = false;
            } else if (whiteRatio >= 0.36 || (lightRatio >= 0.42 && pLo < 75)) {
                // Large white or bright pastel background with dark glyph (e.g. dm, white-plate banks).
                invert = true;
            } else if (borderLum >= 0) {
                // Area-weighted polarity rule for solid-plate icons:
                // Compare how much of the inner icon is significantly BRIGHTER vs DARKER than `borderLum`.
                // This prevents a tiny 1% dark accent (like Samsung Notes's black pencil tip on orange bg
                // with a big white pencil) from falsely inverting the whole icon, while reliably inverting
                // Rust+ (red bg + black logo), Faceit (orange bg + black arrow), Camera, Rossmann, and Snapchat!
                long brighterWeight = 0;
                long darkerWeight = 0;
                int hiThresh = Math.min(255, borderLum + 26);
                int loThresh = Math.max(0, borderLum - 26);
                for (int lv = hiThresh; lv < 256; lv++) brighterWeight += hist[lv];
                for (int lv = 0; lv <= loThresh; lv++) darkerWeight += hist[lv];

                if (borderLum >= 205) {
                    invert = true;
                } else if (brighterWeight > 0 || darkerWeight > 0) {
                    invert = darkerWeight > brighterWeight;
                } else {
                    invert = avgLum > 153.0;
                }
            } else {
                invert = avgLum > 153.0;
            }
        } else {
            // Glyph on transparent background: invert dark glyphs so they stand out.
            invert = avgLum < 89.25;
        }

        return new Stats(avgLum, coverage, borderCoverage, borderLum, borderLumP10, borderLumP90,
                borderAvgSat, borderWhitenessP90, whiteRatio, lightRatio, pLo, pHi, p94, centerSpan,
                totalWeight, solidBackground, whiteGlyphOnGradient, invert);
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
     *                         shine through even on full-bleed icons.
     */
    public static void apply(int[] px, int width, int height, int dark, int tint,
                             boolean adaptiveLayer, boolean transparentPlate) {
        Stats s = analyze(px, width, height, adaptiveLayer);
        if (s.alphaWeight == 0) return;

        if (s.solidBackground && s.whiteGlyphOnGradient) {
            applyWhiteGlyphSeparation(px, s, dark, tint, transparentPlate);
            return;
        }
        if (PlateSeparator.apply(px, width, height, dark, tint, adaptiveLayer, transparentPlate)) {
            return;
        }

        int lo, hi;
        if (s.solidBackground) {
            lo = s.invert ? (255 - s.pHi) : s.pLo;
            hi = s.invert ? (255 - s.pLo) : s.pHi;
            int bgMapped = s.invert ? (255 - s.borderLum) : s.borderLum;
            if (s.borderLum >= 0 && bgMapped < hi - 28) {
                lo = Math.max(lo, bgMapped);
            }
        } else {
            // For transparent-bg glyphs, anchor highlight to p94 so a tiny 1% white specular glint
            // on a 3D colored icon (Samsung Notes, Messages, Paper Plane) doesn't crush the body dim.
            lo = s.invert ? (255 - s.pHi) : s.pLo;
            hi = s.invert ? (255 - s.pLo) : Math.max(s.p94, s.pLo);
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
                    double norm = clamp255(((l - lo) * 255) / span) / 255.0;
                    // Smooth gamma lift brightens mid-tone 3D colored glyphs while preserving deep shadows
                    double lifted = Math.pow(norm, 0.62);
                    int minOut = (lo < 30) ? 24 : 76;
                    outL = clamp255(minOut + (int) Math.round(lifted * (255 - minOut)));
                }
            }

            if (transparentPlate && s.solidBackground) {
                int cutAlpha = (a * smoothCutout(outL)) / 255;
                if (cutAlpha == 0) {
                    px[i] = 0;
                } else {
                    int colorL = Math.min(255, 115 + (outL * 140) / 255);
                    px[i] = (cutAlpha << 24) | mix(dark, tint, colorL);
                }
            } else {
                px[i] = (a << 24) | mix(dark, tint, outL);
            }
        }
    }

    /**
     * Separates a crisp white glyph from a saturated gradient background (Instagram)
     * with zero bright yellow/orange corner bleed.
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

    /**
     * Safety pass over an already tinted glyph layer: if it came out as a bright plate with
     * dark details (white squircle with black text), flips it to a tinted glyph on a dark plate.
     * Works on the output, so it does not matter which drawable path produced the layer.
     * Holes enclosed by the plate become the glyph; transparency connected to the edge stays.
     *
     * @return true if the layer was flipped
     */
    public static boolean fixBrightPlate(int[] px, int width, int height, int dark, int tint,
                                         boolean adaptiveLayer, boolean transparentPlate) {
        int darkL = lum(0xFF000000 | dark);
        int range = lum(0xFF000000 | tint) - darkL;
        if (range < 40 || px.length != width * height) return false;

        int ix = adaptiveLayer ? width / 6 : 0;
        int iy = adaptiveLayer ? height / 6 : 0;
        int band = Math.max(2, Math.min(width - 2 * ix, height - 2 * iy) / 12);

        // t: how far each pixel sits on the dark -> tint axis, transparency counting as dark
        int[] t = new int[px.length];
        long all = 0, bright = 0, edgeAll = 0, edgeBright = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = y * width + x;
                int a = px[i] >>> 24;
                t[i] = clamp255((lum(px[i]) - darkL) * 255 / range) * a / 255;
                if (x < ix || x >= width - ix || y < iy || y >= height - iy) continue;
                boolean isBright = t[i] >= 150;
                all++;
                if (isBright) bright++;
                if (x < ix + band || x >= width - ix - band
                        || y < iy + band || y >= height - iy - band) {
                    edgeAll++;
                    if (isBright) edgeBright++;
                }
            }
        }
        // A plate reaches the edges. Big round logos (Telegram) do not, so they stay as is.
        if (all == 0 || bright * 100 < all * 50 || edgeBright * 100 < edgeAll * 60) return false;

        boolean[] outside = floodOutside(px, width, height);
        for (int i = 0; i < px.length; i++) {
            if (outside[i]) {
                px[i] = 0;
                continue;
            }
            int outL = 255 - t[i];
            // enclosed holes turn opaque, plate edges keep their alpha
            int a = Math.max(px[i] >>> 24, outL);
            if (transparentPlate) {
                int cut = (a * smoothCutout(outL)) / 255;
                px[i] = cut == 0 ? 0 : (cut << 24) | mix(dark, tint, 115 + (outL * 140) / 255);
            } else {
                px[i] = (a << 24) | mix(dark, tint, outL);
            }
        }
        return true;
    }

    /**
     * Detects semi-transparent plate-like monochrome layers (e.g. a soft translucent backdrop
     * covering the border) so IconTinter skips them in favor of the richer foreground layer.
     */
    public static boolean looksLikePlate(int[] px, int width, int height) {
        int ix = width / 6;
        int iy = height / 6;
        int band = Math.max(2, (width - ix * 2) / 12);

        long visible = 0;
        long semi = 0;
        for (int y = iy; y < height - iy; y++) {
            int row = y * width;
            for (int x = ix; x < width - ix; x++) {
                int a = px[row + x] >>> 24;
                if (a >= 24) {
                    visible++;
                    if (a < 232) semi++;
                }
            }
        }
        if (semi * 100L < visible * 15L) {
            return false;
        }

        long edgeAll = 0;
        long edgeVis = 0;
        for (int y = iy; y < height - iy; y++) {
            int row = y * width;
            for (int x = ix; x < width - ix; x++) {
                if (x < ix + band || x >= width - ix - band
                        || y < iy + band || y >= height - iy - band) {
                    edgeAll++;
                    if ((px[row + x] >>> 24) >= 64) edgeVis++;
                }
            }
        }
        return edgeAll > 0 && edgeVis * 100L >= edgeAll * 55L;
    }

    /**
     * Checks whether a tinted layer collapsed a wide-contrast region of the original composite
     * into a large flat bright area (>= 25% of viewport), indicating lost inner detail.
     */
    public static boolean lostDetail(int[] tinted, int[] composite, int width, int height, int tintRgb) {
        int ix = width / 6;
        int iy = height / 6;
        int brightThresh = (lum(0xFF000000 | tintRgb) * 3) / 4;
        int[] compHist = new int[256];
        int count = 0;

        for (int y = iy; y < height - iy; y++) {
            int row = y * width;
            for (int x = ix; x < width - ix; x++) {
                int i = row + x;
                if ((tinted[i] >>> 24) >= 200 && lum(tinted[i]) >= brightThresh) {
                    compHist[lum(composite[i])]++;
                    count++;
                }
            }
        }

        int vpArea = (width - ix * 2) * (height - iy * 2);
        if (count * 4 < vpArea) {
            return false;
        }
        long[] h = histogram(compHist);
        return percentile(h, count, 0.95) - percentile(h, count, 0.05) >= 40;
    }

    private static long[] histogram(int[] counts) {
        long[] out = new long[counts.length];
        for (int i = 0; i < counts.length; i++) {
            out[i] = counts[i];
        }
        return out;
    }

    /** Marks the mostly transparent pixels that are connected to the image edge. */
    private static boolean[] floodOutside(int[] px, int width, int height) {
        boolean[] seen = new boolean[px.length];
        int[] stack = new int[px.length];
        int n = 0;
        for (int i = 0; i < px.length; i++) {
            int x = i % width, y = i / width;
            if ((x == 0 || y == 0 || x == width - 1 || y == height - 1) && (px[i] >>> 24) < 128) {
                seen[i] = true;
                stack[n++] = i;
            }
        }
        while (n > 0) {
            int i = stack[--n];
            int x = i % width;
            int[] next = {x > 0 ? i - 1 : -1, x < width - 1 ? i + 1 : -1, i - width, i + width};
            for (int j : next) {
                if (j >= 0 && j < px.length && !seen[j] && (px[j] >>> 24) < 128) {
                    seen[j] = true;
                    stack[n++] = j;
                }
            }
        }
        return seen;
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

    /** Maps background noise [0..14] to 0 alpha and ramps [14..215] smoothly to 255 alpha. */
    static int smoothCutout(int outL) {
        if (outL <= 14) return 0;
        if (outL >= 215) return 255;
        return ((outL - 14) * 255) / (215 - 14);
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

    /**
     * Returns true if the visible pixels inside the viewport carry meaningful brand color
     * (e.g. Gmail/Google/Play/YouTube/McDonald's) rather than being monochrome white/black/gray.
     */
    public static boolean isColorful(int[] px, int width, int height, boolean adaptiveLayer) {
        if (px == null || px.length == 0 || width <= 0 || height <= 0) return false;
        int ix = adaptiveLayer ? (width / 6) : 0;
        int iy = adaptiveLayer ? (height / 6) : 0;
        long totalW = 0;
        long satSum = 0;
        long vibrantW = 0;
        for (int y = iy; y < height - iy; y++) {
            int row = y * width;
            for (int x = ix; x < width - ix; x++) {
                int c = px[row + x];
                int a = c >>> 24;
                if (a < 32) continue;
                int s = sat(c);
                int l = lum(c);
                totalW += a;
                satSum += (long) s * a;
                if (s >= 82 && l >= 28) {
                    vibrantW += a;
                }
            }
        }
        if (totalW == 0) return false;
        double avgSat = satSum / (double) totalW;
        double vibrantFrac = vibrantW / (double) totalW;
        return avgSat >= 44.0 || vibrantFrac >= 0.10;
    }

    /**
     * Extracts the dominant brand color from an icon background/plate and boosts very dark
     * brand shades so they stay luminous on dark/glass icon backgrounds. Returns -1 if achromatic.
     */
    public static int extractBrandColor(int[] px, int width, int height) {
        if (px == null || px.length == 0) return -1;
        long rSum = 0, gSum = 0, bSum = 0, wSum = 0;
        int step = Math.max(1, (width * height) / 4096);
        for (int i = 0; i < px.length; i += step) {
            int c = px[i];
            int a = c >>> 24;
            if (a < 64) continue;
            int s = sat(c);
            int l = lum(c);
            if (s < 52 || l < 18) continue;
            long w = (long) a * s;
            rSum += ((c >> 16) & 0xFF) * w;
            gSum += ((c >> 8) & 0xFF) * w;
            bSum += (c & 0xFF) * w;
            wSum += w;
        }
        if (wSum == 0) return -1;
        int r = (int) (rSum / wSum);
        int g = (int) (gSum / wSum);
        int b = (int) (bSum / wSum);
        return liftForDarkSurface((r << 16) | (g << 8) | b);
    }

    /** Returns true if a background pixel array has significant multi-color gradient variation (e.g. Instagram). */
    public static boolean isColorfulGradient(int[] px, int width, int height) {
        if (px == null || px.length == 0) return false;
        int minR = 255, maxR = 0, minG = 255, maxG = 0, minB = 255, maxB = 0;
        int vibrant = 0;
        int step = Math.max(1, (width * height) / 2048);
        for (int i = 0; i < px.length; i += step) {
            int c = px[i];
            if ((c >>> 24) < 128) continue;
            if (sat(c) < 60) continue;
            vibrant++;
            int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
            if (r < minR) minR = r; if (r > maxR) maxR = r;
            if (g < minG) minG = g; if (g > maxG) maxG = g;
            if (b < minB) minB = b; if (b > maxB) maxB = b;
        }
        if (vibrant < 16) return false;
        int spread = (maxR - minR) + (maxG - minG) + (maxB - minB);
        return spread >= 210;
    }

    /**
     * iOS 18 Dark Icons / Colorful Glass mode:
     * Preserves native app brand colors while removing light/solid plates cleanly to alpha=0,
     * and colorizes white/black glyphs with the app's own background brand color or gradient!
     *
     * @param bgPx Optional AdaptiveIconDrawable background pixels (same w*h) to sample brand color/gradient.
     */
    public static void applyOriginalColors(int[] px, int[] bgPx, int width, int height,
                                           int targetBgRgb, boolean adaptiveLayer) {
        Stats s = analyze(px, width, height, adaptiveLayer);
        if (s.alphaWeight == 0) return;

        boolean darkSurface = lum(0xFF000000 | (targetBgRgb & 0xFFFFFF)) < 155;
        int neutralGlyph = darkSurface ? 0xF2F2F7 : 0x1C1C1E;

        // Case A: Glyph on transparent background (most AdaptiveIconDrawable foregrounds)
        if (!s.solidBackground) {
            if (isColorful(px, width, height, adaptiveLayer)) {
                // Keep real brand colors! Gently lift ultra-dark pixels when placed on a dark surface.
                if (darkSurface && s.avgLum < 75.0) {
                    for (int i = 0; i < px.length; i++) {
                        int c = px[i];
                        int a = c >>> 24;
                        if (a == 0) continue;
                        px[i] = (a << 24) | liftForDarkSurface(c & 0xFFFFFF);
                    }
                }
                return;
            }
            // Achromatic foreground (white Phone on green bg, white Instagram camera on rainbow bg,
            // black X on white bg): pull native brand gradient or brand color from background!
            if (bgPx != null && bgPx.length == px.length && isColorfulGradient(bgPx, width, height)) {
                for (int i = 0; i < px.length; i++) {
                    int c = px[i];
                    int a = c >>> 24;
                    if (a == 0) continue;
                    int l = s.invert ? (255 - lum(c)) : lum(c);
                    int brand = liftForDarkSurface(bgPx[i] & 0xFFFFFF);
                    int col = mix(mix(brand, 0x000000, 140), brand, Math.min(255, 85 + (l * 170) / 255));
                    px[i] = (a << 24) | col;
                }
                return;
            }
            int brand = (bgPx != null) ? extractBrandColor(bgPx, width, height) : -1;
            int glyphColor = brand >= 0 ? brand : neutralGlyph;
            apply(px, width, height, darkSurface ? 0x1C1C1E : 0xF2F2F7, glyphColor, adaptiveLayer, false);
            return;
        }

        // Case B: Solid-plate icon (e.g. Instagram full-bleed, Rust+, Faceit, dm, Lidl Plus, banks)
        boolean plateIsGradient = isColorfulGradient(px, width, height);
        int plateBrand = extractBrandColor(px, width, height);

        // Compute alpha cutout mask of the foreground glyph from the solid plate
        int[] maskBuf = px.clone();
        apply(maskBuf, width, height, 0x000000, 0xFFFFFF, adaptiveLayer, true);

        // Check whether the extracted glyph itself carries original brand colors (e.g. dm, Google, Lidl Plus)
        long fgW = 0, fgSatSum = 0, fgVibW = 0;
        for (int i = 0; i < px.length; i++) {
            int ma = maskBuf[i] >>> 24;
            if (ma < 96) continue;
            int sc = sat(px[i]);
            fgW += ma;
            fgSatSum += (long) sc * ma;
            if (sc >= 75 && lum(px[i]) >= 28) fgVibW += ma;
        }
        boolean extractedGlyphIsColorful = fgW > 0 && ((fgSatSum / (double) fgW) >= 48.0 || (fgVibW / (double) fgW) >= 0.14);

        for (int i = 0; i < px.length; i++) {
            int cutAlpha = maskBuf[i] >>> 24;
            if (cutAlpha == 0) {
                px[i] = 0;
                continue;
            }
            int orig = px[i] & 0xFFFFFF;
            if (extractedGlyphIsColorful) {
                // Keep real original colors of the logo (boosted slightly if very dark on dark bg)
                int col = (darkSurface && lum(0xFF000000 | orig) < 62) ? liftForDarkSurface(orig) : orig;
                px[i] = (cutAlpha << 24) | col;
            } else if (plateIsGradient && s.whiteGlyphOnGradient) {
                // Rainbow plate + white camera (Instagram) -> rainbow camera on dark/glass!
                // Sample nearby gradient color from border/brand fallback if pixel itself is white
                int col = plateBrand >= 0 ? plateBrand : neutralGlyph;
                if (bgPx != null && bgPx.length == px.length && sat(bgPx[i]) >= 60) {
                    col = liftForDarkSurface(bgPx[i] & 0xFFFFFF);
                } else {
                    int y = i / width;
                    int x = i % width;
                    // Sample color radially outward from edge along same diagonal
                    int sx = x < width / 2 ? 2 : width - 3;
                    int sy = y < height / 2 ? 2 : height - 3;
                    int edgeCol = px[sy * width + sx] & 0xFFFFFF;
                    if (sat(0xFF000000 | edgeCol) >= 60) {
                        col = liftForDarkSurface(edgeCol);
                    }
                }
                px[i] = (cutAlpha << 24) | col;
            } else if (plateBrand >= 0) {
                // Colored plate + white/black glyph (Rust+ red/black, Faceit orange/black, WhatsApp green/white)
                // -> brand-colored glyph on dark/glass!
                px[i] = (cutAlpha << 24) | plateBrand;
            } else {
                // Pure monochrome plate (black logo on white plate) -> crisp white/dark glyph
                px[i] = (cutAlpha << 24) | neutralGlyph;
            }
        }
    }

    /** Lifts overly dark saturated colors so they pop cleanly on dark/glass surfaces without washing hue. */
    public static int liftForDarkSurface(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        int max = Math.max(r, Math.max(g, b));
        if (max == 0) return 0xE5E5EA;
        if (max < 210) {
            // Scale brightness up preserving exact hue & saturation
            int scale = (225 * 256) / Math.max(1, max);
            r = Math.min(255, (r * scale) >> 8);
            g = Math.min(255, (g * scale) >> 8);
            b = Math.min(255, (b * scale) >> 8);
        }
        // Gentle lift if luminance is still low (e.g. deep pure blue #0030E0)
        int out = (r << 16) | (g << 8) | b;
        if (lum(0xFF000000 | out) < 75) {
            out = mix(out, 0xFFFFFF, 55);
        }
        return out;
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
