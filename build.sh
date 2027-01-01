#!/bin/bash
set -e
cd "$(dirname "$0")"
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-"$PWD/tools/sdk"}}
BT=$SDK/build-tools/34.0.0
AJAR=$SDK/platforms/android-34/android.jar
SRC=app/src/main
OUT=build
ORT=third_party/onnxruntime
# No build output or signing material should be touched while probing tools.
case "${1:-}" in ''|--check) ;; *) echo "usage: $0 [--check]" >&2; exit 2 ;; esac
if [ "$#" -gt 1 ]; then echo "usage: $0 [--check]" >&2; exit 2; fi
missing=0
for tool in javac keytool zip python3; do
  if ! command -v "$tool" >/dev/null 2>&1; then echo "Missing executable: $tool" >&2; missing=1; fi
done
for tool in aapt2 d8 zipalign apksigner; do
  if [ ! -x "$BT/$tool" ]; then echo "Missing SDK build tool: $BT/$tool" >&2; missing=1; fi
done
for file in "$AJAR" "$ORT/classes.jar" "$ORT/jni/arm64-v8a/libonnxruntime.so" "$ORT/jni/arm64-v8a/libonnxruntime4j_jni.so" \
            "$SRC/assets/ocr/ch_PP-OCRv4_det_infer.onnx" "$SRC/assets/ocr/ch_PP-OCRv4_rec_infer.onnx" "$SRC/assets/ocr/ppocr_keys_v1.txt"; do
  if [ ! -s "$file" ]; then echo "Missing or empty required file: $file" >&2; missing=1; fi
done
if [ "$missing" -ne 0 ]; then echo "Set ANDROID_HOME to an SDK with platform android-34 and build-tools 34.0.0. Existing build outputs were not modified." >&2; exit 1; fi
if [ "${1:-}" = '--check' ]; then echo "Build inputs found (APK not built or tested)."; exit 0; fi
rm -rf $OUT && mkdir -p $OUT/compiled $OUT/classes $OUT/dex

# 1) compile resources
"$BT/aapt2" compile --dir $SRC/res -o $OUT/compiled/res.zip
# 2) link -> unsigned base apk + generated R.java (assets: OCR models/licenses)
"$BT/aapt2" link -o $OUT/base.apk -I "$AJAR" --manifest $SRC/AndroidManifest.xml \
  -A $SRC/assets \
  --java $OUT/gen --min-sdk-version 26 --target-sdk-version 34 --version-code 37 --version-name 37.0 \
  $OUT/compiled/res.zip
# 3) javac (app sources; ONNX Runtime classes.jar on classpath)
find $SRC/java $OUT/gen -name "*.java" > $OUT/sources.txt
javac -encoding UTF-8 -source 8 -target 8 -classpath "$AJAR:$ORT/classes.jar" -d $OUT/classes @$OUT/sources.txt
# 4) d8 (app classes + ONNX Runtime classes; may emit classes2.dex)
"$BT/d8" --release --min-api 26 --output $OUT/dex $(find $OUT/classes -name "*.class") $ORT/classes.jar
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
"$BT/zipalign" -f -p 4 $OUT/app-unsigned.apk $OUT/app-aligned.apk
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -v -keystore debug.keystore -storepass androiddebug -keypass androiddebug \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=BillAgg Debug,O=Kumu,C=CN" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:androiddebug --key-pass pass:androiddebug \
  --out BillAgg-v37.apk $OUT/app-aligned.apk
echo "BUILD OK: $PWD/BillAgg-v37.apk"
