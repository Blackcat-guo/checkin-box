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
  APK 产物：`app/build/outputs/apk/debug/app-debug.apk`。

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
app/src/test/java/com/checkinbox/   5 个 JVM 测试类（规则校验/选择器/打分/加密/备份）
docs/DESIGN.md            设计权威版本（v0.2）
```
依赖方向：ui → domain → engine/data/security，禁止反向。

## 5. 数据模型要点
- `Site.ruleJson`：null = 走启发式；非空 = 用户或内置规则。
- `Account.cookieCipher: ByteArray`：AES-256-GCM 密文，AAD = `site:<siteId>`，密钥在 Android Keystore（alias `checkinbox.cookie.v1`）。
- `CheckinLog.status`：SUCCESS | ALREADY | FAILED | NEED_LOGIN | SKIPPED | UNKNOWN。
- `Setting`：键值表；已约定键 `proxy_enabled`、`proxy_spec`、`biometric_lock`、`onboarded`（见 SettingsStore 常量）。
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

## 10. 当前状态（更新于 R1 收尾）
- 已完成：工程骨架、构建文件、Manifest/资源/图标、数据层、加密与备份编解码、规则模型+校验器、选择器工厂、启发式打分器、注入 JS、iOS 组件库、三个页面、生物识别锁、5 个 JVM 测试类。
- 进行中：首次 `assembleDebug` + `testDebugUnitTest` 跑通与纠错。
- 待办：README、CI（build.yml/release.yml）、git init 与首次提交；随后 R2（BrowserSession/Cookie 导入/深链回跳/规则三入口/签到执行）→ R3（启发式接入/规则库/代理/批量/热力图）→ R4（WorkManager 定时/通知/备份 UI/双站验收）。

## 11. 裁决记录（避免重走弯路）
- 不用 GeckoView（AAR ≈238MB，装包 +60~90MB，Kotlin 依赖还可能错配）；登录适配改为「内置 WebView + 可跳系统 Firefox/Custom Tabs + 深链回跳 + 手动 Cookie 导入兜底」。系统 Firefox 的 Cookie 读不到，这是硬边界。
- 不做纯网页版（跨域读不到 Cookie）；云端 Actions 方案降级为未来扩展。
- 规则 = 用户可自建优先，内置规则只是便利；规则市场后置。
- 依赖按首次使用处添加：webkit、work-runtime 尚未进 app/build.gradle.kts，别提前加。

## 12. 禁止事项
- 不要在没跑通编译与单测前声称「完成」；构建后用 `ls -l app/build/outputs/apk/debug/` 与测试报告核对。
- 不要用 sed 按行号局部改 Kotlin/XML；整份重写或精确 edit。
- 不要在规则 JSON 里塞 Cookie/token；不要为绕过验证码写任何逻辑。
- 不要把 `local.properties`、keystore、口令、真实 Cookie 提交进仓库。
