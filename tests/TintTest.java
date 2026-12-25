import io.icontint.Tint;
import java.util.Arrays;

/**
 * Standalone unit & regression tests for IconTint v3.0:
 *  - Solid polarity inversion (Rust+, Faceit, Camera, Rossmann, white plates)
 *  - Gradient white-glyph separation (Instagram) without breaking Lidl Plus
 *  - Bright pastel background with colored waves (dm)
 *  - 3D shaded glyph gamma lift (Samsung Notes / Messages)
 *  - Tiny logos (< 3% area) & flat/frame-only foreground detection
 *  - Liquid Glass transparent alpha cutout
 *  - Original Brand Colors mode (green Phone, red Rust, rainbow Instagram, multicolor Google)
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
        testShaded3DNotesGlyphStaysBright();
        testWhiteSolidPlateInverts();
        testAdaptiveWhiteCircleInViewportInverts();
        testColoredSolidPlateWithWhiteLogoDoesNotInvert();
        testDarkSolidPlateWithRedLogoStretchesBright();
        testRustRedPlateWithBlackLogoInverts();
        testFaceitOrangePlateWithBlackArrowInverts();
        testCameraGrayPlateWithDarkCameraInverts();
        testLidlPlusPreservesYellowBadgeAndLogo();
        testSamsungNotesOrangeWithWhitePencilAndDarkTipDoesNotInvert();
        testInstagramGradientHasZeroYellowCornerBleed();
        testDmPastelBackgroundWithColoredSwooshInvertsCleanly();
        testTinyLogoLessThanThreePercentSurvives();
        testFlatAndFrameOnlyForegroundDetected();
        testAlphaPreserved();
        testFullBleedMonochromeGuard();
        testLiquidGlassTransparentPlateCutout();
        testOriginalColorsWhitePhoneBecomesGreen();
        testOriginalColorsRustBecomesRedOnTransparent();
        testOriginalColorsMulticolorLogoPreserved();
        testBrightPlateWithHolesFlips();
        testBrightPlateWithDarkTextFlips();
        testRoundLogoAndGlyphAreNotFlipped();
        testSteamLikeGradientKeepsPlateDark();
        testPlateSeparatorHandlesSmoothGradientPlate();
        testLooksLikePlateDetectsTranslucentBackdrop();
        testLostDetailDetectsCollapsedMonoLayer();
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
        assertTrue(Tint.analyze(px, n, n, true).invert, "dark glyph on transparent must invert");
        Tint.apply(px, n, n, BG, TINT, true);
        assertTrue(colorDistance(px[54 * n + 54] & 0xFFFFFF, TINT) < 25, "inverted black glyph becomes bright tint");
        passed++;
    }

    private static void testFlatColoredGlyphOnTransparentStaysBright() {
        int n = 108;
        int[] px = new int[n * n];
        fillRect(px, n, 36, 36, 72, 72, 0xFFE53935);
        Tint.apply(px, n, n, BG, TINT, true);
        assertTrue(colorDistance(px[54 * n + 54] & 0xFFFFFF, TINT) < 35, "flat red glyph stays bright");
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
        assertTrue(playLum > bodyLum + 25, "white play button stays brighter than red body");
        assertTrue(bodyLum > Tint.lum(0xFF000000 | BG) + 18, "red body stays clearly visible");
        passed++;
    }

    /** Regression for Samsung Notes / Messages / Paper Plane: 3D colored body with tiny white glint must not go dim. */
    private static void testShaded3DNotesGlyphStaysBright() {
        int n = 108;
        int[] px = new int[n * n];
        // Main colored pencil body (lum ~ 105) + dark shadow + tiny 1% white highlight
        fillRect(px, n, 32, 32, 76, 76, 0xFFE86020);
        fillRect(px, n, 32, 70, 76, 76, 0xFF181818);
        fillRect(px, n, 50, 34, 54, 38, 0xFFFFFFFF);
        Tint.apply(px, n, n, BG, 0xFFFFFF, true);
        int bodyLum = Tint.lum(px[50 * n + 50]);
        assertTrue(bodyLum >= 165, "3D colored body must be bright (>= 165), was " + bodyLum);
        passed++;
    }

    private static void testWhiteSolidPlateInverts() {
        int n = 100;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFFFFFFFF);
        fillRect(px, n, 30, 30, 70, 70, 0xFF1A237E);
        Tint.Stats s = Tint.analyze(px, n, n, false);
        assertTrue(s.solidBackground && s.invert, "white plate must invert");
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
        assertTrue(s.solidBackground && s.invert, "adaptive 72dp white plate must invert");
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
        assertTrue(s.solidBackground && !s.invert, "WhatsApp green bg + white logo must NOT invert");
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
        assertFalse(Tint.analyze(px, n, n, false).invert, "dark bg + colored logo should not invert");
        Tint.apply(px, n, n, BG, TINT, false);
        assertEq(BG, px[2 * n + 2] & 0xFFFFFF, "black bg maps to #1C1C1E");
        assertEq(TINT, px[50 * n + 50] & 0xFFFFFF, "red N stretches cleanly to full tint");
        passed++;
    }

    /** Regression for Rust+: red-orange solid square + BLACK logo must invert so bg is dark & logo is bright! */
    private static void testRustRedPlateWithBlackLogoInverts() {
        int n = 100;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFFCE422B);
        fillRect(px, n, 30, 30, 70, 70, 0xFF050505);
        Tint.Stats s = Tint.analyze(px, n, n, false);
        assertTrue(s.invert, "Rust+ red plate with black logo MUST invert");
        Tint.apply(px, n, n, BG, TINT, false);
        assertEq(BG, px[4 * n + 4] & 0xFFFFFF, "Rust+ red background becomes #1C1C1E");
        assertEq(TINT, px[50 * n + 50] & 0xFFFFFF, "Rust+ black logo becomes bright #0A84FF");
        passed++;
    }

    /** Regression for Faceit / Arrow: orange solid square + BLACK arrow must invert! */
    private static void testFaceitOrangePlateWithBlackArrowInverts() {
        int n = 100;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFFFF5500);
        fillRect(px, n, 30, 35, 75, 65, 0xFF000000);
        assertTrue(Tint.analyze(px, n, n, false).invert, "Faceit orange plate + black arrow MUST invert");
        Tint.apply(px, n, n, BG, TINT, false);
        assertEq(BG, px[4 * n + 4] & 0xFFFFFF, "Faceit bg becomes dark #1C1C1E");
        assertEq(TINT, px[50 * n + 50] & 0xFFFFFF, "Faceit black arrow becomes bright tint");
        passed++;
    }

    /** Regression for Camera: medium-gray square + dark camera must invert! */
    private static void testCameraGrayPlateWithDarkCameraInverts() {
        int n = 100;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFF9E9E9E);
        fillRect(px, n, 25, 32, 75, 68, 0xFF282828);
        assertTrue(Tint.analyze(px, n, n, false).invert, "Gray camera plate + dark camera MUST invert");
        Tint.apply(px, n, n, BG, TINT, false);
        assertEq(BG, px[4 * n + 4] & 0xFFFFFF, "Camera gray plate becomes dark #1C1C1E");
        assertEq(TINT, px[50 * n + 50] & 0xFFFFFF, "Dark camera becomes bright tint");
        passed++;
    }

    /** Regression for Lidl Plus: uniform blue bg + yellow badge + white "Plus" must NOT erase yellow badge! */
    private static void testLidlPlusPreservesYellowBadgeAndLogo() {
        int n = 100;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFF0050AA); // uniform Lidl blue
        fillRect(px, n, 26, 14, 74, 62, 0xFFFFFFFF); // white square border
        fillRect(px, n, 29, 17, 71, 59, 0xFFFFF000); // yellow inner square
        fillRect(px, n, 38, 26, 62, 50, 0xFFE60A14); // red circle inside yellow
        fillRect(px, n, 30, 74, 70, 84, 0xFFFFFFFF); // white "Plus" text

        Tint.Stats s = Tint.analyze(px, n, n, false);
        assertFalse(s.whiteGlyphOnGradient, "Uniform blue Lidl Plus must NOT use gradient white-only separator");
        assertFalse(s.invert, "Lidl Plus dark blue bg must NOT invert");
        Tint.apply(px, n, n, BG, 0xFFFFFF, false);
        assertEq(BG, px[4 * n + 4] & 0xFFFFFF, "Lidl blue background becomes #1C1C1E");
        assertTrue(Tint.lum(px[20 * n + 50]) >= 200, "Lidl yellow square stays bright (not erased!)");
        assertTrue(Tint.lum(px[78 * n + 50]) >= 240, "Lidl white Plus stays bright");
        passed++;
    }

    /** Regression for Samsung Notes: bright orange bg (lum~158) + big white pencil + tiny dark tip must NOT invert! */
    private static void testSamsungNotesOrangeWithWhitePencilAndDarkTipDoesNotInvert() {
        int n = 100;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFFFF8C3B); // bright Samsung Notes orange (lum ~ 158)
        fillRect(px, n, 30, 30, 75, 70, 0xFFFFFFFF); // big white diagonal pencil (~18% area)
        fillRect(px, n, 26, 70, 34, 78, 0xFF181818); // tiny dark pencil tip (~0.6% area)

        Tint.Stats s = Tint.analyze(px, n, n, false);
        assertFalse(s.invert, "Samsung Notes with big white pencil and tiny dark tip must NOT invert");
        Tint.apply(px, n, n, BG, 0xFFFFFF, false);
        assertEq(BG, px[5 * n + 5] & 0xFFFFFF, "Samsung Notes orange bg drops to #1C1C1E");
        assertEq(0xFFFFFF, px[50 * n + 50] & 0xFFFFFF, "Samsung Notes white pencil stays bright white");
        passed++;
    }

    /** Regression for Instagram: rainbow gradient + white camera must NOT bleed yellow corner. */
    private static void testInstagramGradientHasZeroYellowCornerBleed() {
        int n = 100;
        int[] px = new int[n * n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int t = ((x + (n - 1 - y)) * 255) / (2 * (n - 1));
                int col = t < 128
                        ? Tint.mix(0xFCAF45, 0xE1306C, t * 2)
                        : Tint.mix(0xE1306C, 0x5851DB, (t - 128) * 2);
                px[y * n + x] = 0xFF000000 | col;
            }
        }
        fillRect(px, n, 30, 30, 70, 36, 0xFFFFFFFF);
        fillRect(px, n, 30, 64, 70, 70, 0xFFFFFFFF);
        fillRect(px, n, 30, 30, 36, 70, 0xFFFFFFFF);
        fillRect(px, n, 64, 30, 70, 70, 0xFFFFFFFF);
        fillRect(px, n, 44, 44, 56, 56, 0xFFFFFFFF);

        Tint.Stats s = Tint.analyze(px, n, n, false);
        assertTrue(s.whiteGlyphOnGradient, "Instagram must use gradient white-glyph separation");

        Tint.apply(px, n, n, BG, TINT, false, false);
        assertEq(BG, px[(n - 5) * n + 5] & 0xFFFFFF, "Instagram yellow corner stays dark");
        assertEq(BG, px[5 * n + (n - 5)] & 0xFFFFFF, "Instagram purple corner stays dark");
        assertEq(TINT, px[33 * n + 50] & 0xFFFFFF, "Instagram camera stays bright");
        passed++;
    }

    /** Regression for `dm`: light pastel/white background + colorful corners + dark blue letters. */
    private static void testDmPastelBackgroundWithColoredSwooshInvertsCleanly() {
        int n = 100;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFFFFF4D2); // warm pastel/cream-white background (lum ~ 244, sat ~ 45)
        fillRect(px, n, 0, 70, 100, 85, 0xFFE30613);
        fillRect(px, n, 0, 85, 100, 100, 0xFF00338D);
        fillRect(px, n, 25, 35, 75, 58, 0xFF002878); // dark blue "dm"

        Tint.Stats s = Tint.analyze(px, n, n, false);
        assertTrue(s.invert, "dm light pastel background must invert");
        Tint.apply(px, n, n, BG, TINT, false, false);
        assertTrue(colorDistance(px[10 * n + 10] & 0xFFFFFF, BG) < 25, "dm pastel bg becomes dark #1C1C1E");
        assertTrue(colorDistance(px[45 * n + 50] & 0xFFFFFF, TINT) < 35, "dm dark blue text becomes bright tint");
        passed++;
    }

    private static void testTinyLogoLessThanThreePercentSurvives() {
        int n = 100;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFFFFFFFF);
        fillRect(px, n, 42, 42, 58, 58, 0xFF151515);
        Tint.Stats s = Tint.analyze(px, n, n, false);
        assertFalse(Tint.isFlatOrEmptyForeground(s), "2.5% logo must survive");
        Tint.apply(px, n, n, BG, TINT, false, false);
        assertEq(BG, px[5 * n + 5] & 0xFFFFFF, "white plate maps to #1C1C1E");
        assertEq(TINT, px[50 * n + 50] & 0xFFFFFF, "tiny 2.5% logo stays crisp full tint");
        passed++;
    }

    private static void testFlatAndFrameOnlyForegroundDetected() {
        int n = 108;
        int[] flat = new int[n * n];
        Arrays.fill(flat, 0xFF406080);
        assertTrue(Tint.isFlatOrEmptyForeground(Tint.analyze(flat, n, n, true)), "flat fg detected");

        int[] frameOnly = new int[n * n];
        Arrays.fill(frameOnly, 0xFFFFFFFF);
        fillRect(frameOnly, n, 18, 18, 90, 20, 0xFF101010);
        fillRect(frameOnly, n, 18, 88, 90, 90, 0xFF101010);
        assertTrue(Tint.isFlatOrEmptyForeground(Tint.analyze(frameOnly, n, n, true)), "frame-only fg detected");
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
        assertFalse(Tint.isFullBleedOpaque(normalMono, n, n, true), "normal mono is not full-bleed");
        int[] brokenMono = new int[n * n];
        Arrays.fill(brokenMono, 0xFFFFFFFF);
        assertTrue(Tint.isFullBleedOpaque(brokenMono, n, n, true), "opaque square mono detected");
        passed++;
    }

    private static void testLiquidGlassTransparentPlateCutout() {
        int n = 100;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFFFFFFFF);
        fillRect(px, n, 32, 32, 68, 68, 0xFF101010);
        Tint.apply(px, n, n, BG, TINT, false, true);
        assertEq(0, px[5 * n + 5] >>> 24, "glass mode cuts out solid white plate to alpha=0");
        assertEq(0xFF, px[50 * n + 50] >>> 24, "glass mode keeps glyph opaque");
        assertEq(TINT, px[50 * n + 50] & 0xFFFFFF, "glass mode tints glyph cleanly");
        passed++;
    }

    /** Original Colors mode: white Phone handset on green background becomes GREEN handset! */
    private static void testOriginalColorsWhitePhoneBecomesGreen() {
        int n = 108;
        int[] fg = new int[n * n];
        int[] bg = new int[n * n];
        Arrays.fill(bg, 0xFF34C759); // green Phone bg
        fillRect(fg, n, 36, 36, 72, 72, 0xFFFFFFFF); // white handset

        Tint.applyOriginalColors(fg, bg, n, n, BG, true);
        int center = fg[54 * n + 54];
        assertEq(0xFF, center >>> 24, "handset opaque");
        int r = (center >> 16) & 255, g = (center >> 8) & 255, b = center & 255;
        assertTrue(g > r + 70 && g > b + 40, "white handset on green bg must become vivid GREEN");
        passed++;
    }

    /** Original Colors mode: Rust+ (red bg + black logo) becomes RED logo on transparent! */
    private static void testOriginalColorsRustBecomesRedOnTransparent() {
        int n = 100;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFFCE422B);
        fillRect(px, n, 30, 30, 70, 70, 0xFF000000);

        Tint.applyOriginalColors(px, null, n, n, BG, false);
        assertEq(0, px[4 * n + 4] >>> 24, "Rust+ background cut out to transparent");
        int center = px[50 * n + 50];
        assertEq(0xFF, center >>> 24, "Rust+ logo opaque");
        int r = (center >> 16) & 255, g = (center >> 8) & 255, b = center & 255;
        assertTrue(r > g + 80 && r > b + 80, "Rust+ logo must keep its RED brand color");
        passed++;
    }

    /** Original Colors mode: multicolor Gmail/Google foreground keeps its original red & blue colors! */
    private static void testOriginalColorsMulticolorLogoPreserved() {
        int n = 108;
        int[] fg = new int[n * n];
        fillRect(fg, n, 30, 30, 54, 78, 0xFFEA4335); // Google red
        fillRect(fg, n, 54, 30, 78, 78, 0xFF4285F4); // Google blue
        Tint.applyOriginalColors(fg, null, n, n, BG, true);
        assertEq(0xFFEA4335, fg[50 * n + 40], "Google red preserved exactly");
        assertEq(0xFF4285F4, fg[50 * n + 65], "Google blue preserved exactly");
        passed++;
    }

    /** Monochrome layer drawn as a full white plate with the text cut out (New Yorker, T3). */
    private static void testBrightPlateWithHolesFlips() {
        int n = 108;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFFFFFFFF);
        fillRect(px, n, 36, 44, 72, 64, 0x00000000);
        assertTrue(Tint.fixBrightPlate(px, n, n, 0, 0xFFFFFF, true, false), "plate must flip");
        assertEq(0x000000, px[22 * n + 22] & 0xFFFFFF, "plate turns dark");
        assertEq(0xFFFFFFFF, px[54 * n + 54], "cut-out text turns into the glyph");
        passed++;
    }

    private static void testBrightPlateWithDarkTextFlips() {
        int n = 100;
        int[] px = new int[n * n];
        Arrays.fill(px, 0xFFFFFFFF);
        fillRect(px, n, 0, 0, 6, 6, 0x00000000); // rounded corner stays transparent
        fillRect(px, n, 25, 40, 75, 60, 0xFF000000);
        assertTrue(Tint.fixBrightPlate(px, n, n, 0, 0xFFFFFF, false, true), "plate must flip");
        assertEq(0, px[0], "outside corner stays transparent");
        assertEq(0, px[20 * n + 20] >>> 24, "glass mode cuts the plate out");
        assertEq(0xFFFFFFFF, px[50 * n + 50], "dark text turns bright");
        passed++;
    }

    private static void testRoundLogoAndGlyphAreNotFlipped() {
        int n = 100;
        int[] disc = new int[n * n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if ((x - 50) * (x - 50) + (y - 50) * (y - 50) <= 42 * 42) disc[y * n + x] = -1;
            }
        }
        assertFalse(Tint.fixBrightPlate(disc, n, n, 0, 0xFFFFFF, false, false), "round logo kept");
        int[] glyph = new int[n * n];
        fillRect(glyph, n, 30, 30, 70, 70, 0xFFFFFFFF);
        assertFalse(Tint.fixBrightPlate(glyph, n, n, 0, 0xFFFFFF, false, false), "glyph kept");
        passed++;
    }

    /** Steam: navy-to-blue vertical gradient with a white logo. */
    private static void testSteamLikeGradientKeepsPlateDark() {
        int n = 100;
        int[] px = new int[n * n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                px[y * n + x] = 0xFF000000 | Tint.mix(0x111D2E, 0x1A9FFF, y * 255 / (n - 1));
            }
        }
        fillRect(px, n, 35, 35, 65, 65, 0xFFFFFFFF);
        Tint.apply(px, n, n, 0, 0xFFFFFF, false);
        assertTrue(Tint.lum(px[95 * n + 50]) < 40, "light end of the gradient stays dark");
        assertTrue(Tint.lum(px[50 * n + 50]) > 220, "white logo stays bright");
        passed++;
    }

    /** Verifies PlateSeparator cleanly lifts a monochrome logo off a smooth vertical light-to-dark gradient. */
    private static void testPlateSeparatorHandlesSmoothGradientPlate() {
        int n = 100;
        int[] px = new int[n * n];
        for (int y = 0; y < n; y++) {
            int col = Tint.mix(0xE8E8EC, 0x484850, (y * 255) / (n - 1));
            for (int x = 0; x < n; x++) {
                px[y * n + x] = 0xFF000000 | col;
            }
        }
        fillRect(px, n, 34, 34, 66, 66, 0xFF0A84FF); // distinct blue center glyph
        Tint.apply(px, n, n, BG, 0xFFFFFF, false, false);
        assertEq(BG, px[6 * n + 50] & 0xFFFFFF, "top light gradient edge drops to dark bg");
        assertEq(BG, px[94 * n + 50] & 0xFFFFFF, "bottom dark gradient edge drops to dark bg");
        assertTrue(Tint.lum(px[50 * n + 50]) > 220, "center glyph pops bright");
        passed++;
    }

    /** Verifies looksLikePlate catches translucent plate-like monochrome layers. */
    private static void testLooksLikePlateDetectsTranslucentBackdrop() {
        int n = 108;
        int[] plate = new int[n * n];
        Arrays.fill(plate, 0x90FFFFFF); // translucent full-bleed plate
        assertTrue(Tint.looksLikePlate(plate, n, n), "translucent plate must be detected");

        int[] normal = new int[n * n];
        fillRect(normal, n, 36, 36, 72, 72, 0xFFFFFFFF);
        assertFalse(Tint.looksLikePlate(normal, n, n), "opaque center glyph is not a translucent plate");
        passed++;
    }

    /** Verifies lostDetail flags a flat bright blob when the original composite had rich detail. */
    private static void testLostDetailDetectsCollapsedMonoLayer() {
        int n = 108;
        int[] tinted = new int[n * n];
        int[] composite = new int[n * n];
        // Tinted collapsed whole inner area to flat bright white
        fillRect(tinted, n, 24, 24, 84, 84, 0xFFFFFFFF);
        // Composite actually had strong dark + bright internal structure
        fillRect(composite, n, 24, 24, 84, 84, 0xFF202020);
        fillRect(composite, n, 38, 38, 70, 70, 0xFFF0F0F0);
        assertTrue(Tint.lostDetail(tinted, composite, n, n, 0xFFFFFF), "collapsed detail must be detected");

        // Uniform composite inside the same bright region -> no detail lost
        Arrays.fill(composite, 0xFFE8E8E8);
        assertFalse(Tint.lostDetail(tinted, composite, n, n, 0xFFFFFF), "uniform glyph did not lose detail");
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
