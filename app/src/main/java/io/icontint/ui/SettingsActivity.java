package io.icontint.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import io.icontint.Config;
import io.icontint.GlassBackgroundDrawable;
import io.icontint.IconTinter;
import io.icontint.Tint;
import io.icontint.WallpaperColorExtractor;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * iPhone iOS 18 / iOS 26 Liquid Glass, Original Colors & Material You Icon Studio for One UI Home.
 *
 * Independent control over:
 *  1. Background Style: Solid (custom color), Dark Glass, Clear Glass, Tinted Glass, AMOLED
 *  2. Custom Background Color: swatches + Hue / Saturation / Brightness sliders + HEX
 *  3. Liquid Glass Tuning: opacity (12%..95%) & Fresnel rim/sheen (0%..100%)
 *  4. Glyph Color Mode: Tinted (custom), Material You (auto wallpaper), or Original Brand Colors
 */
public final class SettingsActivity extends Activity {

    private static final int[] TINT_PRESETS = new int[] {
        0xFFFFFF, // iOS 26 Clear Glass White
        0x0A84FF, // iOS Blue
        0x30D158, // iOS Mint
        0xFF9F0A, // iOS Amber
        0xFF375F, // iOS Rose
        0xBF5AF2, // iOS Purple
        0x64D2FF, // iOS Ice Cyan
        0xFFD60A  // iOS Gold
    };

    private static final int[] BG_PRESETS = new int[] {
        0x1C1C1E, // iPhone Dark
        0x000000, // Pure Black
        0x0E1B2E, // Midnight Blue
        0x1F122A, // Deep Plum
        0x0E2419, // Deep Forest
        0x2B1117, // Dark Wine
        0x2A2013, // Warm Bronze
        0xECEFF5  // Frosted Light
    };

    private static final String[] PREFERRED_PREVIEW_PKGS = new String[] {
        "com.samsung.android.dialer",
        "com.android.settings",
        "com.sec.android.app.camera",
        "com.android.chrome",
        "com.google.android.gm",
        "com.instagram.android",
        "com.whatsapp",
        "org.telegram.messenger",
        "com.google.android.youtube"
    };

    private static final String[] STYLE_LABELS = new String[] {
        "Сплошной",
        "Тёмное стекло",
        "Чистое стекло",
        "Цветное стекло",
        "AMOLED"
    };

    private static final String[] COLOR_MODE_LABELS = new String[] {
        "Тонировка",
        "Из обоев",
        "Цветные"
    };

    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final List<Drawable> mSampleIcons = new ArrayList<Drawable>();
    private final List<ImageView> mPreviewViews = new ArrayList<ImageView>();
    private final List<View> mTintSwatchViews = new ArrayList<View>();
    private final List<View> mBgSwatchViews = new ArrayList<View>();
    private final TextView[] mStyleChips = new TextView[5];
    private final TextView[] mColorModeChips = new TextView[3];

    private float mDensity;
    private SharedPreferences mPrefs;
    private boolean mWorldReadableOk;

    private int[] mWallpaperSwatches = new int[0];
    private int mWallpaperAccent = Config.DEFAULT_TINT;

    // Glyph tint HSV
    private float mHue = 211f;
    private float mSat = 0.96f;
    private float mVal = 1.0f;

    // Custom Background HSV (default #1C1C1E)
    private float mBgHue = 240f;
    private float mBgSat = 0.07f;
    private float mBgVal = 0.12f;

    private int mStyle = Config.STYLE_GLASS_DARK;
    private int mColorMode = Config.COLOR_MODE_TINTED;
    private int mOpacityPct = 54;
    private int mRimPct = 86;
    private boolean mEnabled = true;

    private boolean mUpdatingTintHex;
    private boolean mUpdatingBgHex;
    private boolean mUpdatingSwitches;
    private boolean mPreviewPending;

    private LinearLayout mPreviewCard;
    private TextView mHexBadgeView;

    // Glass sliders
    private LinearLayout mGlassControlsBox;
    private TextView mOpacityValueView;
    private TextView mRimValueView;
    private GradientSliderView mOpacitySlider;
    private GradientSliderView mRimSlider;

    // Background color picker
    private LinearLayout mBgColorBox;
    private TextView mBgHueValueView;
    private TextView mBgValValueView;
    private GradientSliderView mBgHueSlider;
    private GradientSliderView mBgValSlider;
    private EditText mBgHexInput;

    // Glyph color picker blocks
    private LinearLayout mTintedControlsBox;
    private LinearLayout mWallpaperInfoBox;
    private LinearLayout mOriginalInfoBox;
    private TextView mWallpaperInfoText;
    private TextView mHueValueView;
    private TextView mSatValueView;
    private TextView mValValueView;
    private GradientSliderView mHueSlider;
    private GradientSliderView mSatSlider;
    private GradientSliderView mValSlider;
    private EditText mHexInput;

    private TextView mApplyButton;
    private TextView mStatusNoteView;
    private TextView mWatermarkLinkView;
    private Switch mEnableSwitch;

    private final Runnable mRenderPreviewTask = new Runnable() {
        @Override
        public void run() {
            mPreviewPending = false;
            renderPreviews();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mDensity = getResources().getDisplayMetrics().density;

        initPrefs();
        loadWallpaperColors();
        loadSavedState();
        setContentView(buildContentView());
        syncAllControls(true, true);
        loadInstalledPreviewIconsAsync();
    }

    @Override
    protected void onDestroy() {
        mMainHandler.removeCallbacks(mRenderPreviewTask);
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    private void initPrefs() {
        try {
            mPrefs = getSharedPreferences(Config.PREF_NAME, Context.MODE_WORLD_READABLE);
            mWorldReadableOk = true;
        } catch (SecurityException e) {
            mPrefs = getSharedPreferences(Config.PREF_NAME, Context.MODE_PRIVATE);
            mWorldReadableOk = false;
        }
    }

    private void loadWallpaperColors() {
        mWallpaperAccent = WallpaperColorExtractor.resolveAccent(this, Config.DEFAULT_TINT);
        mWallpaperSwatches = WallpaperColorExtractor.extractPaletteSwatches(this);
    }

    private void loadSavedState() {
        mEnabled = mPrefs.getBoolean(Config.KEY_ENABLED, true);
        String propEnabled = Config.getSystemProp(Config.PROP_ENABLED);
        if ("0".equals(propEnabled) || "false".equalsIgnoreCase(propEnabled) || "off".equalsIgnoreCase(propEnabled)) {
            mEnabled = false;
        } else if ("1".equals(propEnabled) || "true".equalsIgnoreCase(propEnabled) || "on".equalsIgnoreCase(propEnabled)) {
            mEnabled = true;
        }

        mStyle = Config.parseStyle(
                Config.getSystemProp(Config.PROP_STYLE),
                mPrefs.getInt(Config.KEY_STYLE, Config.STYLE_GLASS_DARK));

        int defAlpha = Config.defaultOpacityForStyle(mStyle);
        int defRim = Config.defaultRimForStyle(mStyle);
        mOpacityPct = Config.parseIntClamped(
                Config.getSystemProp(Config.PROP_ALPHA),
                mPrefs.getInt(Config.KEY_ALPHA, defAlpha), 10, 100);
        mRimPct = Config.parseIntClamped(
                Config.getSystemProp(Config.PROP_RIM),
                mPrefs.getInt(Config.KEY_RIM, defRim), 0, 100);

        boolean legacyAuto = mPrefs.getBoolean(Config.KEY_AUTO_WALLPAPER, false);
        mColorMode = Config.parseColorMode(
                Config.getSystemProp(Config.PROP_MODE),
                mPrefs.getInt(Config.KEY_COLOR_MODE,
                        legacyAuto ? Config.COLOR_MODE_WALLPAPER : Config.COLOR_MODE_TINTED));

        String propColor = Config.getSystemProp(Config.PROP_COLOR);
        if ("auto".equalsIgnoreCase(propColor) || "wallpaper".equalsIgnoreCase(propColor)) {
            mColorMode = Config.COLOR_MODE_WALLPAPER;
        } else if ("original".equalsIgnoreCase(propColor) || "colorful".equalsIgnoreCase(propColor)) {
            mColorMode = Config.COLOR_MODE_ORIGINAL;
        } else if (Tint.parseHexColor(propColor, -1) >= 0 && Config.getSystemProp(Config.PROP_MODE).isEmpty()) {
            mColorMode = Config.COLOR_MODE_TINTED;
        }

        int savedColor = Tint.parseHexColor(mPrefs.getString(Config.KEY_COLOR, null), Config.DEFAULT_TINT);
        int activeColor = (mColorMode == Config.COLOR_MODE_WALLPAPER)
                ? mWallpaperAccent
                : Tint.parseHexColor(propColor, savedColor);
        setTintHsvFromRgb(activeColor);

        int savedBg = Tint.parseHexColor(mPrefs.getString(Config.KEY_BG, null), Config.DEFAULT_BG);
        int activeBg = Tint.parseHexColor(Config.getSystemProp(Config.PROP_BG), savedBg);
        setBgHsvFromRgb(activeBg);
    }

    private void setTintHsvFromRgb(int rgb) {
        float[] hsv = new float[3];
        Color.colorToHSV(0xFF000000 | (rgb & 0xFFFFFF), hsv);
        if (hsv[1] > 0.01f) mHue = hsv[0];
        mSat = hsv[1];
        mVal = Math.max(0.40f, hsv[2]);
    }

    private void setBgHsvFromRgb(int rgb) {
        float[] hsv = new float[3];
        Color.colorToHSV(0xFF000000 | (rgb & 0xFFFFFF), hsv);
        if (hsv[1] > 0.02f) mBgHue = hsv[0];
        mBgSat = hsv[1];
        mBgVal = hsv[2];
    }

    private int currentTintRgb() {
        if (mColorMode == Config.COLOR_MODE_WALLPAPER) return mWallpaperAccent & 0xFFFFFF;
        return Color.HSVToColor(new float[] { mHue, mSat, mVal }) & 0xFFFFFF;
    }

    private int currentBgRgb() {
        if (mStyle == Config.STYLE_AMOLED) return 0x000000;
        return Color.HSVToColor(new float[] { mBgHue, mBgSat, mBgVal }) & 0xFFFFFF;
    }

    private Config.Snapshot currentSnapshot(long rev) {
        return new Config.Snapshot(mEnabled, mColorMode, currentTintRgb(),
                currentBgRgb(), mStyle, mOpacityPct, mRimPct, String.valueOf(rev));
    }

    private View buildContentView() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0B0C0F);
        scroll.setFillViewport(true);

        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        final int basePad = dp(16);
        root.setPadding(basePad, dp(14), basePad, dp(28));

        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int top = insets.getSystemWindowInsetTop();
                int bottom = insets.getSystemWindowInsetBottom();
                v.setPadding(basePad, top + dp(10), basePad, bottom + dp(24));
                return insets;
            }
        });

        root.addView(buildHeader());
        root.addView(space(12));
        root.addView(buildPreviewCard());
        root.addView(space(12));
        root.addView(buildStyleAndBgCard());
        root.addView(space(12));
        root.addView(buildGlyphColorCard());
        root.addView(space(16));
        root.addView(buildActionsBlock());

        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private View buildHeader() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        row.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(this);
        title.setText("IconTint");
        title.setTextColor(Color.WHITE);
        title.setTextSize(25f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titles.addView(title);

        TextView badge = new TextView(this);
        if (mWorldReadableOk) {
            badge.setText("● LSPosed активен · Liquid Glass · Dark · Material You");
            badge.setTextColor(0xFF30D158);
        } else {
            badge.setText("● Включите модуль в LSPosed (scope: One UI Home)");
            badge.setTextColor(0xFFFF9F0A);
        }
        badge.setTextSize(11.5f);
        badge.setPadding(0, dp(2), 0, 0);
        titles.addView(badge);

        mEnableSwitch = new Switch(this);
        mEnableSwitch.setChecked(mEnabled);
        mEnableSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (mUpdatingSwitches) return;
                mEnabled = isChecked;
                schedulePreviewRender();
            }
        });
        row.addView(mEnableSwitch);
        return row;
    }

    private View buildPreviewCard() {
        mPreviewCard = new LinearLayout(this);
        mPreviewCard.setOrientation(LinearLayout.VERTICAL);
        mPreviewCard.setPadding(dp(14), dp(14), dp(14), dp(16));
        updatePreviewWallpaperBackdrop();

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView lbl = new TextView(this);
        lbl.setText("ЖИВОЙ ПРЕДПРОСМОТР");
        lbl.setTextColor(0xDDFFFFFF);
        lbl.setTextSize(10.5f);
        lbl.setLetterSpacing(0.08f);
        lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        topRow.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        mHexBadgeView = new TextView(this);
        mHexBadgeView.setTextColor(Color.WHITE);
        mHexBadgeView.setTextSize(11f);
        mHexBadgeView.setTypeface(Typeface.MONOSPACE);
        mHexBadgeView.setPadding(dp(8), dp(3), dp(8), dp(3));
        mHexBadgeView.setBackground(pillBg(0x55000000, dp(10)));
        topRow.addView(mHexBadgeView);
        mPreviewCard.addView(topRow);

        mPreviewCard.addView(space(14));

        LinearLayout iconRow = new LinearLayout(this);
        iconRow.setOrientation(LinearLayout.HORIZONTAL);
        iconRow.setGravity(Gravity.CENTER);

        String[] labels = new String[] { "App 1", "App 2", "App 3", "Папка", "Часы" };
        mPreviewViews.clear();
        for (int i = 0; i < 5; i++) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);

            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int iconPx = dp(52);
            cell.addView(iv, new LinearLayout.LayoutParams(iconPx, iconPx));
            mPreviewViews.add(iv);

            TextView cap = new TextView(this);
            cap.setText(labels[i]);
            cap.setTextColor(0xEEFFFFFF);
            cap.setTextSize(10.5f);
            cap.setGravity(Gravity.CENTER);
            cap.setSingleLine(true);
            cap.setPadding(0, dp(5), 0, 0);
            cell.addView(cap);

            iconRow.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        mPreviewCard.addView(iconRow);
        return mPreviewCard;
    }

    private void updatePreviewWallpaperBackdrop() {
        if (mPreviewCard == null) return;
        // Rich colorful wallpaper gradient so Liquid Glass translucency is immediately visible!
        int accent = mColorMode == Config.COLOR_MODE_ORIGINAL ? mWallpaperAccent : currentTintRgb();
        int c1 = Tint.mix(0x284B7A, accent, 110);
        int c2 = Tint.mix(0x5A2E6E, accent, 70);
        int c3 = Tint.mix(0x1B544E, accent, 125);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[] { 0xFF000000 | c1, 0xFF000000 | c2, 0xFF000000 | c3 });
        bg.setCornerRadius(dp(22));
        bg.setStroke(dp(1), 0x44FFFFFF);
        mPreviewCard.setBackground(bg);
    }

    private View buildStyleAndBgCard() {
        LinearLayout card = makeCard();
        card.addView(sectionLabel("ФОН И СТЕКЛО (iOS 18 / iOS 26)"));
        card.addView(space(10));

        // Row 1: Solid, Dark Glass, Clear Glass
        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            r1.addView(makeStyleChip(i), chipLp(i > 0));
        }
        card.addView(r1);
        card.addView(space(8));

        // Row 2: Tinted Glass, AMOLED
        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.addView(makeStyleChip(3), chipLp(false));
        r2.addView(makeStyleChip(4), chipLp(true));
        card.addView(r2);

        // Glass controls (opacity + rim)
        mGlassControlsBox = new LinearLayout(this);
        mGlassControlsBox.setOrientation(LinearLayout.VERTICAL);
        mGlassControlsBox.setPadding(0, dp(14), 0, 0);

        mOpacityValueView = addSliderHeader(mGlassControlsBox, "Плотность стекла", mOpacityPct + "%");
        mOpacitySlider = new GradientSliderView(this);
        mOpacitySlider.setOnChangeListener(new GradientSliderView.OnChangeListener() {
            @Override
            public void onChanged(float v, boolean fromUser) {
                mOpacityPct = Math.round(12f + v * 83f);
                syncAllControls(false, false);
            }
        });
        mGlassControlsBox.addView(mOpacitySlider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        mGlassControlsBox.addView(space(6));

        mRimValueView = addSliderHeader(mGlassControlsBox, "Блик и контур стекла", mRimPct + "%");
        mRimSlider = new GradientSliderView(this);
        mRimSlider.setOnChangeListener(new GradientSliderView.OnChangeListener() {
            @Override
            public void onChanged(float v, boolean fromUser) {
                mRimPct = Math.round(v * 100f);
                syncAllControls(false, false);
            }
        });
        mGlassControlsBox.addView(mRimSlider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(mGlassControlsBox);

        // Custom Background Color Picker (for Solid, Dark Glass, Clear Glass, Tinted Glass)
        mBgColorBox = new LinearLayout(this);
        mBgColorBox.setOrientation(LinearLayout.VERTICAL);
        mBgColorBox.setPadding(0, dp(14), 0, 0);

        mBgColorBox.addView(sectionLabel("ЦВЕТ ФОНА (СВОЙ)"));
        mBgColorBox.addView(space(9));

        LinearLayout bgSwatches = new LinearLayout(this);
        bgSwatches.setOrientation(LinearLayout.HORIZONTAL);
        bgSwatches.setGravity(Gravity.CENTER_VERTICAL);
        mBgSwatchViews.clear();
        for (int i = 0; i < BG_PRESETS.length; i++) {
            final int bgPreset = BG_PRESETS[i];
            LinearLayout slot = new LinearLayout(this);
            slot.setGravity(Gravity.CENTER);
            View dot = new View(this);
            int sz = dp(28);
            dot.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    setBgHsvFromRgb(bgPreset);
                    syncAllControls(false, true);
                }
            });
            slot.addView(dot, new LinearLayout.LayoutParams(sz, sz));
            bgSwatches.addView(slot, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            mBgSwatchViews.add(dot);
        }
        mBgColorBox.addView(bgSwatches);
        mBgColorBox.addView(space(10));

        mBgHueValueView = addSliderHeader(mBgColorBox, "Оттенок фона", "240°");
        mBgHueSlider = new GradientSliderView(this);
        mBgHueSlider.setRainbowMode(true);
        mBgHueSlider.setOnChangeListener(new GradientSliderView.OnChangeListener() {
            @Override
            public void onChanged(float v, boolean fromUser) {
                mBgHue = v * 360f;
                if (mBgSat < 0.25f) mBgSat = 0.55f;
                if (mBgVal < 0.14f) mBgVal = 0.22f;
                syncAllControls(false, true);
            }
        });
        mBgColorBox.addView(mBgHueSlider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        mBgColorBox.addView(space(6));

        mBgValValueView = addSliderHeader(mBgColorBox, "Светлота фона", "12%");
        mBgValSlider = new GradientSliderView(this);
        mBgValSlider.setOnChangeListener(new GradientSliderView.OnChangeListener() {
            @Override
            public void onChanged(float v, boolean fromUser) {
                mBgVal = v;
                syncAllControls(false, true);
            }
        });
        mBgColorBox.addView(mBgValSlider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        mBgColorBox.addView(space(10));

        LinearLayout bgHexRow = new LinearLayout(this);
        bgHexRow.setOrientation(LinearLayout.HORIZONTAL);
        bgHexRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView bgHexLbl = new TextView(this);
        bgHexLbl.setText("HEX фона (debug.icontint.bg)");
        bgHexLbl.setTextColor(0xBBFFFFFF);
        bgHexLbl.setTextSize(12.5f);
        bgHexRow.addView(bgHexLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        mBgHexInput = makeHexEditText("1C1C1E");
        mBgHexInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (mUpdatingBgHex) return;
                int parsed = Tint.parseHexColor(s.toString(), -1);
                if (parsed >= 0) {
                    setBgHsvFromRgb(parsed);
                    syncAllControls(false, false);
                }
            }
        });
        bgHexRow.addView(mBgHexInput, new LinearLayout.LayoutParams(dp(104), ViewGroup.LayoutParams.WRAP_CONTENT));
        mBgColorBox.addView(bgHexRow);

        card.addView(mBgColorBox);
        return card;
    }

    private TextView makeStyleChip(final int styleId) {
        TextView chip = new TextView(this);
        chip.setText(STYLE_LABELS[styleId]);
        chip.setTextSize(12f);
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setPadding(dp(6), dp(10), dp(6), dp(10));
        chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mStyle = styleId;
                mOpacityPct = Config.defaultOpacityForStyle(styleId);
                mRimPct = Config.defaultRimForStyle(styleId);
                syncAllControls(false, true);
            }
        });
        mStyleChips[styleId] = chip;
        return chip;
    }

    private View buildGlyphColorCard() {
        LinearLayout card = makeCard();
        card.addView(sectionLabel("ЦВЕТ ЗНАЧКОВ"));
        card.addView(space(10));

        // 3 segmented tabs: Tinted | Material You (Wallpaper) | Original Brand Colors
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final int modeId = i;
            TextView chip = new TextView(this);
            chip.setText(COLOR_MODE_LABELS[i]);
            chip.setTextSize(12.5f);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setPadding(dp(6), dp(10), dp(6), dp(10));
            chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    mColorMode = modeId;
                    if (modeId == Config.COLOR_MODE_WALLPAPER) {
                        loadWallpaperColors();
                        setTintHsvFromRgb(mWallpaperAccent);
                    }
                    syncAllControls(true, false);
                }
            });
            mColorModeChips[i] = chip;
            modeRow.addView(chip, chipLp(i > 0));
        }
        card.addView(modeRow);

        // Mode 1 Info: Auto Material You from wallpaper
        mWallpaperInfoBox = new LinearLayout(this);
        mWallpaperInfoBox.setOrientation(LinearLayout.VERTICAL);
        mWallpaperInfoBox.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        infoLp.topMargin = dp(12);
        mWallpaperInfoBox.setBackground(pillBg(0xFF25262C, dp(14)));

        mWallpaperInfoText = new TextView(this);
        mWallpaperInfoText.setTextColor(0xDDFFFFFF);
        mWallpaperInfoText.setTextSize(13f);
        mWallpaperInfoBox.addView(mWallpaperInfoText);
        card.addView(mWallpaperInfoBox, infoLp);

        // Mode 2 Info: Original native brand colors (iOS Dark / Theme Park style)
        mOriginalInfoBox = new LinearLayout(this);
        mOriginalInfoBox.setOrientation(LinearLayout.VERTICAL);
        mOriginalInfoBox.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams origLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        origLp.topMargin = dp(12);
        mOriginalInfoBox.setBackground(pillBg(0xFF25262C, dp(14)));

        TextView origTxt = new TextView(this);
        origTxt.setText("Каждая иконка сохраняет родные цвета (зелёный Телефон, радужный Instagram, цветные Google/Gmail/YouTube) поверх выбранного вами цвета фона или прозрачного стекла.");
        origTxt.setTextColor(0xCCFFFFFF);
        origTxt.setTextSize(12.5f);
        mOriginalInfoBox.addView(origTxt);
        card.addView(mOriginalInfoBox, origLp);

        // Mode 0 Controls: Full custom tint picker
        mTintedControlsBox = new LinearLayout(this);
        mTintedControlsBox.setOrientation(LinearLayout.VERTICAL);
        mTintedControlsBox.setPadding(0, dp(14), 0, 0);

        if (mWallpaperSwatches.length > 0) {
            LinearLayout wpRow = new LinearLayout(this);
            wpRow.setOrientation(LinearLayout.HORIZONTAL);
            wpRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView wpLbl = new TextView(this);
            wpLbl.setText("Из ваших обоев:");
            wpLbl.setTextColor(0x88FFFFFF);
            wpLbl.setTextSize(12f);
            wpRow.addView(wpLbl);

            for (int i = 0; i < mWallpaperSwatches.length; i++) {
                final int wpCol = mWallpaperSwatches[i];
                View pill = new View(this);
                int sz = dp(24);
                GradientDrawable gd = new GradientDrawable();
                gd.setShape(GradientDrawable.OVAL);
                gd.setColor(0xFF000000 | wpCol);
                gd.setStroke(dp(1.2f), 0x66FFFFFF);
                pill.setBackground(gd);
                pill.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        setTintHsvFromRgb(wpCol);
                        syncAllControls(true, false);
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
                lp.leftMargin = dp(10);
                wpRow.addView(pill, lp);
            }
            mTintedControlsBox.addView(wpRow);
            mTintedControlsBox.addView(space(10));
        }

        mHueValueView = addSliderHeader(mTintedControlsBox, "Оттенок значка", "211°");
        mHueSlider = new GradientSliderView(this);
        mHueSlider.setRainbowMode(true);
        mHueSlider.setOnChangeListener(new GradientSliderView.OnChangeListener() {
            @Override
            public void onChanged(float v, boolean fromUser) {
                mHue = v * 360f;
                if (mSat < 0.05f) mSat = 0.75f;
                syncAllControls(true, false);
            }
        });
        mTintedControlsBox.addView(mHueSlider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        mTintedControlsBox.addView(space(6));

        mSatValueView = addSliderHeader(mTintedControlsBox, "Насыщенность", "96%");
        mSatSlider = new GradientSliderView(this);
        mSatSlider.setOnChangeListener(new GradientSliderView.OnChangeListener() {
            @Override
            public void onChanged(float v, boolean fromUser) {
                mSat = v;
                syncAllControls(true, false);
            }
        });
        mTintedControlsBox.addView(mSatSlider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        mTintedControlsBox.addView(space(6));

        mValValueView = addSliderHeader(mTintedControlsBox, "Яркость значка", "100%");
        mValSlider = new GradientSliderView(this);
        mValSlider.setOnChangeListener(new GradientSliderView.OnChangeListener() {
            @Override
            public void onChanged(float v, boolean fromUser) {
                mVal = 0.40f + v * 0.60f;
                syncAllControls(true, false);
            }
        });
        mTintedControlsBox.addView(mValSlider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        mTintedControlsBox.addView(space(12));

        LinearLayout swatches = new LinearLayout(this);
        swatches.setOrientation(LinearLayout.HORIZONTAL);
        swatches.setGravity(Gravity.CENTER_VERTICAL);
        mTintSwatchViews.clear();
        for (int i = 0; i < TINT_PRESETS.length; i++) {
            final int presetRgb = TINT_PRESETS[i];
            LinearLayout slot = new LinearLayout(this);
            slot.setGravity(Gravity.CENTER);
            View dot = new View(this);
            int sz = dp(28);
            dot.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    setTintHsvFromRgb(presetRgb);
                    syncAllControls(true, false);
                }
            });
            slot.addView(dot, new LinearLayout.LayoutParams(sz, sz));
            swatches.addView(slot, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            mTintSwatchViews.add(dot);
        }
        mTintedControlsBox.addView(swatches);
        mTintedControlsBox.addView(space(12));

        LinearLayout hexRow = new LinearLayout(this);
        hexRow.setOrientation(LinearLayout.HORIZONTAL);
        hexRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView hexLbl = new TextView(this);
        hexLbl.setText("HEX значка (debug.icontint.color)");
        hexLbl.setTextColor(0xBBFFFFFF);
        hexLbl.setTextSize(12.5f);
        hexRow.addView(hexLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        mHexInput = makeHexEditText("0A84FF");
        mHexInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (mUpdatingTintHex) return;
                int parsed = Tint.parseHexColor(s.toString(), -1);
                if (parsed >= 0) {
                    setTintHsvFromRgb(parsed);
                    syncAllControls(false, false);
                }
            }
        });
        hexRow.addView(mHexInput, new LinearLayout.LayoutParams(dp(104), ViewGroup.LayoutParams.WRAP_CONTENT));
        mTintedControlsBox.addView(hexRow);

        card.addView(mTintedControlsBox);
        return card;
    }

    private View buildActionsBlock() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        mApplyButton = new TextView(this);
        mApplyButton.setText("Применить и обновить One UI Home");
        mApplyButton.setTextSize(15.5f);
        mApplyButton.setGravity(Gravity.CENTER);
        mApplyButton.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        mApplyButton.setPadding(dp(16), dp(15), dp(16), dp(15));
        mApplyButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                applyAndReloadLauncher();
            }
        });
        box.addView(mApplyButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        box.addView(space(10));

        LinearLayout subRow = new LinearLayout(this);
        subRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView resetBtn = makeSecondaryButton("Сброс");
        resetBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mUpdatingSwitches = true;
                mEnabled = true;
                mEnableSwitch.setChecked(true);
                mUpdatingSwitches = false;
                mStyle = Config.STYLE_DARK;
                mColorMode = Config.COLOR_MODE_TINTED;
                mOpacityPct = Config.defaultOpacityForStyle(mStyle);
                mRimPct = Config.defaultRimForStyle(mStyle);
                setTintHsvFromRgb(Config.DEFAULT_TINT);
                setBgHsvFromRgb(Config.DEFAULT_BG);
                syncAllControls(true, true);
            }
        });
        subRow.addView(resetBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView copyBtn = makeSecondaryButton("Копировать su-команду");
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyRootCommand();
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(10);
        subRow.addView(copyBtn, clp);
        box.addView(subRow);

        mStatusNoteView = new TextView(this);
        mStatusNoteView.setText("Кэш иконок One UI Home сбрасывается автоматически; раскладка рабочего стола и папок не затрагивается.");
        mStatusNoteView.setTextColor(0x77FFFFFF);
        mStatusNoteView.setTextSize(12f);
        mStatusNoteView.setGravity(Gravity.CENTER);
        mStatusNoteView.setPadding(dp(6), dp(12), dp(6), 0);
        box.addView(mStatusNoteView);

        box.addView(space(16));
        box.addView(buildWatermarkFooter());

        return box;
    }

    private View buildWatermarkFooter() {
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        footer.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF141519);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), 0x1AFFFFFF);
        footer.setBackground(bg);

        TextView madeBy = new TextView(this);
        madeBy.setText("Made by .Kyleus? (@kyleusdev)");
        madeBy.setTextColor(0xAAFFFFFF);
        madeBy.setTextSize(12f);
        madeBy.setGravity(Gravity.CENTER);
        madeBy.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        footer.addView(madeBy);

        mWatermarkLinkView = new TextView(this);
        mWatermarkLinkView.setText("github.com/kyleusdev  ↗");
        mWatermarkLinkView.setTextColor(0xFF64D2FF);
        mWatermarkLinkView.setTextSize(12.5f);
        mWatermarkLinkView.setGravity(Gravity.CENTER);
        mWatermarkLinkView.setTypeface(Typeface.MONOSPACE);
        mWatermarkLinkView.setPadding(dp(8), dp(4), dp(8), dp(2));
        footer.addView(mWatermarkLinkView);

        footer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://github.com/kyleusdev")));
                } catch (Throwable ignored) {
                    Toast.makeText(SettingsActivity.this,
                            "https://github.com/kyleusdev", Toast.LENGTH_SHORT).show();
                }
            }
        });
        return footer;
    }

    private void syncAllControls(boolean updateTintHex, boolean updateBgHex) {
        int tint = currentTintRgb();
        int bg = currentBgRgb();
        int uiAccent = (mColorMode == Config.COLOR_MODE_ORIGINAL) ? 0x0A84FF : tint;

        // Style & Glass sliders
        boolean showGlass = Config.isGlassStyle(mStyle);
        mGlassControlsBox.setVisibility(showGlass ? View.VISIBLE : View.GONE);
        if (showGlass) {
            mOpacitySlider.setGradientColors(0x33FFFFFF, 0xFF000000 | Tint.mix(bg, uiAccent, 70));
            mOpacitySlider.setValue((mOpacityPct - 12f) / 83f);
            mOpacitySlider.setThumbColor(0xFF000000 | uiAccent);
            mOpacityValueView.setText(mOpacityPct + "%");

            mRimSlider.setGradientColors(0xFF222226, 0xFFFFFFFF);
            mRimSlider.setValue(mRimPct / 100f);
            mRimSlider.setThumbColor(0xFFFFFFFF);
            mRimValueView.setText(mRimPct + "%");
        }

        // Background color picker (hidden only for pure AMOLED #000000)
        boolean showBgPicker = (mStyle != Config.STYLE_AMOLED);
        mBgColorBox.setVisibility(showBgPicker ? View.VISIBLE : View.GONE);
        if (showBgPicker) {
            int pureBgHue = Color.HSVToColor(new float[] { mBgHue, 0.85f, 0.9f });
            int brightBg = Color.HSVToColor(new float[] { mBgHue, mBgSat, 1f });
            mBgHueSlider.setValue(mBgHue / 360f);
            mBgHueSlider.setThumbColor(pureBgHue);
            mBgHueValueView.setText(Math.round(mBgHue) + "°");

            mBgValSlider.setGradientColors(0xFF000000, brightBg);
            mBgValSlider.setValue(mBgVal);
            mBgValSlider.setThumbColor(0xFF000000 | bg);
            mBgValValueView.setText(Math.round(mBgVal * 100f) + "%");

            if (updateBgHex) {
                mUpdatingBgHex = true;
                String bHex = Tint.formatHex(bg);
                mBgHexInput.setText(bHex);
                mBgHexInput.setSelection(bHex.length());
                mUpdatingBgHex = false;
            }
            updateSwatches(mBgSwatchViews, BG_PRESETS, bg, true);
        }

        // Glyph color mode panels
        mTintedControlsBox.setVisibility(mColorMode == Config.COLOR_MODE_TINTED ? View.VISIBLE : View.GONE);
        mWallpaperInfoBox.setVisibility(mColorMode == Config.COLOR_MODE_WALLPAPER ? View.VISIBLE : View.GONE);
        mOriginalInfoBox.setVisibility(mColorMode == Config.COLOR_MODE_ORIGINAL ? View.VISIBLE : View.GONE);

        if (mColorMode == Config.COLOR_MODE_WALLPAPER) {
            mWallpaperInfoText.setText("Material You активен · цвет из текущих обоев: #"
                    + Tint.formatHex(mWallpaperAccent)
                    + "\nПри смене обоев One UI Home автоматически обновит цвет иконок.");
        }

        if (mColorMode == Config.COLOR_MODE_TINTED) {
            int pureHue = Color.HSVToColor(new float[] { mHue, 1f, 1f });
            int desatAtVal = Color.HSVToColor(new float[] { mHue, 0f, mVal });
            int fullSatAtVal = Color.HSVToColor(new float[] { mHue, 1f, mVal });
            int darkAtSat = Color.HSVToColor(new float[] { mHue, mSat, 0.40f });
            int brightAtSat = Color.HSVToColor(new float[] { mHue, mSat, 1.0f });

            mHueSlider.setValue(mHue / 360f);
            mHueSlider.setThumbColor(pureHue);
            mHueValueView.setText(Math.round(mHue) + "°");

            mSatSlider.setGradientColors(desatAtVal, fullSatAtVal);
            mSatSlider.setValue(mSat);
            mSatSlider.setThumbColor(0xFF000000 | tint);
            mSatValueView.setText(Math.round(mSat * 100f) + "%");

            mValSlider.setGradientColors(darkAtSat, brightAtSat);
            mValSlider.setValue((mVal - 0.40f) / 0.60f);
            mValSlider.setThumbColor(0xFF000000 | tint);
            mValValueView.setText(Math.round(mVal * 100f) + "%");

            if (updateTintHex) {
                mUpdatingTintHex = true;
                String hex = Tint.formatHex(tint);
                mHexInput.setText(hex);
                mHexInput.setSelection(hex.length());
                mUpdatingTintHex = false;
            }
            updateSwatches(mTintSwatchViews, TINT_PRESETS, tint, true);
        }

        String glyphTag = mColorMode == Config.COLOR_MODE_ORIGINAL ? "ЦВЕТНЫЕ"
                : (mColorMode == Config.COLOR_MODE_WALLPAPER ? "AUTO #" + Tint.formatHex(tint)
                : "#" + Tint.formatHex(tint));
        mHexBadgeView.setText(STYLE_LABELS[mStyle] + " · " + glyphTag);

        updatePreviewWallpaperBackdrop();
        updateChips(mStyleChips, mStyle, uiAccent);
        updateChips(mColorModeChips, mColorMode, uiAccent);
        updateApplyButtonStyle(uiAccent);
        schedulePreviewRender();
    }

    private void updateChips(TextView[] chips, int selectedIndex, int accentRgb) {
        int accent = 0xFF000000 | accentRgb;
        for (int i = 0; i < chips.length; i++) {
            boolean selected = (i == selectedIndex);
            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(dp(12));
            gd.setColor(selected ? 0xFF2C2D33 : 0xFF141519);
            gd.setStroke(dp(selected ? 1.5f : 1f), selected ? accent : 0x22FFFFFF);
            chips[i].setBackground(gd);
            chips[i].setTextColor(selected ? Color.WHITE : 0x99FFFFFF);
        }
    }

    private void updateSwatches(List<View> views, int[] presets, int activeRgb, boolean highlight) {
        for (int i = 0; i < views.size(); i++) {
            int c = presets[i];
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(0xFF000000 | c);
            if (highlight && c == activeRgb) {
                gd.setStroke(dp(2.5f), Tint.lum(0xFF000000 | c) > 190 ? 0xFF0A84FF : Color.WHITE);
            } else {
                gd.setStroke(dp(1), 0x44FFFFFF);
            }
            views.get(i).setBackground(gd);
        }
    }

    private void updateApplyButtonStyle(int accentRgb) {
        mApplyButton.setBackground(pillBg(0xFF000000 | accentRgb, dp(16)));
        int textColor = Tint.lum(0xFF000000 | accentRgb) > 155 ? 0xFF0B0C0F : Color.WHITE;
        mApplyButton.setTextColor(textColor);
        if (mWatermarkLinkView != null) {
            int linkCol = Tint.lum(0xFF000000 | accentRgb) < 110
                    ? Tint.mix(accentRgb, 0xFFFFFF, 110)
                    : accentRgb;
            mWatermarkLinkView.setTextColor(0xFF000000 | linkCol);
        }
    }

    private void schedulePreviewRender() {
        if (mPreviewPending) return;
        mPreviewPending = true;
        mMainHandler.postDelayed(mRenderPreviewTask, 16);
    }

    private void loadInstalledPreviewIconsAsync() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<Drawable> loaded = new ArrayList<Drawable>();
                try {
                    PackageManager pm = getPackageManager();
                    for (String pkg : PREFERRED_PREVIEW_PKGS) {
                        if (loaded.size() >= 4) break;
                        try {
                            Drawable d = pm.getApplicationIcon(pkg);
                            if (d != null) loaded.add(d);
                        } catch (Throwable ignored) {
                        }
                    }
                    if (loaded.size() < 4) {
                        Intent q = new Intent(Intent.ACTION_MAIN);
                        q.addCategory(Intent.CATEGORY_LAUNCHER);
                        List<ResolveInfo> list = pm.queryIntentActivities(q, 0);
                        for (ResolveInfo ri : list) {
                            if (loaded.size() >= 4) break;
                            if (ri.activityInfo == null) continue;
                            if (Config.MODULE_PACKAGE.equals(ri.activityInfo.packageName)) continue;
                            try {
                                Drawable d = ri.loadIcon(pm);
                                if (d != null) loaded.add(d);
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }

                while (loaded.size() < 4) {
                    loaded.add(createFallbackSampleIcon(loaded.size()));
                }

                mMainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        mSampleIcons.clear();
                        mSampleIcons.addAll(loaded);
                        renderPreviews();
                    }
                });
            }
        }).start();
    }

    private void renderPreviews() {
        if (mPreviewViews.size() < 5) return;
        Config.Snapshot snap = currentSnapshot(0);
        int pxSize = dp(52);

        List<Bitmap> renderedApps = new ArrayList<Bitmap>(4);
        for (int i = 0; i < 4; i++) {
            Drawable src = i < mSampleIcons.size() ? mSampleIcons.get(i) : createFallbackSampleIcon(i);
            Drawable display = mEnabled ? IconTinter.tint(src, snap, 128, null) : src;
            Bitmap tile = renderSquircleTile(display, pxSize);
            renderedApps.add(tile);
            if (i < 3) {
                mPreviewViews.get(i).setImageBitmap(tile);
            }
        }

        mPreviewViews.get(3).setImageBitmap(renderFolderPreview(renderedApps, pxSize, snap));
        mPreviewViews.get(4).setImageBitmap(renderClockPreview(pxSize, snap));
    }

    private Bitmap renderSquircleTile(Drawable d, int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        if (d != null) {
            // Note: TintedAdaptiveIconDrawable in glass mode ALREADY applies smooth DST_IN squircle masking!
            if (d instanceof IconTinter.TintedAdaptiveIconDrawable) {
                d.setBounds(0, 0, size, size);
                d.draw(c);
            } else {
                Path clip = new Path();
                GlassBackgroundDrawable.buildSquirclePath(clip, 0f, 0f, size, size);
                c.save();
                c.clipPath(clip);
                d.setBounds(0, 0, size, size);
                d.draw(c);
                c.restore();
            }
        }
        return out;
    }

    private Bitmap renderFolderPreview(List<Bitmap> miniIcons, int size, Config.Snapshot snap) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Path clip = new Path();
        GlassBackgroundDrawable.buildSquirclePath(clip, 0f, 0f, size, size);
        c.save();
        c.clipPath(clip);

        if (mEnabled && snap.isGlass()) {
            GlassBackgroundDrawable g = new GlassBackgroundDrawable(
                    snap.style, snap.bg, snap.tint, Math.max(20, snap.opacityPct - 6), snap.rimPct, false);
            g.setBounds(0, 0, size, size);
            g.draw(c);
        } else {
            Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            bgPaint.setColor(0xCC26262A);
            c.drawRect(0, 0, size, size, bgPaint);
        }

        float pad = size * 0.14f;
        float gap = size * 0.08f;
        float cell = (size - 2f * pad - gap) * 0.5f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        for (int i = 0; i < Math.min(4, miniIcons.size()); i++) {
            float x = pad + (i % 2) * (cell + gap);
            float y = pad + (i / 2) * (cell + gap);
            c.drawBitmap(miniIcons.get(i), null, new RectF(x, y, x + cell, y + cell), p);
        }
        c.restore();
        return out;
    }

    private Bitmap renderClockPreview(int size, Config.Snapshot snap) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Path clip = new Path();
        GlassBackgroundDrawable.buildSquirclePath(clip, 0f, 0f, size, size);
        c.save();
        c.clipPath(clip);

        if (mEnabled) {
            GlassBackgroundDrawable bg = new GlassBackgroundDrawable(
                    snap.style, snap.bg, snap.tint, snap.opacityPct, snap.rimPct, false);
            bg.setBounds(0, 0, size, size);
            bg.draw(c);
        } else {
            c.drawColor(0xFFF4F4F6);
        }

        int glyphColor;
        if (snap.isOriginalColors()) {
            glyphColor = Tint.lum(0xFF000000 | snap.bg) > 155 ? 0x1C1C1E : 0xF2F2F7;
        } else if (snap.style == Config.STYLE_GLASS_TINTED) {
            glyphColor = Tint.luminousGlyphForGlass(snap.tint);
        } else {
            glyphColor = snap.tint;
        }

        float cx = size * 0.5f;
        float cy = size * 0.5f;
        float dialR = size * 0.35f;

        Paint dial = new Paint(Paint.ANTI_ALIAS_FLAG);
        dial.setStyle(Paint.Style.STROKE);
        dial.setStrokeWidth(Math.max(1.5f, size * 0.035f));
        dial.setColor(mEnabled ? (0x99000000 | glyphColor) : 0xFF2C2C2E);
        c.drawCircle(cx, cy, dialR, dial);

        Calendar cal = Calendar.getInstance();
        float minuteAngle = (cal.get(Calendar.MINUTE) / 60f) * 360f - 90f;
        float hourAngle = ((cal.get(Calendar.HOUR) + cal.get(Calendar.MINUTE) / 60f) / 12f) * 360f - 90f;

        Paint hand = new Paint(Paint.ANTI_ALIAS_FLAG);
        hand.setStrokeCap(Paint.Cap.ROUND);
        hand.setColor(mEnabled ? (0xFF000000 | glyphColor) : 0xFF1C1C1E);

        hand.setStrokeWidth(Math.max(2f, size * 0.055f));
        double hr = Math.toRadians(hourAngle);
        c.drawLine(cx, cy, cx + (float) Math.cos(hr) * dialR * 0.55f,
                cy + (float) Math.sin(hr) * dialR * 0.55f, hand);

        hand.setStrokeWidth(Math.max(1.6f, size * 0.04f));
        double mr = Math.toRadians(minuteAngle);
        c.drawLine(cx, cy, cx + (float) Math.cos(mr) * dialR * 0.80f,
                cy + (float) Math.sin(mr) * dialR * 0.80f, hand);

        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setColor(snap.isOriginalColors() ? 0xFFFF9F0A : (mEnabled ? (0xFF000000 | glyphColor) : 0xFFFF9F0A));
        c.drawCircle(cx, cy, size * 0.045f, dot);
        c.restore();
        return out;
    }

    private Drawable createFallbackSampleIcon(final int index) {
        final int[] bgPalette = new int[] { 0xFF34C759, 0xFF007AFF, 0xFFFF3B30, 0xFFAF52DE };
        Drawable fg = new Drawable() {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override
            public void draw(Canvas canvas) {
                android.graphics.Rect b = getBounds();
                float cx = b.exactCenterX();
                float cy = b.exactCenterY();
                float r = Math.min(b.width(), b.height()) * 0.24f;
                p.setColor(Color.WHITE);
                if (index == 0) {
                    canvas.drawCircle(cx, cy, r, p);
                } else if (index == 1) {
                    canvas.drawRoundRect(new RectF(cx - r, cy - r * 0.7f, cx + r, cy + r * 0.7f),
                            r * 0.35f, r * 0.35f, p);
                } else if (index == 2) {
                    Path tri = new Path();
                    tri.moveTo(cx - r * 0.65f, cy - r * 0.85f);
                    tri.lineTo(cx + r * 0.95f, cy);
                    tri.lineTo(cx - r * 0.65f, cy + r * 0.85f);
                    tri.close();
                    canvas.drawPath(tri, p);
                } else {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(r * 0.35f);
                    canvas.drawCircle(cx, cy, r * 0.75f, p);
                }
            }
            @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
            @Override public void setColorFilter(android.graphics.ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
        if (Build.VERSION.SDK_INT >= 26) {
            return new AdaptiveIconDrawable(new ColorDrawable(bgPalette[index % bgPalette.length]), fg);
        }
        return fg;
    }

    private String buildRootShellCommand(long rev) {
        String colorVal = (mColorMode == Config.COLOR_MODE_WALLPAPER) ? "auto"
                : (mColorMode == Config.COLOR_MODE_ORIGINAL ? "original" : Tint.formatHex(currentTintRgb()));
        String bgHex = Tint.formatHex(currentBgRgb());
        return "setprop " + Config.PROP_MODE + " " + Config.colorModeToName(mColorMode)
                + " && setprop " + Config.PROP_COLOR + " " + colorVal
                + " && setprop " + Config.PROP_AUTO_WALLPAPER + " " + (mColorMode == Config.COLOR_MODE_WALLPAPER ? "1" : "0")
                + " && setprop " + Config.PROP_BG + " " + bgHex
                + " && setprop " + Config.PROP_STYLE + " " + Config.styleToName(mStyle)
                + " && setprop " + Config.PROP_ALPHA + " " + mOpacityPct
                + " && setprop " + Config.PROP_RIM + " " + mRimPct
                + " && setprop " + Config.PROP_ENABLED + " " + (mEnabled ? "1" : "0")
                + " && setprop " + Config.PROP_REV + " " + rev
                + " && am force-stop com.sec.android.app.launcher";
    }

    private void applyAndReloadLauncher() {
        final long rev = System.currentTimeMillis();
        final String tintHex = Tint.formatHex(currentTintRgb());
        final String bgHex = Tint.formatHex(currentBgRgb());

        mPrefs.edit()
                .putString(Config.KEY_COLOR, tintHex)
                .putString(Config.KEY_BG, bgHex)
                .putInt(Config.KEY_COLOR_MODE, mColorMode)
                .putBoolean(Config.KEY_AUTO_WALLPAPER, mColorMode == Config.COLOR_MODE_WALLPAPER)
                .putInt(Config.KEY_STYLE, mStyle)
                .putInt(Config.KEY_ALPHA, mOpacityPct)
                .putInt(Config.KEY_RIM, mRimPct)
                .putBoolean(Config.KEY_ENABLED, mEnabled)
                .putLong(Config.KEY_REV, rev)
                .commit();

        final String cmd = buildRootShellCommand(rev);
        mApplyButton.setEnabled(false);
        mApplyButton.setAlpha(0.7f);

        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean rootOk = runAsRoot(cmd);
                mMainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        mApplyButton.setEnabled(true);
                        mApplyButton.setAlpha(1f);
                        if (rootOk) {
                            String modeStr = STYLE_LABELS[mStyle] + " (#" + bgHex + ") · "
                                    + COLOR_MODE_LABELS[mColorMode];
                            mStatusNoteView.setText("Применено (" + modeStr + ") — One UI Home перезапущен.");
                            mStatusNoteView.setTextColor(0xFF30D158);
                            Toast.makeText(SettingsActivity.this,
                                    "Готово! " + modeStr, Toast.LENGTH_SHORT).show();
                        } else {
                            mStatusNoteView.setText("Сохранено в LSPosed, но нет root (su). "
                                    + "Выдайте root для IconTint в KernelSU или выполните su-команду.");
                            mStatusNoteView.setTextColor(0xFFFF9F0A);
                            Toast.makeText(SettingsActivity.this,
                                    "Нет root для автоперезапуска — проверьте KernelSU",
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        }).start();
    }

    private void copyRootCommand() {
        String cmd = "su -c \"" + buildRootShellCommand(System.currentTimeMillis()) + "\"";
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("IconTint root command", cmd));
            Toast.makeText(this, "Команда скопирована в буфер обмена", Toast.LENGTH_SHORT).show();
        }
    }

    private static boolean runAsRoot(String command) {
        Process proc = null;
        try {
            proc = Runtime.getRuntime().exec(new String[] { "su" });
            OutputStream os = proc.getOutputStream();
            os.write((command + "\nexit\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
            os.close();
            return proc.waitFor() == 0;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (proc != null) {
                try { proc.destroy(); } catch (Throwable ignored) {}
            }
        }
    }

    private EditText makeHexEditText(String hint) {
        EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setTextColor(Color.WHITE);
        et.setHintTextColor(0x66FFFFFF);
        et.setHint(hint);
        et.setTextSize(13.5f);
        et.setTypeface(Typeface.MONOSPACE);
        et.setGravity(Gravity.CENTER);
        et.setFilters(new InputFilter[] { new InputFilter.LengthFilter(7) });
        et.setPadding(dp(10), dp(8), dp(10), dp(8));
        et.setBackground(pillBg(0xFF2C2C2E, dp(10)));
        return et;
    }

    private LinearLayout.LayoutParams chipLp(boolean withMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (withMargin) lp.leftMargin = dp(8);
        return lp;
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(15), dp(15), dp(15), dp(15));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1A1B1F);
        bg.setCornerRadius(dp(22));
        bg.setStroke(dp(1), 0x16FFFFFF);
        card.setBackground(bg);
        return card;
    }

    private TextView addSliderHeader(LinearLayout parent, String title, String initial) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), 0, dp(2), dp(2));

        TextView left = new TextView(this);
        left.setText(title);
        left.setTextColor(0xE6FFFFFF);
        left.setTextSize(13f);
        left.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView right = new TextView(this);
        right.setText(initial);
        right.setTextColor(0x88FFFFFF);
        right.setTextSize(12f);
        right.setTypeface(Typeface.MONOSPACE);
        row.addView(right);

        parent.addView(row);
        return right;
    }

    private TextView sectionLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(0x88FFFFFF);
        tv.setTextSize(10.5f);
        tv.setLetterSpacing(0.08f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return tv;
    }

    private TextView makeSecondaryButton(String text) {
        TextView btn = new TextView(this);
        btn.setText(text);
        btn.setTextColor(0xDDFFFFFF);
        btn.setTextSize(13f);
        btn.setGravity(Gravity.CENTER);
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btn.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0xFF1A1B1F);
        gd.setCornerRadius(dp(14));
        gd.setStroke(dp(1), 0x22FFFFFF);
        btn.setBackground(gd);
        return btn;
    }

    private GradientDrawable pillBg(int color, int radiusPx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(radiusPx);
        return gd;
    }

    private View space(int heightDp) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(heightDp)));
        return v;
    }

    private int dp(float v) {
        return Math.round(v * mDensity);
    }
}
