#!/bin/bash
set -e
SDK=${SDK:-$HOME/sdk}
BT=${BT:-$SDK/android-14}
PLAT=${PLAT:-$SDK/android-35/android.jar}
JDK=${JDK:-$HOME/jdk}
P=${P:-$HOME/vidgrab}
B=$P/build

rm -rf $B/gen $B/classes $B/dex $B/apk $B/res
mkdir -p $B/gen $B/classes $B/dex $B/apk $B/res

echo "[1/7] compile resources"
$BT/aapt2 compile --dir $P/res -o $B/res/resources.zip

echo "[2/7] link"
$BT/aapt2 link -o $B/apk/base.apk \
  -I $PLAT \
  --manifest $P/AndroidManifest.xml \
  -A $P/assets \
  --java $B/gen \
  --min-sdk-version 24 --target-sdk-version 34 \
  --version-code 113 --version-name 0.76.23 \
  $B/res/resources.zip

echo "[3/7] javac"
find $P/src $B/gen -name "*.java" > $B/sources.txt
$JDK/bin/javac -encoding UTF-8 --release 11 -nowarn -classpath $PLAT -d $B/classes @$B/sources.txt

echo "[4/7] d8"
find $B/classes -name "*.class" > $B/classes.txt
$BT/d8 --release --min-api 24 --lib $PLAT --output $B/dex @$B/classes.txt

echo "[5/7] add dex"
cd $B/dex
if command -v zip >/dev/null 2>&1; then
  zip -q -X $B/apk/base.apk classes.dex
else
  python3 - "$B/apk/base.apk" classes.dex <<'PY'
import sys, zipfile, shutil
apk, dex = sys.argv[1], sys.argv[2]
shutil.copyfile(apk, apk + ".tmp")
with zipfile.ZipFile(apk + ".tmp", "a", zipfile.ZIP_DEFLATED) as z:
    z.write(dex, "classes.dex")
shutil.move(apk + ".tmp", apk)
PY
fi
cd $P

echo "[6/7] zipalign"
$BT/zipalign -f -p 4 $B/apk/base.apk $B/apk/aligned.apk

echo "[7/7] sign"
KS=${KS:-$P/debug.keystore}
if [ ! -f $KS ]; then
  $JDK/bin/keytool -genkeypair -keystore $KS -storepass android -alias androiddebugkey \
    -keypass android -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
$BT/apksigner sign --ks $KS --ks-pass pass:android --key-pass pass:android \
  --ks-key-alias androiddebugkey --out $P/Surf-0.76.23.apk $B/apk/aligned.apk
$BT/apksigner verify --print-certs $P/Surf-0.76.23.apk | head -4
ls -la $P/Surf-0.76.23.apk
