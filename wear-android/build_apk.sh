#!/usr/bin/env bash
# 不依赖 Gradle/AGP：直接用 Android SDK build-tools 编译 APK
# 用法: ./build_apk.sh   （需要 JDK 17+，ANDROID_HOME 或默认 ~/Library/Android/sdk）
set -euo pipefail
cd "$(dirname "$0")"

ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$ANDROID_HOME/build-tools/34.0.0"
PLATFORM="$ANDROID_HOME/platforms/android-34/android.jar"
JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 17 2>/dev/null || /usr/libexec/java_home)}"
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"
JAVAC="$JAVA_HOME/bin/javac"
KEYTOOL="$JAVA_HOME/bin/keytool"

OUT=build
DIST=../dist
rm -rf "$OUT" && mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$DIST"

# 1. 资源编译与链接（生成 R.java + 基础资源包）
"$BT/aapt2" compile --dir res -o "$OUT/res.zip"
"$BT/aapt2" link -I "$PLATFORM" \
  --manifest AndroidManifest.xml \
  --java "$OUT/gen" \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code 1 --version-name 0.1.0 \
  -o "$OUT/base.apk" "$OUT/res.zip"

# 2. 编译 Java
find java "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
"$JAVAC" --release 8 -classpath "$PLATFORM" -d "$OUT/classes" @"$OUT/sources.txt" 2>&1 | grep -v 'bootstrap class path' || true

# 3. d8 生成 dex
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
"$BT/d8" --lib "$PLATFORM" --output "$OUT/dex" @"$OUT/classes.txt"

# 4. 打包 + 对齐 + 签名
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -r ../unsigned.apk classes*.dex)
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
KS="$OUT/debug.keystore"
if [ ! -f "$KS" ]; then
  "$KEYTOOL" -genkeypair -v -keystore "$KS" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=WristMemo Debug,O=WristMemo,C=CN" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --out "$DIST/wrist-memo-wear-0.1.0.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify --print-certs "$DIST/wrist-memo-wear-0.1.0.apk" | head -3
echo "APK: $DIST/wrist-memo-wear-0.1.0.apk"
