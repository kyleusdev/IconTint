package io.icontint;

/**
 * Separates a monochrome foreground glyph from a smooth linear-gradient or bright solid plate
 * by fitting the plate color across the bounding box's 4 opaque edges and measuring per-pixel
 * RGB distance from the reconstructed plate.
 */
final class PlateSeparator {
    private static final int MAX_STEP = 28;
    private static final int TOLERANCE = 30;

    private PlateSeparator() {}

    static boolean apply(int[] px, int width, int height, int dark, int tint,
                         boolean adaptiveLayer, boolean transparentPlate) {
        if (width < 24 || height < 24 || px.length != width * height) {
            return false;
        }

        int insetX = adaptiveLayer ? width / 6 : 0;
        int insetY = adaptiveLayer ? height / 6 : 0;

        int minX = width, maxX = -1;
        int minY = height, maxY = -1;
        long opaqueCount = 0;

        for (int y = insetY; y < height - insetY; y++) {
            int row = y * width;
            for (int x = insetX; x < width - insetX; x++) {
                if ((px[row + x] >>> 24) >= 200) {
                    opaqueCount++;
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }

        int bw = (maxX - minX) + 1;
        int bh = (maxY - minY) + 1;
        int vpW = width - insetX * 2;
        int vpH = height - insetY * 2;
        if (maxX < 0 || bw * 4 < vpW * 3 || bh * 4 < vpH * 3
                || opaqueCount * 100L < (long) bw * (long) bh * 82L) {
            return false;
        }

        int margin = Math.max(2, Math.min(bw, bh) / 40);
        int[] leftEdge = new int[bh];
        int[] rightEdge = new int[bh];
        int[] topEdge = new int[bw];
        int[] bottomEdge = new int[bw];

        for (int dy = 0; dy < bh; dy++) {
            int y = minY + dy;
            leftEdge[dy] = firstOpaque(px, y * width + minX + margin, 1, bw / 2);
            rightEdge[dy] = firstOpaque(px, y * width + maxX - margin, -1, bw / 2);
        }
        for (int dx = 0; dx < bw; dx++) {
            int x = minX + dx;
            topEdge[dx] = firstOpaque(px, (minY + margin) * width + x, width, bh / 2);
            bottomEdge[dx] = firstOpaque(px, (maxY - margin) * width + x, -width, bh / 2);
        }

        double horizScore = (smooth(leftEdge) && smooth(rightEdge))
                ? (match(topEdge, leftEdge[0], rightEdge[0])
                        + match(bottomEdge, leftEdge[bh - 1], rightEdge[bh - 1])) / 2.0
                : 0.0;
        double vertScore = (smooth(topEdge) && smooth(bottomEdge))
                ? (match(leftEdge, topEdge[0], bottomEdge[0])
                        + match(rightEdge, topEdge[bw - 1], bottomEdge[bw - 1])) / 2.0
                : 0.0;

        if (Math.max(horizScore, vertScore) < 0.7) {
            return false;
        }

        boolean horizontal = horizScore >= vertScore;
        int minEdgeLum = 255;
        int maxEdgeLum = 0;
        long edgeLumSum = 0;
        int[] edgeA = horizontal ? leftEdge : topEdge;
        int[] edgeB = horizontal ? rightEdge : bottomEdge;
        for (int i = 0; i < edgeA.length; i++) {
            int la = Tint.lum(edgeA[i]);
            int lb = Tint.lum(edgeB[i]);
            minEdgeLum = Math.min(minEdgeLum, Math.min(la, lb));
            maxEdgeLum = Math.max(maxEdgeLum, Math.max(la, lb));
            edgeLumSum += la + lb;
        }
        // Only take over for real gradients (lum spread >= 35) or bright white plates (avg >= 205).
        if (maxEdgeLum - minEdgeLum < 35 && edgeLumSum / (edgeA.length * 2L) < 205L) {
            return false;
        }

        int[] distMap = new int[px.length];
        int[] distHist = new int[256];
        int fgCount = 0;

        for (int y = minY; y <= maxY; y++) {
            int row = y * width;
            for (int x = minX; x <= maxX; x++) {
                int idx = row + x;
                if ((px[idx] >>> 24) == 0) continue;

                int expectedBg = horizontal
                        ? Tint.mix(leftEdge[y - minY], rightEdge[y - minY], ((x - minX) * 255) / (bw - 1))
                        : Tint.mix(topEdge[x - minX], bottomEdge[x - minX], ((y - minY) * 255) / (bh - 1));
                int d = distance(px[idx], expectedBg);
                distMap[idx] = d;
                if (d > TOLERANCE) {
                    distHist[d]++;
                    fgCount++;
                }
            }
        }

        if (fgCount < (bw * bh) / 200) {
            return false;
        }

        // Find 95th percentile distance of foreground pixels
        int peakDist = 255;
        int acc = 0;
        while (peakDist > 0) {
            acc += distHist[peakDist];
            if (acc >= (fgCount / 20) + 1) break;
            peakDist--;
        }

        int hiDist = Math.max(70, (peakDist * 6) / 10);

        // Bail out if the separated foreground has wide multi-tone luminance variation (preserve rich shading via Tint)
        int[] fgLumHist = new int[256];
        int strongFgCount = 0;
        for (int i = 0; i < px.length; i++) {
            if (distMap[i] >= hiDist && (px[i] >>> 24) >= 200) {
                fgLumHist[Tint.lum(px[i])]++;
                strongFgCount++;
            }
        }
        if (strongFgCount > 0 && percentile(fgLumHist, strongFgCount, 90) - percentile(fgLumHist, strongFgCount, 10) > 40) {
            return false;
        }

        for (int i = 0; i < px.length; i++) {
            int a = px[i] >>> 24;
            if (a == 0) continue;
            int outL = Math.max(0, Math.min(255, ((distMap[i] - 15) * 255) / (hiDist - 15)));
            if (transparentPlate) {
                int cut = (a * Tint.smoothCutout(outL)) / 255;
                px[i] = cut == 0 ? 0 : (cut << 24) | Tint.mix(dark, tint, 115 + (outL * 140) / 255);
            } else {
                px[i] = (a << 24) | Tint.mix(dark, tint, outL);
            }
        }
        return true;
    }

    private static int percentile(int[] hist, int total, int pct) {
        int acc = 0;
        for (int i = 0; i < 256; i++) {
            acc += hist[i];
            if ((long) acc * 100L >= (long) total * (long) pct) {
                return i;
            }
        }
        return 255;
    }

    private static int firstOpaque(int[] px, int start, int step, int maxSteps) {
        int idx = start;
        for (int k = 0; k < maxSteps; k++) {
            if ((px[idx] >>> 24) >= 200) {
                return px[idx] & 0xFFFFFF;
            }
            idx += step;
        }
        return 0;
    }

    private static int distance(int c1, int c2) {
        int dr = Math.abs(((c1 >> 16) & 0xFF) - ((c2 >> 16) & 0xFF));
        int dg = Math.abs(((c1 >> 8) & 0xFF) - ((c2 >> 8) & 0xFF));
        int db = Math.abs((c1 & 0xFF) - (c2 & 0xFF));
        return Math.max(dr, Math.max(dg, db));
    }

    private static boolean smooth(int[] edge) {
        int step = Math.max(1, edge.length / 48);
        for (int i = step * 2; i < edge.length - step * 2; i += step) {
            if (distance(edge[i], edge[i - step]) > MAX_STEP) {
                return false;
            }
        }
        return true;
    }

    private static double match(int[] edge, int startColor, int endColor) {
        int ok = 0;
        for (int i = 0; i < edge.length; i++) {
            int expected = Tint.mix(startColor, endColor, (i * 255) / (edge.length - 1));
            if (distance(edge[i], expected) <= TOLERANCE) {
                ok++;
            }
        }
        return (double) ok / (double) edge.length;
    }
}
