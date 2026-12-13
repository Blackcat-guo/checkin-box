# 签到盒 CheckinBox · 设计文档 v0.2

> 状态：已批准（v0.1 由用户批准；v0.2 合入增量需求）｜ 目标平台：Android（Kotlin + Compose）｜ 构建：GitHub Actions
> 方案：A（原生 App 优先），预留规则格式给未来的云端扩展
> 增量见 §14：规则用户自建为第一优先级、代理开关、登录跳转适配、生物识别改为用户自选、验收站点两站

---

## 1. 目标与非目标

### 目标
1. 在一个 App 里管理任意网站的每日签到，登录态**长期保存、多通道导入导出**。
2. 打开站点即可**自动识别**签到入口并完成签到（规则 + 启发式双引擎）。
3. 可部署到 GitHub 上用 Actions 自动构建 APK，不依赖本地 Android Studio。
4. 用户信息安全为硬约束：Cookie 不落明文、默认禁止备份被导出、无任何遥测。

### 非目标（本期不做）
- iOS / 桌面端。
- 需要打码、滑块、短信验证的**全自动**通过（遇到即转人工，App 只负责提示）。
- 云端代签（B/C 方案的 Actions 部分留接口，不在 v1 实现）。

---

## 2. 技术栈（已在本机验证可用）

| 项 | 版本 | 说明 |
|---|---|---|
| Kotlin | 2.0.21 | 与 Gradle 8.14.3 内置 Kotlin 一致 |
| AGP | 8.7.3 | 本机缓存已有 |
| Gradle | 8.14.3 | `/root/gradle-dist/gradle-8.14.3` 已存在 |
| compileSdk / targetSdk | 34 | 本机 aapt2 2.19 读不了 android-35 的 platform jar |
| minSdk | 26（Android 8.0） | 覆盖 WebView 现代 API 与 Keystore AES-GCM |
| Compose BOM | 2024.12.01 | Material3 + 自绘 iOS 风格 |
| Room + KSP | 2.6.1 / 2.0.21-1.0.25 | 站点、账号、日志 |
| security-crypto | 1.1.0 | EncryptedSharedPreferences |
| biometric | 1.1.0 | 指纹/面容解锁 |
| work-runtime-ktx | 2.9.1 | 定时签到 |
| webkit | 1.12.1 | WebView 兼容层 + ProxyController（WebView 代理） |
| kotlinx-serialization | 1.7.3 | 规则 JSON |
| fragment-ktx | 1.6.2 | FragmentActivity 承载 BiometricPrompt |

依赖按「首次使用处才加」原则落地：R1 只引入上表，webkit / work-runtime 在 R2 / R4 首次使用时才加入。

单模块 `:app`，避免多模块拖慢 CI；包结构按职责分层。

---

## 3. 架构分层

```
ui/         Compose 界面（iOS 风格组件库 + 三个 Tab + 详情页）
  ├─ components/   iOS 风 ListSection / Switch / Sheet / Segmented / Toast
  ├─ screens/      SitesScreen / LogsScreen / SettingsScreen / SiteDetail / RuleEditor
  └─ theme/        颜色、字号、圆角、间距 token

domain/     用例层：CheckinUseCase / RuleMatchUseCase / BackupUseCase
engine/     检测引擎
  ├─ RuleEngine       规则执行（选择器、点击、等待、取值）
  ├─ HeuristicEngine  无规则时的通用识别
  └─ DomScript.js     注入到 WebView 的 JS（选择器打分、可见性判断）

data/       Room 实体 + DAO + Repository
security/   Keystore 密钥、字段加密、生物识别门禁
webview/    WebView 宿主、CookieManager 封装、JS Bridge
work/       WorkManager Worker、前台服务、通知
backup/     加密导出/导入（.cbox）
```

依赖方向：ui → domain → engine/data/security，禁止反向。

---

## 4. 数据模型

```kotlin
@Entity Site(
  id: String, name: String, url: String, iconUrl: String?,
  groupName: String?, enabled: Boolean, sortOrder: Int,
  intervalMinutes: Int,        // 0 = 跟随全局
  lastRunAt: Long?, lastStatus: String?,
  ruleJson: String?,           // null = 走启发式
  createdAt: Long
)

@Entity Account(
  id: String, siteId: String, label: String, enabled: Boolean,
  cookieCipher: ByteArray,     // AES-GCM 加密后的 Cookie 快照
  userAgent: String,
  lastCheckinAt: Long?, streakDays: Int, totalCount: Int, lastError: String?
)

@Entity CheckinLog(
  id: Long auto, siteId: String, accountId: String, ts: Long,
  status: String,              // SUCCESS | ALREADY | FAILED | NEED_LOGIN | SKIPPED
  message: String, screenshotPath: String?
)
```

Room 迁移策略：v1 起即带 `exportSchema = true`，schema JSON 入库，后续迁移可测。

---

## 5. 规则格式（核心契约，先定死）

```json
{
  "schema": 1,
  "id": "example-site",
  "match": ["example.com", "www.example.com"],
  "loginCheck": {
    "urlPattern": "/login",
    "selectors": [".user-avatar", "#logout"]
  },
  "actions": [
    { "type": "click", "selector": "#daily-sign", "optional": false },
    { "type": "wait", "ms": 1500 },
    { "type": "readText", "selector": ".toast" }
  ],
  "result": {
    "success": ["签到成功", "打卡成功", "领取成功"],
    "already": ["今日已签", "明天再来", "已签到"],
    "needLogin": ["请先登录", "登录后"]
  },
  "fallback": { "autoDetect": true, "keywords": ["签到", "打卡", "领取", "每日"] },
  "timeoutMs": 15000
}
```

设计要点：
- **match 用域名而非完整 URL**，站点换路径规则不失效。
- 结果判定**三态**（成功/已签/需登录），UI 才能给出准确反馈。
- 规则可缺省：`ruleJson = null` 直接进启发式引擎。
- 规则文件独立于代码，未来可做「规则市场」（从 GitHub raw 拉规则包）。

---

## 6. 检测引擎（三层）

**L1 规则引擎**：域名命中 → 依次执行 actions。每个 action 有超时与可选标记，失败可降级到 L2。

**L2 启发式引擎**（无规则时的兜底，这是"各种网站"的关键）：
1. 注入 JS 收集候选：可见（非 display:none / 非 0 尺寸）且可点击（a/button/[onclick]/role=button）的元素。
2. 打分：文本命中关键词 +40；位于首屏 +20；尺寸适中 +10；含 icon-class 关键词 +10；父容器含"签到/任务"字样 +15。
3. 取最高分点击 → 观察 DOM 变更与 toast 文本 3 秒。
4. 判定：文本命中 success/already → 对应状态；无变化 → FAILED 并截图留证。

**L3 接口模式**（P2，先留结构）：录制一次 XHR 请求，之后直接重放（更快、更省流量，但更易失效）。

**遇到验证码/滑块**：引擎判定 NEED_LOGIN 或 FAILED(需人工)，通知里带"打开处理"按钮，不做任何绕过。

---

## 7. 安全设计（对应你的硬要求）

| 风险 | 对策 |
|---|---|
| Cookie 明文泄露 | 字段级 AES-256-GCM，密钥存 Android Keystore（支持时用 StrongBox），DB 内只有密文 |
| 手机被他人拿到 | 可选生物识别门禁；切后台 3 分钟后自动上锁 |
| adb backup / 云备份拖走数据 | `android:allowBackup="false"`、`dataExtractionRules` 全禁 |
| 导出文件被截获 | 导出为 `.cbox`，AES-GCM + 用户口令（PBKDF2-HMAC-SHA256，21 万次迭代），口令绝不落盘 |
| 日志泄露隐私 | 日志写入前统一脱敏：Cookie/token/手机号/邮箱打码 |
| WebView 攻击面 | 禁 file:// 访问、禁混合内容、开 Safe Browsing、JS Bridge 只暴露白名单方法 |
| 第三方数据外流 | 零分析 SDK、零崩溃上报；网络请求只发往目标站点与 favicon 服务（可关） |
| 截屏泄露 | 签到失败截图仅存私有目录，7 天自动清理，可在设置关闭 |

威胁模型假设：**攻击者拿到已解锁手机但无 root**。有 root 的设备不在防护范围内（需在 README 明说）。

---

## 8. UI 设计（iOS 风格）

**设计 token**
- 强调色 `#007AFF`；成功 `#34C759`；警告 `#FF9500`；危险 `#FF3B30`
- 浅色底 `#F2F2F7`，卡片 `#FFFFFF`；深色底 `#000000`，卡片 `#1C1C1E`
- 圆角：卡片 12、分组 16、按钮 10；分隔线 0.5dp `#C6C6C8`
- 字号：大标题 34/700、标题 17/600、正文 17/400、脚注 13/400

**结构**：底部三 Tab（站点 / 记录 / 设置），大标题可随滚动收缩。

- **站点页**：分组卡片列表，每行 = 图标 + 站名 + 上次结果色点 + 右箭头；左滑「立即签到」，右滑「停用」。顶部一行统计（今日 3/5 · 连续 12 天）。
- **站点详情**：站点信息 → 账号列表（多账号）→ 规则（自动/手动/录制）→ 最近记录 → 危险区（清除登录态）。
- **规则录制**：内嵌 WebView，长按任意元素 → 弹出「用这个元素签到」→ 自动生成选择器与规则预览 → 保存。
- **记录页**：日历热力图 + 按站点/状态的筛选列表。
- **设置页**：签到时间、随机延迟、仅 Wi-Fi、通知、安全（生物识别/截图保留）、备份导入导出、规则市场。

所有交互沿用 iOS 手感：sheet 从底部弹出、开关是胶囊、分组内圆角、无 Material 的 FAB 与波纹。

---

## 9. 调度

**已实现（R4，2026-12-01）**

- `CheckinScheduler`（work/CheckinScheduler.kt）是唯一调度入口：`schedule(context, hour)` 用 `PeriodicWorkRequest<CheckinWorker>(1, DAYS)` + `setInitialDelay(ScheduleMath.nextDelayMillis(hour, now))`，把首次执行对齐到用户选的整点，之后每 24 小时一次。
- `enqueueUniquePeriodicWork(PERIODIC_NAME, CANCEL_AND_REENQUEUE)`：用户改时间即刻重排，不会排出两个任务。
- 约束：`NetworkType.CONNECTED`；退避 `LINEAR 30min`；失败返回 `Result.retry()`。
- `runNow(context)`：`OneTimeWorkRequest` + `inputData KEY_MANUAL=true`，设置页「现在跑一次」用它，**不受定时开关影响**。
- 开关与时间存 `SettingsStore` 的 `schedule_enabled` / `schedule_hour`；关闭开关只 `cancelUniqueWork`，已写的设置保留。
- 通知（notify/CheckinNotifier.kt）：渠道 `daily_checkin`，只在批量结束后发一条汇总「成功 x/y · 失败 n · 需登录 n · 未知 n」，最多点 3 个需要处理的站名；**不含 Cookie 与消息原文**。Android 13+ 需 `POST_NOTIFICATIONS` 运行时授权，设置页开启定时或点「现在跑一次」时申请，拒绝也会照常执行。
- 纯时间计算抽成 `domain/ScheduleMath.kt`（`clampHour`、`nextDelayMillis`），JVM 可测；「今天该时刻已过或正好是现在」一律顺延到明天，避免刚设完立刻跑。

**边界与后续**

- Android 后台限制下 WorkManager 不保证秒级准时（Doze 可能推迟几分钟），设置页文案已如实说明；不申请 `SCHEDULE_EXACT_ALARM`，签到不需要精确闹钟权限。
- 未做前台服务常驻通知：单次批量是短任务，用长驻通知换准点收益不大；若将来站点多到单次 >10 分钟，再评估 `setForeground` + FGS 类型声明。
- 每站独立间隔、随机延迟仍未做（当前是全局单点时间 + 全站顺序执行）。
- 首次进入引导关闭电池优化：未做，留到有用户反馈不准时时再加。

---

## 10. 构建与发布（GitHub Actions）

```
.github/workflows/build.yml
  on: push / pull_request / workflow_dispatch
  steps: checkout → setup-java 21 → setup-gradle → gradle assembleDebug → upload-artifact(apk)
```
- Debug APK 直接可装（用仓库内 debug keystore 或自动生成）。
- tag `v*` 触发 `release.yml`：构建 + 生成 Release + 附 APK 与 SHA256。
- Release 签名：可选，用 Secrets 存 keystore（`KEYSTORE_BASE64` / `KEY_ALIAS` / `KEY_PASSWORD`），未配置则只发 debug APK。

---

## 11. 里程碑（4 轮，每轮产出可安装 APK）

| 轮次 | 内容 | 状态（2026-12-01） |
|---|---|---|
| **R1 骨架** | 项目结构、iOS 风格组件库、三 Tab、Room、加密存储、生物识别、Actions 构建 | ✅ 完成 |
| **R2 单站闭环** | WebView 登录（含系统 Firefox 跳转与深链回跳）、Cookie 持久化、规则三入口、单站签到、备份/代理 | ✅ 完成 |
| **R3 自动化** | 规则库管理、多站批量、日志热力图、失败重试、启发式打分器接入 | ✅ 完成（启发式命中率待真机调优） |
| **R4 打磨** | 定时调度、结果通知、设置项、文档 | ✅ 完成；真机两站验收仍待用户手机登录态 |
| **R5 三项新需求** | 按站点代理/直连、Firefox 录制规则、闪退加固 | ✅ 完成（0.6.1 / versionCode 3） |
| **R6 三种登录方式** | OAuth、账号密码、Cookie 三种登录统一在 WebView 内完成；密码不落库 | ✅ 完成（0.7.0 / versionCode 4，tag `v0.7.0`） |
| **R7 自动化四批** | B1 判定兜底与 OAuth 外跳、B2 站内节奏、B3 记录与通知闭环、B4 收尾 | ✅ 完成（0.8.0 / versionCode 5，tag `v0.8.0`） |
| **R8 可靠性与自检** | A 启发式打分改进（已签到抑制 / 负向词 / 长文本降权）、B 记录页筛选分组导出清空、C 稳定性自检页与诊断报告读取 | ✅ 完成（0.8.0 / versionCode 5，见 `docs/R8-开发记录.md`） |
| **R9 加密与登录修复** | Cookie 加密「Caller-provided IV not permitted」修复；登录后 Cookie 静默不落库（父/子 WebView 实例 Cookie 隔离）修复 | ✅ 完成（`9513f25` / `29bc441`） |
| **R10 动作抖动** | 动作停顿加 ±25% 随机抖动，降低固定节奏被风控识别的风险 | ✅ 完成（`2c68361`） |
| **R11 验证与等待型站点** | 等待重读窗口（SettlePolicy）、验证/等待文案识别（WaitHint）、人工接力「继续签到」 | ✅ 完成（0.9.0 / versionCode 6，见 `docs/R11-开发记录.md`）；发布包改由 GitHub Actions 构建 |

---

## 12. 风险与对策

| 风险 | 影响 | 对策 |
|---|---|---|
| 站点反爬/风控 | 签到失败 | 随机延迟、UA 可配、失败退避、不做高频重试 |
| 启发式误点 | 点到错误按钮 | 二次确认模式（首次识别时询问）、失败截图留证、可回退到手动规则 |
| Android 后台限制 | 定时不准 | WorkManager + 前台服务 + 引导关闭省电限制 |
| WebView Cookie 与 App 内其他请求不同步 | 状态不一致 | 统一走 WebView 的 CookieManager，不另起 HTTP 客户端 |
| CI 依赖下载慢 | 构建超时 | 启用 Gradle 缓存 + 国内镜像兜底（仅 CI 内配置，不影响用户） |

---

## 13. 验收标准

1. `./gradlew assembleDebug` 在 CI 与本地均成功。体积口径：**release（R8 + shrinkResources）APK < 15 MB**；debug 包不设硬上限（自带未压缩 dex 与调试符号）。实测 release = 1.87 MB、debug = 18.1 MB（2026-12-01，见 AGENTS §10）。
2. 两站 https://glados.cloud/console/checkin 与 https://minekuai.cn/membership#checkin 可完成登录 → 自动签到 → 日志落库。**状态：待真机验收**（需在用户手机上登录，开发者环境无账号）。
3. 断网、Cookie 过期、站点改版三种异常均有明确状态提示，不崩溃。
4. 数据库文件用 sqlite3 打开，Cookie 字段为不可读密文。
5. 导出备份文件在未输入正确口令时无法解密。
6. 无任何第三方 SDK 上报网络请求（抓包验证）。

---

## 14. v0.2 增量决策（批准后新增，优先级高于上文冲突处）

### 14.1 规则 100% 用户可自建（第一优先级）
任何站点都可以由用户自己添加规则，不依赖内置规则库。三种录入方式等价，随时互相切换：

1. **录制**：内嵌 WebView 长按元素 → 自动生成选择器 → 规则预览 → 保存（source=recorded）。
2. **表单**：逐项填域名 / 点击选择器 / 等待 / 成功与失败关键词（source=manual）。
3. **原始 JSON**：直接编辑完整规则，与表单双向同步；保存前走 RuleValidator + 隐藏 WebView 试跑（source=imported）。

规则库管理：列表（来源 builtin|recorded|manual|imported、启用开关、命中次数）、复制、编辑、导出、删除、单条或整包导入。内置规则只读、可复制成自己的。规则文件**永不包含 Cookie / token**（RuleValidator 对 cookie/token/authorization/password 键直接拒绝）。规则市场（从 GitHub raw 拉规则包）**本期不做**，等用户明确要求再加。

### 14.2 代理（用户自行开启）
- 设置页「使用代理」开关 + 代理地址（http://host:port、socks5://host:port，支持 user:pass@）。
- WebView 走 androidx.webkit 的 ProxyController.setProxyOverride；接口调用走 java.net.Proxy。
- **配了代理就绝不静默直连**：代理不可用时签到直接 FAILED 并提示，不偷偷回退。
- 技术边界：WebView 的代理覆盖只支持 HTTP(S) 代理，SOCKS5 仅对接口请求生效，需在设置项说明。
- 代理不参与加密：代理看到的是 TLS 密文；App 不记录代理密码到日志。

### 14.3 登录跳转适配（Firefox）
- 默认内置 WebView（Chromium）登录，Cookie 由 CookieManager 持久化并加密入库。
- 站点登录必须跳第三方（OAuth、验证码页、Firefox 推荐流程）时，提供「用系统浏览器打开」：Chrome Custom Tabs / 系统 Firefox，登录完成后通过深链 checkinbox://auth 回到 App。
- 事实边界：**系统 Firefox 的 Cookie 无法被 App 读取**，所以外部浏览器只解决「登录流程本身」，登录态仍以内置 BrowserSession 取得的 Cookie 为准；若站点强绑定外部浏览器指纹，转「手动 Cookie 导入」通道（用户从浏览器导出，App 加密保存）。
- GLaDOS 有浏览器/设备校验（签到请求带 proof 头），走真浏览器流程，不做接口重放。

### 14.4 生物识别
默认关闭；设置页提供开关由用户自行开启。设备无可用生物识别时置灰并说明原因。

### 14.5 幂等与结果三态之外的第四态
「点击已提交但结果未知」记为 **UNKNOWN**，不自动重试，避免重复签到被判异常；UI 提示用户稍后查看或手动确认。

### 14.6 参考实现借鉴（已读源码/文档）
- Eitan-S-23/auto-checkin：多站同仓库、按 secret 决定启用、diagnose_only/verify_only 手动开关、代理故障不静默直连、幂等「已提交不重复签到」、通知全可选。
- JoeLeeADs/GLaDOS-Railgun-Auto-Checkin：多域名自适应探测、UA 自适应重试、Cookie 前缀无关校验（兼容导出格式差异）、兑换前先查余额。