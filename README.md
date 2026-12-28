# 聚合账单 BillAgg

<p align="center"><img src="icon/logo-final-1024.png" width="160" alt="三弧抱账"></p>

把**微信、支付宝、学校饭卡**三路账单汇进一个 Android App。绿、蓝、橙三弧环抱一本账——图标说的就是它做的事。

数据只存手机本地 SQLite，不注册账号、不上传服务器、无广告、无付费墙。纯 Java + Android 框架 API 手写，无 AndroidX、无 Gradle，手动构建（aapt2 / javac / d8 / zipalign / apksigner）。

- 包名 `com.kumu.billagg`，minSdk 26 / targetSdk 34，当前 v38（保活版，基于 v36；v37 纸面 UI 在 main 分支，未采用）
- 个人自用项目，调试签名侧载安装

## 三路账单怎么进来

微信和支付宝没有给第三方的个人账单接口，所以用几条本地通道拼：

| 通道 | 拿到什么 | 说明 |
|---|---|---|
| 通知监听 | 金额、时间、来源 | 付款/收款通知自动记；平台通知不带收款方，先标「待填」 |
| 银行动账通知 | 商户名 | 银行卡付款时工行等动账通知带商户，自动合并补全待填笔 |
| 账单页无障碍扫描 | 商户、金额、时间 | 开扫描模式后手动下滑微信/支付宝账单列表，只读行文本，去重累积，预览确认后入库 |
| 截图离线 OCR | 商户、金额、时间 | 分享账单截图进来，PP-OCRv4 + ONNX Runtime 本机识别，标黄核对后入库 |
| 账单文件导入 | 字段最全 | 微信/支付宝导出 CSV/ZIP 导入，自动去重并回填待填笔 |
| 学校饭卡 | 逐笔消费 | 内嵌一卡通网页，登录后抓取账单列表；凭据 AES-GCM 加密存本机、自动重登带防锁保护；按支付时间推断早/午/晚餐 |

## 保活（v38）

通知使用权开着、电池白名单进了，ColorOS 速冻仍可能无声杀掉监听（2026-12-22 起死 6 天实测）。v38 组合：specialUse 前台服务常驻低调通知「监听中 · 今日已记 X 笔」（设置可关，关了状态卡明说风险）+ JobScheduler 15 分钟自检（断了自动重绑，连续两次未愈高优先级提醒直达通知使用权设置）+ 开机/更新自动拉起 + 状态卡显示保活/自检/距上次通知天数，超 2 天首页待办提醒导入补账。ColorOS 三开关（自启动/关联启动/后台活动）与任务锁定仍需手动，App 代开不了。

## 功能

- **记账**：全屏记账页（5 列分类网格、二级展开、计算键盘、再记一笔）、27 个支出一级 / 118 个二级分类、14 个收入分类、自定义分类与图标、标签、标记（不计入收支/预算）、账单图片
- **账本与账户**：多账本、多账户与资产、转账、信用卡（额度/账单日/还款提醒）、净资产与现金流预测
- **计划**：月/年预算与「本月还能花」、分期、周期记账、七种存钱计划、订阅管理与续费提醒、AA 分账、报销管理
- **报表**：月/年报表、每日柱状图与堆积折线（可全屏、点选看浮框）、分类环形图与排行、月度洞察与财务健康分、异常支出提醒
- **日历**：农历、节气、热力格四种模式、点选某天直接记那天的账
- **其他**：搜索、桌面小部件、每日随机/自定义首页壁纸、多主题、PIN 锁、CSV 导出与 JSON 备份恢复、重复检测、删除撤销

## 权限说明（都只能你手动开，App 不能代开）

- **通知使用权**：读微信/支付宝/银行的支付通知自动记账
- **无障碍**（可选）：只盯微信/支付宝的支付成功页与账单列表，只读不模拟点击；密码页跳过，聊天内容不存
- **电池不限制 / 自启动**：防止系统杀掉监听进程导致漏记；状态卡用日志新鲜度诚实显示监听是否还活着
- **网络**：仅首页壁纸拉取与饭卡网页；OCR 与账单数据不联网

## 构建

需要 JDK 17 与 Android SDK build-tools 34.0.0 / platform android-34，放到 `tools/sdk/`（或改 `build.sh` 里的 `SDK` 路径）：

```bash
export PATH=$PWD/tools/jdk/bin:$PATH   # 若用自带 JDK 目录布局
./build.sh                              # 产物 BillAgg-v36.apk
```

首次构建会自动生成调试签名 `debug.keystore`（已 gitignore，不要提交自己的签名密钥）。OCR 模型（`app/src/main/assets/ocr/`，约 15.6MB）与 ONNX Runtime arm64 原生库（`third_party/onnxruntime/`，约 17MB）随仓 vendored，克隆即可构建；非 arm64 设备 OCR 不可用时会如实提示。

纯逻辑测试在 `tests/`（TestV2–TestV36，JVM 直接跑，合计 2485 项）。

## 文档

- [DEVLOG.md](DEVLOG.md) — v1 到 v36 的完整开发日志与每版验证口径
- [OPEN-SOURCE-AUDIT-v33.md](OPEN-SOURCE-AUDIT-v33.md) — 离线 OCR 开源路线审计（许可证与体积实测）
- [DESIGN-PRINCIPLES.md](DESIGN-PRINCIPLES.md) — 设计判据：信、达、雅
- [DESIGN-RESEARCH-v21.md](DESIGN-RESEARCH-v21.md) / [CATEGORIES-RESEARCH-v23.md](CATEGORIES-RESEARCH-v23.md) / [FEATURES-RESEARCH-v24.md](CATEGORIES-RESEARCH-v24.md) / [USABILITY-AUDIT-v26.md](USABILITY-AUDIT-v26.md)

## 第三方许可

只引入 MIT / Apache-2.0 组件并署名，清单见 [third_party/onnxruntime/NOTICE.md](third_party/onnxruntime/NOTICE.md)，许可全文随包在 `app/src/main/assets/licenses/`：

- ONNX Runtime 1.17.3 — MIT，© Microsoft
- PP-OCRv4 mobile 模型 — Apache-2.0，PaddleOCR / PaddlePaddle Authors；ONNX 转换由 RapidOCR 发布，Apache-2.0

GPL 项目只学路线不抄代码；不逆向闭源付费墙与规则库，不 Hook 微信/支付宝内部数据。

## 许可证

本仓库暂未添加开源许可证，默认保留全部权利（All rights reserved）。第三方组件按各自许可证使用，见上。
