# IconTint

[![Build IconTint APK](https://github.com/kyleusdev/IconTint/actions/workflows/build.yml/badge.svg)](https://github.com/kyleusdev/IconTint/actions/workflows/build.yml)
[![Latest Release](https://img.shields.io/github/v/release/kyleusdev/IconTint?color=0A84FF)](https://github.com/kyleusdev/IconTint/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-1C1C1E.svg)](LICENSE)

**LSPosed-модуль (Java, legacy Xposed API) для Samsung One UI Home (`com.sec.android.app.launcher`)**, который делает тонированные иконки как на iPhone (iOS 18+ Tinted): тёмный фон `#1C1C1E` и значок выбранного вами оттенка — с интерактивным подбором цвета прямо на телефоне.

Рассчитан на **Samsung Galaxy S25 Ultra / One UI 9 / Android 12–17 (KernelSU + LSPosed)**.

---

## Возможности

- **Выбор оттенка как на iPhone (встроенный UI без лишних зависимостей)**:
  - Слайдеры **Оттенок (Hue)**, **Насыщенность**, **Яркость значка**, быстрые iOS-пресеты и ручной ввод HEX (`#RRGGBB`).
  - Выбор стиля фона: **iPhone `#1C1C1E`** (по умолчанию), **AMOLED `#000000`** или **В тон оттенка**.
  - Живой предпросмотр реальных установленных приложений, папки и часов до применения.
  - Настройки сохраняются через LSPosed `XSharedPreferences` (переживают перезагрузку) и синхронизируются с системным свойством `debug.icontint.color` через KernelSU `su`.
- **Точечный Scope и хуки**:
  - Работает строго в процессе `com.sec.android.app.launcher` (One UI Home).
  - Хукает все неабстрактные методы `android.app.ApplicationPackageManager` и `android.content.pm.LauncherActivityInfo`, возвращающие `Drawable` и содержащие `"Icon"` в имени (кроме `getUserBadge*`), включая самсунговские `sem*` (`semGetApplicationIconForIconTray`, `semGetActivityIconForIconTray`, `semGetDrawableForIconTray` и др.).
- **Без двойной тонировки**:
  - `ThreadLocal`-счётчик глубины красит только самый внешний вызов и блокирует реентерабельность на время рендера.
  - Маркер `TintedMarker` защищает от последовательной перекраски, когда One UI Home передаёт уже полученную иконку в `semGetDrawableForIconTray()`.
- **Умная перекраска иконок (`Tint.java` + `IconTinter.java`)**:
  - **`AdaptiveIconDrawable`**: если есть `getMonochrome()` (API 33+), заливает monochrome-слой выбранным цветом (`SRC_IN`) с защитой от пустого/сплошного слоя; иначе перекрашивает `foreground` по яркости. Фон заменяется на `#1C1C1E`, возвращается новый `AdaptiveIconDrawable`.
  - **Обычные `Drawable`**: безопасный рендер в `ARGB_8888` (включая копирование `Bitmap.Config.HARDWARE` и потокобезопасное клонирование через `ConstantState`) с сохранением альфа-канала.
  - **Умная инверсия**: тёмные значки на прозрачном фоне и светлые сплошные подложки (включая 72dp-окно адаптивного слоя) инвертируются автоматически; цветные подложки со светлым логотипом сохраняют светлый символ, а многоцветные логотипы сохраняют контраст.
- **Отказоустойчивость и логи**:
  - Любое исключение перехватывается и логируется в `XposedBridge`, лаунчер получает оригинальную иконку и не падает.
  - В логах LSPosed (`IconTint:`) выводится количество захуканных методов и каждый реально сработавший метод.

---

## Учтённые особенности One UI Home

| Элемент | Как работает в IconTint |
|---|---|
| **Кэш иконок** | При изменении цвета/фона/статуса хук на `Application.attach(Context)` (до открытия БД лаунчером) автоматически очищает **только** кэш-БД иконок (`*icon*.db*` + `-wal`/`-shm`/`-journal`), не затрагивая `launcher.db` / `honey.db`, раскладку рабочего стола, папки и виджеты. |
| **Папки** | Мини-иконки внутри папок и на превью перекрашиваются автоматически после сброса кэша и сохраняют валидный `ConstantState`. Фон самой папки задаётся темой One UI / цветом папки / Good Lock (Home Up). |
| **Динамические часы и календарь** | Живые `Drawable` (`Animatable`, `RotateDrawable`, классы `clock`/`calendar`/`liveicon`) не замораживаются в статичный `Bitmap`, а оборачиваются в `LiveTintDrawable` с GPU-фильтром (`ColorMatrixColorFilter` / `PorterDuffColorFilter`). |

---

## Установка (готовый APK)

1. Скачайте готовый подписанный APK из раздела [**Releases**](https://github.com/kyleusdev/IconTint/releases/latest) и установите:
   ```bash
   adb install -r IconTint-v1.0.apk
   ```
2. Откройте **LSPosed Manager** -> **Модули** -> включите **IconTint** и оставьте в Scope **только One UI Home (`com.sec.android.app.launcher`)**.
3. Откройте **KernelSU Manager** -> выдайте root-доступ приложению **IconTint** (нужен для кнопки автоприменения и перезапуска лаунчера).
4. Откройте приложение **IconTint**, выберите оттенок слайдерами и нажмите **«Применить и обновить One UI Home»**.

---

## Ручное управление через `adb` / `su`

Свойство `debug.icontint.color` (hex `RRGGBB`, по умолчанию `0A84FF`) имеет высший приоритет в текущей сессии:

```bash
# Задать янтарный оттенок и перезапустить One UI Home (кэш иконок сбросится автоматически)
adb shell su -c "setprop debug.icontint.color FF9F0A && am force-stop com.sec.android.app.launcher"

# Задать AMOLED-фон #000000 и мятный цвет
adb shell su -c "setprop debug.icontint.color 30D158 && setprop debug.icontint.bg 000000 && am force-stop com.sec.android.app.launcher"

# Временно отключить / включить тонировку
adb shell su -c "setprop debug.icontint.enabled 0 && am force-stop com.sec.android.app.launcher"
adb shell su -c "setprop debug.icontint.enabled 1 && am force-stop com.sec.android.app.launcher"
```

### Диагностика в логах LSPosed
В **LSPosed Manager -> Логи** отфильтруйте по `IconTint:`:
- `IconTint: hooked N methods (...)` — количество и список захуканных методов.
- `IconTint: triggered ... -> <mode>` — какие именно методы (`sem*` / стандартные) реально вызвал One UI Home.
- `IconTint: launcher DBs present: [...]` — список БД лаунчера при автосбросе кэша.

---

## Сборка из исходников

Внешних AndroidX/Material-зависимостей нет — проект собирается за пару секунд любым из трёх способов:

### 1. Linux / Termux / WSL (без Gradle)
```bash
chmod +x build.sh
./build.sh
# Выход: build/IconTint.apk
```

### 2. Windows PowerShell (без Gradle, нужен JDK 17/21 + Android SDK)
```powershell
.\build.ps1
# Выход: build\IconTint.apk
```

### 3. Gradle / Android Studio
```bash
./gradlew assembleRelease
# Выход: app/build/outputs/apk/release/app-release.apk
```

### Юнит-тесты алгоритма тонировки
```bash
javac --release 8 -cp app/libs/xposed-api-82-stub.jar -d /tmp/icontint-test \
  app/src/main/java/io/icontint/Tint.java \
  app/src/main/java/io/icontint/Config.java \
  tests/TintTest.java
java -cp /tmp/icontint-test:app/libs/xposed-api-82-stub.jar TintTest
```
