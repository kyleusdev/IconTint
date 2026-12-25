import io.icontint.Tint;
import java.util.Arrays;

/**
 * Standalone unit & regression tests for IconTint's pixel math, gradient separation,
 * small-logo preservation, flat-foreground detection, and Liquid Glass alpha cutout.
 */
public final class TintTest {
    private static final int BG = 0x1C1C1E;
    private static final int TINT = 0x0A84FF;
    private static int passed = 0;

    public static void main(String[] args) {
        testHexParsingAndFormatting();
        testWhiteGlyphOnTransparent();
        testDarkGlyphOnTransparentInverts();
        testFlatColoredGlyphOnTransparentStaysBright();
        testMultiToneGlyphOnTransparentPreservesContrast();
        testWhiteSolidPlateInverts();
        testAdaptiveWhiteCircleInViewportInverts();
        testColoredSolidPlateWithWhiteLogoDoesNotInvert();
        testDarkSolidPlateWithRedLogoStretchesBright();
        testAlphaPreserved();
        testFullBleedMonochromeGuard();
        testInstagramGradientHasZeroYellowCornerBleed();
        testDmWhiteBackgroundWithColoredSwooshInvertsCleanly();
        testTinyLogoLessThanThreePercentSurvives();
        testFlatAndFrameOnlyForegroundDetected();
        testLiquidGlassTransparentPlateCutout();
        System.out.println("ALL " + passed + " TESTS PASSED.");
    }

    private static void testHexParsingAndFormatting() {
        assertEq(0x0A84FF, Tint.parseHexColor("0A84FF", 0), "basic hex");
        assertEq(0xFF9F0A, Tint.parseHexColor("#ff9f0a", 0), "lowercase with #");
        assertEq(0x123456, Tint.parseHexColor("  123456 ", 0), "trimmed hex");
        assertEq(0x0A84FF, Tint.parseHexColor("bad", 0x0A84FF), "invalid short");
        assertEq(0x0A84FF, Tint.parseHexColor("GGGGGG", 0x0A84FF), "invalid chars");
        assertEq(0x0A84FF, Tint.parseHexColor(null, 0x0A84FF), "null fallback");
        if (!"0A84FF".equals(Tint.formatHex(0x0A84FF))) fail("formatHex mismatch");
        passed++;
    }

    private static void testWhiteGlyphOnTransparent() {
        int n = 108;
        int[] px = new int[n * n];
        fillRect(px, n, 36, 36, 72, 72, 0xFFFFFFFF);
        Tint.Stats s = Tint.analyze(px, n, n, true);
        assertFalse(s.invert, "white glyph should not invert");
        assertFalse(s.solidBackground, "white glyph is not solid bg");
        Tint.apply(px, n, n, BG, TINT, true);
        assertEq(0x00000000, px[0], "transparent stays transparent");
        int center = px[54 * n + 54];
        assertEq(0xFF, center >>> 24, "opaque alpha kept");
        assertTrue(colorDistance(center & 0xFFFFFF, TINT) < 25, "white glyph maps near full tint");
        passed++;
    }

    private static void testDarkGlyphOnTransparentInverts() {
        int n = 108;
        int[] px = new int[n * n];
        fillRect(px, n, 36, 36, 72, 72, 0xFF101010);
        Tint.Stats s = Tint.analyze(px, n, n, true);
        assertTrue(s.invert, "dark glyph on transparent must invert");
        Tint.apply(px, n, n, BG, TINT, true);
        int center = px[54 * n + 54] & 0xFFFFFF;
        assertTrue(colorDistance(center, TINT) < 25, "inverted black glyph becomes bright tint");
        passed++;
    }

    private static void testFlatColoredGlyphOnTransparentStaysBright() {
        int n = 108;
        int[] px = new int[n * n];
        fillRect(px, n, 36, 36, 72, 72, 0xFFE53935);
        Tint.apply(px, n, n, BG, TINT, true);
        int center = px[54 * n + 54] & 0xFFFFFF;
        assertTrue(colorDistance(center, TINT) < 35, "flat red glyph stays bright, not murky gray");
        passed++;
    }

    private static void testMultiToneGlyphOnTransparentPreservesContrast() {
        int n = 108;
        int[] px = new int[n * n];
        fillRect(px, n, 28, 34, 80, 74, 0xFFE53935);
        fillRect(px, n, 46, 46, 62, 62, 0xFFFFFFFF);
        Tint.apply(px, n, n, BG, TINT, true);
        int bodyLum = Tint.lum(px[36 * n + 32]);
        int playLum = Tint.lum(px[54 * n + 54]);
        assertTrue(playLum > bodyLum + 30, "white play button stays brighter than red body");
        assertTrue(bodyLum > Tint.lum(0xFF000000 | BG) + 12, "red body stays visible against #1C1C1E");
        passed++;
    }

    private static void testWhiteSolidPlateInverts() {
        int n = 100;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFFFFFFFF);
        fillRect(px, n, 30, 30, 70, 70, 0xFF1A237E);
        Tint.Stats s = Tint.analyze(px, n, n, false);
        assertTrue(s.solidBackground, "solid plate detected");
        assertTrue(s.invert, "white plate must invert");
        Tint.apply(px, n, n, BG, TINT, false);
        assertEq(BG, px[2 * n + 2] & 0xFFFFFF, "white plate turns into #1C1C1E");
        assertEq(TINT, px[50 * n + 50] & 0xFFFFFF, "dark logo turns into #0A84FF");
        passed++;
    }

    private static void testAdaptiveWhiteCircleInViewportInverts() {
        int n = 108;
        int[] px = new int[n * n];
        fillRect(px, n, 18, 18, 90, 90, 0xFFFFFFFF);
        fillRect(px, n, 40, 40, 68, 68, 0xFF202020);
        Tint.Stats s = Tint.analyze(px, n, n, true);
        assertTrue(s.solidBackground, "adaptive 72dp white plate detected via viewport coverage");
        assertTrue(s.invert, "adaptive 72dp white plate must invert");
        Tint.apply(px, n, n, BG, TINT, true);
        assertEq(BG, px[22 * n + 22] & 0xFFFFFF, "white viewport plate becomes #1C1C1E");
        assertEq(TINT, px[54 * n + 54] & 0xFFFFFF, "center glyph becomes #0A84FF");
        passed++;
    }

    private static void testColoredSolidPlateWithWhiteLogoDoesNotInvert() {
        int n = 100;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFF25D366);
        fillRect(px, n, 30, 30, 70, 70, 0xFFFFFFFF);
        Tint.Stats s = Tint.analyze(px, n, n, false);
        assertTrue(s.solidBackground, "green squircle is solid bg");
        assertFalse(s.invert, "colored bg + white logo must NOT invert white to dark");
        Tint.apply(px, n, n, BG, TINT, false);
        assertEq(BG, px[2 * n + 2] & 0xFFFFFF, "green background drops to #1C1C1E");
        assertEq(TINT, px[50 * n + 50] & 0xFFFFFF, "white logo rises to #0A84FF");
        passed++;
    }

    private static void testDarkSolidPlateWithRedLogoStretchesBright() {
        int n = 100;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFF0A0A0A);
        fillRect(px, n, 35, 25, 65, 75, 0xFFE50914);
        Tint.Stats s = Tint.analyze(px, n, n, false);
        assertFalse(s.invert, "dark bg + colored logo should not invert");
        Tint.apply(px, n, n, BG, TINT, false);
        assertEq(BG, px[2 * n + 2] & 0xFFFFFF, "black bg maps to #1C1C1E");
        assertEq(TINT, px[50 * n + 50] & 0xFFFFFF, "red N stretches cleanly to full tint");
        passed++;
    }

    private static void testAlphaPreserved() {
        int n = 32;
        int[] px = new int[n * n];
        px[16 * n + 16] = 0x80FFFFFF;
        px[16 * n + 17] = 0x40FFFFFF;
        Tint.apply(px, n, n, BG, TINT, false);
        assertEq(0x80, px[16 * n + 16] >>> 24, "half alpha preserved");
        assertEq(0x40, px[16 * n + 17] >>> 24, "quarter alpha preserved");
        assertEq(0x00, px[0] >>> 24, "zero alpha preserved");
        passed++;
    }

    private static void testFullBleedMonochromeGuard() {
        int n = 108;
        int[] normalMono = new int[n * n];
        fillRect(normalMono, n, 36, 36, 72, 72, 0xFF000000);
        assertFalse(Tint.isFullBleedOpaque(normalMono, n, n, true), "normal cutout mono is not full-bleed");

        int[] brokenMono = new int[n * n];
        Arrays.fill(brokenMono, 0xFFFFFFFF);
        assertTrue(Tint.isFullBleedOpaque(brokenMono, n, n, true), "opaque square mono detected");
        passed++;
    }

    /** Regression test for Instagram: rainbow gradient + white camera must NOT bleed bright yellow corner. */
    private static void testInstagramGradientHasZeroYellowCornerBleed() {
        int n = 100;
        int[] px = new int[n * n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                // Bottom-left bright yellow #FCAF45 -> mid magenta #E1306C -> top-right purple #5851DB
                int t = ((x + (n - 1 - y)) * 255) / (2 * (n - 1));
                int col = t < 128
                        ? Tint.mix(0xFCAF45, 0xE1306C, t * 2)
                        : Tint.mix(0xE1306C, 0x5851DB, (t - 128) * 2);
                px[y * n + x] = 0xFF000000 | col;
            }
        }
        // White camera ring (~15% area)
        fillRect(px, n, 30, 30, 70, 36, 0xFFFFFFFF);
        fillRect(px, n, 30, 64, 70, 70, 0xFFFFFFFF);
        fillRect(px, n, 30, 30, 36, 70, 0xFFFFFFFF);
        fillRect(px, n, 64, 30, 70, 70, 0xFFFFFFFF);
        fillRect(px, n, 44, 44, 56, 56, 0xFFFFFFFF);

        Tint.Stats s = Tint.analyze(px, n, n, false);
        assertTrue(s.whiteGlyphOnColor, "Instagram must use white-glyph-on-color separation");

        Tint.apply(px, n, n, BG, TINT, false, false);
        int yellowCorner = px[(n - 5) * n + 5] & 0xFFFFFF;
        int purpleCorner = px[5 * n + (n - 5)] & 0xFFFFFF;
        int whiteCamera = px[33 * n + 50] & 0xFFFFFF;

        assertEq(BG, yellowCorner, "Instagram yellow bottom-left corner must stay dark #1C1C1E");
        assertEq(BG, purpleCorner, "Instagram purple top-right corner must stay dark #1C1C1E");
        assertEq(TINT, whiteCamera, "Instagram white camera must stay bright #0A84FF");
        passed++;
    }

    /** Regression test for `dm`: white background + colorful bottom/top waves + dark blue letters. */
    private static void testDmWhiteBackgroundWithColoredSwooshInvertsCleanly() {
        int n = 100;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFFFFFFFF);
        // Colored swoosh along bottom 30%
        fillRect(px, n, 0, 70, 100, 85, 0xFFE30613);
        fillRect(px, n, 0, 85, 100, 100, 0xFF00338D);
        // Dark blue "dm" letters in center
        fillRect(px, n, 25, 35, 75, 58, 0xFF002878);

        Tint.Stats s = Tint.analyze(px, n, n, false);
        assertFalse(s.whiteGlyphOnColor, "dm white background must not be mistaken for white glyph");
        assertTrue(s.invert, "dm white background must invert");

        Tint.apply(px, n, n, BG, TINT, false, false);
        assertEq(BG, px[10 * n + 10] & 0xFFFFFF, "dm white background becomes dark #1C1C1E");
        assertTrue(colorDistance(px[45 * n + 50] & 0xFFFFFF, TINT) < 25, "dm dark blue text becomes bright tint");
        passed++;
    }

    /** Regression test for Row 5 Col 3: small 2.5% logo on solid white plate must NOT disappear. */
    private static void testTinyLogoLessThanThreePercentSurvives() {
        int n = 100;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFFFFFFFF);
        // Thin 16x16 logo = 256 / 10000 = 2.56% of icon area
        fillRect(px, n, 42, 42, 58, 58, 0xFF151515);

        Tint.Stats s = Tint.analyze(px, n, n, false);
        assertFalse(Tint.isFlatOrEmptyForeground(s), "2.5% logo must not be treated as flat/empty");
        Tint.apply(px, n, n, BG, TINT, false, false);
        assertEq(BG, px[5 * n + 5] & 0xFFFFFF, "white plate maps to #1C1C1E");
        assertEq(TINT, px[50 * n + 50] & 0xFFFFFF, "tiny 2.5% logo stays crisp full tint");
        passed++;
    }

    /** Regression test for Row 3 Col 2 / Row 5 Col 3: flat or border-only foreground triggers composite fallback. */
    private static void testFlatAndFrameOnlyForegroundDetected() {
        int n = 108;
        int[] flat = new int[n * n];
        Arrays.fill(flat, 0xFF406080);
        assertTrue(Tint.isFlatOrEmptyForeground(Tint.analyze(flat, n, n, true)),
                "flat uniform foreground must trigger composite fallback");

        int[] frameOnly = new int[n * n];
        Arrays.fill(frameOnly, 0xFFFFFFFF);
        // Only outer 2px border is dark, center 55% is completely blank white
        fillRect(frameOnly, n, 18, 18, 90, 20, 0xFF101010);
        fillRect(frameOnly, n, 18, 88, 90, 90, 0xFF101010);
        assertTrue(Tint.isFlatOrEmptyForeground(Tint.analyze(frameOnly, n, n, true)),
                "edge-only frame foreground with empty center must trigger composite fallback");
        passed++;
    }

    /** Verifies Liquid Glass transparentPlate cuts out solid backgrounds cleanly to alpha=0. */
    private static void testLiquidGlassTransparentPlateCutout() {
        int n = 100;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFFFFFFFF);
        fillRect(px, n, 32, 32, 68, 68, 0xFF101010);

        Tint.apply(px, n, n, BG, TINT, false, true);
        assertEq(0, px[5 * n + 5] >>> 24, "glass mode cuts out solid white plate to transparent alpha=0");
        assertEq(0xFF, px[50 * n + 50] >>> 24, "glass mode keeps glyph fully opaque");
        assertEq(TINT, px[50 * n + 50] & 0xFFFFFF, "glass mode tints glyph cleanly");
        passed++;
    }

    private static void fillRect(int[] px, int stride, int x0, int y0, int x1, int y1, int argb) {
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                px[y * stride + x] = argb;
            }
        }
    }

    private static int colorDistance(int a, int b) {
        int dr = Math.abs(((a >> 16) & 255) - ((b >> 16) & 255));
        int dg = Math.abs(((a >> 8) & 255) - ((b >> 8) & 255));
        int db = Math.abs((a & 255) - (b & 255));
        return dr + dg + db;
    }

    private static void assertEq(int expected, int actual, String msg) {
        if (expected != actual) {
            fail(msg + ": expected=0x" + Integer.toHexString(expected) + " actual=0x" + Integer.toHexString(actual));
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) fail(msg);
    }

    private static void assertFalse(boolean cond, String msg) {
        if (cond) fail(msg);
    }

    private static void fail(String msg) {
        throw new AssertionError("FAIL: " + msg);
    }
}
