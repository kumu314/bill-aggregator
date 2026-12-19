# Third-party components (v33 offline OCR)

Only MIT / Apache-2.0 components are vendored. GPL projects were
studied for approach only; no GPL code is included. See
`OPEN-SOURCE-AUDIT-v33.md`.

## ONNX Runtime 1.17.3 (MIT)

- Source: Maven Central `com.microsoft.onnxruntime:onnxruntime-android:1.17.3`
- Vendored here: `classes.jar` + `jni/arm64-v8a/libonnxruntime.so`
  + `libonnxruntime4j_jni.so` (arm64-v8a only, to keep APK size down;
  other ABIs get an honest "OCR unavailable on this device" message).
- License text ships in the app: `assets/licenses/onnxruntime-MIT.txt`
- Copyright (c) Microsoft Corporation

## PP-OCRv4 mobile models (Apache-2.0)

- `app/src/main/assets/ocr/ch_PP-OCRv4_det_infer.onnx` (4.6 MB)
- `app/src/main/assets/ocr/ch_PP-OCRv4_rec_infer.onnx` (10.9 MB)
- `app/src/main/assets/ocr/ppocr_keys_v1.txt` (dictionary)
- Upstream: PaddleOCR (Baidu / PaddlePaddle Authors), Apache-2.0.
  ONNX conversions published by RapidOCR (RapidAI), Apache-2.0,
  used unchanged.
- License texts ship in the app: `assets/licenses/paddleocr-Apache-2.0.txt`,
  `assets/licenses/rapidocr-Apache-2.0.txt`

## Not included, deliberately

- ML Kit text recognition: proprietary ML Kit Terms of Service,
  not MIT/Apache — excluded by project policy despite being the
  easiest integration.
- 柒账 (qizhang-ledger): GPL-3.0 — approach studied, no code copied.
- AutoAccounting paid rule library / any closed-source or paywalled
  component: not reverse-engineered, not used.
