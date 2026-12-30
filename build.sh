#!/bin/bash
# Tests, builds and signs build/wattbox.apk using only the JDK and Android SDK. Pass "install" to put it on the phone.
set -euo pipefail
cd "$(dirname "$0")"
JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}"; export JAVA_HOME; PATH="$JAVA_HOME/bin:$PATH"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"; BT="$SDK/build-tools/34.0.0"; JAR="$SDK/platforms/android-34/android.jar"
rm -rf build; mkdir -p build/{test,classes,gen,dex}
javac -encoding UTF-8 -d build/test app/src/app/wattbox/{Protocol,Station}.java test/ProtocolTest.java
java -cp build/test app.wattbox.ProtocolTest
"$BT/aapt2" compile --dir app/res -o build/res.zip
"$BT/aapt2" link build/res.zip -I "$JAR" --manifest app/AndroidManifest.xml --java build/gen -o build/base.apk
javac -encoding UTF-8 -Xlint:-options -source 11 -target 11 -classpath "$JAR" -d build/classes $(find app/src build/gen -name '*.java')
"$BT/d8" --release --min-api 26 --lib "$JAR" --output build/dex $(find build/classes -name '*.class')
(cd build/dex && zip -qj ../base.apk classes.dex)
"$BT/zipalign" -f 4 build/base.apk build/aligned.apk
# Releases are signed with a private key that stays out of git. Without it, a throwaway debug key is created.
KEY=release.keystore; PASS=release.password
if [ ! -f "$KEY" ]; then
  KEY=debug.keystore; PASS=debug.password
  [ -f "$PASS" ] || echo android > "$PASS"
  [ -f "$KEY" ] || keytool -genkeypair -keystore "$KEY" -storepass:file "$PASS" -alias wattbox \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Wattbox debug" 2>/dev/null
fi
"$BT/apksigner" sign --ks "$KEY" --ks-pass "file:$PASS" --out build/wattbox.apk build/aligned.apk
echo "Built build/wattbox.apk, signed with $KEY"
if [ "${1:-}" = install ]; then "$SDK/platform-tools/adb" install -r build/wattbox.apk; fi
