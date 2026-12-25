# IconTint

[![Build IconTint APK](https://github.com/kyleusdev/IconTint/actions/workflows/build.yml/badge.svg)](https://github.com/kyleusdev/IconTint/actions/workflows/build.yml)
[![Latest Release](https://img.shields.io/github/v/release/kyleusdev/IconTint?color=0A84FF)](https://github.com/kyleusdev/IconTint/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-1C1C1E.svg)](LICENSE)

**LSPosed-модуль (Java, legacy Xposed API) для Samsung One UI Home (`com.sec.android.app.launcher`)**, который делает иконки как на iPhone (**iOS 18 Dark Tinted** и **iOS 26 Liquid Glass / Clear Glass**) с живым выбором оттенка и **автоподбором цвета из обоев как Material You**.

Рассчитан на **Samsung Galaxy S25 Ultra / One UI 9 / Android 12–17 (KernelSU + LSPosed)**.

---

## Возможности (v2.0)

- **5 стилей фона и стекла (как на iPhone iOS 18 / iOS 26)**:
  - **Тёмный `#1C1C1E`** — классические тёмные тонированные иконки iOS 18.
  - **Тёмное стекло (Dark Liquid Glass)** — полупрозрачное дымчатое стекло с просвечивающими обоями, бликом и контуром Френеля.
  - **Чистое стекло (Clear Liquid Glass)** — максимально прозрачное стекло iOS 26 с двойным диагональным стеклянным бликом и мягкой тенью под значком.
  - **Цветное стекло (Tinted Glass)** — полупрозрачное цветное стекло в тон выбранного оттенка со светящимся значком.
  - **AMOLED `#000000`** — абсолютно чёрный фон.
  - Настраиваемые слайдеры **Плотность стекла (`12%–95%`)** и **Блик и контур стекла (`0%–100%`)**.
- **Автоцвет из обоев (Material You)**:
  - Тумблер **«Цвет из обоев (Material You)»** сам извлекает палитру живых обоев через `WallpaperManager.getWallpaperColors()` (без разрешений на хранилище, с резервом на `android.R.color.system_accent1_200`) и автоматически подстраивает цвет иконок при смене обоев (`OnColorsChangedListener`).
  - Также доступны живые кружки палитры прямо из текущих обоев и ручные слайдеры **Оттенок / Насыщенность / Яркость + HEX**.
- **Точечный Scope и хуки**:
  - Работает строго в процессе `com.sec.android.app.launcher` (One UI Home).
  - Хукает все неабстрактные методы `android.app.ApplicationPackageManager` и `android.content.pm.LauncherActivityInfo`, возвращающие `Drawable` и содержащие `"Icon"` в имени (кроме `getUserBadge*`), включая самсунговские `sem*`.
- **Без двойной тонировки**:
  - `ThreadLocal`-счётчик глубины + маркер `TintedMarker` (защищает от последовательных вызовов `getApplicationIcon()` -> `semGetDrawableForIconTray()`).
- **Улучшенный движок перекраски (v2.0)**:
  - **Градиентные иконки с белым знаком (Instagram, WhatsApp, Telegram)**: отделение белого знака по насыщенности и белизне — яркие жёлтые/оранжевые углы градиента больше не дают белых засветов.
  - **Светлые подложки с цветными волнами (`dm`, банки)**: корректная детекция белой подложки по доле белого (`whiteRatio`) — нет белых пятен за тёмным текстом.
  - **Мелкие логотипы (< 5% площади) и составные адаптивные иконки**: гистограмма `0.4% / 99.6%` и автоматический фоллбэк на композит `background + foreground`, если `foreground` пустой/однотонный/рамочный — больше нет «пустых серых квадратов» и «пустых рамок».
  - **Вырезка подложки для стекла**: в режимах Liquid Glass сплошной фон иконок вроде Instagram и `dm` аккуратно вырезается в прозрачную альфу, чтобы обои просвечивали и через них.
- **Кэш иконок, папки, динамические часы и календарь**:
  - Автоматический сброс **только** кэш-БД иконок (`*icon*.db*`) в `Application.attach(Context)` до открытия БД лаунчером — раскладка рабочего стола, виджеты и папки не затрагиваются.
  - Живые иконки (`Animatable`, `RotateDrawable`, `clock`/`calendar`/`liveicon`) тонируются через GPU `LiveTintDrawable` (`ColorMatrixColorFilter` / `PorterDuffColorFilter`) без заморозки.

---

## Установка (готовый APK)

1. Скачайте APK из [**Releases**](https://github.com/kyleusdev/IconTint/releases/latest) и установите:
   ```bash
   adb install -r IconTint-v2.0.apk
   ```
2. Откройте **LSPosed Manager** -> **Модули** -> включите **IconTint** и оставьте в Scope **только One UI Home (`com.sec.android.app.launcher`)**.
3. Откройте **KernelSU Manager** -> выдайте root приложению **IconTint** (для кнопки автоприменения).
4. Откройте **IconTint**, выберите стиль стекла/фона и цвет (или включите **Цвет из обоев**), затем нажмите **«Применить и обновить One UI Home»**.

---

## Ручное управление через `adb` / `su`

```bash
# Автоцвет из обоев + Чистое стекло iOS 26
adb shell su -c "setprop debug.icontint.color auto && setprop debug.icontint.style glass_clear && setprop debug.icontint.alpha 28 && setprop debug.icontint.rim 95 && am force-stop com.sec.android.app.launcher"

# Тёмное стекло + янтарный цвет
adb shell su -c "setprop debug.icontint.color FF9F0A && setprop debug.icontint.style glass_dark && setprop debug.icontint.alpha 58 && am force-stop com.sec.android.app.launcher"

# Классический тёмный iOS 18 (#1C1C1E + синий #0A84FF)
adb shell su -c "setprop debug.icontint.color 0A84FF && setprop debug.icontint.style dark && am force-stop com.sec.android.app.launcher"

# Временно выключить / включить тонировку
adb shell su -c "setprop debug.icontint.enabled 0 && am force-stop com.sec.android.app.launcher"
adb shell su -c "setprop debug.icontint.enabled 1 && am force-stop com.sec.android.app.launcher"
```

---

## Сборка из исходников

```bash
# Linux / Termux / WSL (без Gradle)
./build.sh              # -> build/IconTint.apk

# Windows PowerShell (без Gradle)
.\build.ps1             # -> build\IconTint.apk

# Gradle / Android Studio
./gradlew assembleRelease
```
