# 聚合账单 v33 离线 OCR 开源审计与选型

审计日期：2026-12-19。方法：`git clone --depth 1` 到 `/tmp` 后只读文本审计（未运行两仓任何脚本/构建）；Release 体积取 GitHub Releases API 的 asset `size`；Maven/模型体积取官方仓库 HEAD `Content-Length` 或 AAR 内条目实测，下文逐项标注来源。未复制任何 GPL 代码。

口径（本报告的判定标准）：思路可借；只引入 MIT/Apache 并署名；GPL 只学路线不抄代码；不逆向闭源/付费/微信支付宝内部；不 Hook。

现行基线：聚合账单 v32 APK 约 0.42 MB（`BillAgg-v32.apk` 415,828 B），手动构建 aapt2/javac/d8、纯 Java、minSdk 26 / targetSdk 34、arm64 真机。任何离线 OCR 都是数量级增重，先有这个预期。

## 1. 结论表

| 项目 | 许可证（读 LICENSE 原文） | OCR 引擎与版本 | 模型/原生库在仓内？ | Release APK | 对 v33 的可用性 |
|---|---|---|---|---|---|
| HarvestBill `suakitsu/harvestbill`，HEAD `37d4014`（2026-12-13），v2.3.1 | **MIT**，Copyright (c) 2026 suakitsu（LICENSE 全文 1,065 字符，标准 MIT，要求保留版权与许可声明） | ML Kit 中文 bundled：`com.google.mlkit:text-recognition-chinese:16.0.1`（`app/build.gradle.kts`） | 否。仓内无模型、无 .so，全部经 Google Maven 拉取 | `harvestbill.apk` 23,274,112 B = **22.20 MiB**（v2.3.1，GitHub API 实测），双 ABI arm64-v8a + armeabi-v7a | 应用代码 MIT 可借思路/代码并署名；但 **ML Kit 本身不是 MIT/Apache**（见 §4.3），严格口径下需 Kumu 批准专有 SDK 例外 |
| 柒账 `qiqi2333333/qizhang-ledger`，HEAD `5ec78f7`（2026-12-19），v0.5.116-v1 | **GPL-3.0-only**（LICENSE 为 GPLv3 全文 35,216 字符；`NOTICE.md` 明示「自 2026-10-31 起本项目代码以 GPL-3.0-only 开源」，第三方保留原许可） | PaddleOCR PP-OCRv6 Tiny（det+rec ONNX）+ ONNX Runtime 1.21.1 精简版 + OpenCV 4.12.0 minimal，官方 Paddle Android SDK 源码固定 commit `dab3fe3…`（`third_party/ocr-runtime/config/upstream-lock.json`） | 部分。精简原生 AAR 在仓内 `third_party/ocr-runtime/`；SDK 源码与模型**不在仓内**，构建前由脚本按 lock 哈希从上游拉取到 `.tools/`（克隆后无 `.tools` 目录） | arm64 包 21,805,166 B = **20.80 MiB**；x86_64 包 24,299,367 B = 23.17 MiB（v0.5.116-v1，GitHub API 实测），单 ABI 分包 | **只学路线，不抄代码、不拿其构建脚本、不直接拿其精简 AAR 二进制**（二进制上游虽为 MIT/Apache，但出自 GPL 仓的自建产物，溯源与口径都应避开；要精简就从上游源码自建） |

一句话：HarvestBill 证明「ML Kit bundled」路线小而省事，但引擎是专有条款；柒账证明「PP-OCRv6 Tiny + 精简 ORT/OpenCV」路线许可证干净、真机可跑，但工程量大。两者 APK 都在 20 MiB 量级，其中 OCR 之外还有 Compose/WebView 等 UI 体积，不能直接等同 OCR 增量（增量估算见 §5）。

## 2. HarvestBill 审计

- **打包**：Gradle 8.11.1（官方源）、AGP 8.7.3、Kotlin 2.0.21 + Jetpack Compose、compileSdk/targetSdk 35、minSdk 26、Java 17。release 开 minify + shrinkResources。`abiFilters = arm64-v8a, armeabi-v7a`，注释自述 bundled 中文 OCR「约 4 MB/ABI」。
- **OCR 依赖**：仅一行 `com.google.mlkit:text-recognition-chinese:16.0.1`，这是 **bundled** 变体（模型静态打进 APK、不依赖 GMS 动态下载；unbundled 变体是 `com.google.android.gms:play-services-mlkit-text-recognition-chinese`，模型经 Play 服务下载，国内无 GMS 机器不可用）。仓内无模型文件、无原生库。
- **识别触发**（四路）：① 无障碍服务 `takeScreenshot()`（`accessibility_service_config.xml` 设 `canTakeScreenshot=true`；代码里对 Android 11 以下降级提示改用相册——无障碍截图 API 本身要求 API 30+，minSdk 26 的机器只能选图）；② 相册选图 `ActivityResultContracts.GetContent()`；③ 摇一摇识屏；④ 快捷设置磁贴 + 常驻通知按钮。另有「节点读不到文字时自动 OCR 兜底」开关。
- **OCR 后处理思路（MIT，可借）**：按宽度缩放（上限 1440px）而非按长边；超长截图分条重叠识别；深色模式反色/对比度增强重试（仅首遍无金额信号时）；按包围盒 Y 重叠聚类重排行序、货币符号碎片粘连。都在 `ocr/OfflineOcrEngine.kt`，是 Kotlin + 协程，纯 Java 工程只能借思路重写或引入 Kotlin 工具链。
- **隐私**：Manifest 声明 `INTERNET`（注释称仅用于可选的 OpenAI 兼容 AI 分类；代码里另有 OkHttp 拉取外置规则 JSON 的热更新），另有录音、悬浮窗、前台服务、精确闹钟等权限。OCR 本身离线，但整个 App 不是「无网络权限」型。ML Kit 传递依赖还会带入 DataTransport 等组件（见 §4.3），在有 INTERNET 权限的 App 里指标上报通道是通的，须按 ML Kit 条款向用户披露。

## 3. 柒账审计

- **打包**：Gradle 8.11.1（腾讯镜像源）、AGP 8.9.3、Kotlin 2.1.20、compileSdk/targetSdk 36、**minSdk 30**、Java 21。单 ABI 分包（`-PledgerAbi=arm64-v8a|x86_64`，默认 arm64）。release 开 minify + shrinkResources，且有 JS 混淆与资产生成等自定义 Gradle 任务——这套构建与手动 aapt2/javac/d8 完全不同构，只能学路线。
- **OCR 依赖与体积（仓内实测）**：
  - 模型：PP-OCRv6_tiny_det / _tiny_rec 的 ONNX 官方包，构建时按 lock 拉取。官方 tar 实测（HEAD `Content-Length`）：det 1,792,000 B、rec 4,526,080 B，合计 **6,318,080 B ≈ 6.03 MiB**（tar 内为 `inference.onnx` + `inference.yml`，解出后略小，量级不变）。运行时从 assets 路径 `models/v6/det|rec/inference.onnx` 加载。
  - 原生库（arm64，仓内 AAR 实测 + lock 记录的未压缩 native 字节）：ONNX Runtime 1.21.1 精简版 AAR 2,538,734 B（`libonnxruntime.so` 未压缩 6,342,864 B + JNI 桥 70,208 B）；OpenCV 4.12.0 minimal AAR 3,152,073 B（native 未压缩 6,233,616 B + libc++ 1,253,544 B）。x86_64 版分别为 2,650,755 B / 4,002,220 B。
  - 对照官方全量包：Maven Central `onnxruntime-android:1.21.1` AAR 27,944,395 B（四 ABI；其中 arm64 `libonnxruntime.so` 未压缩 17,908,496 B、AAR 内压缩 6,436,216 B，条目实测）；`org.opencv:opencv:4.12.0` AAR 117,745,028 B（四 ABI 全量，未测 arm64 单片）。即柒账的精简把 ORT arm64 压缩体积从约 6.5 MiB 压到约 2.4 MiB、OpenCV 从全量包压到 3.0 MiB AAR——这是它 APK 能停在 20.8 MiB 的关键，也是最难复制的一步（需 NDK 按算子裁剪自建 ORT、裁剪 OpenCV 模块）。
- **识别触发**：无障碍服务 `ScreenCaptureService`（`canTakeScreenshot=true`；API 34+ 用 `takeScreenshotOfWindow`，否则全屏 `takeScreenshot`），自动识别支付成功页 + 摇一摇补录；手动导入截图走 `ACTION_OPEN_DOCUMENT` 选图。截图前有隐私守卫思路（输入/认证页拒绝、只读账单页才允许显式摇一摇），值得借思路、自己实现。
- **隐私**：应用 Manifest **无 INTERNET 权限**（仅通知、电池优化白名单；`<queries>` 声明微信/支付宝/淘宝包名做可见性）。这是三条路线里隐私口径最干净的实证：Paddle+ORT+OpenCV 全离线、无上报组件。注：此为 Manifest 层结论，未下载其 APK 核合并后权限。
- **许可证细节**：`NOTICE.md` 把第三方逐项列明——PaddleOCR SDK 与 V6 Tiny 模型 Apache-2.0、ONNX Runtime MIT、Eigen MPL-2.0、OpenCV Apache-2.0（内含 libpng/libjpeg-turbo 各自许可）、LLVM libc++ Apache-2.0 with LLVM Exceptions。早期版本用过 ML Kit，当前 V6 构建已移除。这份 NOTICE 的写法本身可作 v33 署名清单的范本（学格式，不抄文字）。

## 4. 三个候选引擎简述

### 4.1 RapidOCR

- 许可证：`RapidAI/RapidOCR` Apache-2.0；模型源自 PaddleOCR，官方模型许可声明称注册模型均为 Apache-2.0。ONNX Runtime MIT。
- Android 形态：主仓 `android/` 仅一行指针，指向独立仓 `RapidAI/RapidOcrAndroidOnnx`（Apache-2.0）。其最新 Release 仍是 2023-02 的 v1.3.0：`OcrLibrary-1.3.0-release.aar` **39,394,301 B**、示例 APK 44,528,953 B（GitHub API 实测）；仓最后推送 2025-04。Maven Central 无 RapidAI 官方 Android 坐标（搜到的 `io.github.mymonstercat:rapidocr*` 是第三方 Java 封装，非官方）。
- 判定：**不建议作为二进制依赖引入**——AAR 陈旧（模型世代、ABI 构成、16 KB 页对齐、minSdk 均未核实）、体积近 40 MiB、手动构建下还要处理其 JNI/C++ 管线。RapidOCR 的价值是「PP-OCR 模型 + ONNX 管线」这条路线本身，与 §4.2 同源；选模型时可参考其模型清单，代码与二进制不进 v33。

### 4.2 PaddleOCR mobile / PP-OCR（官方 Android SDK）

- 许可证：`PaddlePaddle/PaddleOCR` Apache-2.0，模型 Apache-2.0；ONNX Runtime MIT；OpenCV Apache-2.0。全部符合「只引入 MIT/Apache 并署名」。
- 官方 SDK：仓内 `deploy/ppocr-android/ppocr-sdk`，Kotlin、minSdk 26、compileSdk 35，依赖 ORT 1.21.1 + OpenCV 4.5.3（`com.quickbirdstudios:opencv`）+ 协程 + AndroidX core-ktx（上游 `libs.versions.toml` 实测）。柒账固定的就是这套 SDK 源码（commit `dab3fe3…`）。
- 模型体积（官方 tar HEAD 实测，det+rec 合计）：PP-OCRv6 **tiny** 6.03 MiB；PP-OCRv6 small 约 29.8 MiB（det 9,891,840 + rec 21,319,680 B）；PP-OCRv5 **mobile** 约 20.5 MiB（det 4,843,520 + rec 16,701,440 B）。即「mobile」世代的中文 rec 模型本身就 16 MiB 量级，v6 tiny 是目前唯一把模型压到 6 MiB 的官方选项；tiny 的识别精度对支付截图够不够，**未经实测，不得预设**，须用真实截图样本验证后再定版。
- 判定：许可证与离线口径最干净，是严格口径下的首选；代价是管线工程量（见 §5）。

### 4.3 ML Kit bundled（中文）

- 许可证：**不是 MIT/Apache**。Google Maven POM 明示 `ML Kit Terms of Service`（developers.google.com/ml-kit/terms），模型闭源、禁止逆向，条款要求向用户披露其指标处理。HarvestBill 的 MIT 只覆盖它自己的代码，不覆盖 ML Kit。
- 体积（Google Maven 实测）：`text-recognition-chinese:16.0.1` AAR 2,036,186 B（内含中文+拉丁模型 assets）；传递依赖 `text-recognition-bundled-common:17.0.0` AAR 17,960,748 B（四 ABI 原生库，其中 arm64 `libmlkit_google_ocr_pipeline.so` 未压缩 11,064,544 B、AAR 内压缩 4,405,669 B，条目实测）；另有 mlkit common、play-services base/basement/tasks、text-recognition-common 等。Google 官方文档口径为 bundled 约 **4 MB/文字系统/架构**增量。只保留 arm64 时，APK 增量粗估 7–9 MiB（含 classes 与资源，未 shrink 实测）。
- 传递依赖的隐私面：`play-services-mlkit-text-recognition-common` 引入 DataTransport（transport-runtime 的 Manifest 带 `ACCESS_NETWORK_STATE` 与调度服务/接收器，条目实测）与 Firebase Components。聚合账单现行 Manifest 已有 INTERNET（壁纸取图），若引入 ML Kit，指标上报通道客观存在，必须在关于页披露，不能再宣称「OCR 相关零联网」。
- 判定：工程最省（Java API 可直接从纯 Java 调用、模型随包、无 GMS 依赖），但与「只引入 MIT/Apache」口径冲突。**是否开专有 SDK 例外，是 Kumu 的决定，不是审计能替他做的**；不开例外则直接排除。

## 5. 对手动构建（无 Gradle、aapt2/javac/d8、纯 Java、minSdk 26/target 34、arm64）的集成建议

### 5.1 推荐路线（严格口径）：PP-OCRv6 Tiny ONNX + 官方 ORT，管线自写 Java

1. **只取引擎与模型，不取任何一仓的代码**：模型 det/rec ONNX + `inference.yml` 字典取自 Paddle 官方发布（Apache-2.0，署名 PaddlePaddle Authors）；运行时取 Maven Central 官方 `onnxruntime-android:1.21.1`（MIT），只抽 arm64 的 `libonnxruntime.so` + `libonnxruntime4j_jni.so` 与 `classes.jar`。不拿柒账的精简 AAR、不抄其裁剪脚本；HarvestBill 的后处理只借思路。
2. **先不上 OpenCV**：官方 SDK 用 OpenCV 做透视裁剪/图像预处理。v33 可先用 `Bitmap`/`Canvas`/`Matrix` 做缩放、旋转、按检测框轴对齐裁剪，纯 Java 实现 DB 后处理（阈值、二值化、连通域/轮廓近似）与 CTC 解码。支付截图是正置屏幕图，轴对齐裁剪大概率够用；倾斜票据照片精度会打折，明确标注为已知限制。省掉 OpenCV 即省约 3 MiB（精简版）到全量包的巨大体积，也少一套原生库。
3. **体积预期（估算，非实测）**：模型 assets 约 6.0 MiB（ONNX 权重压缩率低，近乎原样进 APK）+ ORT arm64 压缩约 6.5 MiB + Java 管线与字典约 0.2 MiB ⇒ APK 从 0.42 MiB 涨到 **约 13 MiB**。若日后从上游源码自建精简 ORT（柒账路线证明可压到约 2.4 MiB AAR），可再降约 4 MiB，但那需要 NDK 工具链与算子裁剪验证，不属于 v33 手动构建的合理范围，列为后续选项。
4. **触发顺序**：先做选图识别（`ACTION_OPEN_DOCUMENT` / `GetContent`，零新增权限、minSdk 26 全覆盖），识别结果进现有 OCR 行解析与确认预览，**不自动入账**；再做无障碍截图（`canTakeScreenshot=true`，API 30+ 才有 `takeScreenshot`，26–29 降级选图并明示），截图前加自写隐私守卫（密码/认证/输入页拒绝识别）；摇一摇/磁贴最后，且默认关。
5. **署名**：关于页加第三方声明，逐项列 PaddleOCR 模型与（若借鉴其 SDK 思路则注明）Apache-2.0、ONNX Runtime MIT，并随包附许可原文 assets。Eigen/libc++ 等只在自建精简运行时才涉及，官方 ORT 包内含其第三方通知，保留即可。

### 5.2 手动构建的具体风险（两条路线共通）

- **AAR 不是现成输入**：手动管线要自己拆 AAR——`classes.jar` 进 javac classpath 与 d8 输入、`res/` 进 aapt2 compile/link 并处理库 R 类与资源冲突、`assets/` 用 aapt2 `-A` 打包、Manifest 组件（provider/service/meta-data）手工合并进主 Manifest。ML Kit 路线这点最痛：传递依赖含 AndroidX appcompat/fragment/lifecycle、play-services basement（要求 `google_play_services_version` 整数资源）、DataTransport、Firebase Components，资源与组件合并全靠手写，漏一项就是运行时崩溃而非编译报错。
- **dex 与脱糖**：现行 d8 只吃自家 classes。引入 ORT classes.jar 后方法数大增，可能需要多 dex（`classes2.dex`，minSdk 26 原生支持 multidex，但打包脚本要改）；库代码若用了 Java 8+ API（`java.time` 等），minSdk 26 需 core library desugaring，手动管线当前没有这一步，须先核库的 API 引用再决定。
- **原生库打包**：`.so` 需以 `lib/arm64-v8a/` 路径进 APK 并做 zipalign 页对齐（`zipalign -p`）；`extractNativeLibs` 取值影响安装体积与加载方式；arm64 真机若为 16 KB 页，旧 .so 可能加载失败——ORT 1.21.1 与 ML Kit 16.0.1 的 16 KB 对齐情况本审计未核实，上真机前先查。
- **模型加载**：ONNX 模型在 assets 里不能直接 mmap 给 ORT，通常要先复制到 filesDir 再建 session（首次启动多写约 6 MiB），或用 byte[] 建 session 占内存；字典在 `inference.yml` 里要自写解析。session 创建耗时与内存峰值（全屏截图 Bitmap + 检测输入张量）须在真机实测，防 OOM 与发热。
- **截图现实**：`takeScreenshot` 拿到的是 HardwareBuffer，要拷贝成软件 Bitmap 才能喂 OCR；`FLAG_SECURE` 页面（部分支付/银行页）截出来是黑屏或失败，必须如实提示走选图/手动，不许假装识别成功。OPPO 等厂商对无障碍服务的回收策略与现行版本同一风险面，OCR 不解决保活问题。
- **精度未验证**：PP-OCRv6 tiny 与 ML Kit 中文在微信/支付宝支付成功页、账单列表页上的金额/商户识别率，本审计均未实测。定版前须用脱敏真实截图样本做对照（金额命中率、商户名可用率、耗时），再决定 tiny 是否够用、是否要为精度付 v5 mobile 的 20 MiB 或 ML Kit 的专有条款。
- **口径红线复述**：不 Hook、不读微信/支付宝内部数据、不逆向其 App；识别对象仅限用户主动触发的屏幕像素与用户选入的图片；柒账 GPL 代码与脚本零复制，HarvestBill 代码如借用须保留 MIT 声明。

### 5.3 若 Kumu 批准专有例外：ML Kit bundled 的最小集成

只抽 arm64：chinese AAR 的模型 assets + bundled-common 的 arm64 .so + 各传递 AAR 的 classes.jar/res/Manifest 组件手工合并；Java 侧用 `TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build())` 喂 `InputImage.fromBitmap`，结果行直接进现有解析。增量粗估 7–9 MiB，代码量远小于自写管线。代价：专有条款、指标披露义务、传递依赖合并风险、模型不可审计。此路线与 §5.1 二选一，不建议双引擎并存（体积与维护双倍）。

## 6. 审计边界

- 两仓均只读审计，未构建、未运行、未下载其 Release APK 核合并权限与真实 ABI 构成；APK 体积为 GitHub API 的 asset 大小。
- 模型 tar 体积为官方地址 HEAD 实测，未下载解包核 `inference.onnx` 精确字节；AAR 条目体积为官方 Maven 包内实测。
- RapidOCR Android AAR 内部构成（ABI/模型世代）未解包核实，仅凭 Release 体积与年代判定不引入。
- 识别精度、耗时、内存、16 KB 页兼容均未实测，属 v33 立项后的真机验证项。
