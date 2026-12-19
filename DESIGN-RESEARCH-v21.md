# v21 界面舒适度研究与落地

口径：结论只写来源能支持的内容；案例 App 未公开的字号/圆角数值不编造，落地数值来自规范 + 对比度实算 + 本 App 真机截图审计。

## 研究来源

规范：
- Material Design 3 排版/间距/卡片/形状/色彩角色：https://m3.material.io/styles/typography/applying-type 、https://m3.material.io/styles/spacing 、https://m3.material.io/components/cards/specs 、https://m3.material.io/styles/shape/corner-radius-scale 、https://m3.material.io/styles/color/roles
- Android M3 字阶与触控：https://developer.android.com/develop/ui/compose/designsystems/material3 、https://developer.android.com/guide/topics/ui/accessibility/apps.html
- Apple HIG 字体/深色模式：https://developer.apple.com/design/human-interface-guidelines/typography 、https://developer.apple.com/design/human-interface-guidelines/dark-mode
- WCAG 2.1 对比度：https://www.w3.org/TR/WCAG21/
- Material 深色主题（表面逐级变亮）：https://m2.material.io/design/color/dark-theme.html

成功案例（仅公开描述，无数值）：
- 钱迹：极简无干扰、深色、不单靠颜色区分。https://apps.apple.com/cn/app/id1473785373
- 一木记账：卡片式、多主题、自定义键盘一屏可达。https://apps.apple.com/us/app/id1572969723
- Bluecoins：仪表盘卡片墙、按日分组、滚动余额、深色/纯黑主题。https://ram.bluecoinsapp.com/guide/dashboard/
- YNAB：顶部一个关键数字、颜色严格功能化（第三方拆解）。https://Screensdesign.com/showcase/ynab
- MoneyWiz：信息卡可显隐、分位小字、颜色柔和化。https://help.wiz.money/a/release-notes

开源项目：
- Ivy Wallet（M3、分类/账户自定义色、深色优先，已停维护）：https://github.com/Ivy-Apps/ivy-wallet
- Cashew（Material You、财务语义色固定）：https://github.com/jameskokoska/Cashew
- Actual Budget（语义 token、单一强调色、金额 tabular）：https://actualbudget.org/docs/custom-themes/
- Money Manager Ex（无现代移动设计系统，不借桌面密度）：https://github.com/moneymanagerex/moneymanagerex
- Firefly III（Web/Bootstrap，不借表格密度）：https://deepwiki.com/firefly-iii/data-importer/5-user-interface

中文字体：
- Noto 字重阶梯：https://notofonts.github.io/noto-docs/technical/Noto-Weight-Width-Style-Specification/
- 方块字比英文大 1px、行高 +0.1em：https://www.mdui.org/zh-cn/design/1/style/typography.html
- tabular numerals 与金额对齐：https://typealoud.com/blog/tabular-numerals-a-tiny-detail-that-changes-everything

## 关键结论 → 落地数值

| 结论 | 来源 | v21 数值 |
|---|---|---|
| 字阶只留少数档，层级靠字号+字重+颜色 | M3 / HIG | 页面标题 17、卡标题 15、正文/行主文 15、副文 12、辅助 11、金额 15、封面月收入 32（sp） |
| 字重只用 400/500/600，深色小字不用细体、标题不用 700+ | HIG / Noto | 粗体映射 sans-serif-medium（半粗），只用于标题与金额 |
| 中文行高比英文放宽 | MDUI 中文排版 | 行高 1.4（`LINE_HEIGHT`），长说明 1.35–1.4 |
| 8dp 网格，细部 4dp | M3 spacing | 只用 4/8/12/16/20/24；页边距 16、卡内边距 16、卡间距 12 |
| 卡片圆角 12 起、舒适向 16，嵌套内圆角更小 | M3 cards/shape | 大卡 16、小卡/按钮/输入 12、chip 全圆 |
| 深色靠表面逐级变亮、主色去饱和 | M3 color / Material dark | 纯黑底保留（复刻口径）+ 卡 `#1C1C1E`；副文提亮 `#98989F`（卡上 5.9:1）、链接蓝 `#409CFF`（6.0:1）、支出红降饱和 `#FF6961`（6.0:1） |
| 正文 ≥4.5:1、大字 ≥3:1、不单靠颜色 | WCAG AA | 全部主题正文/副文/收支色对卡与底 ≥4.5，写成 TestV21 断言；金额带 +/− |
| 触控 ≥48dp，可大于视觉 | Android 无障碍 | 主按钮高 48、chip 视觉 34 靠行内边距补 48、饭卡按钮视觉 44 行高 48 |
| 金额等宽数字、右对齐、固定两位、千分位 | Actual / tabular 研究 | 全站 `tnum`、右对齐、`#,##0.00` |
| 分类色克制，只点缀图标 | Ivy / Cashew | 分类色只用于图标底座/小圆点，卡面保持中性深灰 |
| 首页一个关键数字、信息卡不堆满 | YNAB / MoneyWiz / Bluecoins | 封面只突出月收入 32sp，预算/7日/流水卡标题与金额层级拉开 |
| 列表行高与分隔线内缩 | M3 组件整理 | 列表行 56、抽屉/设置行 52、图标 22、分隔线极淡 `#2C2C2E` |

## v20 审计不舒服点（真机截图 + 代码）

- 令牌只用一小半：字号/圆角/间距散落硬编码，蓝色 `#0A84FF` 写死 16 处绕过主题。
- 卡片圆角过大感：设置页每行独立圆角卡，一屏十几张小卡；圆角档位 10/12/14/16/18/20/24/28 并存。
- 按钮过高过大字：导入页连续全宽 48 高按钮；饭卡三按钮挤（360dp 内容宽约 292dp）。
- 标题全粗：粗体 46 处 vs 常规 53 处，15/16/17/18 四档标题并存，层级靠粗细硬撑。
- 间距不均：页边距 14 与封面内边距 18、卡内纵向 14 不齐；流水标题在卡外。
- 状态卡文字密：导入状态卡多段无分隔；饭卡自动重登长文案 12sp 密排。
- 日历农历/金额 9sp 过小；图表标签 9sp；明细备注 11sp 与首页流水两种长相。

## v21 施工落点

- `DesignTokens` 新增舒适令牌（字阶/圆角/按钮/chip/行高/键盘），卡圆角 16、页边距 16、chip 34、列表行 56、封面金额 32。
- `text()` 统一行高 1.4 + 半粗映射 + tnum；`card()` 内边距统一 16；按钮 48 高/15sp/圆角 12；chip 选中走主题主色；硬编码蓝清零（记账页 EP 蓝同步提亮）。
- 日历/图表最小字 9→11sp；记账键盘键高 54、圆角 12、图标 24；饭卡按钮视觉 44、字 14；抽屉/设置行 52。
- 对比度与令牌写成 `tests/TestV21.java` 断言；TestV17 钉值同步更新。
- 未做：悬浮窗（待定）；不复制对方素材品牌；纯黑底为复刻口径保留（研究建议默认深灰，作可选项记录在此）。
