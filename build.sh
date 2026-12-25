#!/bin/sh
# Standalone CLI build without Gradle.
# Supports both standard Android SDK (aapt2 + d8) and Debian packages
# (aapt + dalvik-exchange + android-sdk-platform-23).
set -e
cd "$(dirname "$0")"

# Locate android.jar (override with ANDROID_JAR=/path/to/android.jar)
if [ -n "$ANDROID_JAR" ]; then
    JAR="$ANDROID_JAR"
elif [ -n "$ANDROID_HOME" ] && [ -d "$ANDROID_HOME/platforms" ]; then
    JAR=$(ls -1 "$ANDROID_HOME"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -n 1)
elif [ -n "$ANDROID_SDK_ROOT" ] && [ -d "$ANDROID_SDK_ROOT/platforms" ]; then
    JAR=$(ls -1 "$ANDROID_SDK_ROOT"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -n 1)
elif [ -f /usr/lib/android-sdk/platforms/android-23/android.jar ]; then
    JAR=/usr/lib/android-sdk/platforms/android-23/android.jar
else
    echo "ERROR: android.jar not found. Set ANDROID_HOME or ANDROID_JAR." >&2
    exit 1
fi

# Locate build-tools directory if present
BT=""
for base in "$ANDROID_HOME" "$ANDROID_SDK_ROOT"; do
    if [ -n "$base" ] && [ -d "$base/build-tools" ]; then
        BT=$(ls -1d "$base"/build-tools/* 2>/dev/null | sort -V | tail -n 1)
        break
    fi
done
[ -n "$BT" ] && PATH="$BT:$PATH"

rm -rf build
mkdir -p build/stubs build/classes build/gen build/res_flat

# Inject package/version attributes for standalone aapt/aapt2 packaging
sed 's/<manifest /<manifest package="io.icontint" android:versionCode="11" android:versionName="3.6" /' \
    app/src/main/AndroidManifest.xml > build/AndroidManifest.xml

# Compile Xposed stubs; only include AdaptiveIconDrawable stub when android.jar lacks getMonochrome() (API < 33)
if javap -cp "$JAR" android.graphics.drawable.AdaptiveIconDrawable 2>/dev/null | grep -q getMonochrome; then
    STUB_SRCS=$(find stubs/de -name '*.java')
    BOOTCP="$JAR"
else
    STUB_SRCS=$(find stubs -name '*.java')
    BOOTCP="build/stubs:$JAR"
fi
javac -nowarn -source 8 -target 8 -bootclasspath "$JAR" -d build/stubs $STUB_SRCS

# Generate R.java and package resources
if command -v aapt2 >/dev/null 2>&1; then
    aapt2 compile --dir app/src/main/res -o build/res.zip
    aapt2 link -I "$JAR" \
        --manifest build/AndroidManifest.xml \
        --min-sdk-version 31 --target-sdk-version 35 \
        -A app/src/main/assets \
        --java build/gen \
        -o build/unsigned.apk \
        build/res.zip
else
    aapt package -f -m -J build/gen \
        -M build/AndroidManifest.xml \
        -S app/src/main/res \
        -A app/src/main/assets \
        -I "$JAR" \
        --min-sdk-version 31 --target-sdk-version 35 \
        -0 arsc \
        -F build/unsigned.apk
fi

# Compile module sources + generated R.java
javac -nowarn -source 8 -target 8 -bootclasspath "$BOOTCP" -cp build/stubs -d build/classes \
    $(find app/src/main/java build/gen -name '*.java')

# Convert classes to DEX
if command -v d8 >/dev/null 2>&1; then
    d8 --release --min-api 26 --lib "$JAR" --output build \
        $(find build/classes -name '*.class')
else
    dalvik-exchange --dex --min-sdk-version=26 --output=build/classes.dex build/classes
fi

# Add classes.dex to APK
if command -v zip >/dev/null 2>&1; then
    (cd build && zip -q -u unsigned.apk classes.dex)
else
    (cd build && aapt add unsigned.apk classes.dex >/dev/null)
fi

zipalign -f -p 4 build/unsigned.apk build/aligned.apk

[ -f key.jks ] || keytool -genkeypair -keystore key.jks \
    -storepass icontint -keypass icontint -alias k -keyalg RSA -keysize 2048 \
    -validity 10000 -dname CN=IconTint

apksigner sign --v2-signing-enabled true --v3-signing-enabled true \
    --ks key.jks --ks-pass pass:icontint --ks-key-alias k \
    --out build/IconTint.apk build/aligned.apk

echo "Built: build/IconTint.apk"
