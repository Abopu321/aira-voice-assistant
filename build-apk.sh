#!/bin/bash
# Manual APK build (no Gradle daemon needed). Uses the local toolchain/
# folder: JDK 17 + Android SDK build-tools 34 + platform android-34.
set -e
cd "$(dirname "$0")"
export JAVA_HOME="$PWD/toolchain/jdk-17.0.21.1+2"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$PWD/toolchain/android-sdk/build-tools/34.0.0"
AJ="$PWD/toolchain/android-sdk/platforms/android-34/android.jar"

rm -rf build-manual/gen build-manual/classes build-manual/compiled build-manual/dex
mkdir -p build-manual/gen build-manual/classes build-manual/compiled build-manual/dex

"$BT/aapt2" compile --dir app/src/main/res -o build-manual/compiled/res.zip
"$BT/aapt2" link -I "$AJ" --manifest app/src/main/AndroidManifest.xml \
    --min-sdk-version 26 --target-sdk-version 34 \
    -A app/src/main/assets \
    --java build-manual/gen -o build-manual/app-unsigned.apk build-manual/compiled/res.zip
find app/src/main/java build-manual/gen -name '*.java' > build-manual/sources.txt
"$JAVA_HOME/bin/javac" -encoding UTF-8 -source 17 -target 17 \
    -cp "$AJ:sherpa/sherpa-classes.jar:sherpa/kotlin-stdlib.jar" \
    -d build-manual/classes @build-manual/sources.txt
"$BT/d8" --lib "$AJ" --min-api 26 --output build-manual/dex \
    $(find build-manual/classes -name '*.class') \
    sherpa/sherpa-classes.jar sherpa/kotlin-stdlib.jar
(cd build-manual && zip -q app-unsigned.apk -j dex/classes*.dex)
# Native sherpa-onnx libraries (arm64)
(cd app/src/main && zip -q -r ../../../build-manual/app-unsigned.apk jniLibs -x '*.DS_Store')
# Rename jniLibs/ -> lib/ inside the APK
python3 - <<'PYEOF'
import zipfile, shutil
src = 'build-manual/app-unsigned.apk'
dst = 'build-manual/app-fixed.apk'
with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst, 'w', zipfile.ZIP_DEFLATED) as zout:
    for item in zin.infolist():
        name = item.filename
        if name.startswith('jniLibs/'):
            name = 'lib/' + name[len('jniLibs/'):]
        data = zin.read(item.filename)
        if name == 'resources.arsc':
            info = zipfile.ZipInfo(name)
            info.compress_type = zipfile.ZIP_STORED
            zout.writestr(info, data)
        else:
            zout.writestr(name, data)
shutil.move(dst, src)
PYEOF
"$BT/zipalign" -f -p 4 build-manual/app-unsigned.apk build-manual/app-aligned.apk
if [ ! -f build-manual/debug.keystore ]; then
    "$JAVA_HOME/bin/keytool" -genkeypair -keystore build-manual/debug.keystore \
        -storepass android -keypass android -alias androiddebugkey \
        -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks build-manual/debug.keystore --ks-pass pass:android \
    --key-pass pass:android --out Aira.apk build-manual/app-aligned.apk
"$BT/apksigner" verify Aira.apk
echo "OK: Aira.apk"
ls -lh Aira.apk
