# AGENTS.md · 签到盒 CheckinBox

> 这份文件是给**接手的 AI** 看的：先读它，再读 docs/DESIGN.md，就能在不开长会的情况下继续开发。
> 人类说明看 README.md；需求与设计的权威版本是 docs/DESIGN.md（v0.2）。本文件记录**约定、坑位与当前状态**，不写提交流水。

## 0. 一句话
Android 原生 App（Kotlin + Jetpack Compose，自绘 iOS 风格）：在一台手机里管理任意网站的每日签到——登录态加密持久化、打开网页自动识别签到入口、可定时批量执行，并能用 GitHub Actions 构建 APK。

## 1. 不可裁剪的需求基线（用户原话要点）
1. 账号持久化渠道多样（内置 WebView Cookie、手动 Cookie 导入、导出/导入 .cbox 备份）。
2. 登录的网页能自动识别并签到（规则引擎 + 启发式兜底；验证码不绕过）。
3. 能部署到 GitHub 上构建（Actions 出 APK，tag 出 Release）。
4. 思考并添加实用功能（代理开关、日志热力图、备份、规则自建等）。
5. 先给多方案让用户选（已完成：选 A 原生 App）。
附加硬约束：
- 用户信息安全（Cookie 不落明文、禁备份、无第三方 SDK）。
- UI 必须是 iOS 风格（不是 Material 默认观感）。
- **规则必须能让用户自己添加**（第一优先级，见 §6）。
- **打开网页时可启动代理**（用户自行开启）。
- **登录要适配 Firefox**：内置浏览器为主，可跳系统 Firefox / Custom Tabs 完成登录流程。
- 生物识别默认关，由用户在设置里自己开。
- 规则市场本期不做，用户明确要求时再加。

## 2. 验收站点（用户指定，就这两个）
- https://glados.cloud/console/checkin —— React SPA；签到带 `glados-observe-v1` proof 头且有浏览器/设备校验 → **只能走真浏览器流程**，不要写接口重放。
- https://minekuai.cn/membership#checkin —— Vite SPA；`GET/POST /app/checkin` 是纯 REST，登录端点 `/auth/login` 等 → 适合接口模式。
两站机制不同，这是规则格式必须同时支持 L1 点击与 L3 接口的原因。

## 3. 构建（本机已验证的配方，照抄即可）
- 工程根：`/root/workspace/create/checkin-box`。
- JDK 21；Gradle 用 `/root/gradle-dist/gradle-8.14.3/bin/gradle`（PATH 上没有 gradle；仓库带 wrapper，CI 用 `./gradlew`）。
- Android SDK：`/root/android-sdk`；`local.properties` 写 `sdk.dir=/root/android-sdk`（已 gitignore）。
- 版本锁：AGP 8.7.3、Kotlin 2.0.21、KSP 2.0.21-1.0.25、Compose BOM 2024.12.01、compileSdk=targetSdk=34、minSdk 26、JVM target 17。
- **坑 1（aarch64）**：本机是 ARM，AGP 从 Maven 下载的 aapt2 是 x86_64、执行不了；Debian 自带的 aapt2 2.19 可执行但读不了 android-35 的 platform jar。所以 compileSdk 固定 34，且本机需要 `android.aapt2FromMavenOverride=/usr/bin/aapt2`——这一行只写在 `~/.gradle/gradle.properties`，**不要提交进仓库**，否则 x86_64 的 CI 会因路径不存在而失败。
- **坑 2**：仓库依赖走腾讯 maven 镜像（settings.gradle.kts 已配），海外源在本机常超时。
- 常用命令：
  ```bash
  cd /root/workspace/create/checkin-box
  /root/gradle-dist/gradle-8.14.3/bin/gradle :app:assembleDebug          # 出 APK
  /root/gradle-dist/gradle-8.14.3/bin/gradle :app:testDebugUnitTest      # JVM 单测
  ```
  APK 产物：`app/build/outputs/apk/debug/app-debug.apk`（release 在 `app/build/outputs/apk/release/`）。
  体积基线：debug ≈18MB（未压缩 dex）、release ≈2MB（R8），验收只对 release 设上限。

## 4. 代码结构（R1 已落地的文件）
```
app/src/main/java/com/checkinbox/
  CheckinBoxApp.kt        Application：创建 Room 与 SettingsStore
  MainActivity.kt         FragmentActivity；生物识别锁 + 三 Tab（站点/记录/设置）
  data/                   Entities.kt（Site/Account/CheckinLog/Setting/CheckinStatus）
                          Daos.kt、CheckinDatabase.kt、SettingsStore.kt
  security/               CryptoBox（AES-GCM）、KeystoreKeys（StrongBox 优先）、CookieCipher
  backup/                 BackupCodec（CBOX 格式 + PBKDF2 21 万次）
  engine/                 RuleModels、RuleValidator、SelectorFactory、HeuristicScorer、
                          CheckinResult、DomScript（注入 JS）
  ui/theme/               Theme.kt（IosColors/CheckinBoxTheme）
  ui/components/          IosComponents.kt（SectionCard/IosRow/IosSwitch/StatusPill…）
  ui/screens/             SitesScreen / LogsScreen / SettingsScreen
                          SiteDetailScreen（单站：账号/规则/浏览器/日志）
                          BrowserScreen（内置 WebView 登录与录制）
                          RuleEditorScreen（表单 + 原始 JSON 双入口）
                          RuleLibraryScreen（规则库、整包/粘贴导入导出）
  domain/                 AuthDeepLink、Stats、RuleBundle、RetryPolicy、
                          BatchCheckinRunner、ScheduleMath、CheckinService
  webview/                WebViewFactory、BrowserController、ProxyApplier、FirefoxLauncher
  notify/                 CheckinNotifier（daily_checkin 渠道 + 汇总通知）
  work/                   CheckinWorker、CheckinScheduler（唯一的 WorkManager 入口）
app/src/test/java/com/checkinbox/   11 个 JVM 测试类、62 例（规则校验/选择器/打分/加密/备份/
                                    深链解析/备份负载/统计与热力图/规则包/重试策略/调度时间计算）
docs/DESIGN.md            设计权威版本（v0.2）
```
依赖方向：ui → domain → engine/data/security，禁止反向。

## 5. 数据模型要点
- `Site.ruleJson`：null = 走启发式；非空 = 用户或内置规则。
- `Account.cookieCipher: ByteArray`：AES-256-GCM 密文，AAD = `site:<siteId>`，密钥在 Android Keystore（alias `checkinbox.cookie.v1`）。
- `CheckinLog.status`：SUCCESS | ALREADY | FAILED | NEED_LOGIN | SKIPPED | UNKNOWN。
- `Setting`：键值表；已约定键 `proxy_enabled`、`proxy_spec`、`biometric_lock`、`onboarded`、`schedule_enabled`、`schedule_hour`（见 SettingsStore 常量）。`schedule_hour` 存字符串形式的 0..23。
- Room `version = 1`、`exportSchema = true`，schema 输出到 `app/schemas`；改表必须写 Migration 并升版本，禁止 destructive migration。

## 6. 规则系统（核心契约）
JSON schema v1，字段：`schema/id/version/updatedAt/source/match/loginCheck/actions/result/fallback/timeoutMs`。
- `match` 用**域名**（换路径规则不失效）。
- `actions`：click / wait / readText / scroll / input；click·readText·input 必须有 selector。
- `result` 三态关键词：success / already / needLogin。
- `source`：builtin | recorded | manual | imported。
- **校验红线**：规则里出现 cookie/cookies/token/authorization/password/passwd 直接拒绝（RuleValidator 已实现）。
- 用户自建三入口（R2 实现）：录制（长按元素→SelectorFactory 生成选择器）、表单、原始 JSON（与表单双向同步）。保存前 RuleValidator + 隐藏 WebView 试跑。
- 规则库（R3）：来源标记、启用开关、命中次数、复制、编辑、导出、删除、单条/整包导入；内置规则只读可复制。

## 7. 引擎三层
- **L1 规则**：域名命中 → 按 actions 执行 → 关键词三态判定。
- **L2 启发式**：注入 `DomScript.COLLECT_CANDIDATES` 收集可见可点元素，`HeuristicScorer` 打分（关键词 +40、首屏 +20、尺寸 +10、图标 +10、表单 -30、导航 -40），点最高分后观察 3 秒判定。
- **L3 接口**：留结构，minekuai.cn 这类纯 REST 站点可用；GLaDOS 不可用。
- 验证码/滑块 → NEED_LOGIN 转人工，**绝不绕过**。
- 已提交但结果不可知 → UNKNOWN，**不自动重试**。

## 8. 安全红线（改代码前先读）
- Cookie 只在 `Account.cookieCipher` 里以密文存在；日志、崩溃信息、UI 一律不打印 Cookie/token。
- `android:allowBackup="false"`、`dataExtractionRules` 全禁（云备份与设备迁移都不允许）。
- 导出备份必须口令加密（.cbox，PBKDF2 21 万次），口令不落盘。
- WebView：禁 file://、禁混合内容、开 Safe Browsing、JS Bridge 白名单；`setAllowFileAccess(false)`。
- 零第三方分析/崩溃 SDK；唯一对外请求是目标站点（favicon 可关）。
- 生物识别默认关；开启后切后台 3 分钟自动上锁。
- 威胁模型：已解锁手机且无 root。有 root 不在防护范围（README 要写）。

## 9. UI 规范（iOS 风格，别改回 Material 观感）
- 色：强调 #007AFF、成功 #34C759、警告 #FF9500、危险 #FF3B30；浅底 #F2F2F7/卡片 #FFFFFF；深底 #000000/卡片 #1C1C1E；分隔线 0.5dp #C6C6C8。
- 字号：34/700 大标题、17/600 标题、17/400 正文、13/400 脚注；圆角 12/16/10。
- 三 Tab：站点 / 记录 / 设置；分组卡片列表、胶囊开关、无 FAB、无 Material 波纹。
- 文案用中文；数字（今日 x/y、连续天数）必须从数据派生，不硬编码。

## 10. 当前状态（更新于 R11 收尾 / 0.9.0，2026-12-14）

- **R1 骨架**：完成。三 Tab、Room、Keystore 加密、生物识别、iOS 组件库、CI。
- **R2 单站闭环**：完成。内置 WebView 登录与 Cookie 加密入库、Firefox/Custom Tabs 跳转 + 深链 `checkinbox://auth` 回跳（`AuthDeepLink` 纯 JVM 解析、`FirefoxLauncher.callbackUrl` 供站点/用户手动跳转）、规则三入口（录制/表单/JSON）、单站签到执行。
- **R3 自动化**：完成。规则库页（编辑/复制 JSON/删除/整包导出导入/粘贴导入/按域名自动建站）、84 天热力图与统计指标、多站批量签到（顺序执行、可中途停止）、失败重试（仅 FAILED + 瞬时标记，`UNKNOWN` 永不重试）、代理开关（`ProxyApplier`，不支持就明说）、备份 .cbox 导出导入。
- **R4 打磨**：完成。定时签到（WorkManager 每日对齐整点、改时间即重排、可关闭）、结果通知（汇总，不含 Cookie）、设置页「现在跑一次」、通知权限申请、设计文档回写。
- **R5 三项新需求**：完成。
  - **按站点代理/直连**：`Site.proxyMode`（0 跟随全局 / 1 总走代理 / 2 总直连），Room `version = 2` + `MIGRATION_1_2`（非 destructive，schema 落 `app/schemas/.../2.json`）。`ProxyRoute` 把全部站点汇总成一份进程级 `ProxyPlan`（Direct / Proxy(spec,bypass,reverse) / Unavailable）；白名单模式靠 `addBypassRule` + `setReverseBypassEnabled(true)`，机型不支持 reverse 时降级黑名单并在 UI 标注。`BrowserController.ensureProxyPlan()` 在每次 load 前等计划下发，`BatchCheckinRunner` 每站前同一屏障。详情页代理行 + 三选一对话框。备份 .cbox 已带 `proxyMode` 往返。
  - **Firefox 录制规则**：`FirefoxBookmarkBuilder` 生成 `javascript:` 书签（复刻 `SelectorFactory` 的选择器优先级、浮层点选、写剪贴板），`ClipboardRuleCodec` 用 `CBOX1:` + base64url 传规则（≤8KB，强制过 `RuleValidator`）。规则库页「用 Firefox 录制」入口 + 五步引导。书签脚本禁用 alert/confirm/prompt/window.open（Fenix bug 1811582）。
  - **闪退加固**：`CrashLogger`（未捕获异常 / 主线程卡死看门狗 / 业务异常三类落盘到 Download/DSH-Go 与应用私有目录）、`KeystoreKeys.isUsable` + 失效 alias 重建 + StrongBox 回落、`CookieCipher.create()` 三级回落、`WebViewFactory` 逐项 runCatching、`CheckinWorker` lateinit 兜底、`CheckinRunner` eval 8s 超时、`BrowserController` `onRenderProcessGone` 返回 true 接管 + `rendererGone` 短路、`destroy()` 切主线程、Cookie 加密失败转 `CookieSaveException` 由 UI 接住、SAF 启动包 runCatching、备份导入单条账号加密失败跳过并计数。
  - 生物识别：补 `onAuthenticationError` 保持锁定；`onPause/onResume` 实现「切后台 3 分钟重新验证」（`LOCK_AFTER_BACKGROUND_MS`）；`authenticate` 弹不出来时仍放行，但写 `CrashLogger.event("biometric", …)` 留痕。
  - 浏览器页：`generation` 计数重载——渲染进程被回收后 `rendererGone` 永久为 true，用新实例重来，并在加载失败时显示「重新加载」提示条。
- **R5d 收尾三件事**：完成。
  - **CBOX1 剪贴板导入修复**：旧实现在载荷首个空白处截断（真实书签 719 字符、base64url 长度 mod 4 = 3，`takeWhile { !it.isWhitespace() }` 直接截废），且零宽字符、全角字母数字、坏 UTF-8 全被糊成同一句「录制结果已损坏」。`ClipboardRuleCodec` 改为逐字符清洗（跳过零宽 U+200B/200C/200D/2060/FEFF/00AD、还原全角字母数字与 ＋－／＝＿、`=` 只允许尾部）+ `CharsetDecoder` REPORT 模式，并按失败位置给出可操作文案（少一截 / 中间混进某字符 / 不属于录制结果 / 是书签代码）。
  - **备份补 proxyMode**：`BackupPayload.normalizedProxyMode()` 归一（越界回落 0），缺省 0 时**不落 JSON key**，旧备份字节形态不变。新增 `BackupServiceTest`。
  - **站点列表标注代理模式**：`SitesScreen` 副标题追加「· 走代理 / · 直连」。
- **R5e 启动主线程卡死修复（ANR）**：完成。
  - 真机取证：`Download/DSH-Go/checkinbox-stall-20261202-033900.txt` 记录「主线程阻塞约 19408ms（可能被系统判定 ANR 并杀掉）」，足迹止于「Application.onCreate 结束 / CookieCipher 完成 persistent=true」；另有 `checkinbox-keystore-20261202-035900.txt` 记录主密钥被永久失效后重建 —— 两者指向同一根因：**StrongBox AES-256 密钥生成发生在启动主线程**（旧代码里 `cookieCipher` 还是 Application 字段初始化器，比 onCreate 更早跑，此时 CrashLogger 都还没装）。
  - `KeystoreKeys` 改造：`secretKey(alias, allowSlowWork = false)` 主线程路径**只取已有 key**（不探测、不生成），key 缺失抛 `KeyMissingException`；`allowSlowWork = true` 才做 GCM 探测、`KeyPermanentlyInvalidatedException` 时删 alias 重建、以及生成（StrongBox 失败回落 TEE）。新增 `warmUp()` 做后台幂等预热（>300ms 记录耗时）。
  - `CookieCipher.create()`：只用快路径取主/备用 alias，失败即回落内存密钥（persistent=false），留证但**不再在主线程补建**。
  - `CheckinBoxApp`：`cookieCipher` 由字段初始化器改为 `_cookieCipher` + synchronized getter（仍非空）；onCreate 里记录 `耗时Nms` 足迹，persistent=false 时用独立线程 `checkinbox-keystore-warmup` 跑 `KeystoreKeys.warmUp()`。
  - 版本号：`versionCode = 3`、`versionName = "0.6.1"`（此前一直 1 / 0.1.0 / 0.6.0，导致系统安装页显示「从 0.1.0 更新到 0.6.1」，可据此判断为主要版本提升；前置 0.6.0 版在 R5e 里做了内存密钥预热，真机复测请重新覆盖安装 v0.6.1+）。
- **R6 三种登录方式**（0.7.0 / versionCode 4，tag `v0.7.0`）：完成。设计见 `docs/R6-三种登录方式-设计.md`。
  - **数据模型**：`Account` 增 `loginType`（0 Cookie / 1 账号密码 / 2 OAuth）、`loginName`、`oauthProvider`、`lastLoginAt`；Room `version = 3` + `MIGRATION_2_3`（4 条 `ALTER TABLE accounts`，非 destructive）；备份 `.cbox` 四字段往返，`SCHEMA` 仍为 1，旧备份可导入。
  - **LoginFlow**（`domain/LoginFlow.kt`，纯 JVM）：`fillScript` / `looksLoggedIn` / `detectLoginHint` / `clickScript` / `jsString`。`detectLoginHint` 认验证码、密码错误、两步验证、登录过期，返回中文提示，其它返回 null。
  - **LoginSaver**（`domain/LoginSaver.kt`）：统一的「抓 Cookie → 加密 → 落库」出口，三种登录共用；`SiteDetailScreen` 两处调用点已收口。
  - **账号密码登录**：`PasswordLoginSheet` → `showBrowser(loginMode=PASSWORD)` → `BrowserScreen` 注入填表脚本 → 「完成」抓 Cookie → `saveLogin(PASSWORD, loginName)`。**密码只在内存里活一次请求，不写库、不进日志、不用 `rememberSaveable`**。
  - **OAuth 登录**：规则 `loginSpec.oauthButtons` 声明按钮（≤5，`RuleValidator` 校验），`OAuthLoginSheet` 让用户选 provider 后进 WebView 点按钮走完授权；`BrowserScreen` 保存前做二次确认「页面看起来还没登录」。
  - **硬边界**：系统 Firefox / Custom Tabs 读不到 Cookie，三种登录全部在内置 WebView 内完成；不重放登录接口（glados.cloud 有 `glados-observe-v1` proof + 设备校验）。
- **R7 自动化四批**（0.8.0 / versionCode 5，tag `v0.8.0`）：完成。施工单 `docs/R7-开发计划-自动化执行.md`，验收台账在 §6。
  - **B1 识别与兜底**：`ResultJudge` 在 rule 判定后接入 `LoginFlow.detectLoginHint`——命中登录页特征判 `NEED_LOGIN` 而不是 `FAILED`/启发式误点，优先级 `already → success → needLogin → 登录页特征 → clicked → Failed`。`webview/ExternalScheme.kt` + `BrowserController.openExternallyIfNeeded` 处理 OAuth 外跳（`checkinbox://` 之外的 `http(s)` 授权回调仍留在 WebView）。
  - **B2 站内节奏**：`Site.minIntervalMinutes`（0 = 不限，上限 10080 分钟）/ `Site.actionDelayMs`（上限 5000ms，默认 800），Room `version = 4` + `MIGRATION_3_4`。`domain/PacePolicy.kt` 收敛校验与文案；`BatchCheckinRunner` 每站前过闸门，未到间隔直接记 `SKIPPED`；`CheckinRunner` 每个动作之间 `delay(actionDelayMs)`。
  - **B3 记录与通知闭环**：`CheckinNotifier` 汇总通知带 `PendingIntent`（`FLAG_IMMUTABLE`）+ `EXTRA_SITE_ID`，点开直达该站；`MainActivity` 读 extra 切到站点 Tab 并打开详情。`domain/LogQuery.kt` 做状态筛选映射与 CSV 序列化（BOM + 转义，站点已删回落「已删除的站点」）；`LogsScreen` 加筛选胶囊（全部/成功/已签/失败/需登录/未知/跳过）与「导出 CSV」（SAF 写 `Download/DSH-Go/`）。
  - **B4 收尾**：版本 0.8.0 / `versionCode 5`；DESIGN §11 里程碑补 R5/R6/R7；本文件同步；全量回归 + 双 APK 核对。
- **R8 三批（0.8.0 / versionCode 5）**：完成。记录见 `docs/R8-开发记录.md`；三批各自独立编译与验收。
  - **R8-A 启发式打分改进**（`a306afe`）：`engine/HeuristicScorer.kt` 在原有加分之外补三类刹车——已签到文案（已签到 / 已签 / 已完成 / 已领取 / 明天再来…）不给关键词分并倒扣 45；负向词（登录 / 注册 / 续费 / 支付 / 搜索…）倒扣 40；长文案（>16 字）关键词只给 20 分并倒扣 30。常量全部具名。新增 `engine/HeuristicScorerFixtureTest.kt` + `app/src/test/resources/heuristic-fixtures.json`（8 个离线场景）固定「该选谁 / 该拒选」。
  - **R8-B 记录页闭环**（`f642136`）：按站点筛选 + 按日分组 + 导出 CSV 反馈 + 清空记录；`domain/LogQuery.kt` 扩纯函数，`data/Daos.kt` 补查询，`LogsScreen.kt` 改造列表。
  - **R8-C 稳定性自检**（`0252a89`）：新增 `domain/DiagReports.kt`（`kindFromName` / `scrub` 逐行过滤凭据 / `summarize` / `recentReports`）与 `domain/SelfCheck.kt`（六项判定 OK/WARN/FAIL）；`diag/CrashLogger.kt` 加 `recentReports(context, limit)`；设置页「诊断 → 稳定性自检」进入 `SelfCheckScreen`，列出六项状态与最近诊断记录，`MainActivity` 用 `rememberSaveable` + `BackHandler` 整页切换。
- **R9 修复 Cookie 加密失败（`9513f25`）**：真机上 `CryptoBox.encrypt` 报 `Caller-provided IV not permitted`——AndroidKeyStore 的 AES-GCM 自带 IV，禁止调用方传 `GCMParameterSpec`。改为不传规格、IV 从 `cipher.iv` 取并随密文存（布局 `[12字节IV][密文+tag]` 不变），`decrypt` 仍传调用方 IV；`KeystoreKeys.isUsable` 同步去掉规格，避免可用密钥被误判失效。
- **R9b 修复登录后 Cookie 静默不落库（`29bc441`）**：根因是 `SiteDetailScreen` 的 `onClose` 从父级 `BrowserController` 取 Cookie，而登录发生在 `BrowserScreen` 自建的另一个 WebView 实例里——两个实例 Cookie 隔离，父级读到空串后整块跳过，无报错。改法：`BrowserScreen` 的 `onClose` 改成 `(String?) -> Unit`，用自己的实例取 `cookiesFor(site.url)` 传出去，四个调用点（返回键/关闭/完成/仍要保存）统一走回调参数。
- **R10 动作抖动（`2c68361`）**：`PacePolicy.jitteredActionDelayMs` 以 `actionDelayMs` 为基准在 ±25% 随机并夹取到 `[1, MAX_ACTION_DELAY_MS]`，基准为 0（关闭停顿）时保持 0；`CheckinRunner` 每次点击后的固定 delay 改为抖动值，降低固定节奏被风控识别的风险。
- **R11 验证与等待型站点（0.9.0 / versionCode 6）**：记录见 `docs/R11-开发记录.md`，设计见 `docs/R11-验证与等待型站点-设计.md`。分 5 步，已提交 1-3 步（`1010316` / `bb314bb`）。
  - **SettlePolicy 等待重读**：`DEFAULT_ATTEMPTS = 3`、`DEFAULT_INTERVAL_MS = 2000`、`MAX_ATTEMPTS = 8`、`MAX_INTERVAL_MS = 10000`（单站封顶 80 秒）。`ResultJudge.judgeWithSettle` 只对 `UNKNOWN` 重读，拿到确定结果立即收工；`SettlePolicy.effective(spec)` 让 `null` 回落默认窗口、显式 `attempts = 0` 才关闭。**注意**：设计稿原文写的是「缺省不重读」，实现时改成「缺省 3×2 秒」——异步站点多是启发式站点（无规则），缺省关闭等于机制对它们失效。
  - **WaitHint 文案识别**：`engine/WaitHint.kt` 分 `VERIFY`（人机验证/滑块/captcha/cloudflare）与 `WAITING`（正在处理/排队中/请稍候）两类，另加整句 `isVerifyHint`。判定链顺序 `already → success → needLogin → 登录页特征 → 等待特征 → clicked`；`VERIFY` 与是否点击无关，`WAITING` 只在点击后算数。落点：`VERIFY → NeedLogin`（提示点「继续」）、`WAITING → Unknown`，不新增状态、不动 DB。
  - **人工接力「继续」**：详情页在 `NeedLogin` 且是验证提示时出现「已完成验证，继续签到」；点开内置浏览器（不重载，复用会话）→ 用户过验证 → 顶栏「继续」→ 用同一 WebView 实例重跑判定（`reload = false`）→ 跑完收起浏览器。接力期间「继续」/关闭/返回键/底部「完成」全部禁用，避免销毁实例。`CheckinService.checkin(reload = false)` 跳过 `importCookies`，防止旧 Cookie 冲掉刚拿到的验证票据。批量清单该行也有「继续」，批次仍在跑时置灰。
- **验收数字（R8 历史口径，2026-12-05，0.8.0 / versionCode 5）**：
  - `:app:testDebugUnitTest` `BUILD SUCCESSFUL`，**27 个测试类 / 215 tests / 0 failures / 0 errors / 0 skipped**。
  - `:app:assembleDebug` → `app-debug.apk = 13,249,348 字节`，sha256 `d5252d136b48a91f87c23f712ff6b7174f14cb75f3ce712e44f0eacf871d51ae`。
  - `:app:assembleRelease`（R8 + shrinkResources + lintVital）→ `app-release.apk = 2,151,092 字节（≈2.05MB）`，sha256 `a3fcdb9d66d56506d38eed20ccc0f12ba055c1485c4f750f609a5cfb845c775a`，满足 DESIGN §13「release < 15MB」。
  - `aapt2 dump badging app-release.apk` → `versionCode='5' versionName='0.8.0'`。
- **验收数字（R11 收尾，2026-12-14，0.9.0 / versionCode 6）**：
  - `:app:testDebugUnitTest` `BUILD SUCCESSFUL`，**29 个测试类 / 250 tests / 0 failures / 0 errors / 0 skipped**。
  - **发布包改由 GitHub Actions 构建**（用户要求，本机不再出 release）：`build.yml` 跑单测 + 出 debug APK artifact，`release.yml` 推 tag 出 Release。本机只做单测与编译校验。
- **未做/待定**：两站真机验收（需用户手机登录态，清单见 `docs/R11-真机验收清单.md`，R9–R11 的项优先跑）、代理分流真机验收、CrashLogger 版装机取证、CBOX1 修复后的真机复测、每站独立间隔与随机延迟、启发式 L2 在真实站点的命中率调优、规则级 `settle` 的图形化编辑（现在只能手写 JSON）、规则市场。
- **远端**：`origin = https://github.com/Blackcat-guo/checkin-box.git`（公开仓库，2026-12-02 建，已推 `8d4ac30`）。推送需要带 `workflow` scope 的 token——仓库含 `.github/workflows/build.yml`，缺 scope 会被 GitHub 拒绝。
- **CI 与 Release**：`build.yml`（push/PR 触发，跑单测 + 出 debug APK 作 artifact）与 `release.yml`（推 `v*` tag 触发，出 Release 并附 APK + sha256）都已在 GitHub 上实测通过（run 46712236572 / v0.5.0）。
- **APK 体积口径**：CI 产出 `app-debug.apk = 12,869,666 字节`；本机 aarch64 构建同一份内容却约 19,021,482 字节——差别在签名块（本机多出 ~6.1MB 高熵签名数据），`apksigner verify` 通过、内容一致，**对外分发以 CI 产物为准**，不要用本机 APK 尺寸当基线。

## 11. 裁决记录（避免重走弯路）
- 不用 GeckoView（AAR ≈238MB，装包 +60~90MB，Kotlin 依赖还可能错配）；登录适配改为「内置 WebView + 可跳系统 Firefox/Custom Tabs + 深链回跳 + 手动 Cookie 导入兜底」。系统 Firefox 的 Cookie 读不到，这是硬边界。
- 不做纯网页版（跨域读不到 Cookie）；云端 Actions 方案降级为未来扩展。
- 规则 = 用户可自建优先，内置规则只是便利；规则市场后置。
- 依赖按首次使用处添加：已加 webkit 1.12.1（R2 代理）、browser 1.8.0（R2 Custom Tabs）、work-runtime-ktx 2.9.1（R4 定时）；未用到的别提前加。
- 定时不用 `AlarmManager`/`SCHEDULE_EXACT_ALARM`：签到不需要秒级精确，WorkManager 更省电也更符合商店规范；Doze 下的几分钟延迟在设置页如实告知。
- 通知只在批量结束发一条汇总，不做每站一条：既省电也不把站名/消息刷屏。

## 12. 禁止事项
- 不要在没跑通编译与单测前声称「完成」；构建后用 `ls -l app/build/outputs/apk/debug/` 与测试报告核对。
- 不要用 sed 按行号局部改 Kotlin/XML；整份重写或精确 edit。
- 不要在规则 JSON 里塞 Cookie/token；不要为绕过验证码写任何逻辑。
- 不要把 `local.properties`、keystore、口令、真实 Cookie 提交进仓库。