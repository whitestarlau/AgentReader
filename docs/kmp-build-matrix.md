# KMP 构建矩阵与 M0 验证记录

> 2026-12-02 | 对应 `docs/kmp-plan.md` §12 第 1 项

## 1. 结论

`kmp/engine` 在 **JVM / Android / iOS（arm64 + simulator）** 编译通过，JVM 单测 11 项全绿；
`kmp/ui` 用 **Compose Multiplatform 1.13.0 + kitepdf-compose-viewer** 编出 Android APK 与 iOS framework；
KitePDF 0.14.0 与 Kotlin 2.4.21、AGP 9.5.1、`compileSdk 37.2` 可以共存。

`kitepdf-compose-viewer` 的 `1.13.0-alpha02` 依赖被 1.13.0 稳定版覆盖，实测可用。
尚未做真机/模拟器运行验证（本机无连接设备）。

## 2. 版本矩阵

| 组件 | 版本 | 状态 |
| --- | --- | --- |
| macOS | 15.7.4 (arm64) | ✅ |
| JDK | 21.0.6（Android Studio 自带 JBR） | ✅ 构建与测试 |
| Gradle | 9.9.1（wrapper，来自 KitePDF consumer 样例） | ✅ |
| Kotlin | 2.4.21 | ✅ |
| AGP | 9.5.1（`com.android.kotlin.multiplatform.library`） | ✅ |
| compileSdk | 37.2（minor API level；构建时自动安装） | ✅ |
| targetSdk | 36 | ✅ |
| minSdk | 29（`kitepdf-native-renderer` 下限） | ✅ |
| KitePDF | 0.14.0（`kitepdf` + `kitepdf-native-renderer`） | ✅ |
| Compose Multiplatform | 1.13.0（runtime/foundation/material3/ui） | ✅ |
| kitepdf-compose-viewer | 0.14.0 | ✅ |
| okio | 3.18.2 | ✅ |
| kotlinx-serialization | 1.13.0 | ✅ |
| kotlinx-coroutines | 1.11.0 | ✅ |
| Xcode | 16.4 | ✅ iOS 编译 |

## 3. 已跑通的命令

```bash
cd kmp
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export GRADLE_USER_HOME="$PWD/.gradle-home"      # 本机沙盒要求；普通机器可省略
export ANDROID_USER_HOME="$PWD/.android-home"    # 同上
export ANDROID_HOME="$PWD/.android-sdk"          # 工作区内 SDK 副本
export KONAN_DATA_DIR="$PWD/.konan"              # 同上

./gradlew :engine:jvmTest                                # 11 tests
./gradlew :engine:assemble                               # AAR + iOS klibs
./gradlew :app-android:assembleDebug                     # 47 MB debug APK
./gradlew :ui:linkDebugFrameworkIosSimulatorArm64        # iOS framework
```

产物：

- `engine/build/outputs/aar/engine.aar`（96 KB，不含依赖）
- `app-android/build/outputs/apk/debug/app-android-debug.apk`（47 MB，`com.agentreader.mobile`）
- `ui/build/bin/iosSimulatorArm64/debugFramework/AgentReaderKit.framework`

## 4. 踩到的坑（已解决）

| 现象 | 原因 | 解决 |
| --- | --- | --- |
| `Operation not permitted` 写 `~/.gradle` | 本机对工作区外写入受限 | `GRADLE_USER_HOME` 指到 `kmp/.gradle-home` |
| `Failed to find Build Tools revision 36.0.0` | 本机 SDK 只有 35/34 | 工作区 SDK 副本 + `local.properties`，由 AGP 自动下载 36 |
| `~/.android/...` 不可写 | SDK 下载缓存写在用户目录 | `ANDROID_USER_HOME` 指到工作区 |
| `~/.konan/.../.lock` 不存在 | Kotlin/Native 工具链默认装到用户目录 | `KONAN_DATA_DIR` 指到 `kmp/.konan` |
| `Unresolved reference 'SYSTEM'`（commonMain） | `FileSystem.SYSTEM` 不在 okio 的 common metadata | `expect fun systemFileSystem()`，各平台 actual 返回 `FileSystem.SYSTEM` |
| `Unresolved reference: SYSTEM` 在 metadata 编译 | 同上 | 同上 |
| `Cannot infer type for T` | 私有 `readJson<T>` 的泛型未使用 | 去掉未使用的泛型参数 |
| `commonTest` 警告 | AGP 9 默认不开 Android host test | 暂时忽略；需要时加 `withHostTest {}` |
| `kotlin-android` 插件直接报错 | AGP 9 内置 Kotlin，禁止再应用该插件 | 只应用 `com.android.application` + Compose Compiler 插件 |
| `Starting in Kotlin 2.0, the Compose Compiler Gradle plugin is required` | `buildFeatures.compose = true` 需要编译器插件 | 在 app 模块应用 `org.jetbrains.kotlin.plugin.compose` |
| androidx/core 1.19、compose 1.13 要求 compileSdk ≥ 37.1 | KMP 与 Compose 1.13 的 Android 依赖基线 | `compileSdk { version = release(37) { minorApiLevel = 2 } }` |
| `:ui:linkDebugFrameworkIosSimulatorArm64` 在 `:ai` 处整片报错（`sortedMapOf`、`AutoCloseable.use`、`Cannot infer type for R`） | `:ai` 的 commonMain 用了 JVM 独有 stdlib；`:ai` 虽声明了 iOS target，但之前没有任何 iOS 产物把它链进来，Android/JVM 构建看不出来 | 改成 `mutableMapOf` + `sortedBy`、`try { } finally { sink.close() }`。**结论：加了共享模块就要跑一次 iOS framework 链接**，否则 JVM-only API 会一直潜伏 |

## 5. 已验证的引擎行为（JVM）

`DocumentEngineTest` 用 `PdfBuilder` 现场生成两页 PDF，覆盖：

1. **导入**：`docId = sha256(bytes)[0:16]`，重复导入返回同一条目（内容寻址去重）。
2. **打开/文本/搜索**：页数、`KiteLocation(0, 0)` 文本、跨页搜索命中页码与 quads。
3. **栅格化**：页面 PNG（校验 magic）、封面生成并落 `cover.png`（第二次命中缓存）。
4. **标注往返**：写入→读回相等；写回时**保留**桌面端的 `updatedAt`/`deviceId` 和未知字段（`note`）。
5. **进度互通**：`saveReading` 同时更新 `reading.json` 与桌面可读的 `doc.json`（`lastPage`/`unit`/`numPages`）。

`GeometryTest` 覆盖归一化/反归一化、多行 union、`AnnotationFactory` 的桌面兼容字段、空 quads 拒绝、rect clamp。

## 6. 运行验证（Android 模拟器）

环境：AVD `Pixel_3a_API_32_arm64-v8a`（API 32），`-no-window -gpu swiftshader_indirect`。

| 步骤 | 结果 |
| --- | --- |
| 安装 47 MB debug APK 并启动 | ✅ 空书架正常渲染（深色主题、中文字体） |
| 用 `run-as` 预置一份 585 KB PDF（`corpus/public-joss-10644.pdf`） | ✅ 书架显示标题 / 格式 / "未开始" |
| 点击打开 | ✅ 首页完整渲染（文本、图片、链接着色），标题栏显示 `1 / 6` |
| 左滑翻页 | ✅ 第 2 页渲染，`2 / 6` |
| 进度写回 | ✅ `doc.json` 得到 `lastPage:2`、`numPages:6`、`unit:page` |
| 杀进程重启后再打开 | ✅ 恢复到第 2 页 |
| AndroidRuntime 崩溃 | ✅ 无 |

### 目录 / 搜索 / 高亮（M1 第二片）

| 步骤 | 结果 |
| --- | --- |
| 点「目录」 | ✅ 底部面板列出条目；KitePDF 0.14.0 对部分 PDF 的 outline 标题为空，已用目标页首行文本兜底 |
| 点「搜索」输入 `model` | ✅ 结果列表显示片段 + `第 N 页`（修正了 PDF 命中被标成「第 1 章」的 bug） |
| 点第 4 页的命中 | ✅ 跳到 `4 / 6`，命中处黄色高亮 |
| 预置一条 `annotations.json` 标注后重开 | ✅ 按归一化 rect 绘制在页面上（颜色解析、坐标换算正确） |
| 长按划词 → 高亮 | ⚠️ adb 合成手势（`input swipe` / `draganddrop` / `motionevent`）无法触发 KitePDF 的长按选区，需真机手测 |

### 矩形框选与标注列表（M1 第三片）

| 步骤 | 结果 |
| --- | --- |
| 点「框选」后拖动 | ✅ 透明层捕获拖拽，松手生成 `type:"rect"` 标注；视口坐标经 `hitTestDisplay` 换成页面坐标 |
| 框内文字 | ✅ `textInRect` 按行 bounds 求交，标注 `text` 为框内原文（无需 OCR 即可引用） |
| 标注列表 | ✅ 显示页码/章节 + 片段；点条目跳转，删除按钮移除并重写 `annotations.json` |
| 页/章标签 | ✅ 修正 PDF 标注被标成「第 1 章」：PDF 写入时 `chapter=null` |
| 删除 | ✅ `annotations.json` 回到 `[]` |

### EPUB 阅读与标注（M1 第四片）

| 步骤 | 结果 |
| --- | --- |
| 引擎测试：内存生成的两章 EPUB | ✅ `chapterCount=2`、文本、搜索命中（chapter/pageInChapter）、outline 均通过 |
| 导入 Standard Ebooks `summer.epub`（681 KB）并打开 | ✅ 标题页渲染，标签 `第 1 / 22 章` |
| 左滑翻章 | ✅ `第 2 / 22 章`，`reader-chapter.json` 写入 `{"chapter":2}` |
| 目录 | ✅ 真实章节名（Titlepage / Imprint / I / II / III…） |
| 框选 | ✅ 标注写入 `chapter`、`pageInChapter`、`text`、`quads`，页面绘制正确 |
| 杀进程后重开 | ✅ 回到第 2 章，标注仍在 |

EPUB 划词高亮会把选区编码成 `KiteTextRange`（`kiterange:1;…`）存进标注的 `textRange`，
重排后由 `KiteHighlight(range=…)` 按文字重新定位；框选没有文字区间，仍按章节 + quads 还原。

### 用户入口：SAF 导入与 Open-with（M1 第五片）

| 步骤 | 结果 |
| --- | --- |
| 「导入」→ DocumentsUI → Downloads → `paper.pdf` | ✅ 导入并直接打开，标题 `paper`，`1 / 6` |
| `ACTION_VIEW` + `content://media/external/file/20` + `--grant-read-uri-permission` | ✅ 导入并打开 `paper2`，`1 / 4` |
| `ACTION_SEND`（分享进入） | 已接 `EXTRA_STREAM`，未自动化（与 VIEW 共用同一条读取路径） |
| `file://` URI | ❌ 预期失败：API 29+ scoped storage 下直接读共享存储被拒；真实来源（文件管理器/下载）给的是 `content://`，已覆盖 |

未覆盖：真机长按划词、EPUB 重排后 `textRange` 的实测、`ACTION_SEND` 自动化。

### iOS 宿主（M2 起步）

| 项 | 结果 |
| --- | --- |
| `:ui:linkDebugFrameworkIosSimulatorArm64` | ✅ 产出 `AgentReaderKit.framework`（含 `MainViewControllerKt.MainViewController()`）；2026-12-03 起该 framework 真正链入 `:ai`/`:sync`，之前 `:ai` 的 JVM-only API 让它一直是断的 |
| Swift 宿主 typecheck（`swiftc -typecheck`，模拟器 SDK） | ✅ `import AgentReaderKit` 与调用点通过，仅 Kotlin 头文件的 Swift 名称告警 |
| iOS 导出（对话 Markdown/HTML/JSON） | ✅ `IosFileExporter` 写临时文件后弹 `UIDocumentPickerViewController(forExportingURLs:)`；`saveFile` 已接到 `MainViewController` |
| iOS 外部文件导入（Files / AirDrop / 邮件） | ✅ `Info.plist` 声明 PDF 与 EPUB 文档类型；`iOSApp.swift` 的 `onOpenURL` → `IosFileExporterKt.handleIncomingFile`；文件用 security-scoped 访问，冷启动时先落在 `IosIncoming` 等 UI 注册后再导入 |
| iOS 布局偏好 | ✅ 与桌面/Android 同一实现（`ReaderLayoutPreference` + `settings.json`） |
| iOS 运行验证 | ⛔ 仍缺 iOS 18.5 平台运行时，`xcodebuild` 解析不出 destination；以上 iOS 改动只做到「Kotlin 编译 + Swift typecheck 通过」 |
| `xcodebuild` 完整构建 | ⛔ 本机未安装 iOS 18.5 平台运行时（`simctl` 无设备），且沙箱禁止 clang 写 `/var/folders/.../org.llvm.clang` 模块缓存；需在装好 iOS 平台、可写用户缓存的机器上跑 `app-ios` 工程 |

结论：Kotlin↔Swift 的接口与工程结构已就位，运行验证受本机环境限制（不是代码问题）。

### 云同步接入（M6）

| 步骤 | 结果 |
| --- | --- |
| `tools/dav-server.py`（Python 本地 WebDAV） | ✅ PROPFIND/GET/PUT/DELETE/MKCOL/MOVE 均可；PROPFIND 需读掉请求体，否则 keep-alive 会把残留字节当成下一个请求 |
| Android「同步」页填 `http://10.0.2.2:8080` + 目录 `AgentReader` | ✅ 推送 4 本、拉取 4 本（首次无基线） |
| 第二次同步 | ✅ 推送 4 / 拉取 0，远端无重复文件 |
| 删一本书后再同步 | ✅ 推送 3 / 删除 1，远端出现 `deleted/{docId}.json` 且对应 `state/{docId}.json` 消失 |
| 明文 HTTP | debug 包用 `src/debug/AndroidManifest.xml` 放行；release 保持默认禁止 |
| `tools/mock-llm.py` 假模型 | ✅ SSE 先要 `read_page(1)`，拿到工具结果后流式回答 |
| 阅读页「对话」→ 发 `hi` | ✅ 流式回答引用第 1 页原文；工具行显示「调用/完成 read_page」 |
| 会话落盘 | ✅ `conversations.json` + `chats/{id}.jsonl`（user / assistant(toolCalls) / tool / assistant） |
| 设置页 AI 分区 | ✅ 回填 baseUrl/model/key（掩码）/协议；「保存 AI 设置」写回 settings.json |
| 同一会话连发两条 | ✅ `hi`、`hi2` 都进入同一 JSONL，回答续在原会话 |
| 选区「引用到对话」 | 代码已接（菜单项 + 草稿前缀）；adb 合成不了长按选区，未手动验证 |
| Markdown 渲染 | ✅ 加粗/斜体/行内 code/代码块/列表/引用均按样式显示 |
| 导出 Markdown | ✅ SAF 保存到 `Download/joss-10644-默认对话.md`，内容含 frontmatter、`## 你`、工具 `<details>` 与工具结果引用 |
| 导出 HTML / JSON | 单测覆盖转义与结构；未逐一走 SAF |
| 输入 `@` | ✅ 候选条出现「第 1 页…第 5 页」；选中后发送，假模型日志 `has_context=True`（system_len 1155→1777）。假模型的判定改成匹配注入标记「用户这次引用了以下内容」，不再被系统提示词里的「引用」二字误判 |
| 会话重命名/删除 | ✅ 「⋮ → 重命名对话」输入 `paper notes` 保存后顶栏与 `conversations.json` 同步更新 |
| 联网搜索设置 | ✅ 开关 + 后端 + Key 写入 `settings.json`（`webSearchEnabled=1`、`duckduckgo`） |
| 工具调用 | ✅ 假模型要求 `web_search`，应用执行并回传错误（模拟器无外网：`Failed to connect to html.duckduckgo.com`） |
| 真实搜索 | 单测覆盖 Tavily/DDG 解析与本机连通性以外的逻辑；需真机或有网环境验证 |
| 勾选「同时同步原书」 | ✅ 远端出现 `books/{书名} [{docId}].{ext}`（3 本） |
| 删掉本地 `original.pdf` 后重开 | ✅ 书架标记「云端原书 · 点开时下载」 |
| 点开该书 | ✅ 从远端下载、sha256 前缀校验通过、写回 `original.pdf`，恢复到第 4 页 |

### 基础加固（2026-12-03 晚）

三件「不出彩但出事就麻烦」的事：

| 主题 | 做法 | 验证 |
| --- | --- | --- |
| **崩溃安全的写入** | 书库与 Electron 版共用，写坏 `doc.json`/`annotations.json` 等于把书弄坏、还会被同步带出去。新增 `writeAtomically`（同目录 `.wip` → `atomicMove` 覆盖），书库、标注、进度、封面、settings、sync 基线/索引、会话、`chats/*.jsonl` 全部改走它；`Library` 启动时清扫上次中断留下的 `.wip` | `AtomicWriteTest` 6 项：写完不留工作副本、目录自动创建、残留 `.wip` 不影响读取、启动清扫不动真实文件、20 轮读写后数据完好 |
| **导入不再整个读进内存** | 手机文件选择器可能给 400 MB 扫描件。新增 `Library.import(fileName, source: Path)`：先流式 sha256（okio `HashingSource`），再 copy→temp→atomicMove；`ReaderAppState.importPath()` 承接，Android 先把 SAF 流分块写进 cache 再导入（`deleteSource` 负责清理），桌面/iOS 直接传路径 | `importFromAPathMatchesImportingFromBytes`：id/扩展名/大小/内容一致、同内容改名仍是同一本；模拟器实测 content:// 导入后 library 8 本、cache 目录已清空 |
| **同步的重试与退避** | 真实网盘会 429/5xx/掉线。`WebDavBackend` 增加 `RetryPolicy(maxAttempts=4, 400ms 起指数退避、上限 8s)`，尊重 `Retry-After`（秒），只对可重试错误重试；4xx（401/403/404/412）一次即失败；`sleep` 可注入 | `WebDavRetryTest` 7 项：503→200 两次退避 400/800ms、429 用 `Retry-After: 2` 等 2000ms、401 与 403 不重试、持续 502 四次后放弃、412 作为「远端已改」信号透传给引擎 |

| **原书传输不再静默失败** | `BookTransfer` 原来的失败被 `runCatching{}` 吞掉、`upload/download` 只回 Boolean。改为 `TransferResult`（Success / Skipped / Failed + 原因），超过 150 MB 的原书直接跳过并说明原因（整份文件目前仍走 `ByteArray`，400 MB 扫描件会把同步变成 OOM）；`SyncReport.bookProblems` 一路传到设置页「原书未同步」区块与桌面 `--sync-once` 输出 | `BookTransferTest` 5 项：往返一致、超大跳过、远端内容被改时拒绝并用本地原件、远端缺文件有明确原因、远端文件名净化；`SyncEngineTest` 2 项：正常上传无告警、超大原书出现在报告里且不留半截文件 |

另外补了 CI：`.github/workflows/kmp.yml` 三条流水线——JVM 单测 + 桌面宿主编译、
Android debug APK（含产物上传）、macOS 上 iOS framework + Swift typecheck。
**本机无法执行 GitHub Actions，三条流水线只能算「按本地已通过的同一组命令写好」，首次 push 后需看结果。**

### 阅读器：字体选择、目录当前位置（2026-12-04）

| 能力 | 做法 |
| --- | --- |
| 字体 | `EpubSettings.fontFamily`（`ReaderFontFamily.SERIF/SANS_SERIF/MONOSPACE`，null = 原书字体）；面板四档「原书 / 衬线 / 无衬线 / 等宽」，写 `readerFontFamily` |
| 目录定位 | `currentOutlineIndex(entries, chapter, page)` 纯函数：把「当前所在的小节」算成 outline 里**起始位置 ≤ 当前位置的最后一个条目**；目录打开时滚到该项附近并用主色 + 半粗标出 |

实测（模拟器）：`summer` 第 2 章打开目录 → 「Imprint / 第 2 章」高亮为主色，与标题栏「第 2 / 22 章」一致；
切到「无衬线」→ 正文换成无衬线体、仍停在第 2 章，`settings.json` 写入 `readerFontFamily=sans`。

单测：`OutlinePositionTest` 4 项（节内/边界/EPUB 章节/无位置条目）、字体偏好 1 项，合计 155 项。

### 书架：搜索与排序（2026-12-04）

书一多，「最近阅读」这一种顺序就不够用了：

| 能力 | 做法 |
| --- | --- |
| 搜索 | 顶栏「搜索」把标题位换成输入框，按**显示标题**与**原始文件名**双匹配（`paper` 与 `.pdf` 都能命中），无结果时给出明确的空态文案 |
| 排序 | 「排序」菜单四档：最近阅读 / 书名 / 导入时间 / 文件大小，当前项带 ✓；顺序写 `settings.json` 的 `shelfSort` 并参与同步 |
| 最近阅读的定义 | 取 `max(positionUpdatedAt, importedAt)` —— **刚导入的书也算「新」**，否则新书会沉到底部，用户第一眼看不到 |

纯函数 `ShelfList.apply(docs, query, sort)`，8 项单测覆盖四种顺序、大小写、双字段匹配、空结果与偏好往返。

实测（模拟器）：搜索「sum」只剩 `summer`；切到「书名」后顺序变成 paper2 → summer → 《巴菲特…》→ 三国志集解，
`settings.json` 写入 `shelfSort=title`。

顶栏坑：加上「搜索 / 排序」后四个动作挤在一行，标题被挤成「AgentReade\nr」。改成标题单行省略、
排序按钮只显示「排序」（当前项在菜单里用 ✓ 表示）。

### 阅读器：PDF 夜间、行距（2026-12-04）

上一轮的主题只对 EPUB 传了 `theme`，PDF 传 `null` —— 结果 PDF 在夜间模式下是「深色底 + 原样黑字」，
几乎读不了。这轮补齐：

| 问题 | 原因 | 修法 |
| --- | --- | --- |
| PDF 夜间没有反相 | `KiteDocViewColors(theme = null)`，只有我们的 `pageBackground` 生效，页面栅格原样贴上去 | 两种格式都传主题，让 viewer 对栅格做颜色映射 |
| 扫描件/文字即图片的页面仍是黑字 | `ReaderTheme.Dark` 默认 `ReaderImages.Unchanged`（照片不该反相） | 非白纸主题改用 `theme.withImages(ReaderImages.LineArt)`：线稿也跟着变浅，照片保持原色 |

实测（模拟器，`joss-10644`，正常排版的 PDF）：夜间 → 深色纸 + 浅色正文 + 链接保持蓝色，可读；
切回白纸 → 白纸黑字，标注高亮不受影响。

行距也接上了：`EpubSettings.lineHeightScale`，面板里 1.0 / 1.2 / 1.4 / 1.6 四档，写
`settings.json` 的 `readerLineHeight`。实测 1.4× 后行距明显变宽、仍在第 2 章。

教训：主题这类「看起来只是一个颜色」的东西，必须两种版式各看一眼 —— PDF 与 EPUB 的渲染路径不同，
一个参数在一边生效不代表另一边也对。

### 阅读器：主题与 EPUB 字号（2026-12-04）

桌面版有主题与排版设置，移动端一直只有白底 12pt。查了 KitePDF 源码后发现两个入口都在，只是没接：

| 能力 | 接法 |
| --- | --- |
| 页面主题 | `KiteDocViewColors(theme = ReaderTheme.Light/Sepia/Dark)`（内部写到 `state.viewerTheme`，PDF 与 EPUB 都吃） |
| EPUB 字号 | `EpubSettings.fontSize` + `EpubDocument.withSettings(...)`（重排但不重新解析），`DocumentEngine.open(…, typography)` 在打开时套用 |
| 设置 | `readerTheme`（白纸/护眼/夜间）与 `readerFontScale`（80–180%，步进 10%）写 `settings.json`，带同步戳 |

交互：⋮ →「显示…」底部面板——三个主题色块 + `A- / 120% / A+ / 默认`。改字号会重新排版并回到原位
（`ReaderAppState.reopen()`，位置来自 `reading.json`）。PDF 面板里明确写着「字号是页面的一部分，用放大/缩小」。

实测（模拟器，`summer` EPUB）：

| 步骤 | 结果 |
| --- | --- |
| 打开「显示…」 | ✅ 白纸 / 护眼 / 夜间三色块，字号 100% |
| 点 A+ 两次 | ✅ 110% → 120%，正文明显变大，仍停在第 2 章 |
| 点「夜间」 | ✅ 页面变深色、正文变浅色、插图反相，标注高亮仍可见 |
| 杀进程重开 | ✅ 仍是夜间 + 120%（`settings.json` 里 `readerTheme=dark`、`readerFontScale=1.2`） |

踩到的坑：`Color(0xFFFFFF)` 是**全透明**（64 位 ARGB 里 alpha 在高位），主题色块与页面底色一开始都没画出来。
颜色常量必须带 alpha（`0xFFFFFFFF`），并加了单测钉住「每个主题的页面色与视口色 alpha 都是 0xFF」。

**另一个坑（工具面）**：`adb install` 在存储不足时会失败，而 `| tail -1` 只看到「Performing Streamed Install」，
于是「改了代码但界面没变」查了好几轮；现在安装一律看 `Success/Failure` 并核对 `lastUpdateTime`。
模拟器 /data 只有 775 MB，清掉几个 Google 应用后才有空间。

还没做：护眼/夜间下 PDF 页面的反相（现在是页面色深、栅格内容保持原色）、行距与字体选择。

### 阅读器：缩放（2026-12-04）

桌面版早就有「适应宽度 / 适应页面 / 自定义缩放」，移动端一直没有 —— 对扫描版 PDF 和小字号排版来说这是硬伤。

- `KiteDocView` 的 `zoomSpec`（`KiteZoomSpec`：pinch / 双击 / 拖动 / 0.5–6× / 双击 2×）显式打开，双指缩放可用；
- ⋮ 菜单加「放大 / 缩小 / 重置缩放（当前 %）」，步进 ×1.25 / ×0.8，按 `state.zoomRange` 钳制；
- 缩放到非 100% 时标题栏副标题显示比例（`5 / 6 · 125%`）；

模拟器实测：点「放大」→ 页面明显变大、副标题出现 `· 125%`、菜单项变成「重置缩放（125%）」。

一个实现细节：`isZoomed` 在 100% 时也为 true（它表示「处于缩放视图模式」而不是「比例不等于 1」），
所以百分比要比较 `zoom` 本身，否则菜单一直显示「重置缩放（100%）」。

还没做：缩放比例的持久化（重开文档回到 100%）、EPUB 重排的字号与主题
（`KiteDocViewState.viewerTheme` 是 internal，只能走 `KiteDocView(document, theme, …)` 那条不带动画、
不接我们高亮/选区的重载，需要单独评估）。

### iOS：音频会话与锁屏控制，以及一个必须先解决的链接问题（2026-12-04）

**代码侧完成**（编译与 typecheck 通过）：

| 部分 | 做法 |
| --- | --- |
| 音频会话 | `AVAudioSession` 设 `.playback` + `.spokenAudio`（锁屏可继续、不被静音键掐断），`Info.plist` 加 `UIBackgroundModes: audio` |
| 锁屏信息 | `MPNowPlayingInfoCenter` 写入当前句（标题）+「朗读 x/y」（副标题）+ 播放速率 |
| 远程控制 | `MPRemoteCommandCenter` 的 play / pause / toggle / next / previous / stop 直接驱动 `ReadAloudController`，与手机上的按钮同一条路径 |
| 宿主 | `IosReadAloudController` 在 `MainViewController` 里创建，随屏幕存活；Xcode 工程补 `-framework MediaPlayer -framework AVFAudio`（`AgentReaderKit` 里确实有 `MPNowPlayingInfoCenter` / `AVAudioSession` 的未定义符号，不补会链接失败） |

**但发现一个更早存在的硬问题：iOS 应用在本机根本链接不起来。**

我写了个最小链接探针（`swiftc` + `AgentReaderKit` + 模拟器 SDK），报几十个未定义符号，例如
`_AVAssetExportPresetHEVC4320x2160`、`_xpc_session_set_peer_requirement`。这些来自
`liborg.jetbrains.kotlin.native.platform.AVFoundation-cache.a.o` —— 也就是 **Kotlin/Native
2.4.21 预编译平台库是按更新的 Xcode SDK 生成的**，而本机是 Xcode 16.4 / iOS 18.5 SDK，
SDK 里没有这些符号（三个 SDK 都查过，macOS 15.5 也没有）。

关键证据：把本轮 iOS 改动 `git stash` 掉、重新 `linkDebugFrameworkIosSimulatorArm64` 之后再跑同一个探针，
**报错完全相同**（同样 24 个 `AVAssetExportPreset*` 未定义）。所以这不是本轮引入的，
而是从 M2 起就存在：之前只验证到 `linkDebugFrameworkIosSimulatorArm64`——它产的是静态框架，
**静态框架不解析未定义符号**，所以「链接成功」从来不代表能装进 App。

可行的解法（按成本排序）：

1. **升级 Xcode** 到包含这些符号的版本（K/N 2.4.21 期望的那一代），最干净；
2. 降 Kotlin/Native 到与 Xcode 16.4 匹配的版本 —— 但 KitePDF 0.14.0 的 klib 是用 2.4.x 生成的，
   klib 向后不兼容，需要同时降 KitePDF（目前没有更低版本）；
3. `-Wl,-undefined,dynamic_lookup` 强行放行 —— 运行期才崩，且 App Store 审核有风险，不采用。

结论：iOS 的**代码**已经补齐到「与 Android 同等能力」，但**能跑起来**要等 Xcode/Kotlin 版本对齐。
这件事必须写进计划的风险项，而不是留到最后才发现。

### M4 续：后台播放与锁屏控制（2026-12-04）

朗读必须能锁屏继续、能从耳机线控，这是「能不能用」的分界线。

| 部分 | 做法 |
| --- | --- |
| 归属 | `ReadAloudHost` 挂在 `AgentReaderApplication` 上（应用级 scope），朗读不再随 Activity 生死；阅读页把自己的取文/翻页函数挂上去，离开时摘掉并停止 |
| 前台服务 | `ReadAloudService`（`foregroundServiceType="mediaPlayback"`）持通知，通知里是上一句 / 暂停 / 下一句 / 停止；状态一变就更新通知与 `MediaSessionCompat` 的 metadata + playbackState |
| 锁屏与线控 | `MediaSessionCompat` 的 `onPlay/onPause/onStop/onSkipToNext/onSkipToPrevious` 直接驱动 host 的控制器，所以耳机按键、蓝牙、锁屏都是同一条路径 |
| 通知按钮 | 走 `BroadcastReceiver` 而不是 service intent：服务可能被系统重建，广播总能找到持有控制器的 host |
| 权限 | `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_MEDIA_PLAYBACK`、`POST_NOTIFICATIONS`（API 33+ 在开始朗读时请求） |

实测（Android 模拟器，API 32）：

| 步骤 | 结果 |
| --- | --- |
| 开始朗读后按 Home | ✅ 通知出现：「为了把《巴…」/「朗读 2/63」+ ⏮ ⏸ ⏭ + Phone speaker，服务 `ReadAloudService` 在前台 |
| 后台等待 | ✅ 通知里的进度继续走（48/63、62/63），说明进程没被冻结、朗读没有中断 |
| 下拉通知点暂停 | ✅ 图标变 ▶，文字停在「朗读 62/63」 |
| 点播放再回到应用 | ✅ 已翻到第 4 页、朗读条「朗读中 2/9」并与当前句高亮一致 —— 后台期间自动翻页也在工作 |
| 应用内点「停止」 | ✅ 服务退出（dumpsys 无 ServiceRecord），通知消失 |

顺带修的一个真问题：`TtsChain.mode` 原本是构造参数，用户在设置里改引擎策略后要重启应用才生效；改成可变后，下一句就按新策略走（新增单测：仅在线→失败，切到仅本地后同一链立刻出声）。

限制：iOS 侧还没接音频会话与 `MPNowPlayingInfoCenter`；桌面没有系统级媒体控制，暂时只有托盘/窗口。

### M4 续：上/下一句（2026-12-04）

朗读条增加「上一句 / 下一句」，按句子步进而不是按秒 —— 「刚才那句没听清」是一下的事，
而且永远落在句子边界上。

两处语义是踩出来的：

1. **相对「屏幕上那句」而不是内部游标**：页面读完后内部游标已经越过最后一句，若按游标回退，
   第一次「上一句」会连退两句。
2. **暂停时步进保持暂停**：最初暂停后点「上一句」会立刻接着读，语速快时根本看不出退了一句
   （自动化里表现为「点了没反应」）。改成只有正在播放时才续播，与常见有声书播放器一致。

实测（模拟器，1.3×）：`朗读中 15/79` → 暂停 → 下一句 `16/79` → 上一句 `15/79` → 上一句 `14/79`，
全程保持 `已暂停`。

### M4 续：句子高亮与朗读设置（2026-12-04 上午）

| 主题 | 做法 | 验证 |
| --- | --- | --- |
| 句子高亮跟随 | 引擎新增 `quadsForText(location, start, end)`（`KiteStructuredText.quadsFor`，与 `doc.text()` 同一字符串，偏移天然对齐）；`ReadAloudStatus` 带上当前句的 `start/end`；阅读页把「已保存标注 + 当前朗读句」合成一份 `highlights`（橙色 `0x66FF9800`，id 固定 `tts-spoken`，从不落盘） | 模拟器：朗读时该句在页面上被橙色高亮，朗读条同步显示同一句；原有黄色标注高亮不受影响 |
| 语速与引擎策略设置 | `ReadAloudPreference` 读写 `settings.json` 的 `ttsRate`（0.5–2.5，越界钳制）与 `ttsEngineMode`（五档），带同步戳；设置页新增第三个 Tab「朗读」 | 模拟器：点 1.3× 与「仅本地」→ `settings.json` 出现 `{"ttsRate":"1.3","ttsEngineMode":"local-only"}` 且带戳；点 2.0× 时按钮横向滚动不再被压扁 |
| 空链提示 | 把「仅在线」当成端到端的错误路径来验：本机只有系统语音（local），在线链为空 | ✅ 朗读条显示「仅在线模式：当前没有可用的在线引擎。检查网络后重试，或把「引擎策略」改成自动。」，不会静默失败 |

测试：engine +2（`quadsForText` 的映射与越界裁剪）、ui +3（语速/策略的往返、钳制、打戳），合计 127 项全绿。

### M4 起步：朗读（2026-12-04 凌晨）

先做「纯逻辑 + 平台语音」这一层，不等 sherpa/ONNX 的产物问题解决：

| 部分 | 内容 |
| --- | --- |
| `:tts` 模块 | KMP（jvm/android/ios）。`Segment.kt` 移植桌面端的中英混排切句（偏移精确、引号跟随、小数点与 `Mr.` 等缩写不断句、超长句按次级标点再切、分页强制切点）；`Chain.kt` 移植五档引擎策略（auto 黏住上次成功的引擎、`*-only` 绝不跨类）与可操作的报错文案；`ReadAloudController` 逐句朗读 + 暂停/继续/停止 + 页末自动翻页 |
| 平台引擎 | Android `TextToSpeech`（系统语音，无需下载模型）、iOS `AVSpeechSynthesizer`、桌面 macOS `say` / Linux `spd-say`。三者都是「播放完成才算一句说完」，所以 UI 能精确显示当前句 |
| 阅读页 | ⋮ 菜单「朗读这一页 / 停止朗读」，底部朗读条显示 `朗读中 40/63` 与当前句，按钮为暂停 / 重头 / 停止；出错时朗读条留着并显示原因（否则看起来像按钮没反应） |

实测：

| 步骤 | 结果 |
| --- | --- |
| `:tts` 单测 | ✅ 22 项（Segment 11 + Chain 11），含代理对不被切开、分页切点、失败引擎降级、停止不触发降级 |
| 桌面 `--speak-check` | ✅ `segments: [伯克希尔…10.7%。, 这是一句…]` → `SPEAK-CHECK: Spoken in 4484 ms via system` |
| 桌面集成测试 | ✅ 3 项（真的调用 `say` 朗读一句、stop 结束朗读、空文本不启动进程） |
| 模拟器实测 | ✅ 第 1 页点「朗读这一页」→ 自动翻到第 3 页，朗读条 `朗读中 40/63` 并逐个显示正在读的句子；点「暂停」变 `已暂停 58/63`，按钮变「继续 / 重头 / 停止」 |
| iOS / 桌面宿主接线 | ✅ `IosSystemTtsEngine`、`CommandLineTtsEngine` 均编入并接线；iOS 只到编译通过（仍无运行时） |

踩到的坑：`say` 若继承父进程的 stdin，在没有终端的进程里会一直等（`--speak-check` 因此卡死两次）；
`ProcessBuilder.Redirect.DISCARD` 只用于输出，输入要 `Redirect.from(/dev/null)`。
另外 CLI 参数分支最初没插进 `main()`（锚点写错），表现为「命令没有效果、窗口照样弹出来」。

还没做：音量/语速设置持久化、句子高亮跟随、后台播放与锁屏控制、sherpa 本地模型。

### 原书传输流式化（2026-12-03 深夜）

上一轮把「原书上传静默失败」修成了「明确报告」，但传输本身还是整份 `ByteArray`，
150 MB 以上直接跳过。这轮把两端都改成流式：

| 层 | 改动 |
| --- | --- |
| `SyncBackend` | 新增 `getTo(path, sink)` / `putFrom(path, source, length)`；默认实现退化成原来的整块读写，`WebDavBackend` 覆盖为真流式（下载 64 KB 分块读 `ByteReadChannel`，上传用 `OutgoingContent.WriteChannelContent` 并声明 `Content-Length`——很多 WebDAV 服务端对 PUT 要求长度） |
| `Library` | 新增 `openOriginalSource` / `beginOriginalWrite` / `commitOriginalWrite` / `abortOriginalWrite`：写入先落 `original.{ext}.wip`，校验通过才 `atomicMove` |
| `BookTransfer` | 上传边读边发；下载边收边算 sha256，哈希不符或中断就丢弃工作副本，**绝不覆盖本地原件**；大小上限改为可选（默认不限） |

实测（本地 Python WebDAV，真实书库）：

| 步骤 | 结果 |
| --- | --- |
| 桌面 `--sync-once` 上传 4 本原书（最大 27 MB PDF） | ✅ 远端文件大小与本地一致，`shasum -a 256` 前 16 位 = `docId`（`ce5b60764f246928`） |
| 桌面 `--fetch ce5b6076`（新增命令，走的正是「点开云端书」那条路径） | ✅ `FETCH: ok (27627585 bytes)`，本地哈希一致，书库目录无 `.wip` 残留，`--self-check` 正常打开 910 页 |
| 模拟器删除本地原书后点开云端书 | ✅ 27 MB 流式下载完成，设备端 `sha256` = `ce5b60764f246928…`，打开在第 804 页且高亮复现 |
| 协议层单测（MockEngine） | ✅ `WebDavStreamingTest` 4 项：PUT 是 `WriteChannelContent` 且长度正确、GET 全部写入 sink、404 返回 false 不抛异常、可重试（重试时重新读源） |
| 大文件端到端单测 | ✅ `largeBookStreamsBothWays`：24 MB 往返、远端字节数一致、本地无工作副本残留 |

**仍然存在的限制**：打开文档时 KitePDF 的 API 是 `open(bytes)`，整份文件必须进内存
（查过 `PdfDocument.openFile`，内部就是 `File.readBytes()`，没有省内存）。所以新增
`maxHeapBytes()` + `DocumentEngine` 的守卫：超过可用堆一半的书直接抛
「这本书有 N MB，超过本机可用的阅读内存」，而不是 `OutOfMemoryError` 崩溃。
真正解决要等上游提供流式/内存映射的打开方式。

### 三端同步联调（2026-12-03）

用本地 WebDAV（`tools/dav-server.py`）+ 桌面宿主 `--sync-once` + 模拟器，把真实书库跑通：

| 步骤 | 结果 |
| --- | --- |
| 桌面 `--sync-once`（Electron 真实书库副本 4 本 + `syncBooks=1`） | ✅ `pushed=7 pulled=3`，4 本原书（26 MB PDF、5.0/4.3/3.9 MB EPUB）上传到 `books/` |
| 模拟器「开始同步」 | ✅ `推送 3 本 · 拉取 5 本 · 删除 0`；书架从 3 本变 7 本，新书带「云端」角标与桌面端的「第 804 页」进度 |
| 点开云端书（26 MB PDF） | ✅ 从远端下载 → sha256 前缀校验 → 打开在第 804 页，桌面端的高亮按 quads 复现 |
| 设置净化 | ✅ 远端 `settings/state.json` 不再包含 `syncPassword`/`aiApiKey`/`webSearchApiKey`/`syncDeviceId`/`syncEndpoint`/`syncUser`/`syncRoot`，本地全部保留 |

这一轮修出两个真 bug：

1. **设备身份上云**：`syncDeviceId` 存在 `settings.json` 里且被当成可同步键，两台设备会互换个身份，
   每次同步都报一条冲突。加入 `LOCAL_ONLY_KEYS`；实测同步后本地 id 不变、远端无该键。
2. **连接参数互相覆盖**：`syncEndpoint`/`syncUser`/`syncRoot` 原来会同步，桌面（`127.0.0.1`）与
   模拟器（`10.0.2.2`）互相改写，实测导致桌面把地址改成模拟器专用地址后直接 502。
   三项一并按「与本机绑定」处理；`syncBooks` 仍同步（那是偏好，不是连接信息）。

附带修正：`pulled` 计数原来把「首次同步推出的书」也算成拉取（`pushed=4` 却报 `pulled=7`），
改为「合并后本地内容确实变了才算拉取」；同步返回书架时刷新书单（原来要重启才看得到新书）。

### 全量回归与修整（2026-12-03，M3 收尾）

一轮模拟器回归（书架 → PDF/EPUB → 目录/搜索/标注/框选 → 对话/Markdown/导出/@ 提及 → 设置 → 云同步）后发现并修掉：

| 问题 | 性质 | 处理 |
| --- | --- | --- |
| 设置页是不可滚动的 `Column`，「云同步」以下的字段完全够不着 | 阻塞级 | 拆成 AI / 云同步两 Tab，各自 `verticalScroll`；实测可滚到「开始同步」 |
| 首次同步（`remote == null`）绕过 `SettingsSanitizer` | **安全 bug**：WebDAV 密码、AI Key、搜索 Key 原样写进 `settings/state.json` | 该分支也净化；实测远端 values 不再含三把钥匙，本地仍保留 |
| 设置改动不带同步戳 | 合并只能按「远端赢」 | `SettingsFile.writeValuesChanging()` 按变更打戳；AI 设置保存与同步配置改走它；引擎兜底给无戳键补戳。新增 3 项单测 |
| 阅读页 5 个文字按钮把标题压成 `j...`；对话页 6 个按钮同样 | 可用性 | 顶栏收敛为「对话 / 会话 + ⋮」，其余进溢出菜单 |
| 搜索面板不聚焦、键盘不弹、要手点输入框 | 可用性 | `FocusRequester` + `LocalSoftwareKeyboardController` + `imeAction=Search`，并显示「找到 N 处」 |
| 搜索结果只有匹配词，列表是一串 `climate` | 可用性 | 引擎按页重定位取前后 70 字上下文，同页多命中用游标错开 |
| 书架只有文字行，没有封面（桌面版有） | 一致性 | 自适应封面网格；`engine.cover()` 首次生成 `library/{docId}/cover.png` 后命中缓存；`⋮` 菜单（打开/删除，删除带确认） |
| 书架顺序随最近阅读变化 | 注意 | 自动化点按要按标题定位而不是固定坐标（本轮踩了两次） |

同时确认仍然正常的：PDF 翻页与进度恢复、目录（空标题用页首行兜底）、搜索跳转与命中高亮、
矩形框选（`type:"rect"` + 框内原文）、标注列表、EPUB 章节翻页与既有高亮还原、
对话流式 + `read_page` 工具、Markdown 渲染、SAF 导出 Markdown、`@` 提及上下文注入、会话重命名、云同步推送/原书上传。

仍只能真机验证：长按划词高亮（adb 合成手势触发不了 KitePDF 的长按选区）。

### 桌面宿主（M5 起步，2026-12-03）

`:ui` 增加 `jvm()` 目标，新增 `:app-desktop`（Compose for Desktop 1.13）。

| 步骤 | 结果 |
| --- | --- |
| `./gradlew :app-desktop:run` | ✅ 进程起来、窗口创建成功（窗口列表可见 `MainKt 1280×875`）、无异常；Skiko 需要可写的 `user.home`，沙盒机器用 `AGENTREADER_DEV_HOME` 重定向到工作区 |
| `--self-check` 对着 Electron 版真实书库（4 本） | ✅ 全部打开：910 页中文 PDF（77 条目录、封面 202 KB）、三本 EPUB（296/507/36 条目录、封面 79–387 KB）；印证 `sha256[:16]` 与 `doc.json` 契约在桌面端同样成立 |
| `--render` 离屏渲染书架 | ✅ 封面网格、标题、`PDF · 第 804 页` 进度、`⋮` 菜单均与移动端一致；用 `ImageComposeScene` 出图，绕开 macOS 屏幕录制权限 |
| `--render --doc 0` 离屏渲染阅读页 | ✅ 真实 910 页 PDF 第 804 页（含中文表格）、顶栏 `804 / 910`、库中原有高亮按 quads 复现 |
| 与 Electron 共存 | ✅ 数据目录同源（`~/Library/Application Support/AgentReader`），`doc.json`/`annotations.json` 双向可读；测试用 `AGENTREADER_DATA_DIR` 指到书库副本，未改动真实数据 |
| AWT 文件对话框（导入/导出） | 已接 `FileDialog`；窗口被系统挡住时无法截图确认交互，需人工点一次 |
| 阅读布局切换（单页 / 双页对开 / 连续滚动） | ✅ 桌面离屏渲染 + 模拟器均验证：切换后标注高亮、页码标签都正确。双页对开在竖屏手机上页面偏小，适合平板/桌面 |
| 布局偏好持久化 | ✅ 写 `settings.json` 的 `readerLayout`（带同步戳，跟设置一起同步）；离屏渲染读该键分别得到「连续」与「单页」两种画面，像素与显式指定时一致（sha256 相同）。`ReaderLayoutPreferenceTest` 4 项单测 |
| 菜单栏 / 快捷键 | 文件（导入 ⌘O、返回书架 ⌘W、退出 ⌘Q）、视图（目录 ⌘T、搜索 ⌘F、标注、三种布局 ⌘1/2/3）、帮助（关于）；阅读页另有 ←/→、PageUp/PageDown 翻页与 Esc 关层。**打包与真实按键未在自动化里点通**（无辅助功能权限），需人工确认 |
| 拖放导入 | 窗口装了 AWT `DropTarget`（`javaFileListFlavor`），拖入 PDF/EPUB 即导入；同上，需人工确认 |
| `packageDmg` / `packageMsi` | ⛔ 本机两个 JDK 都没有 `jpackage`（Android Studio JBR 不带、Corretto 11 太老），`checkRuntime` 直接失败。打包需要一个完整 JDK 17+（Temurin/Oracle），与签名（D5）一起留到发版前 |

已知未做：桌面菜单栏/快捷键、拖放导入、多窗口、jpackage 打包产物（`packageDmg` 等随 M5 收尾）。

### 桌面打包（2026-12-04）

阻塞点一直是「本机没有 `jpackage`」。这轮把它解决了，并且验证到**打包产物真的能跑**：

| 步骤 | 结果 |
| --- | --- |
| 下载 Temurin JDK 21（aarch64 macOS，191 MB）到工作区 `.jdk-download/`（已 gitignore） | ✅ 自带 `jpackage 21.0.13.1`、`jlink` |
| 让构建吃它：`-PjdkHome=/path/to/jdk`（或 `AGENTREADER_PACKAGING_JDK`），**不需要**换 Gradle 自己的 `JAVA_HOME` | ✅ `checkRuntime` 通过，`createDistributable` 产出 `AgentReader.app`（138 MB，自带 JRE） |
| `.app` 元数据 | ✅ `CFBundleIdentifier=com.agentreader.app`（与 Electron 一致）、ad-hoc 签名 + hardened runtime（`flags=adhoc,runtime`）、`CFBundleShortVersionString=1.0.0` |
| 在**打包产物内部**跑 `--self-check` | ✅ 打开真实书库 7 本、渲染封面、抽取正文，输出 `SELF-CHECK: ok` |
| 在**打包产物内部**跑 `--render` | ✅ 离屏渲染出书架 PNG（见截图），说明 Skiko/Compose 在这个 JRE 里也正常 |
| 新增 `zipApp` 任务（`ditto -c -k --sequesterRsrc --keepParent`） | ✅ 产出 `AgentReader-1.0.0-macos-arm64.zip`（73 MB）；解压后签名保留、`--self-check` 依然通过 |
| `packageDmg` | ⛔ **本环境不可用**：jpackage 需要 `hdiutil create`，而它在非登录会话/沙盒里直接返回「操作不被允许」（手工 `hdiutil create` 同样失败）。DMG 仍可在正常登录的终端里用同一条命令生成 |

两个具体的坑：

1. **macOS 的 bundle 版本必须以 ≥1 开头**：`packageVersion = "0.4.0"` 会被 jpackage 直接拒绝
   （「app-version 中的第一个数字不能为零」）。桌面包改用 `1.0.0`，产品线仍是 0.4，
   「关于」面板里把两者都写清楚。
2. **`java.io.tmpdir`**：jpackage 在 `/var/folders/...` 下建临时镜像，沙盒拒绝；
   把 `JAVA_TOOL_OPTIONS=-Djava.io.tmpdir=<workspace>` 传进去才走到 hdiutil 那一步。

下一步（发版前）：Windows 用 `packageMsi`（需要 WiX 3.x 在 PATH）、macOS 用正常终端跑 `packageDmg`、
再按 D5 补签名与公证。

### 在线朗读引擎 + 音频缓存（2026-12-04）

| 部分 | 做法 |
| --- | --- |
| 引擎 | `OpenAiTtsEngine`：`POST {baseUrl}/audio/speech`，一句一请求（首字延迟低），`response_format=wav` |
| 为什么是 WAV | 三端都能不装解码器直接放：Android `MediaPlayer`、iOS `AVAudioPlayer`、JVM `javax.sound.sampled`；不引入 mp3spi（LGPL）|
| 缓存 | `AudioCache`：内容寻址 `sha256(engine‖endpoint‖voice‖rate‖pitch‖format‖text)`，`{cache}/{前两位}/{hash}.wav`，按总大小 LRU 淘汰（默认 256 MB，约 40 小时语音）|
| 接线 | 三端都把「系统语音 + 在线语音」放进同一条 `TtsChain`；`auto` 先在线、失败回落本机；地址/模型/音色存 `settings.json`，Key 存钥匙串 |
| 设置 | 朗读 Tab 新增「在线语音」四个字段（地址 / 模型 / 音色 / Key）与保存按钮 |

实测（模拟器 + `tools/mock-llm.py` 新增的 `/v1/audio/speech`，返回真实 440 Hz WAV）：

| 步骤 | 结果 |
| --- | --- |
| 设置页填 `http://10.0.2.2:8081/v1` + `sk-mock` 保存 | ✅ 地址/模型/音色进 `settings.json`，Key 进 `files/secrets.bin`（密文） |
| 点「朗读这一页」 | ✅ 假服务端日志 `TTS speak voice=alloy chars=13 bytes=47818` 逐句打印；应用端正常播完并继续下一句 |
| 缓存 | ✅ `files/tts-cache/{xx}/{hash}.wav` 22 个文件 1.8 MB；同一句重复朗读不再发请求（23 次请求 / 22 个文件） |

单测：`AudioCacheTest` 5 项（key 稳定性、字节往返、未命中返回 null、LRU 淘汰最旧、清空）、
`OpenAiTtsEngineTest` 5 项（请求体与鉴权、缓存命中仍会播放、未配置、401 归类、空音频报错）。

### 对话面板「点了要等一下才弹出」（2026-12-08）

现象：手机上点阅读页底部的「对话」，页面先停一下，面板才弹出来；第二次之后就快了。

**先说错的那一版**：第一次只当成「面板内容组合太贵」，把会话数据挪到后台读、给面板加了加载态。
数据确实该挪（见下），但真机拉代码后问题照旧 —— 因为卡顿根本不在面板内容里。后在本机 Android
模拟器（Pixel 3a，API 32，单核 + swiftshader）上逐帧打点，才测出两笔真正的开销：

| 落点（临时 `println` 打点，tap = 0 ms） | 耗时 | 说明 |
| --- | --- | --- |
| `tap` → `sheet-composed` | **+54 ms** | Material3 `ModalBottomSheet` 在 Android 上是**另一个 window**：先建窗口，面板内容才开始组合 |
| `sheet-composed` → `sheet-first-draw` | **+138 ms**（合计 +192 ms） | 新窗口的首帧遍历 + 面板测量，之后才轮到 sheet 的 show 动画。用户看到的就是「一下之后突然弹出来」 |
| `doc.outline()` | **30 s 未返回** | 真凶。`ReaderPanelBody` 的实参里写着 `currentOutlineIndex(entries = doc.outline(), …)`，于是**任何**面板（包括从不用目录的对话）都会在点击那一帧同步构建整本目录：`flatten` 对每条 outline 条目 `kite.locate()`，标题为空的条目还要抽一页正文当标题。这本 296 章的 EPUB 有 296 次抽取 —— 模拟器上 30 秒都没算完，真机上就是几秒级假死，且只在"这一本书第一次打开面板"时最明显（之后 KitePDF 的页文本缓存热了） |

改法：

| 部分 | 改法 |
| --- | --- |
| 目录不再跟着任何面板一起算 | `ReaderPanelBody` 去掉 `currentOutlineIndex` 形参；新增 `TocPanel`：只在**目录**面板里、用 `Dispatchers.Default` 算，算完再画，期间显示转圈。三个调用点（手机 / 平板 / 桌面左栏）不再传 `doc.outline()` |
| `outline()` 按文档缓存 | `LoadedDocument.outline()` 结果存进 `outlineCache`，一本只算一次；注释写清楚"必须在后台调用" |
| 手机面板不再开新窗口 | `PhonePanel`：同一个窗口里画的 sheet（圆角 + scrim + 标题栏拖动 + 下滑关闭），首帧就可见；去掉 `ModalBottomSheet` / `rememberModalBottomSheetState` |
| 面板内容仍然分段到 | 保留 `PanelContentWhenReady`（手机对话栏第一帧只画加载态）和上一版的异步加载：数据在开书时后台预读，面板出现时通常已经好了 |

同一台模拟器、同一本书、改动前后：

| 指标 | 改前 | 改后 |
| --- | --- | --- |
| tap → 面板出现在屏幕上 | **+192 ms**（且这本 EPUB 因为 `outline()` 卡住，30 s 都没出现） | **+28 ms** |
| tap → 对话内容接上 | 同上，卡在 outline | +72 ms（数据已预读） |
| 目录面板 | 点击时整屏卡死，算完才画 | 立刻弹出 + 转圈，后台算完再列出来 |

![手机上的对话面板：tap 后 28 ms 就在屏幕上，内容是加载态](images/screenshot-chat-loading.png)

验证：模拟器实测（取自临时打点，见上表）；`./run.sh test` 五模块 **253 项全绿**；`:ui:compileAndroidMain`、
`:app-android:assembleDebug` 通过；桌面 `--device phone/tablet --panel chat` 渲染与 `--panel toc` 渲染正常
（目录高亮当前章）；真机确认方式：`cd kmp && ./run.sh android`，打开一本书点「对话」——面板应立即出现，
内容（或转圈）随后补上。

遗留（另开一项，不在本次范围）：这本 296 章的 EPUB 目录首次构建要几十秒，根源是 `outline()` 对每一条
无标题条目抽一次页文本。可以给 outline 做磁盘缓存，或对 EPUB 用章节锚点而不是页首行兜底。

### 系统返回：设置二级页不再直接退出应用（2026-12-08）

现象：Android 上进入 设置 → 显示 / 朗读 / AI 对话 / 云同步 / 本机书库 / 关于，按系统返回键**直接退出应用**；
同一页面在桌面和平板上点左上角「‹ 返回设置」是正常的。

真相：返回键只在 Android 宿主里处理，而且只测一件事——「有没有打开文档」。二级页的状态藏在
`SettingsScreen` 自己的 `remember` 里，宿主根本看不见；`state.opened` 为空时 `BackHandler(enabled = …)`
没有生效，系统就直接 finish 掉 Activity。也就是说，二级页在导航栈里从来不存在，返回键自然不认它。

改法：

| 部分 | 改法 |
| --- | --- |
| 二级页状态上提 | 新增 `AppNavigation`（`:ui` commonMain）：`tab` + `settingsPage` 两级，`back()` 一次退一层。`SettingsScreen` 改成受控（`page` / `onPageChange`），不再自己 `remember` 当前页 |
| 返回链集中到 commonMain | `AgentReaderApp` 里新增 `SystemBackHandler`：⌘K 面板 → 阅读器（面板/对话 → 文档）→ 设置二级页 → 回到书架 tab → 交还系统。`MainActivity` 里那条只认文档的 `BackHandler` 删掉 |
| 一条 `BackHandler` 走三端 | 显式依赖 `org.jetbrains.compose.ui:ui-backhandler`（`compose.ui` 只在 metadata 里引用它，平台 classpath 拿不到，必须自己声明）。Android 上它就是 `activity-compose` 的 `BackHandler`（走 `OnBackPressedDispatcher`，targetSdk 36 的预测性返回同样生效）；iOS 是边缘滑动；桌面是 Esc，而桌面窗口的 `onPreviewKeyEvent` 先截走 Esc，行为不变 |
| 顺手修掉的状态残留 | 以前「去设置」把初值写成 `"Ai"` 后不再复位，之后每次进设置都直接落到 AI 页；现在切 tab 会回到设置首页 |

验证：`ui/src/jvmTest/…/AppNavigationTest.kt` 7 项（二级页先关、再回书架 tab、书架 tab 才交还系统、重进 tab 回首页、
深链名解析大小写不敏感）；`./run.sh test` 五模块 260 项全绿；`:ui:compileAndroidMain`、`:app-android:assembleDebug`、
`:app-desktop:compileKotlin`、`:ui:compileKotlinIosSimulatorArm64` 均通过；桌面
`--device phone --tab settings --settings sync` 渲染确认二级页照旧（返回条 + 底部 tab 都在）。
真机确认方式：`cd kmp && ./run.sh android`，进 设置 → 云同步 按返回 → 回到设置列表；再按一次 → 回到书架；
再按一次才退出应用。

### 沉浸式状态栏：黑边与看不清的图标（2026-12-08）

现象：Android 上状态栏和底部手势条是**两条黑边**，切不到浅色界面的颜色里；换成 夜间 之后颜色对上了，
但图标颜色仍然只看系统深浅色，跟 App 自己的 白纸 / 护眼 / 夜间 无关。

真相是两件事叠在一起：

1. **背景没铺到状态栏底下。** 原来是
   `Surface(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars), color = …)`。
   Material3 的 `Surface` 是在**传入的 Modifier 之后**才画背景的，内边距又写在这个 Modifier 里，于是背景只铺到
   内边距以内，状态栏那一条没人画，露出窗口自己的 `windowBackground`。截图量到的就是 `(30,30,30)`。
2. **图标从来没人管。** 主题里没有 `windowLightStatusBar`，父主题又是暗色的 `Theme.Material`，图标永远是白的。
   窗口一旦被系统强制 edge-to-edge（targetSdk ≥ 35 在 Android 15+ 是强制的；这台手机是 Android 17 / API 37），
   白图标就压在 App 自己画的浅色背景上——换了 夜间 才看得见。

改法：

| 部分 | 改法 |
| --- | --- |
| 背景铺满整窗 | `Surface` 只留 `fillMaxSize()`，内边距挪进里面那层 `Box`：先把背景画满整窗，再让内容避开系统栏 |
| 主动 edge-to-edge | `MainActivity.onCreate` 调 `enableEdgeToEdge()`；Android 15+ 本来也强制，显式调用让 Android 10–14 表现一致，而不是继续显示一条着色栏。三键导航另把 `isNavigationBarContrastEnforced` 关掉，免得系统再压一层灰纱 |
| 图标跟着主题走 | 新增 `expect fun ArSystemBarStyle(dark: Boolean)`（`:ui` commonMain），由 `AgentReaderTheme` 按当前主题调用；Android actual 用 `WindowCompat.getInsetsController(...)` 在每次重组时把 `isAppearanceLightStatusBars` / `isAppearanceLightNavigationBars` 设成 `!dark`，所以 显示 → 夜间 一切换图标立即反色，不用重启。桌面与 iOS 是 no-op（那边没有这套栏） |
| 键盘一起收进内边距 | 根部改成 `WindowInsets.systemBars.union(WindowInsets.ime)`：edge-to-edge 之后 `adjustResize` 在 Android 11+ 不再缩窗口，不补这一步，聚焦的输入框会躲到键盘底下（iPad/桌面没有这个 inset，行为不变） |
| 启动窗口 | `styles.xml`：`windowBackground` 改成 `#F7F5F1`，状态栏 / 导航栏透明，`windowLightStatusBar` 与 `windowLightNavigationBar` 为 true，首帧不再闪深色 |

验证（本机 API 32 模拟器，同一份 debug APK，改前 / 改后）：

| 位置 | 改前 | 改后 |
| --- | --- | --- |
| 状态栏底色 | `(30,30,30)` 黑条 | `(247,245,241)`，与页面同色 |
| 底部手势条底色 | `(30,30,30)` 黑条 | `(247,245,241)` |
| 状态栏图标 | 白色 | 深色；切到 夜间 后随主题变白（第三张图） |
| 设置 → AI 对话 聚焦「接口地址」 | — | 整页缩到键盘之上，输入框与底部 tab 都在可见区 |

![改前：状态栏和底部是两条黑边](images/screenshot-status-before.png)
![改后：背景铺到状态栏与手势条，图标转深色](images/screenshot-status-after.png)
![夜间主题：图标随主题转白，不再是系统默认色](images/screenshot-status-night.png)

`./run.sh test` 五模块 260 项全绿；`:app-android:assembleDebug`、`:app-desktop:compileKotlin`、
`:ui:compileKotlinIosSimulatorArm64` 通过。真机（Android 17 / API 37）确认方式：`cd kmp && ./run.sh android`，
书架顶部与底部都应是纸色而不是黑边，设置 → 显示 → 夜间 后图标转白。

### 阅读器：EPUB 重排跟着窗口走（2026-12-09）

现象：Electron 版读 EPUB，正文随窗口宽窄换行；KMP 版不管窗口多大，断行都是同一套 ——
桌面 1440×900 上正文只占中间约 437 px，两侧大片留白；窗口拉到 1600×1200，同一页的字反而被放大到
1.67×，「缩放 100%」根本不是 1:1。也就是说：**断行不跟窗口走，字号却跟着窗口走**。

![改前：1440×900 上正文只占中间一条](images/epub-reflow/before-1440x900-fixed-400x640.png)

根因在依赖库的默认值上：`DocumentEngine.open()` 里 EPUB 走 `KiteDoc.open(bytes)`，用的是
`EpubSettings` 的默认 **400×640 pt** 纸张（`javap` 读合成构造器：400/640/12pt/36pt），
`KiteDocLayout.Paged(...)` 的 `fit` 又是默认 `KitePageFit.PAGE`（整页装进视口）—— 版式只想缩放，
排版尺寸在打开那一刻就定死了。查 KitePDF 0.14.0 的签名，重排的入口一直是有的：
`EpubSettings.pageWidth/pageHeight`、`EpubDocument.withPageSize()`、`KiteDoc.open(bytes, password, settings)`；
而且 `withSettings` 复用同一份 `ParsedEpub`、分页按章懒算（`pageCountIn` / `prepareChapter`，
缓存预算 48 MiB），位置与标注锚在字符上（`KiteBookmark.Flow` / `KiteTextRange`，`locate` 命中
`repaired=false`）。完整调研见 [`docs/research/epub-reflow-2026-12.md`](research/epub-reflow-2026-12.md)。

同一本书只改纸张尺寸，全书总页数（真书实测，字号与页边距不变）：

| 书 | 400×640（改前） | 390×760 | 790×854 | 820×1180 | 1440×800 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 三国志集解（80 章） | 2959 | 2524 | 1024 | 709 | 646 |
| 资治通鉴（296 章） | 5009 | 4256 | 2176 | 1540 | 1750 |
| 陈老师课程合集（37 章） | 184 | 156 | 110 | 82 | 110 |

改法：

| 部分 | 改法 |
| --- | --- |
| 引擎 | `EpubTypography` 增加 `pageWidth` / `pageHeight` / `margin`；`open()` 把它们作为 `EpubSettings` 一次性交给 `KiteDoc.open(bytes, password, settings)`，不再「先打开再 `withSettings`」（少排一遍全书）。未给的值显式填回 KitePDF 的默认值，只改字号的调用方不会顺手改掉纸张 |
| 阅读器状态 | `ReaderPageSize` + `state.pageSize`（本会话记住的阅读区）；`reflow(w, h, at)`：带实时书签重开、成功后 `close()` 旧文档（旧文档带着解析结果和 48 MiB 排版缓存，不关就会一路留到下次重排）。`openNow` / `reopen` 也套用已知尺寸与排版设置 —— 顺带修掉「第一次打开的书不吃字号/行距设置」 |
| 阅读区 | 阅读区 `onSizeChanged` 量尺寸，dp → pt（1:1，12 pt 的字就是 12 sp），双页对开取半宽；去抖 350 ms 再重排，拖动窗口不会每帧重排 |
| 位置 | 重排前取 `view.currentBookmark()`，重开后由 `takeRestoreBookmark()` 交给新的 view state；`reading.json` 只在其它打开路径（书架、改字号、重启）里用 |
| 重排后的接管 | 命令总线、进度保存、高亮、朗读这几处 effect 的 key 补上 `view` / `doc.kite`：重排会换掉文档和 view state，旧 key 会让它们继续操纵已关闭的对象 |
| 页边距 | 按页宽 5.5% 推导并夹在 18–72 pt：固定 36 pt 在手机上占近一成、在桌面上只占百分之几 |
| 朗读 | 重排前若正在朗读先停止。朗读按字符偏移记住「念到第几句」，重排会重写整页文字，偏移立刻失效 —— 与其让高亮漂移，不如停下让用户重按 |

![改后：1440×900 正文铺满阅读区（约 40 字一行，第 22/80 章）](images/epub-reflow/after-1440x900-reflowed.png)
![改后：390×844 手机（约 24 字一行，第 23/80 章），字号仍是 12 pt](images/epub-reflow/after-390x844-reflowed.png)

重排本身的代价（JVM，Mac）：`withPageSize` 之后首章立即可排（解析与 CSS 复用，0 ms；冷启动首次解析最差
179 ms），把 80 章全书排完才要 1.4 s —— 阅读器只需要视口内的那一两章。

验证：`./run.sh test` 五模块 **266 项全绿**（engine 27、ui 67、sync 67、ai 39、tts 66），新增
`EpubReflowTest`（页面尺寸改分页、文字区间跨重排、`scrolled` 一章一栏）与 `ReaderReflowTest`
（尺寸真的交到了 `EpubDocument.settings`、书签只交出一次、同尺寸不重排两次）共 6 项；
`:ui:compileKotlinIosSimulatorArm64`、`:app-android:assembleDebug`、桌面 `--render` 渲染通过。

连续滚动（同一次渲染，正文同样跟着窗口走）：

![改后：连续滚动模式，正文随宽度换行](images/epub-reflow/after-1440x900-continuous.png)

**顺带发现一个既有 bug（不是本次引入）**：EPUB 在「双页对开」下是空白页。用 `git stash` 把本次改动收起后、
同一本书、同一台机器再渲染一次仍然是空白（PDF 的双页对开正常），所以是 KitePDF 0.14.0
`KiteDocLayout.Spread` + 可重排文档的问题，与页宽无关。本次没有动它；`reflow` 里「双页取半宽」那一支
因此也还没被真机验证过。建议下一项就查这个（先看 `KiteDocViewState.items` 在 Spread 下有没有拿到页对象）。

遗留：

- 双页对开对 EPUB 是空白页（见上），先当「暂不可用」，不要因为在 PDF 上能用就以为 EPUB 也行。
- 出版社把宽度写死在 CSS 里的书不会跟着放宽 —— 三本样书（三国志集解 / 资治通鉴 / 陈老师课程合集）都正常，
  但要在更多书上再看；必要时 `usePublisherCss = false` 或用 reader 规则覆盖。
- 真机（Android ARM64 / iOS）的重排耗时还没实测，表里都是 JVM 数字；如果超 200 ms 就把去抖从 350 ms 拉到 500–600 ms。
- 连续滚动模式仍是分页纸堆叠。要走 `EpubSettings(scrolled = true)` 才能变成 epub.js 那种一条随宽度换行的长栏。
- 双页对开只做了「每页取半宽」，书脊间隙靠 viewer 自适应缩放，理论上每页会被缩 3–4%。

### 阅读器：手机/平板的标题栏与工具条会自己退场（2026-12-09）

重排上线后马上暴露的问题：页现在按整个阅读区排版，字一直顶到上下两端，而手机和平板的标题栏、
底部工具（进度条 + 五个按钮）是**浮在页面之上**的 —— 于是第一行和最后一行永远压在下面。改之前
看不出这个毛病，是因为 400×640 的纸本来就有 36 pt 页边距垫着，字离边缘还远。

![改前：标题栏压住前两行，底部工具压住最后几行](images/epub-reflow/after-390x844-chrome-visible.png)

改法：让这两条自己退场，而不是给页面留出永久的上边距。

- `ReaderScreen` 新增 `CHROME_IDLE_MS = 4000`：标题栏/工具条上来后停手 4 秒自动收起；点一下页面
  （原有的 tap 切换）或翻页都重新计时，正在用的时候不会抢走；面板、⋮ 菜单、矩形框选开着时不计时
  （它们要靠这两条关掉）。桌面端不参与 —— 那边的工具栏是真实占位的一行，不压在页面上
- 没有改成「把阅读区高度减掉两条栏再排版」：那样栏一收起来就要重排一次，点一下页面跳一次版，而且
  收起后的空白等于白白浪费 170 dp 屏高（手机上是两成屏幕）。收起就是全屏

![改后：栏退场，正文占满整屏，没有任何东西压在字上](images/epub-reflow/after-390x844-chrome-hidden.png)

验证：截图入口的渲染循环只有约 1 秒，够不到 4 秒的阈值，所以验证时把常量临时改成 400 ms 渲染了
一遍（390×844 手机：两条栏消失、正文铺满，即上面第二张图），改回 4000 ms 后再渲染，两条栏正常
出现（第一张图）—— 机制在真实组装里生效，常量只是取值问题。`./run.sh test` 五模块 266 项全绿；
桌面 `--device desktop` 渲染无变化。

### 阅读器：朗读条改成一条矮的，页面给它让出位置（2026-12-09）

上一条把标题栏和工具条改成自动收起之后，还有一条是**常驻**的：朗读迷你条。它不在 `barsVisible`
的控制里 —— 朗读期间一直贴在页面底部，而页现在按整个阅读区排版，最后两行就被它压着。

改法分两半：

- **条本身变矮**（[`ReadAloud.kt`](../../kmp/ui/src/commonMain/kotlin/com/agentreader/mobile/ui/ReadAloud.kt)）：
  固定 `ReadAloudBarHeight = 44.dp`（原来随两行文字 + 36 dp 按钮长到 ~56 dp），三颗按钮 32 dp，
  句子那行用 `bodySmall`，外边距 4 dp —— 合计 52 dp。固定高度是刻意的：下面的预留要能算准，
  一句话变长就把条撑高、再吃掉它本来要省出来的那行，就本末倒置了
- **页面让出这条**（[`ReaderScreen.kt`](../../kmp/ui/src/commonMain/kotlin/com/agentreader/mobile/ui/ReaderScreen.kt)）：
  手机/平板的页按 `阅读区 − 52 dp` 排版（`Modifier.padding(bottom = …)` 挂在 KiteDocView 上，
  `onSizeChanged` 在 padding 之后量，所以量到的就是页真正被画的那块），矩形框选的命中区同样内缩；
  条就落在这条预留带里，不再压字。是**预留**而不是「量了再改」：按一下播放就重排一次、而且重排会
  停朗读，等于点不响

![朗读条在预留带里：正文到它上面就结束](images/epub-reflow/after-390x844-read-aloud-bar.png)

桌面**不预留**：那边的纸张页边距（5.5% 宽 ≈ 43 pt）本来就比条高，而桌面窗口里纸张顶到窗口底边比
底部横一条背景色好看 —— 实测改前后渲染逐字节相同。手机/平板合起来只让出 6%（844 dp 里的 52 dp），
比「整条常驻压住两行」划算。

![手机：两条栏收起，正文铺满到预留带](images/epub-reflow/after-390x844-chrome-hidden.png)

验证：390×844 dp（780×1688 px @2x）渲染三张图 —— 栏收起时正文顶部贴边、底部停在预留带；模拟一个
朗读会话时条正好坐在预留带里、三颗按钮与句子都在 44 dp 内。`./run.sh test` 五模块 266 项全绿；
`:ui:compileKotlinIosSimulatorArm64`、`:app-android:assembleDebug` 通过。

### 阅读器：点一下页面就能把工具栏叫回来（2026-12-09）

两条栏改成自动收起之后，紧接着的问题是**叫不回来**：代码里明明有
`detectTapGestures(onTap = { barsVisible = !barsVisible })`，但真机上点了没反应。

根因是手势被消费掉了。那个 `pointerInput` 挂在 `KiteDocView` 的 modifier 链上（外层），而 KitePDF
自己的手势（选区、拖拽、翻页、长按）在里层先吃到事件并消费掉，外层的 `detectTapGestures` 拿到的
是「已经被消费的 down」，于是整段手势被它自己放弃。查 KitePDF 0.14.0 的 `KiteGesturesKt`，它本来
就有一个专门给这种场景的入口：

- `KiteDocView(onTap = …)` → `KiteGesturesKt.kiteStrayTaps(modifier, onTap)`：「这一下没落在链接 /
  高亮 / 表单上」的回调。`PagedLayout` 与 `SpreadLayout` 都接了；
- 但 **`ContinuousLayout` 只是把它收下、从不调用**（字节码里整个方法没有任何 `Function1.invoke`），
  所以连续滚动模式下这条路是不通的 —— 而连续滚动正好是手机上常用的模式。

**第一版是错的，而且错在贪心**：为了兼顾「库的 `onTap` 只在单页/双页生效」，把两条路都留着，
再用 250 ms 时间戳去重。结果真机上**点一下翻两次** —— 隐藏后立刻又显示。原因是 `onTap` 要等
KitePDF 自己的**双击缩放窗口**（约 300 ms）过了才回调，我的即时检测在抬手那一刻就翻了一次，两条
相隔 300 ms，250 ms 的去重窗口兜不住；把窗口放大到 800 ms 又会让「点一下藏、再点一下显示」这种
正常操作被吃掉。

所以只留一条：自己写的 `pointerInput`，`awaitFirstDown(requireUnconsumed = false, pass = Final)`
→ 盯住同一根手指，`位移不超过 touchSlop` 且 `按下到抬起 < 300 ms` 才算一次点击，抬手即翻。

- 为什么是 Final 阶段：那一阶段消费标记已经落定，但事件仍会送到链上的每个节点 —— 所以库内层先
  处理选区、链接、翻页都不影响我们旁观；我们也不消费任何事件，双指缩放、拖页、长按一律不受影响
  （多指时跟的那根手指必然位移，因此被排除）
- 为什么不再用 `onTap`：它慢（等双击）、而且 `ContinuousLayout` 里压根不被调用，本来就要被替代；
  两条都在时反而互相抵消
- `ChromeTapGate`（250 ms）保留，但用途变了：双击缩放会送来两次点击，只翻一次
- `rectMode`（矩形框选）和桌面端不参与 —— 桌面工具栏是真实占位的一行
- 代价：点链接 / 高亮也会顺带翻一次栏（库的 `onTap` 本来会避开这些）。取舍是「可靠且即时」优先

验证：`./run.sh test` 五模块 **269 项全绿**（新增 `ChromeTapGateTest` 3 项：一次点击只翻一次、
窗口过后可以再翻、时间戳为 0 也算正常时间）；`:ui:compileKotlinIosSimulatorArm64`、
`:app-android:assembleDebug` 通过；桌面 `--device phone` 渲染正常（新加的 `pointerInput` 在
attach 时就跑，渲染不报错）。

**这一条是本次唯一没有运行时验证的改动**：本机既没有连着的设备，`.android-sdk` 里也没有 emulator，
而 `ImageComposeScene` 不暴露 `sendPointerEvent`（只有 `ComposeScene` 接口有，它的工厂需要
`FrameRecomposer` + `PlatformContext`，等于要一个真窗口），合成不出一次点击。所以「点一下 → 栏回来」
只能等真机试：如果没有反应，先看是哪个版式（连续滚动的覆盖面最薄），再决定要不要把
`CHROME_TAP_MS` / 去重窗口调松。

## 7. 下一步（按计划）

1. iOS 运行验证：本机缺 iOS 18.5 平台运行时（`xcrun simctl list runtimes` 为空），`xcodebuild` 无法解析 destination；
   Kotlin 侧 framework 与 Swift 侧 typecheck 均已通过，缺的是设备/模拟器。
2. 桌面收尾（M5）：菜单栏与快捷键、拖放导入、`packageDmg`/`Msi` 产物、与 Electron 版的切换开关。
3. 真机验证：长按划词高亮、EPUB 重排后 `textRange` 稳定性（adb 合成手势触发不了 KitePDF 长按选区）。
4. 10 份真实文档的行为/性能基线（`docs/kmp-plan.md` §8.2）。
