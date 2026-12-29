#!/bin/bash
set -e
ROOT=/workspace/walkie
BT=/workspace/android/dl/bt/android-15
PLATFORM=/workspace/android/dl/pf/android-35/android.jar
OUT=$ROOT/out
cd $ROOT
rm -rf $OUT
mkdir -p $OUT/compiled $OUT/gen $OUT/classes $OUT/dex $ROOT/keys

echo "== bundle check"
python3 $ROOT/validate_bundle.py $ROOT/app/src/main/assets/ui.json

echo "== resources"
$BT/aapt2 compile --dir app/src/main/res -o $OUT/compiled/res.zip
$BT/aapt2 link -o $OUT/base.apk -I $PLATFORM \
  --manifest app/src/main/AndroidManifest.xml \
  -R $OUT/compiled/res.zip \
  --java $OUT/gen \
  --min-sdk-version 24 --target-sdk-version 34 \
  -A app/src/main/assets \
  --auto-add-overlay

echo "== javac"
java -jar $ROOT/ecj.jar -source 8 -target 8 -encoding UTF-8 -nowarn \
  -bootclasspath $PLATFORM -classpath $PLATFORM -d $OUT/classes \
  $(find app/src/main/java $OUT/gen -name '*.java')

echo "== d8"
java -cp $BT/lib/d8.jar com.android.tools.r8.D8 --release --lib $PLATFORM --min-api 24 \
  --output $OUT/dex $(find $OUT/classes -name '*.class')

echo "== package"
cp $OUT/base.apk $OUT/unsigned.apk
cd $OUT && zip -q -j unsigned.apk dex/classes.dex && cd $ROOT
$BT/zipalign -f 4 $OUT/unsigned.apk $OUT/aligned.apk

if [ ! -f $ROOT/keys/walkie.jks ]; then
  echo "== keystore"
  PASS=$(python3 -c "import secrets;print(secrets.token_hex(10))")
  echo "$PASS" > $ROOT/keys/pass.txt
  chmod 600 $ROOT/keys/pass.txt
  keytool -genkeypair -v -keystore $ROOT/keys/walkie.jks -alias walkie \
    -keyalg RSA -keysize 2048 -validity 10950 \
    -storepass "$PASS" -keypass "$PASS" \
    -dname "CN=Khaled Walkie, O=Khaled, C=EG" >/dev/null 2>&1
fi

PASS=$(cat $ROOT/keys/pass.txt)
echo "== sign"
$BT/apksigner sign --ks $ROOT/keys/walkie.jks --ks-key-alias walkie \
  --ks-pass pass:$PASS --key-pass pass:$PASS \
  --out $ROOT/walkie-3.2.apk $OUT/aligned.apk
$BT/apksigner verify --print-certs $ROOT/walkie-3.2.apk | head -5
bash $ROOT/check_arabic.sh $ROOT/walkie-3.2.apk
ls -l $ROOT/walkie-3.2.apk
