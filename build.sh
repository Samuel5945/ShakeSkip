#!/usr/bin/env bash
# 无需 Gradle：aapt2 + javac + d8 + zipalign + apksigner 直接出 APK。
set -euo pipefail
cd "$(dirname "$0")"

ANDROID_JAR="${ANDROID_JAR:-/opt/android-sdk/android-34/android.jar}"
D8_JAR="${D8_JAR:-/opt/android-sdk/android-14/lib/d8.jar}"
AAPT2="${AAPT2:-aapt2}"
VERSION_NAME="0.5"

OUT=build
rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" dist

echo "==> 编译资源"
"$AAPT2" compile --dir res -o "$OUT/res.zip"
"$AAPT2" link \
    -o "$OUT/base.apk" \
    -I "$ANDROID_JAR" \
    --manifest AndroidManifest.xml \
    -R "$OUT/res.zip" \
    -A assets \
    --auto-add-overlay \
    --java "$OUT/gen"

echo "==> 编译 Java"
find "$OUT/gen" src -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
    -classpath "$ANDROID_JAR" -d "$OUT/classes" @"$OUT/sources.txt"
jar cf "$OUT/classes.jar" -C "$OUT/classes" .

echo "==> 转 dex"
java -cp "$D8_JAR" com.android.tools.r8.D8 \
    --release --lib "$ANDROID_JAR" --min-api 26 \
    --output "$OUT/dex" "$OUT/classes.jar"

cp "$OUT/base.apk" "$OUT/app.apk"
(cd "$OUT/dex" && zip -q ../app.apk classes.dex)
zipalign -f -p 4 "$OUT/app.apk" "$OUT/aligned.apk"

if [ ! -f keystore.jks ]; then
    echo "==> 生成签名密钥"
    keytool -genkeypair -keystore keystore.jks -alias shakeskip \
        -keyalg RSA -keysize 2048 -validity 10000 \
        -storepass android -keypass android \
        -dname "CN=ShakeSkip, O=DSH, C=CN" >/dev/null 2>&1
fi

echo "==> 签名"
apksigner sign \
    --ks keystore.jks --ks-key-alias shakeskip \
    --ks-pass pass:android --key-pass pass:android \
    --out "dist/ShakeSkip-${VERSION_NAME}.apk" "$OUT/aligned.apk"

echo "==> 校验"
apksigner verify --verbose "dist/ShakeSkip-${VERSION_NAME}.apk"
aapt dump badging "dist/ShakeSkip-${VERSION_NAME}.apk" | head -8
ls -lh "dist/ShakeSkip-${VERSION_NAME}.apk"
