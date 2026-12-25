# IconTint

[![Build IconTint APK](https://github.com/kyleusdev/IconTint/actions/workflows/build.yml/badge.svg)](https://github.com/kyleusdev/IconTint/actions/workflows/build.yml)
[![Latest Release](https://img.shields.io/github/v/release/kyleusdev/IconTint?color=0A84FF)](https://github.com/kyleusdev/IconTint/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-1C1C1E.svg)](LICENSE)

**LSPosed-модуль (Java, legacy Xposed API) для Samsung One UI Home (`com.sec.android.app.launcher`)**, который делает иконки как на iPhone:
- **iOS 26 Liquid Glass** — настоящее полупрозрачное стекло (обои просвечивают сквозь иконки, с бликом и контуром Френеля).
- **iOS 18 Dark Icons («Цветные значки»)** — тёмный, стеклянный или **любой свой цвет фона** + родные цветные значки приложений (зелёный Телефон, голубой Telegram, радужный Instagram, цветные Google/Gmail/YouTube).
- **iOS 18 Tinted & Material You** — тонировка всех значков в выбранный оттенок или **автоподбор из обоев**.

Рассчитан на **Samsung Galaxy S25 Ultra / One UI 9 / Android 12–17 (KernelSU + LSPosed)**.

---

## Возможности (v3.6)

### 1. Фон и настоящее стекло (iOS 26 Liquid Glass)
- **Обход ограничения Android `AdaptiveIconDrawable`**: стандартный `AdaptiveIconDrawable.draw()` в AOSP принудительно заливает подложку непрозрачным чёрным (`Color.BLACK`). В v3.0 `TintedAdaptiveIconDrawable` переопределяет `draw(Canvas)` через прозрачный `saveLayer` и сглаженную `DST_IN`-маску `getIconMask()` — **обои реально просвечивают сквозь стеклянные иконки** прямо на рабочем столе One UI Home!
- **5 стилей фона**:
  - **Сплошной** — любой ваш цвет фона (по умолчанию `#1C1C1E` iPhone Dark).
  - **Тёмное стекло (Dark Liquid Glass)** — полупрозрачное стекло в выбранном вами цвете фона + блик и контур Френеля.
  - **Чистое стекло (Clear Liquid Glass)** — кристально-прозрачное стекло iOS 26 с двойным диагональным бликом и мягкой тенью под значком.
  - **Цветное стекло (Tinted Glass)** — цветное полупрозрачное стекло в тон выбранного акцента.
  - **AMOLED** — абсолютно чёрный `#000000`.
- **Отдельный выбор цвета фона**: пресеты + слайдеры **Оттенок фона**, **Светлота фона** и HEX-поле (`debug.icontint.bg`).
- **Настройки стекла**: слайдеры **Плотность стекла (`12%–95%`)** и **Блик и контур (`0%–100%`)**.

### 2. Три режима цвета значков
- **Тонировка** — слайдеры Оттенок / Насыщенность / Яркость + iOS-пресеты (включая белый `#FFFFFF`) + HEX (`debug.icontint.color`).
- **Из обоев (Material You)** — извлекает акцент из живых обоев через `WallpaperManager.getWallpaperColors()` (без разрешений на хранилище, резерв `system_accent1_200`) и автоматически обновляет кэш иконок при смене обоев (`OnColorsChangedListener`).
- **Цветные (iOS Dark / Theme Park стиль)** — сохраняет родные цвета каждого приложения; у белых значков на цветном фоне (Телефон, WhatsApp, Telegram, Instagram) переносит родной цвет/градиент фона на сам значок!

### 3. Исправления сложных иконок и защита One UI Home
- **Универсальная инверсия сплошных фонов** (`borderLum > mid`): иконки с чёрным логотипом на цветном или сером фоне (**Rust+**, **Faceit**, **Camera**, **Rossmann**) больше не превращаются в светлые серые квадраты.
- **Градиенты vs однотонные фоны**: **Instagram** остаётся без жёлтого засвета в углу, а **Lidl Plus** полностью сохраняет жёлтый квадрат и логотип `LIDL`.
- **Светлые пастельные подложки (`dm`)** корректно инвертируются по `lightRatio` без белого облака.
- **3D-иконки (Samsung Notes, Messages)** подняты по яркости через мягкую гамму (`p94` + `pow(t, 0.62)`).
- **Legacy неадаптивные иконки** оборачиваются в `TintedAdaptiveIconDrawable`, чтобы Samsung `semGetDrawableForIconTray` больше никогда не добавлял белую рамку вокруг квадратных иконок.
- **Умное отделение градиентных подложек (`PlateSeparator`)**: восстанавливает гладкий градиент по 4 краям иконки и вычитает его по RGB-дистанции, чисто отделяя логотип от сложных градиентов и светлых подложек.
- **Защита от потери деталей (`looksLikePlate` + `lostDetail`)**: автоматически отбрасывает полупрозрачные/дефектные `monochrome`-слои и при потере внутренней детализации переключается на композит `background + foreground`.
- **Страховка от «белых квадратов» (`Tint.fixBrightPlate`)**: финальный проход по уже тонированному слою переворачивает любые иконки, вышедшие как светлая пластина с тёмным/вырезанным текстом (New Yorker, T3 и т.п.), не затрагивая круглые логотипы (Telegram), а градиенты со средне-светлым краем (Steam) не дают засветов.
- **Кэш иконок, папки, динамические часы и календарь**: при изменении настроек автоматически очищаются **только** кэш-БД иконок (`*icon*.db*`) без сброса рабочего стола и папок; живые `Drawable` тонируются через GPU `LiveTintDrawable`.

---

## Установка (готовый APK)

1. Скачайте APK из [**Releases**](https://github.com/kyleusdev/IconTint/releases/latest) и установите:
   ```bash
   adb install -r IconTint-v3.6.apk
   ```
2. В **LSPosed Manager** включите **IconTint** (Scope: **только One UI Home / `com.sec.android.app.launcher`**).
3. В **KernelSU Manager** выдайте root приложению **IconTint**.
4. Откройте **IconTint**, настройте стиль стекла/фона и режим значков, нажмите **«Применить и обновить One UI Home»**.

---

## Ручное управление через `adb` / `su`

```bash
# Родные цветные значки на чёрном фоне #1C1C1E (как iOS 18 Dark / Theme Park)
adb shell su -c "setprop debug.icontint.mode original && setprop debug.icontint.style dark && setprop debug.icontint.bg 1C1C1E && am force-stop com.sec.android.app.launcher"

# Родные цветные значки на чистом прозрачном стекле iOS 26
adb shell su -c "setprop debug.icontint.mode original && setprop debug.icontint.style glass_clear && setprop debug.icontint.alpha 26 && setprop debug.icontint.rim 96 && am force-stop com.sec.android.app.launcher"

# Автоцвет из обоев (Material You) + тёмное стекло
adb shell su -c "setprop debug.icontint.mode wallpaper && setprop debug.icontint.color auto && setprop debug.icontint.style glass_dark && setprop debug.icontint.alpha 54 && am force-stop com.sec.android.app.launcher"

# Классическая тонировка #0A84FF на тёмно-синем фоне #0E1B2E
adb shell su -c "setprop debug.icontint.mode tinted && setprop debug.icontint.color 0A84FF && setprop debug.icontint.bg 0E1B2E && setprop debug.icontint.style dark && am force-stop com.sec.android.app.launcher"
```

---

## Сборка из исходников

```bash
./build.sh                  # Linux / Termux / WSL -> build/IconTint.apk
.\build.ps1                 # Windows PowerShell   -> build\IconTint.apk
./gradlew assembleRelease   # Gradle / Android Studio
```
