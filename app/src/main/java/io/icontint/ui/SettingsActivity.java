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
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import io.icontint.Config;
import io.icontint.IconTinter;
import io.icontint.Tint;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * iPhone iOS-18-style Tinted Icon Customizer for One UI Home.
 *
 * Lets the user choose Hue, Saturation/Intensity, Brightness, HEX code, and background
 * shade with a real-time preview of actual installed app icons, a folder preview,
 * and a dynamic clock preview — then applies directly via LSPosed XSharedPreferences
 * and KernelSU root (`setprop debug.icontint.color` + One UI Home reload).
 */
public final class SettingsActivity extends Activity {

    private static final int[] PRESETS = new int[] {
        0x0A84FF, // iOS Blue
        0x30D158, // iOS Mint/Green
        0xFF9F0A, // iOS Amber
        0xFF375F, // iOS Pink/Red
        0xBF5AF2, // iOS Purple
        0x64D2FF, // iOS Ice Cyan
        0xFFD60A, // iOS Gold
        0xE5E5EA  // iOS Silver
    };

    private static final String[] PREFERRED_PREVIEW_PKGS = new String[] {
        "com.android.settings",
        "com.sec.android.app.camera",
        "com.sec.android.gallery3d",
        "com.android.chrome",
        "com.samsung.android.messaging",
        "com.samsung.android.dialer",
        "com.sec.android.app.myfiles",
        "org.telegram.messenger",
        "com.whatsapp",
        "com.google.android.youtube"
    };

    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final List<Drawable> mSampleIcons = new ArrayList<Drawable>();
    private final List<ImageView> mPreviewViews = new ArrayList<ImageView>();
    private final List<View> mSwatchViews = new ArrayList<View>();
    private final TextView[] mBgChips = new TextView[3];

    private float mDensity;
    private SharedPreferences mPrefs;
    private boolean mWorldReadableOk;

    // Color state (HSV: h=0..360, s=0..1, v=0.4..1)
    private float mHue = 211f;
    private float mSat = 0.96f;
    private float mVal = 1.0f;
    private int mBgMode = Config.BG_MODE_IPHONE;
    private boolean mEnabled = true;

    private boolean mUpdatingHex;
    private boolean mPreviewPending;

    private TextView mHexBadgeView;
    private TextView mHueValueView;
    private TextView mSatValueView;
    private TextView mValValueView;
    private GradientSliderView mHueSlider;
    private GradientSliderView mSatSlider;
    private GradientSliderView mValSlider;
    private EditText mHexInput;
    private TextView mApplyButton;
    private TextView mStatusNoteView;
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
        loadSavedState();
        setContentView(buildContentView());
        syncAllControlsFromHsv(true);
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
            // LSPosed intercepts MODE_WORLD_READABLE when xposedsharedprefs=true is active.
            mPrefs = getSharedPreferences(Config.PREF_NAME, Context.MODE_WORLD_READABLE);
            mWorldReadableOk = true;
        } catch (SecurityException e) {
            mPrefs = getSharedPreferences(Config.PREF_NAME, Context.MODE_PRIVATE);
            mWorldReadableOk = false;
        }
    }

    private void loadSavedState() {
        mEnabled = mPrefs.getBoolean(Config.KEY_ENABLED, true);
        String propEnabled = Config.getSystemProp(Config.PROP_ENABLED);
        if ("0".equals(propEnabled) || "false".equalsIgnoreCase(propEnabled) || "off".equalsIgnoreCase(propEnabled)) {
            mEnabled = false;
        } else if ("1".equals(propEnabled) || "true".equalsIgnoreCase(propEnabled) || "on".equalsIgnoreCase(propEnabled)) {
            mEnabled = true;
        }

        mBgMode = mPrefs.getInt(Config.KEY_BG_MODE, Config.BG_MODE_IPHONE);

        // Prefer live system prop if user already set it via terminal/ADB
        String propColor = Config.getSystemProp(Config.PROP_COLOR);
        int savedColor = Tint.parseHexColor(mPrefs.getString(Config.KEY_COLOR, null), Config.DEFAULT_TINT);
        int activeColor = Tint.parseHexColor(propColor, savedColor);

        setHsvFromRgb(activeColor);
    }

    private void setHsvFromRgb(int rgb) {
        float[] hsv = new float[3];
        Color.colorToHSV(0xFF000000 | (rgb & 0xFFFFFF), hsv);
        if (hsv[1] > 0.01f) {
            mHue = hsv[0];
        }
        mSat = hsv[1];
        mVal = Math.max(0.40f, hsv[2]);
    }

    private int currentTintRgb() {
        return Color.HSVToColor(new float[] { mHue, mSat, mVal }) & 0xFFFFFF;
    }

    private int currentBgRgb() {
        if (mBgMode == Config.BG_MODE_AMOLED) return 0x000000;
        if (mBgMode == Config.BG_MODE_TINTED) return Tint.tintedBackgroundFor(currentTintRgb());
        return Config.DEFAULT_BG;
    }

    private View buildContentView() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0D0D0F);
        scroll.setFillViewport(true);

        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        final int basePad = dp(18);
        root.setPadding(basePad, dp(16), basePad, dp(28));

        // Edge-to-edge safe insets for One UI 9 / Android 15+
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int top = insets.getSystemWindowInsetTop();
                int bottom = insets.getSystemWindowInsetBottom();
                v.setPadding(basePad, top + dp(12), basePad, bottom + dp(24));
                return insets;
            }
        });

        root.addView(buildHeader());
        root.addView(space(14));
        root.addView(buildPreviewCard());
        root.addView(space(14));
        root.addView(buildSlidersCard());
        root.addView(space(14));
        root.addView(buildBgAndPresetsCard());
        root.addView(space(18));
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
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(titles, tlp);

        TextView title = new TextView(this);
        title.setText("IconTint");
        title.setTextColor(Color.WHITE);
        title.setTextSize(26f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titles.addView(title);

        TextView badge = new TextView(this);
        if (mWorldReadableOk) {
            badge.setText("● LSPosed активен · One UI Home");
            badge.setTextColor(0xFF30D158);
        } else {
            badge.setText("● Включите модуль в LSPosed (scope: One UI Home)");
            badge.setTextColor(0xFFFF9F0A);
        }
        badge.setTextSize(12.5f);
        badge.setPadding(0, dp(2), 0, 0);
        titles.addView(badge);

        mEnableSwitch = new Switch(this);
        mEnableSwitch.setChecked(mEnabled);
        mEnableSwitch.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                mEnabled = isChecked;
                schedulePreviewRender();
            }
        });
        row.addView(mEnableSwitch);
        return row;
    }

    private View buildPreviewCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(16));

        GradientDrawable cardBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[] { 0xFF1A1E2A, 0xFF131318, 0xFF1B1722 });
        cardBg.setCornerRadius(dp(22));
        cardBg.setStroke(dp(1), 0x22FFFFFF);
        card.setBackground(cardBg);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView lbl = new TextView(this);
        lbl.setText("ПРЕДПРОСМОТР РАБОЧЕГО СТОЛА");
        lbl.setTextColor(0x99FFFFFF);
        lbl.setTextSize(11f);
        lbl.setLetterSpacing(0.08f);
        lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        topRow.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        mHexBadgeView = new TextView(this);
        mHexBadgeView.setTextColor(0xDDFFFFFF);
        mHexBadgeView.setTextSize(12f);
        mHexBadgeView.setTypeface(Typeface.MONOSPACE);
        mHexBadgeView.setPadding(dp(8), dp(3), dp(8), dp(3));
        mHexBadgeView.setBackground(pillBg(0x26FFFFFF, dp(10)));
        topRow.addView(mHexBadgeView);
        card.addView(topRow);

        card.addView(space(14));

        LinearLayout iconRow = new LinearLayout(this);
        iconRow.setOrientation(LinearLayout.HORIZONTAL);
        iconRow.setGravity(Gravity.CENTER);

        String[] labels = new String[] { "App 1", "App 2", "App 3", "Папка", "Часы" };
        mPreviewViews.clear();
        for (int i = 0; i < 5; i++) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);

            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int iconPx = dp(52);
            cell.addView(iv, new LinearLayout.LayoutParams(iconPx, iconPx));
            mPreviewViews.add(iv);

            TextView cap = new TextView(this);
            cap.setText(labels[i]);
            cap.setTextColor(0xAAFFFFFF);
            cap.setTextSize(10.5f);
            cap.setGravity(Gravity.CENTER);
            cap.setSingleLine(true);
            cap.setPadding(0, dp(5), 0, 0);
            cell.addView(cap);

            iconRow.addView(cell, clp);
        }
        card.addView(iconRow);
        return card;
    }

    private View buildSlidersCard() {
        LinearLayout card = makeCard();

        // 1. Hue slider (iOS rainbow)
        mHueValueView = addSliderHeader(card, "Оттенок", "211°");
        mHueSlider = new GradientSliderView(this);
        mHueSlider.setRainbowMode(true);
        mHueSlider.setOnChangeListener(new GradientSliderView.OnChangeListener() {
            @Override
            public void onChanged(float v, boolean fromUser) {
                mHue = v * 360f;
                if (mSat < 0.05f) mSat = 0.75f; // picking a hue brings color alive smoothly
                syncAllControlsFromHsv(true);
            }
        });
        card.addView(mHueSlider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        card.addView(space(10));

        // 2. Saturation / Tint intensity slider (silver -> vivid hue)
        mSatValueView = addSliderHeader(card, "Насыщенность", "96%");
        mSatSlider = new GradientSliderView(this);
        mSatSlider.setOnChangeListener(new GradientSliderView.OnChangeListener() {
            @Override
            public void onChanged(float v, boolean fromUser) {
                mSat = v;
                syncAllControlsFromHsv(true);
            }
        });
        card.addView(mSatSlider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        card.addView(space(10));

        // 3. Brightness slider (40%..100%)
        mValValueView = addSliderHeader(card, "Яркость значка", "100%");
        mValSlider = new GradientSliderView(this);
        mValSlider.setOnChangeListener(new GradientSliderView.OnChangeListener() {
            @Override
            public void onChanged(float v, boolean fromUser) {
                mVal = 0.40f + v * 0.60f;
                syncAllControlsFromHsv(true);
            }
        });
        card.addView(mValSlider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return card;
    }

    private View buildBgAndPresetsCard() {
        LinearLayout card = makeCard();

        TextView pLbl = sectionLabel("БЫСТРЫЕ ОТТЕНКИ");
        card.addView(pLbl);
        card.addView(space(10));

        LinearLayout swatches = new LinearLayout(this);
        swatches.setOrientation(LinearLayout.HORIZONTAL);
        swatches.setGravity(Gravity.CENTER_VERTICAL);
        mSwatchViews.clear();

        for (int i = 0; i < PRESETS.length; i++) {
            final int presetRgb = PRESETS[i];
            LinearLayout slot = new LinearLayout(this);
            slot.setGravity(Gravity.CENTER);
            View dot = new View(this);
            int sz = dp(30);
            dot.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    setHsvFromRgb(presetRgb);
                    syncAllControlsFromHsv(true);
                }
            });
            slot.addView(dot, new LinearLayout.LayoutParams(sz, sz));
            swatches.addView(slot, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            mSwatchViews.add(dot);
        }
        card.addView(swatches);

        card.addView(space(14));

        // HEX manual input row
        LinearLayout hexRow = new LinearLayout(this);
        hexRow.setOrientation(LinearLayout.HORIZONTAL);
        hexRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView hexLbl = new TextView(this);
        hexLbl.setText("HEX (debug.icontint.color)");
        hexLbl.setTextColor(0xBBFFFFFF);
        hexLbl.setTextSize(13.5f);
        hexRow.addView(hexLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        mHexInput = new EditText(this);
        mHexInput.setSingleLine(true);
        mHexInput.setTextColor(Color.WHITE);
        mHexInput.setHintTextColor(0x66FFFFFF);
        mHexInput.setHint("0A84FF");
        mHexInput.setTextSize(14f);
        mHexInput.setTypeface(Typeface.MONOSPACE);
        mHexInput.setGravity(Gravity.CENTER);
        mHexInput.setFilters(new InputFilter[] { new InputFilter.LengthFilter(7) });
        mHexInput.setPadding(dp(12), dp(8), dp(12), dp(8));
        mHexInput.setBackground(pillBg(0xFF2C2C2E, dp(10)));
        mHexInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (mUpdatingHex) return;
                int parsed = Tint.parseHexColor(s.toString(), -1);
                if (parsed >= 0) {
                    setHsvFromRgb(parsed);
                    syncAllControlsFromHsv(false);
                }
            }
        });
        hexRow.addView(mHexInput, new LinearLayout.LayoutParams(dp(106), ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(hexRow);

        card.addView(space(14));

        TextView bgLbl = sectionLabel("ФОН ИКОНОК");
        card.addView(bgLbl);
        card.addView(space(8));

        LinearLayout bgRow = new LinearLayout(this);
        bgRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] bgNames = new String[] { "iPhone #1C1C1E", "AMOLED #000", "В тон" };
        for (int i = 0; i < 3; i++) {
            final int mode = i;
            TextView chip = new TextView(this);
            chip.setText(bgNames[i]);
            chip.setTextSize(12.5f);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(8), dp(9), dp(8), dp(9));
            chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    mBgMode = mode;
                    updateBgChips();
                    updateHexBadge();
                    schedulePreviewRender();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(8);
            bgRow.addView(chip, lp);
            mBgChips[i] = chip;
        }
        card.addView(bgRow);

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

        TextView resetBtn = makeSecondaryButton("Сброс (#0A84FF)");
        resetBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mEnabled = true;
                mEnableSwitch.setChecked(true);
                mBgMode = Config.BG_MODE_IPHONE;
                setHsvFromRgb(Config.DEFAULT_TINT);
                syncAllControlsFromHsv(true);
            }
        });
        subRow.addView(resetBtn, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView copyBtn = makeSecondaryButton("Копировать su-команду");
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyRootCommand();
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(10);
        subRow.addView(copyBtn, clp);
        box.addView(subRow);

        mStatusNoteView = new TextView(this);
        mStatusNoteView.setText("Кэш иконок One UI Home очищается автоматически при смене цвета; раскладка рабочего стола и папок не затрагивается.");
        mStatusNoteView.setTextColor(0x77FFFFFF);
        mStatusNoteView.setTextSize(12f);
        mStatusNoteView.setGravity(Gravity.CENTER);
        mStatusNoteView.setPadding(dp(6), dp(12), dp(6), 0);
        box.addView(mStatusNoteView);

        return box;
    }

    private void syncAllControlsFromHsv(boolean updateHexField) {
        int tint = currentTintRgb();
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

        if (updateHexField) {
            mUpdatingHex = true;
            String hex = Tint.formatHex(tint);
            mHexInput.setText(hex);
            mHexInput.setSelection(hex.length());
            mUpdatingHex = false;
        }

        updateHexBadge();
        updateSwatchHighlights(tint);
        updateBgChips();
        updateApplyButtonStyle(tint);
        schedulePreviewRender();
    }

    private void updateHexBadge() {
        mHexBadgeView.setText("#" + Tint.formatHex(currentTintRgb())
                + " · #" + Tint.formatHex(currentBgRgb()));
    }

    private void updateSwatchHighlights(int activeRgb) {
        for (int i = 0; i < mSwatchViews.size(); i++) {
            int c = PRESETS[i];
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(0xFF000000 | c);
            if (c == activeRgb) {
                gd.setStroke(dp(2.5f), Color.WHITE);
            } else {
                gd.setStroke(dp(1), 0x33FFFFFF);
            }
            mSwatchViews.get(i).setBackground(gd);
        }
    }

    private void updateBgChips() {
        int accent = 0xFF000000 | currentTintRgb();
        for (int i = 0; i < mBgChips.length; i++) {
            boolean selected = (i == mBgMode);
            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(dp(11));
            gd.setColor(selected ? 0xFF2C2C30 : 0xFF141416);
            gd.setStroke(dp(selected ? 1.5f : 1f), selected ? accent : 0x22FFFFFF);
            mBgChips[i].setBackground(gd);
            mBgChips[i].setTextColor(selected ? Color.WHITE : 0x99FFFFFF);
        }
    }

    private void updateApplyButtonStyle(int tintRgb) {
        mApplyButton.setBackground(pillBg(0xFF000000 | tintRgb, dp(16)));
        int textColor = Tint.lum(0xFF000000 | tintRgb) > 155 ? 0xFF0D0D0F : Color.WHITE;
        mApplyButton.setTextColor(textColor);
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
        int tint = currentTintRgb();
        int bg = currentBgRgb();
        int pxSize = dp(52);

        List<Bitmap> renderedApps = new ArrayList<Bitmap>(4);
        for (int i = 0; i < 4; i++) {
            Drawable src = i < mSampleIcons.size() ? mSampleIcons.get(i) : createFallbackSampleIcon(i);
            Drawable display = mEnabled ? IconTinter.tint(src, bg, tint, 128, null) : src;
            Bitmap tile = renderSquircleTile(display, pxSize, mEnabled ? bg : 0x2C2C2E);
            renderedApps.add(tile);
            if (i < 3) {
                mPreviewViews.get(i).setImageBitmap(tile);
            }
        }

        // Slot 4: Folder preview containing 4 mini tinted app icons
        mPreviewViews.get(3).setImageBitmap(renderFolderPreview(renderedApps, pxSize));

        // Slot 5: Dynamic Clock preview (live time!)
        mPreviewViews.get(4).setImageBitmap(renderClockPreview(pxSize, bg, tint, mEnabled));
    }

    private Bitmap renderSquircleTile(Drawable d, int size, int fallbackBg) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Path clip = new Path();
        float r = size * 0.27f;
        clip.addRoundRect(new RectF(0, 0, size, size), r, r, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        c.drawColor(0xFF000000 | (fallbackBg & 0xFFFFFF));

        if (d != null) {
            d.setBounds(0, 0, size, size);
            d.draw(c);
        }
        c.restore();

        Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1f, mDensity * 0.8f));
        rim.setColor(0x22FFFFFF);
        c.drawPath(clip, rim);
        return out;
    }

    private Bitmap renderFolderPreview(List<Bitmap> miniIcons, int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        RectF rect = new RectF(0, 0, size, size);
        float r = size * 0.27f;

        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setColor(0xCC26262A);
        c.drawRoundRect(rect, r, r, bgPaint);

        float pad = size * 0.14f;
        float gap = size * 0.08f;
        float cell = (size - 2f * pad - gap) * 0.5f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        for (int i = 0; i < Math.min(4, miniIcons.size()); i++) {
            float x = pad + (i % 2) * (cell + gap);
            float y = pad + (i / 2) * (cell + gap);
            c.drawBitmap(miniIcons.get(i), null, new RectF(x, y, x + cell, y + cell), p);
        }

        Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1f, mDensity * 0.8f));
        rim.setColor(0x33FFFFFF);
        c.drawRoundRect(rect, r, r, rim);
        return out;
    }

    private Bitmap renderClockPreview(int size, int bgRgb, int tintRgb, boolean tinted) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        RectF rect = new RectF(0, 0, size, size);
        float r = size * 0.27f;
        Path clip = new Path();
        clip.addRoundRect(rect, r, r, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        c.drawColor(0xFF000000 | (tinted ? bgRgb : 0xF4F4F6));

        float cx = size * 0.5f;
        float cy = size * 0.5f;
        float dialR = size * 0.36f;

        Paint dial = new Paint(Paint.ANTI_ALIAS_FLAG);
        dial.setStyle(Paint.Style.STROKE);
        dial.setStrokeWidth(Math.max(1.5f, size * 0.035f));
        dial.setColor(tinted ? (0x88000000 | tintRgb) : 0xFF2C2C2E);
        c.drawCircle(cx, cy, dialR, dial);

        Calendar cal = Calendar.getInstance();
        float minuteAngle = (cal.get(Calendar.MINUTE) / 60f) * 360f - 90f;
        float hourAngle = ((cal.get(Calendar.HOUR) + cal.get(Calendar.MINUTE) / 60f) / 12f) * 360f - 90f;

        Paint hand = new Paint(Paint.ANTI_ALIAS_FLAG);
        hand.setStrokeCap(Paint.Cap.ROUND);
        hand.setColor(tinted ? (0xFF000000 | tintRgb) : 0xFF1C1C1E);

        hand.setStrokeWidth(Math.max(2f, size * 0.055f));
        double hr = Math.toRadians(hourAngle);
        c.drawLine(cx, cy, cx + (float) Math.cos(hr) * dialR * 0.55f,
                cy + (float) Math.sin(hr) * dialR * 0.55f, hand);

        hand.setStrokeWidth(Math.max(1.6f, size * 0.04f));
        double mr = Math.toRadians(minuteAngle);
        c.drawLine(cx, cy, cx + (float) Math.cos(mr) * dialR * 0.80f,
                cy + (float) Math.sin(mr) * dialR * 0.80f, hand);

        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setColor(tinted ? (0xFF000000 | tintRgb) : 0xFFFF9F0A);
        c.drawCircle(cx, cy, size * 0.045f, dot);
        c.restore();

        Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1f, mDensity * 0.8f));
        rim.setColor(0x22FFFFFF);
        c.drawPath(clip, rim);
        return out;
    }

    private Drawable createFallbackSampleIcon(final int index) {
        final int[] bgPalette = new int[] { 0xFF34C759, 0xFF007AFF, 0xFFFF9500, 0xFFAF52DE };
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
                    canvas.drawRoundRect(new RectF(cx - r, cy - r * 0.7f, cx + r, cy + r * 0.7f), r * 0.35f, r * 0.35f, p);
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
        String tintHex = Tint.formatHex(currentTintRgb());
        String bgHex = Tint.formatHex(currentBgRgb());
        String en = mEnabled ? "1" : "0";
        return "setprop " + Config.PROP_COLOR + " " + tintHex
                + " && setprop " + Config.PROP_BG + " " + bgHex
                + " && setprop " + Config.PROP_ENABLED + " " + en
                + " && setprop " + Config.PROP_REV + " " + rev
                + " && am force-stop com.sec.android.app.launcher";
    }

    private void applyAndReloadLauncher() {
        final long rev = System.currentTimeMillis();
        final String tintHex = Tint.formatHex(currentTintRgb());
        final String bgHex = Tint.formatHex(currentBgRgb());

        // 1. Persist to LSPosed XSharedPreferences (survives reboots)
        mPrefs.edit()
                .putString(Config.KEY_COLOR, tintHex)
                .putString(Config.KEY_BG, bgHex)
                .putInt(Config.KEY_BG_MODE, mBgMode)
                .putBoolean(Config.KEY_ENABLED, mEnabled)
                .putLong(Config.KEY_REV, rev)
                .commit();

        final String cmd = buildRootShellCommand(rev);
        mApplyButton.setEnabled(false);
        mApplyButton.setAlpha(0.7f);

        // 2. Apply live props and restart One UI Home via KernelSU root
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
                            mStatusNoteView.setText("Применено (#" + tintHex
                                    + " на #" + bgHex + ") — One UI Home перезапущен.");
                            mStatusNoteView.setTextColor(0xFF30D158);
                            Toast.makeText(SettingsActivity.this,
                                    "Готово! Оттенок #" + tintHex + " применён", Toast.LENGTH_SHORT).show();
                        } else {
                            mStatusNoteView.setText("Настройки сохранены в LSPosed, но нет доступа root (su). "
                                    + "Выдайте root для IconTint в KernelSU или выполните скопированную команду.");
                            mStatusNoteView.setTextColor(0xFFFF9F0A);
                            Toast.makeText(SettingsActivity.this,
                                    "Нет root для автоперезапуска лаунчера — проверьте KernelSU",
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

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1C1C1E);
        bg.setCornerRadius(dp(22));
        bg.setStroke(dp(1), 0x16FFFFFF);
        card.setBackground(bg);
        return card;
    }

    private TextView addSliderHeader(LinearLayout parent, String title, String initial) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), 0, dp(2), dp(4));

        TextView left = new TextView(this);
        left.setText(title);
        left.setTextColor(0xE6FFFFFF);
        left.setTextSize(14f);
        left.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView right = new TextView(this);
        right.setText(initial);
        right.setTextColor(0x88FFFFFF);
        right.setTextSize(13f);
        right.setTypeface(Typeface.MONOSPACE);
        row.addView(right);

        parent.addView(row);
        return right;
    }

    private TextView sectionLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(0x88FFFFFF);
        tv.setTextSize(11f);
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
        gd.setColor(0xFF1C1C1E);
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
