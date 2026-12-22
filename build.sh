#!/bin/bash
set -e
cd "$(dirname "$0")"
SDK=$PWD/tools/sdk
BT=$SDK/build-tools/34.0.0
AJAR=$SDK/platforms/android-34/android.jar
SRC=app/src/main
OUT=build
ORT=third_party/onnxruntime
rm -rf $OUT && mkdir -p $OUT/compiled $OUT/classes $OUT/dex

# 1) compile resources
$BT/aapt2 compile --dir $SRC/res -o $OUT/compiled/res.zip
# 2) link -> unsigned base apk + generated R.java (assets: OCR models/licenses)
$BT/aapt2 link -o $OUT/base.apk -I $AJAR --manifest $SRC/AndroidManifest.xml \
  -A $SRC/assets \
  --java $OUT/gen --min-sdk-version 26 --target-sdk-version 34 --version-code 36 --version-name 36.0 \
  $OUT/compiled/res.zip
# 3) javac (app sources; ONNX Runtime classes.jar on classpath)
find $SRC/java $OUT/gen -name "*.java" > $OUT/sources.txt
javac -encoding UTF-8 -source 8 -target 8 -classpath $AJAR:$ORT/classes.jar -d $OUT/classes @$OUT/sources.txt
# 4) d8 (app classes + ONNX Runtime classes; may emit classes2.dex)
$BT/d8 --release --min-api 26 --output $OUT/dex $(find $OUT/classes -name "*.class") $ORT/classes.jar
# 5) package dex + arm64 native libs into apk
cp $OUT/base.apk $OUT/app-unsigned.apk
cd $OUT/dex && zip -q ../app-unsigned.apk classes*.dex && cd ../..
mkdir -p $OUT/lib/arm64-v8a
cp $ORT/jni/arm64-v8a/*.so $OUT/lib/arm64-v8a/
cd $OUT && zip -q app-unsigned.apk lib/arm64-v8a/libonnxruntime.so lib/arm64-v8a/libonnxruntime4j_jni.so && cd ..
# 5b) aapt2 stores .onnx assets uncompressed; deflate them (~1.2MB saved)
python3 - <<'PYEOF2'
import zipfile, shutil
src='build/app-unsigned.apk'; dst='build/app-repacked.apk'
zin=zipfile.ZipFile(src); zout=zipfile.ZipFile(dst,'w',zipfile.ZIP_DEFLATED)
for i in zin.infolist():
    data=zin.read(i.filename)
    if i.filename.endswith('.so'):
        zout.writestr(i, data, compress_type=zipfile.ZIP_DEFLATED)
    else:
        zout.writestr(i, data)
zout.close(); zin.close(); shutil.move(dst,src)
PYEOF2
# 6) zipalign (page-align .so) + sign
$BT/zipalign -f -p 4 $OUT/app-unsigned.apk $OUT/app-aligned.apk
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -v -keystore debug.keystore -storepass androiddebug -keypass androiddebug \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=BillAgg Debug,O=Kumu,C=CN" >/dev/null 2>&1
fi
$BT/apksigner sign --ks debug.keystore --ks-pass pass:androiddebug --key-pass pass:androiddebug \
  --out BillAgg-v36.apk $OUT/app-aligned.apk
echo "BUILD OK: $PWD/BillAgg-v36.apk"
