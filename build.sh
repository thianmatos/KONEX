#!/usr/bin/env bash
export LANG=C.UTF-8 LC_ALL=C.UTF-8
set -e
export JAVA_HOME="$HOME/workspace/android-build/tools/jdk-17.0.21.1+2"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$HOME/workspace/android-build/sdk-manual/build-tools/android-14"
AJAR="$HOME/workspace/android-build/sdk-manual/platforms/android-34/android.jar"
APP="$HOME/workspace/android-build/papo-direto"
OUT="$APP/build"
rm -rf "$OUT"; mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/gen"
"$BT/aapt2" compile --dir "$APP/res" -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/app-unsigned.apk" -I "$AJAR" --manifest "$APP/AndroidManifest.xml" -A "$APP/assets" "$OUT/res.zip" --min-sdk-version 26 --target-sdk-version 34 --java "$OUT/gen"
javac -encoding UTF-8 -source 8 -target 8 -classpath "$AJAR:$APP/lib/zxing-core.jar" -d "$OUT/classes" $(find "$APP/src" "$OUT/gen" -name '*.java')
"$BT/d8" --lib "$AJAR" --min-api 26 --output "$OUT/dex" $(find "$OUT/classes" -name '*.class') "$APP/lib/zxing-core.jar"
(cd "$OUT/dex" && zip -q "$OUT/app-unsigned.apk" classes*.dex)
"$BT/zipalign" -f 4 "$OUT/app-unsigned.apk" "$OUT/app-aligned.apk"
eval "$(grep -E '^(KS|KS_PASS)=' "$HOME/workspace/android-build/corrida-samurai/build.sh")"
APK="$HOME/workspace/your_files/KONEX v0.39-teste.apk"
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" --out "$APK" "$OUT/app-aligned.apk"
"$BT/apksigner" verify --verbose --print-certs "$APK"
"$BT/zipalign" -c 4 "$APK" && echo zipalign-ok
"$BT/aapt2" dump badging "$APK" | head -5
unzip -t "$APK" | tail -1
unzip -l "$APK" | grep -E "classes|ic_launcher|logo_app|nome_konex|logo_desenvolvedor|avisos"
stat -c '%s bytes' "$APK"; sha256sum "$APK"
