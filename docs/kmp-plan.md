# KMP 全平台重写计划 v1.0（草案）

> 2026-12-02 | 状态：规划稿 | 关联：`docs/requirements.md`、`docs/tts-architecture.md`、`docs/sync-implementation-plan.md`、`docs/update.md`
>
> 目标：用 Kotlin 实现 macOS / Windows / Android / iOS 四个平台，并对齐当前 v0.4.0（Electron）的全部功能。

---

## 0. 摘要

- **结论**：可行，但这是一次「换掉运行时和 UI 框架」的重写，不是加一层壳。建议分 8 个里程碑、约 **32–46 人周**（单人 9–11 个月；两人并行 5–6 个月）。
- **技术路线**：Compose Multiplatform 统一四端 UI；KitePDF（Apache-2.0，纯 Kotlin）替代 pdf.js / epub.js 作为唯一文档引擎；okio + kotlinx.serialization 统一文件与数据格式；Ktor 统一网络；平台差异收敛到少量接口（文件选择、钥匙串、音频输出、OCR、本地 TTS、自动更新、菜单）。
- **数据策略**：不迁移书库。新应用直接使用 Electron 版的 `{userData}` 目录（macOS `~/Library/Application Support/AgentReader`，Windows `%APPDATA%\AgentReader`）与同一份 `library/{docId}/` 布局、同一份 WebDAV 远端协议；只有「密钥」「EPUB 标注锚点」「页内偏移」和几个 localStorage 偏好需要一次性处理（§6）。
- **发布策略**：先做移动端（Android → iOS），Electron 桌面端继续维护；共享层（AI / TTS / 同步）完成后，最后用 Compose 桌面端替换 Electron，并保留一个版本的灰度与回滚窗口。**签名与公证暂缓**（D5），桌面先出未签名安装包（与现状的 `identity: null` 一致）。
- **最大风险**：KitePDF 仍是 0.x、部分交互（双击选词、三击选段、矩形框选、EPUB CFI）需要我们自己补；Compose 桌面端的窗口/菜单/更新是全新链路。签名/公证按 D5 暂缓，先出未签名包。

---

## 1. 目标、范围与非目标

### 1.1 目标

1. 四个平台功能对齐 v0.4.0：书架、PDF/EPUB 阅读、标注、AI 对话、朗读、云同步、OCR、自动更新、设置、菜单快捷键。
2. 同一份书库与同一套同步协议在四个平台互通（含与过渡期 Electron 版互通）。
3. 一套业务代码、一套 UI 代码；平台代码只出现在「能力接口」的实现里。
4. 质量不回退：现有单测语义在 Kotlin 中 1:1 重建；阅读/标注/同步有端到端验收。

### 1.2 非目标（本计划明确不做）

- Linux、Web/WASM、浏览器扩展。
- 新增产品功能（例如新的 AI 能力、协作、云盘直连），只做对齐。
- 本地大模型推理、端内 embedding 检索（现有「全文检索」是关键词检索，不是向量 RAG，见 §2.2）。
- 移动端的系统级「打开方式」深度集成（首版只做导入 + 分享进入）。

### 1.3 「对齐」的定义

以 v0.4.0 的 **92 个 IPC 能力**（`packages/app/src/main/**` 的 `ipcMain.handle`）与渲染层交互为清单，逐项在四端可用；平台不可用的能力必须有明确降级或说明，不允许静默缺失。验收见 §8.3。

---

## 2. 现状盘点（v0.4.0）

### 2.1 架构

```
Electron 主进程 (packages/app/src/main, packages/ai, packages/agent)
  ├─ 图书馆 / 文档文本 / OCR 数据 / 标注 / 会话          library/*, doc-*.ts, conversations.ts
  ├─ AI 提供商与流式对话 / 工具 / 联网搜索 / 技能        ai.ts, chat.ts, chat-tools.ts, web-search.ts, skills*.ts
  ├─ 朗读（edge / sherpa / openai-compatible / mock）    tts/**
  ├─ WebDAV 云同步（合并 / 墓碑 / 冲突 / 原书）          sync/**
  └─ 更新（GitHub Releases + 下载 + 覆盖安装）           update/**
渲染进程 (packages/app/src/renderer, React 19)
  ├─ pdf.js canvas + textLayer、epub.js iframe
  ├─ 标注层、侧边栏（对话/搜索/标注/目录）、书架、设置、朗读条
  └─ localStorage 阅读位置与偏好、React useState（无路由库、zustand 实际未使用）
```

### 2.2 功能域清单

| 域 | 能力 | 位置（现状） |
| --- | --- | --- |
| 图书馆 | 导入（文件对话框）、去重（sha256 前 16 位）、`library/{id}/original.*`、元数据、封面（PDF 首页 / EPUB 封面）、删除、列表 | `main/library.ts`、`covers.ts`、`epub-cover.ts` |
| 阅读 | PDF 连续/分页、fit-width/fit-page/指针缩放、页内恢复；EPUB 单/双栏 + 连续（字号/主题无用户入口） | `renderer/components/PdfViewer.tsx`、`EpubViewer.tsx`、`reading.ts` |
| 标注 | 划词高亮（单色、per-line rects）、双击选词/三击选段、修饰键拖拽矩形、OCR 兜底、引用/删除、标注列表 | `AnnotationLayer.tsx`、`pdf-paragraph.ts`、`selection.ts` |
| 文本 | 页/章文本抽取与缓存、关键词检索（多词 AND + 片段）、目录 | `doc-text.ts`、`doc-search.ts`、`toc.ts` |
| OCR | tesseract.js（`chi_sim+eng`），整页/选区，写入 `ocr.json` | `renderer/ocr.ts`、`doc:ocr:*` |
| AI | OpenAI 兼容 + Anthropic Messages；流式、停止、重试；每文档多会话（`conversations.json` + `chats/*.jsonl`）；上下文（引用+当前页/章+工具懒取）；@ 提及；引用块；工具调用；联网搜索；技能；导出 MD/HTML/JSON | `ai.ts`、`chat.ts`、`chat-tools.ts`、`conversations.ts`、`web-search.ts`、`skills*.ts`、`export/**` |
| 朗读 | 四引擎、五档策略 + 熔断、切句、长文管线、内容寻址缓存（LRU 500MB）、模型下载管理、句子高亮跟随、自动翻页/翻章 | `tts/**`、`renderer/read-aloud.ts`、`readable.ts` |
| 同步 | WebDAV（含本地文件夹后端）、预设、字段级 HLC 合并、墓碑、冲突裁决、基线三方合并、按需原书、配额/错误分类 | `sync/**`（20+ 单测） |
| 更新 | GitHub Releases、平台/架构资产、SHA-256、macOS dmg 原位覆盖、Windows NSIS `/S` | `update/**` |
| 系统 | 菜单与快捷键、单实例、关于面板、窗口状态、更新检查 | `menu.ts`、`index.ts`、`identity.ts` |

**注意 1**：README 里的「全文 RAG」实际是关键词检索（`doc-search.ts`），没有向量库、没有 embedding。KMP 版照此实现即可，不要新引入向量索引。

**注意 2**：渲染层盘点发现 README/需求文档有几处「承诺大于实现」，对齐时以**实现**为准，不要顺手补成新功能：

| 文档说法 | 实现事实 |
| --- | --- |
| 多色高亮 | 只有一种黄 `#ffeb3b61`，`Annotation.color` 无 UI 入口 |
| EPUB 字号 / 主题调节 | 无。主题是硬编码注入（`Inter`、`line-height:1.7`、白底） |
| 深色/亮色模式 | 无。始终深色壳 + 白色纸张（`color-scheme: dark`，无 media query） |
| 上下文分级 L1/L2/L3 选择器 | 无级别参数；上下文 = 引用文本 + 当前页/章正文 + 工具懒取全文 |
| 引用溯源点击回跳 | 无 handler；引用块只能展开看文本 |
| 会话分支/回溯 | 只有 `parentId` 字段，无读回逻辑；编辑 = 截断其后内容 |
| 书架搜索框 | 无；搜索在左栏「搜索」视图（文档内 / 文档标题两种 scope） |
| 标注备注 / 按颜色筛选 | 无；`Annotation` 没有 note 字段 |

### 2.3 磁盘格式（新应用必须逐字节兼容）

```
{userData}/
  settings.json                扁平 string map；旧版 apiKey 经 safeStorage 加密（base64）
  auth.json                    {providerId: {type:"api_key", key:<safeStorage 密文>}}
  models.json                  AI 配置（JSONC：注释 + 尾逗号）
  custom-providers.json        设置页新增的 provider（不写进 models.json）
  model-overrides.json         逐模型上下文/token 覆盖
  models-cache.json            provider /models 探测结果
  model-metadata.json          models.dev 元数据缓存（14 天过期）
  library/{docId}/
    original.pdf|epub|...      原文件（只读）
    doc.json                   id/title/ext/hash/importedAt/numPages/lastPage/lastLocation/
                               positionUpdatedAt/positionDevice/unit/chapter/originalPath/fromSync
    annotations.json           [{id,page,type,rect{x,y,w,h},rects,text,color,cfi,updatedAt,deviceId}]
    conversations.json         [{id,title,createdAt,updatedAt}]
    chats/{convId}.jsonl       逐行消息；编辑 = 截断其后内容（无分支实现）
    reader-chapter.json        {chapter, at, dev}（EPUB）
    ocr.json                   { "页码": "文本" }
    cover.png                  封面缓存（2:3，400×600）
    skills.json                {enabled: [技能名]}
  skills/{name}/SKILL.md       技能（frontmatter 扁平 key: value）
  skills-trust.json            {authorized: [技能名]}
  bin/node                     技能执行用的 node shim（POSIX）
  tts-cache/{sha256}.{mp3|wav|opus|pcm} + {sha256}.json
  tts-models/{id}/             本地 TTS 模型（当前目录清单只有 melo-zh-en，167MB）
  updates/state.json           上次检查时间/跳过的版本
  logs/update.log
  sync/
    config.json secrets.json index.json tombstones.json conflicts.json
    settings-stamps.json queue.json base/ history/
```

远端（WebDAV）布局：`settings/state.json`、`state/{docId}.json`、`deleted/{docId}.json`、`books/{书名} [{docId}].{ext}`。
后端除 WebDAV 外还有 `local-folder`（同一接口的本地目录实现，测试/离线用）。

### 2.4 平台特定实现（现状）

- macOS：菜单/应用菜单、Dock 图标、dmg 覆盖安装、`identity: null`（ad-hoc 签名，未公证）。
- Windows：`AppUserModelID`、NSIS 安装器、`Ctrl` 快捷键、单实例。
- 关键原生依赖（打包进主进程）：`sherpa-onnx-node`、`ws`、`@napi-rs/canvas`、`tesseract.js`（渲染层 worker）、pdf.js worker。
- 渲染依赖：pdf.js、epub.js、react-markdown、rehype。

---

## 3. 目标架构

### 3.1 技术选型

| 决策 | 选择 | 备选与不选的理由 |
| --- | --- | --- |
| UI | **Compose Multiplatform 1.13.0（四端共用；Desktop JVM / Android / iOS 均为 Stable）** | 原生 UI（SwiftUI/Jetpack/WinUI）需要 3–4 套界面，且 KitePDF 的查看器只有 Compose 实现，原生路线等于重写文本选择/高亮；不可取 |
| 文档引擎 | **KitePDF 0.14.x** | 维持 Electron 只做移动端：与「Kotlin 统一所有平台」目标冲突，且 pdf.js 与 KitePDF 的文本层/坐标会长期分叉 |
| 桌面外壳 | **Compose Desktop + jpackage/jlink（macOS 只能 mac 打包、Windows 只能 win 打包，CI 两套 runner）** | 保留 Electron 壳 + JVM 引擎子进程：两套运行时、两套更新链路，长期成本更高（可作为过渡兜底，见 §10 R1） |
| 桌面更新 | **自研**（GitHub Releases + 下载 + 校验 + 替换 + 重启） | Compose 没有官方自动更新；Conveyor 是商业许可；MSIX 是 Windows 的另一条路（见 D14） |
| 文件选择 | **FileKit**（`filekit-dialogs-compose`） | Compose 至今没有官方 file picker；AWT `FileDialog` 只覆盖桌面，且 `content://` / security-scoped 都要另处理 |
| 文件/存储 | okio（沙盒文件）；SAF/`content://` 必须经 ContentResolver/FileKit | okio 不能直接打开 `content://`，iOS security-scoped 要先 startAccessing |
| 序列化 | kotlinx.serialization（`ignoreUnknownKeys`、`explicitNulls=false`） | 未知字段（桌面端新增的同步戳）必须保留，见 §6.3 |
| 网络 | Ktor 3.6.x；Android/桌面用 OkHttp/CIO，iOS 用 Darwin，但 **WebDAV 的 PROPFIND/MOVE 在 iOS 上用 CIO 兜底** | Darwin/WinHttp 对非标准方法更保守，需逐引擎实测 |
| 并发 | kotlinx.coroutines（结构化并发） | 取代 Node 事件循环与非结构化 promise |
| 本地检索 | 关键词匹配 + 页/章索引（照 `doc-search.ts`） | 不引入向量库；保持行为与 token 预算一致 |
| OCR | 平台 OCR：Android ML Kit（中文包）、Apple Vision、Windows **tess4j**（无 WinRT 的 JVM 绑定） | 统一 Tesseract 原生库是备选；WinRT COM 手写不划算，见 R7 |

### 3.2 模块图

```
kmp/  (Gradle root, JVM 21 toolchain, Kotlin 2.4.21)
  :data      设置（settings.json 兼容）、钥匙串抽象、设备 id、路径、日志
  :engine    KitePDF 门面、Library、标注/进度、文本/检索/目录、封面、OCR 接口
  :ai        提供商、流式、会话存储、上下文构建、工具、联网搜索、技能（提示词）、导出
  :tts       引擎契约、切句/管线/缓存/注册表/策略链、音频输出抽象、sherpa 绑定
  :sync      WebDAV 客户端、合并/墓碑/冲突/原书、状态机
  :ui        Compose 界面（书架/阅读/侧栏/设置/朗读条）、设计系统、平台服务接口
  :app-desktop  JVM main、窗口/菜单/文件对话框/更新/打包
  :app-android  Activity、SAF、前台服务（朗读）、分享进入
  :app-ios      SwiftUI 宿主、文档选择器、后台音频、分享进入
```

依赖方向：`data → engine → {ai, tts, sync} → ui → apps`，不允许反向依赖；`ui` 不直接碰 okio/Ktor。

### 3.3 KitePDF 提供什么、不提供什么

**直接可用**：PDF/EPUB/CBZ/SVG/XPS 解析与排版；`KiteDocView`（连续/分页/双页、缩放、选文、链接、主题、缩略图）；`state.highlights`（每条可带颜色、边注标记）、`state.searchHighlights`；`KiteSelectionMenu`（复制/高亮菜单）；`outline`、`bookmark`/`KiteLocation`；PDF 页面栅格化（AWT/Android Bitmap/Apple）；`hitTestDisplay`（矩形框选的坐标基础）。

**刻意不用**：`kitepdf-javascript`（会拉入 KiteJS = MPL-2.0，且现有应用不执行文档脚本）与 `kitepdf-media`（会拉入 FFmpeg = LGPL，且现有应用不播放 EPUB 音视频）。这样整条文档栈保持纯 Apache-2.0（见 §3.6）。

**需要我们自己补**（详见 §10）：

1. **桌面鼠标选词/选段**：KitePDF 只有长按拖选，且没有公开「程序化设置选区」的 API。
   - 双击选词在现状里是浏览器原生行为（应用只拦三击），KitePDF 没有对应能力 → Compose 侧要自己按「点击时间 + 位移 + 同一位置计数」复刻双击间隔，再取词。
   - 三击选段在现状里是**几何重建**（`pdf-paragraph.ts`：glyph → 行 → 视觉段（横向 gap 断栏）→ 段落（首行缩进/行距/上一行偏短）），不是 DOM 语义。这段纯算法应 1:1 移植成 Kotlin 并配单测，输入换成 KitePDF 的 `structuredText` spans；`e.detail` 的全系统双击间隔（`NSEvent.doubleClickInterval` / `GetDoubleClickTime`）需要平台侧提供。
2. **矩形框选**：用全屏覆盖层 + `hitTestDisplay` 转换两个角点，再画到 `pageOverlay`；需要与手势/翻页互斥（框选模式下禁用滚动）。框内文字提取用几何求交（AABB 与 span rect），CJK 按字形切分的 span 必须按 rect 相交而不是字符索引。
3. **EPUB 标注锚点**：KitePDF 无 CFI；用 `KiteTextRange`（章节 + 字符偏移 + 前后文）替代，需处理旧 CFI 数据（§6.4）。
4. **PDF 内嵌注释/表单的呈现**与 pdf.js 行为差异（现有应用只读不写，风险中等）。
5. 文本层与 pdf.js 的细小差异（换行、连字符、CJK 断行），影响「划词文本」与 AI 提示词，需基线对比。
6. **VS Code 式壳层**：标题栏 35px、标签栏、活动栏 48px、可拖左栏 180–460（默认 260）/右栏 280–560（默认 360）、状态栏、分隔条、iframe 式的事件隔离在 Compose 里要重新设计（现状细节见 §4.8）。
7. **Markdown 渲染**：对话消息用 `react-markdown + remark-gfm`（表格/代码/引用/链接），Compose 没有现成等价物，需选型或自研（见 D11）。
8. **长对话流式渲染**：现状每条消息整段重渲 Markdown，是卡顿源；Compose 侧要缓存历史消息的解析结果、只增量重排最后一条。

### 3.4 平台能力抽象（接口放 common，实现在 app 层）

| 能力 | 接口 | macOS / Windows | Android | iOS |
| --- | --- | --- | --- | --- |
| 文件选择/保存 | `FilePicker` | FileKit（AWT `FileDialog` 兜底） | FileKit → SAF `OpenDocument`/`CreateDocument` | FileKit → `UIDocumentPicker`（security-scoped） |
| 钥匙串 | `SecretStore` | Keychain / DPAPI（JNA）或 Credential Manager | Keystore + EncryptedSharedPreferences | Keychain |
| 音频输出 | `AudioSink` | Java Sound + `mp3spi`/JLayer 播 MP3，WAV 原生 | Media3 ExoPlayer（含前台服务） | `AVPlayer` + `.playback` 会话 |
| OCR | `OcrEngine` | Vision（mac）/ tess4j（win，带 chi_sim） | ML Kit `text-recognition-chinese` | Vision |
| 本地 TTS | `SherpaEngine` | sherpa-onnx `jvm` jar + `native-lib-{win-x64,win-arm64,osx-*}` jar | sherpa `sherpa-onnx.aar` | 自建 cinterop 包（官方 release 无 Kotlin 产物） |
| 更新 | `Updater` | 自研：dmg 挂载覆盖 / NSIS(/MSI) 静默安装 | Play 商店或 APK 自更新 | App Store |
| 菜单/快捷键 | `AppMenu` | 原生菜单栏（`MenuBar`） | — | — |
| 后台朗读 | `BackgroundAudio` | — | 前台服务 `mediaPlayback` + 媒体通知 | `UIBackgroundModes=audio` + `AVAudioSession` |
| 分享进入 | `IncomingFiles` | 文件关联（可选） | `ACTION_VIEW`/`SEND` | `onOpenURL` + `LSSupportsOpeningDocumentsInPlace` |

### 3.5 线程与内存

- 文档打开/排版/栅格化全部在 `Dispatchers.Default`（KitePDF 非线程安全的部分按文档串行）。
- UI 只做状态组装；`KiteDocViewState` 由 Compose 管理。
- 内存预算：桌面 ≤ 1.5 GB、移动 ≤ 400 MB（PDF 位图按 `maxBitmapLongSide` 限制 + LRU）；1000 页扫描件不得 OOM。
- 冷启动：桌面 ≤ 2 s、移动 ≤ 1.5 s（到书架可见）。

### 3.6 依赖与工具链事实（已核实，2026-12）

| 依赖 | 版本 | 用途 | 备注 |
| --- | --- | --- | --- |
| Kotlin | 2.4.21 | 编译器 | 与 KitePDF 0.14.0 的构建版本一致；klib 不保证向后读 |
| Compose Multiplatform | 1.13.0 | UI | Desktop JVM / Android / iOS 均 Stable；`kitepdf-compose-viewer` 声明依赖 **1.13.0-alpha02**，我们锁 1.13.0，需 M0 验证 ABI 兼容 |
| Gradle / AGP | 9.9.x / 9.5.1 | 构建 | `com.android.kotlin.multiplatform.library` + `com.android.application` |
| KitePDF | 0.14.0 | 文档引擎 | Apache-2.0；Java 11 字节码；Compose viewer Android minSdk 24、native renderer 29 |
| Ktor | 3.6.2 | HTTP/WS | 引擎：OkHttp（Android/JVM）、Darwin（iOS 普通请求）、CIO（WebDAV/自定义方法兜底） |
| okio | 3.18.2 | 文件 | 只用于沙盒文件；`content://` 走 ContentResolver |
| kotlinx-serialization | 1.13.0 | JSON | `ignoreUnknownKeys` + `explicitNulls=false` |
| kotlinx-coroutines | 1.11.0 | 并发 | — |
| xmlutil | 1.0.2 | WebDAV XML | `propstat` 异构建议手写事件解析 |
| FileKit | 0.17.1 | 文件选择/保存 | 覆盖 Android/iOS/桌面；`content://`、security-scoped 已封装 |
| Media3 (ExoPlayer) | 1.x（M0 定版） | Android 音频 | Apache-2.0 |
| JLayer + mp3spi | 1.0.1 / 1.9.5.5 | 桌面播 MP3 | LGPL-2.1，动态链接，需随包附许可 |
| sherpa-onnx | 2.0.3 | 本地 TTS | **无 Maven Central、无 KMP common API**；Android AAR（52MB）、JVM jar + 各 OS native-lib jar、iOS 需自建 cinterop |
| ML Kit | `text-recognition-chinese:16.0.1` | Android OCR | 离线；可用 unbundled 变体减小包体 |
| tess4j | 5.21.0 | Windows OCR | Apache-2.0；自带 tessdata（chi_sim，约几十 MB） |
| JDK | 21（构建/运行） | — | 打包下限 JDK 17；jpackage 内嵌运行时 |

**macOS 公证**（官方模板，**暂不启用**，签名时再补）：app 与 JVM runtime 两份 entitlements，至少 `com.apple.security.cs.allow-jit`、`allow-unsigned-executable-memory`、`disable-library-validation`（加载 Skiko/原生库）；App Store 分发另需 `app-sandbox`。

**刻意不引入**：`kitepdf-javascript`（KiteJS = MPL-2.0）、`kitepdf-media`/KitePlayer（FFmpeg = LGPL，且桌面音频在 Windows 上官方未验证）。整条文档与音频栈因此保持 Apache-2.0 + 少量 LGPL（mp3spi）。

---

## 4. 功能映射表

> 里程碑代号见 §7；「风险」见 §10。

### 4.1 图书馆与书架

| # | 功能 | 现状 | Kotlin 方案 | 风险 | 里程碑 |
| --- | --- | --- | --- | --- | --- |
| L1 | 导入 PDF/EPUB | Electron `dialog.showOpenDialog` | FileKit 选择器（桌面/移动统一）；导入即复制进 `library/{hash}/` | 低 | M1 |
| L2 | 去重/身份 | sha256 前 16 位 | `okio.ByteString.sha256().hex().take(16)`，同一算法 | 低 | M0 |
| L3 | 元数据 | `doc.json` | 读写同一 JSON；未知字段保留（`JsonObject` 合并写） | 中（字段漂移） | M0 |
| L4 | 封面 | PDF 首页渲染 / EPUB `cover-image` | KitePDF 栅格化 + `EpubDocument.resource(coverImagePath)`，缓存 `cover.png` | 低 | M1 |
| L5 | 书架卡片/排序/进度/删除 | React 组件 | Compose `LazyVerticalGrid`（桌面 `LazyVerticalGrid` 自适应列） | 低 | M1 |
| L6 | 云端书徽标 | `doc.json.cloud` + sync | 与同步层共用状态 | 中 | M6 |
| L7 | 导入后自动打开/标题推断 | `covers.ts`、标题缓存 | 沿用现有规则（首行文本→标题） | 低 | M1 |

### 4.2 阅读

| # | 功能 | 现状 | Kotlin 方案 | 风险 | 里程碑 |
| --- | --- | --- | --- | --- | --- |
| R1 | PDF 连续/分页 | pdf.js canvas + 自研虚拟滚动 | `KiteDocLayout.Continuous/Paged`（KitePDF 内建） | 低 | M1 |
| R2 | 缩放（fit/键盘/指针锚定） | 自研（键盘 ±0.15、`0`/`9` fit、Ctrl+滚轮指针锚定） | `KiteZoomSpec` + `state.setZoom(focal)`；fit 由容器尺寸算 scale，指针锚定用 `setZoom(zoom, focal)` | 中 | M1 |
| R3 | 精确恢复（页 + 页内偏移） | localStorage + `doc.json.lastPage` | `KiteScrollPosition(location, offsetPx)`，写 `reading.json` + `doc.json.lastPage` | 中 | M1 |
| R4 | 目录 | pdf.js outline / epub.js nav | `document.outline` → 侧栏；跳转用 `state.scrollTo(bookmark)` | 低 | M1 |
| R5 | EPUB 单/双栏 + 连续 | epub.js 分栏（分页模式可单/双栏，另有滚动模式） | `KiteDocLayout.Paged/Spread/Continuous` | 中 | M2 |
| R6 | EPUB 字号/主题 | **现状无用户入口**（硬编码 `Inter`、1.7 行高、白底） | 对齐阶段保持无入口；KitePDF 的 `withFontSize`/`KiteDocViewColors.theme` 只作为后续增强，不计入本计划 | 低 | 不做 |
| R7 | 文档内搜索 | 自研关键词检索 | 引擎 `search`：PDF 用 `KiteSearchHit` 全文档；EPUB 用 `chapter+offset`；UI 结果列表 + `searchHighlights` | 中 | M1 |
| R8 | 复制/引用/链接跳转 | textLayer + DOM Range | `state.selection` + `KiteSelectionMenu`；外链交 `LocalUriHandler` | 低 | M1 |
| R9 | 键盘翻页/缩放/全屏 | renderer 监听 | Compose `onPreviewKeyEvent` + 菜单；桌面自绘（移动无） | 低 | M5 |
| R10 | 视图偏好（全局，不分书） | localStorage：`pdfViewer.viewMode/zoomMode/scale`、`epub-spread-mode`、`epub-flow-mode` | 存进平台偏好文件（不进 settings.json、不同步），键名沿用 | 低 | M1 |
| R11 | 大文档性能 | pdf.js 虚拟化 + 位图回收 | KitePDF 位图 LRU + `maxBitmapLongSide`；需实测 1000 页 | 高 | M0/M1 |

### 4.3 标注

| # | 功能 | 现状 | Kotlin 方案 | 风险 | 里程碑 |
| --- | --- | --- | --- | --- | --- |
| A1 | 划词高亮（per-line） | 自研 textLayer 选区；**单色** `#ffeb3b61`（历史 `#ffeb3b88` 归一化） | `KiteDocViewState.selection` → `Annotation`（归一化 rect + display quads）→ `state.highlights`；颜色先只做一种 | 低 | M1 |
| A2 | 双击选词/三击选段（桌面） | 双击=浏览器原生选词；三击=几何段落重建（`pdf-paragraph.ts`） | **KitePDF 无程序化选区 API**：① 双击按系统双击间隔自算，取词的 span 区间；② 三击把 `pdf-paragraph.ts` 的行/视觉段/段落三级启发式移植到 KitePDF `structuredText`；③ 选区落地仍需自绘高亮或上游 PR（见 R3） | 高 | M5 |
| A3 | 矩形框选（修饰键拖拽） | 自研覆盖层 | 覆盖层捕获拖拽 + `hitTestDisplay` 两角点 → 归一化 rect；`pageOverlay` 画框 | 中 | M1 |
| A4 | 框选 OCR 兜底 | tesseract.js | 平台 OCR（§3.4）+ 截图给多模态 | 中 | M5 |
| A5 | 标注列表/删除/定位 | React 侧栏（无颜色选择、无备注字段） | Compose 面板，读写 `annotations.json`；当前页卡片高亮 | 低 | M1 |
| A6 | 引用标注提问 | 引用块 | 复用 §4.4 上下文构建 | 中 | M3 |
| A7 | 标注激活态/底部提示 | 自研 | Compose 覆盖层 | 低 | M1 |
| A8 | EPUB 锚点（CFI → 区间） | epub.js CFI | `KiteTextRange`（章节+字符偏移），旧 CFI 迁移见 §6.4 | 高 | M2 |
| A9 | 跨端标注互通 | 文件即协议 | 同一 `annotations.json`；移动端补 `chapter/pageInChapter/quads` 字段，桌面端忽略 | 中 | M1 |

### 4.4 AI

| # | 功能 | 现状 | Kotlin 方案 | 风险 | 里程碑 |
| --- | --- | --- | --- | --- | --- |
| I1 | 提供商（OpenAI 兼容 + Anthropic） | `packages/ai` 自研 | Ktor + kotlinx.serialization，SSE 解析、tool_calls、usage | 中 | M3 |
| I2 | 模型元数据/上下文窗口 | 内置表 + 逐模型覆盖 | 同一张表移植为 Kotlin 资源 | 低 | M3 |
| I3 | API Key | safeStorage | 平台钥匙串 + 一次性重输（§6.2） | 中 | M3 |
| I4 | 流式/停止/重试 | IPC 事件 | `Flow<ChatEvent>` + 取消协程 | 低 | M3 |
| I5 | 多会话/重命名/删除/编辑 | `conversations.json` + `chats/*.jsonl`；编辑 user 消息 = 截断其后全部内容并重生成 | 同一格式：追加写、`chat:edit` 截断语义；`parentId` 字段只是预留，不做分支 | 中 | M3 |
| I6 | 上下文构建（README 称 L1/L2/L3） | 无级别参数：引用文本（≤4000 字）+ 标注（≤2000 字）+ 当前页/章正文（800 字）+ 历史（工具结果 4000 字、总预算 20000 字）+ 工具懒取全文 | 与现状同构，不做「级别选择器」；上下文组装放进 `:ai` 纯函数并单测 | 中 | M3 |
| I7 | @ 提及（章/节/页/标注） | 选择器 | Compose 弹出层 + 引擎段落索引 | 中 | M3 |
| I8 | 引用块（发送前可编辑/移除） | 引用头 + 正文；**无回跳**原文 | 同构：引用头解析（`【引用文本 · P12】` 等）+ 消息内折叠展示 | 低 | M3 |
| I9 | 工具调用 | 8 个工具：`get_document_info`/`read_page`/`search_document`/`read_chapter`/`locate_text`/`web_search`/`read_skill`/`run_skill_script` | 同名、同参数、同 JSON Schema；前 5 个直连引擎，其余见 I10/I11 | 中 | M3 |
| I10 | 联网搜索 | `auto / exa-mcp / parallel-mcp / brave / tavily / exa / duckduckgo / native` 八种 | Ktor；MCP 走 JSON-RPC + SSE 解析；`auto` 的 FNV-1a 选择逻辑照抄 | 中 | M3 |
| I11 | 技能（提示词 / 脚本） | `skills*.ts`；脚本经 `/bin/sh` + python/node，权限弹窗 + 信任白名单 | 提示词技能四端；**脚本技能仅桌面**（移动无法内嵌 python/node，见 D3）；Windows 需重写 shim/进程组 | 高 | M3/M5 |
| I12 | 思考/工具折叠渲染 + Markdown | React + `react-markdown` + `remark-gfm` | 需选 KMP Markdown 渲染方案（D11）；提醒：现状流式时每条消息整段重渲，是卡顿源 | 中 | M3 |
| I13 | 导出 MD/HTML/JSON | Markdown（YAML frontmatter、`<details>` 折叠）、HTML（remark→rehype **强制 sanitize**）、JSON（原样 bundle） | 移植模板与选项；HTML 需自带 Markdown→HTML + 转义（无 JS 版 sanitize） | 中 | M3 |
| I14 | 会话滚动/自动跟随 | 贴底才跟随 + 「回到最新」按钮 + 48px 容差 | `LazyColumn` + `rememberLazyListState`，同容差 | 低 | M3 |
| I15 | models.json 编辑与校验 | 设置页文本编辑 + JSONC（去注释/尾逗号）+ 路径化错误列表；另有 custom-providers/model-overrides/`/models` 探测/models.dev 元数据 | Kotlin JSONC 预处理器 + 同 schema 校验；文本编辑器用 Compose 基础 TextField | 中 | M3 |

### 4.5 朗读

| # | 功能 | 现状 | Kotlin 方案 | 风险 | 里程碑 |
| --- | --- | --- | --- | --- | --- |
| T1 | Edge（在线免费，字边界） | `ws` + Sec-MS-GEC v2 | Ktor WebSocket + 移植 `edge-token.ts`；403 时钟校正 | 高 | M4 |
| T2 | sherpa 本地 | `sherpa-onnx-node`（npm 原生模块） | 官方 release 产物：Android AAR / JVM jar + 各 OS native-lib jar / iOS 自建 cinterop；expect/actual 封装，同一模型清单 | 高 | M4 |
| T3 | OpenAI 兼容 TTS | fetch | Ktor POST `/v1/audio/speech`，嗅探格式 | 低 | M4 |
| T4 | mock 静音 | — | 保留（测试用） | 低 | M4 |
| T5 | 五档策略 + 熔断 | 纯函数 | `chain.ts` 1:1 移植（含单测） | 低 | M4 |
| T6 | 切句/长文管线 | 纯函数 | `segment.ts`/`pipeline.ts` 移植（中英混排、代理对） | 中 | M4 |
| T7 | 内容寻址缓存 + LRU | 文件 | 同一 key 算法（engine/指纹/voice/rate/pitch/format/text），同一目录 | 低 | M4 |
| T8 | 播放器（句子队列、预取 2 句、上/下句、语速、断点） | React 状态机；语速是组件 state（不持久化），语速只对后续句子生效 | `ReadAloudController`（协程 + `AudioSink`），1:1 状态机；stop 后迟到的 `onended` 不得推进 | 中 | M4 |
| T9 | 高亮跟随/自动翻页 | CSS Custom Highlight + 翻页；PDF 翻页后等 textLayer 就绪；EPUB 跳下一章而非 `next()` | 句子区间 → `KiteTextRange` → `state.highlights`；PDF 等排版完成再取文本；EPUB 用章节跳转 | 中 | M4 |
| T10 | 音色列表/试听 | IPC | 引擎能力位 + 列表；试听绕过缓存 | 低 | M4 |
| T11 | 模型下载管理 | 目录清单当前只有 `melo-zh-en`（167MB）；下载→校验→系统 `tar -xjf`→校验 | Ktor + okio 流式写、大小/哈希校验、**内置 bzip2+tar 解包**（不依赖系统 tar，Windows 上是 bsdtar） | 中 | M4 |
| T12 | 后台播放 | — | Android 前台服务；iOS `AVAudioSession.playback` | 中 | M4 |

### 4.6 同步

| # | 功能 | 现状 | Kotlin 方案 | 风险 | 里程碑 |
| --- | --- | --- | --- | --- | --- |
| S1 | WebDAV 客户端 | 自研（node:http/https + XML） | Ktor + xmlutil；PROPFIND/MKCOL/PUT/MOVE/DELETE；流式上传 | 中 | M6 |
| S2 | 预设 | `presets.ts` | 同表移植（坚果云/InfiniCLOUD/Koofr/Nextcloud/Synology/自定义） | 低 | M6 |
| S3 | 合并算法 | HLC + 字段级 + 墓碑 + 基线 | 1:1 移植；**先移植 20+ 个 node:test 单测作为规约** | 中 | M6 |
| S4 | 冲突裁决 UI | React 面板 | Compose 列表 + 逐条保留/覆盖 | 中 | M6 |
| S5 | 按需原书 | 上传/下载 + 配额 + 下载护栏（同书 10 分钟 >3 次拒绝） | 同协议；进度回调；不做断点续传（与现状一致） | 中 | M6 |
| S6 | 状态机/错误分类/调度 | `engine.ts` | 协程状态机 + 平台后台调度（桌面定时，移动 WorkManager/BGTask） | 中 | M6 |
| S7 | TLS 自定义证书 | `trust-cert` 流程 | Ktor 各引擎的 TLS 配置（Darwin/OkHttp/CIO 三套） | 高 | M6 |
| S8 | 设置同步（排除本机 key） | `settings-port.ts` | 同 key 白/黑名单 | 低 | M6 |

### 4.7 系统与更新

| # | 功能 | 现状 | Kotlin 方案 | 风险 | 里程碑 |
| --- | --- | --- | --- | --- | --- |
| P1 | 菜单/快捷键 | `menu.ts` | Compose `MenuBar`（mac 原生菜单、win 窗口菜单）；键位表见 §5.3 | 中 | M5 |
| P2 | 单实例/文件关联 | Electron | 桌面：文件锁 + 端口/互斥；文件关联可选 | 中 | M5 |
| P3 | 更新 | 自研：检查/下载/校验/安装/跳过/预发布/自动下载偏好 | 桌面自研（GitHub Releases + SHA-256 + dmg 覆盖 / NSIS `/S`）；移动交商店 | 中 | M5 |
| P4 | 设置页 | 10 个分区（模型/自定义/联网/技能/对话/阅读/朗读/同步/更新/配置文件） | Compose 左导航 + 右滚动；逐项即存；`models.json` 文本编辑 + 语法错误列表 | 中 | M3/M5 |
| P5 | 关于/诊断/日志 | Electron | 自研关于面板；日志落 `{userData}/logs` | 低 | M5 |
| P6 | 权限提示（技能脚本） | 主进程对话框 | 桌面 Compose 对话框；移动不支持脚本技能 | 低 | M5 |
| P7 | 窗口状态/全屏/多显示器 | Electron | Compose WindowState + 自存 JSON | 低 | M5 |

### 4.8 壳层布局与主题（对齐现状）

| # | 现状 | 对齐要求 |
| --- | --- | --- |
| U1 | VS Code 式壳：自绘标题栏 35px、标签栏 35px、活动栏 48px、左栏 180–460（默认 260）、右栏 280–560（默认 360）、状态栏 | Compose 自绘，宽高与拖拽范围一致；mac 交通灯留白、win 用窗口按钮 |
| U2 | 深色壳 + 白色纸张（无亮色模式、无系统跟随） | 保持；`KiteDocViewColors` 只跟随纸面白/视口灰 |
| U3 | 活动栏 4 个视图（文档/搜索/标注/目录）+ 标注数角标（>99 显示 99+） | 同构 |
| U4 | 标签栏：多开文档、关闭后选左邻 | 同构；移动端不做标签栏 |
| U5 | 阅读工具栏：可换行的一行原语 + `⋯` 溢出菜单；朗读条直接替换工具栏内容（不是浮层） | 同构；窄屏（≤520dp）隐藏引擎名 |
| U6 | 空书架、空搜索、空标注、空目录各自的文案与主按钮 | 逐条抄文案 |
| U7 | 选区分层：气泡（高亮/引用/复制）+ 顶部标注操作条（引用/删除/✕） | 同构；移动端改为底部动作条 |
| U8 | 加载/错误态（PDF「正在加载」/「PDF 加载失败」；EPUB「排版中」/「EPUB 加载失败」） | 同构 |
| U9 | 动效：只有 EPUB 翻页动画尊重 `prefers-reduced-motion` | 同构（系统减弱动效开关） |

---

## 5. 平台能力矩阵

### 5.1 运行时下限

| 平台 | 目标 | 说明 |
| --- | --- | --- |
| macOS | 13+，arm64（x64 可选） | KitePDF 产物为 Java 11 字节码；应用运行时 JVM 21（jpackage 内嵌） |
| Windows | 10 1809+，x64 | 同上；未签名会被 SmartScreen 拦一次（D5 暂缓签名） |
| Android | 10（API 29）+，arm64-v8a | 29 是 `kitepdf-native-renderer` 的下限；若必须支持 24–28，改用 Skia 渲染器（体积↑） |
| iOS | 16+，arm64 | Compose MP 1.13 的下限以官方为准；iPad 支持分屏需额外布局适配（D9） |

### 5.2 逐项差异

| 能力 | macOS | Windows | Android | iOS |
| --- | --- | --- | --- | --- |
| 文件导入 | 原生对话框 | 原生对话框 | SAF | DocumentPicker + security-scoped |
| 监听"用其他应用打开" | 可选 | 可选 | `ACTION_VIEW`/`SEND` | `onOpenURL` + `LSSupportsOpeningDocumentsInPlace` |
| 钥匙串 | Keychain | DPAPI（JNA）或 Credential Manager | Keystore | Keychain |
| 本地 TTS 模型 | sherpa JVM 原生库 | sherpa JVM（win x64） | AAR | xcframework（注意包体，按需下载） |
| OCR | Vision | tess4j（chi_sim） | ML Kit（中文模型按需） | Vision |
| 朗读后台 | 不适用 | 不适用 | 前台服务 + 媒体会话 | `.playback` + 后台模式 |
| 更新 | dmg 挂载覆盖 + 重启 | 静默安装 + 重启（msi/exe） | Play 商店 / APK | App Store |
| 签名 | 暂不签名/公证（后续补） | 暂不签名（后续补） | keystore + Play 签名 | 描述文件 + TestFlight |
| 菜单 | 原生应用菜单 | 窗口菜单 | 无 | 无 |
| 键盘 | 全量快捷键 | 全量快捷键 | 外接键盘（可选） | 外接键盘（可选） |
| 文件系统 | 全盘（用户选择） | 全盘（用户选择） | 沙盒（应用目录 + SAF） | 沙盒 + 文档目录 |

### 5.3 快捷键（从 v0.4.0 逐条抄）

> 现状是两套语义并存：**有修饰键**的归窗口/壳层（Electron role 与菜单），**裸键**归阅读器。KMP 侧要明确"谁先处理 keydown"，否则 `⌘0`（页面缩放）和 `0`（PDF fit-width）会互相抢。

| 快捷键 | 动作 | 作用域 |
| --- | --- | --- |
| ⌘B / Ctrl+B | 左侧栏开关 | 全局 |
| ⌘J / Ctrl+J | AI 对话侧栏开关 | 全局 |
| ⌘, / Ctrl+, | 设置 | 全局 |
| ⌘O / Ctrl+O | 导入 PDF/EPUB | 全局 |
| ⌘N / Ctrl+N | 新建对话 | 全局 |
| ⇧⌘E / Ctrl+Shift+E | 导出对话 | 全局 |
| ⌘Z / ⇧⌘Z / ⌘X / ⌘C / ⌘V / ⌘A | 撤销/重做/剪切/复制/粘贴/全选 | 全局（系统 role） |
| ⌘0 / ⌘+ / ⌘- | 页面缩放（Electron role，不是阅读器缩放） | 全局 |
| ⌃⌘F（mac）/ F11（win） | 全屏 | 全局 |
| ← / → / ↑ / ↓ / PgUp / PgDn / Space / ⇧Space | PDF 分页：翻页；连续：滚动（↑↓ 84px，Space/PgUp 0.9 视口高） | PDF |
| Home / End | PDF：首页/末页（分页）或顶/底（连续） | PDF |
| `+`/`=` / `-` | PDF 缩放 ±0.15 | PDF |
| `0` / `9` | PDF fit-width / fit-page | PDF |
| Ctrl/⌘ + 滚轮 | PDF 指针锚定缩放 | PDF |
| Esc | PDF：关选区气泡 / 清标注激活态 / 清选区；框选中：取消本次框选；朗读中：停止 | PDF |
| → / ↓ / Space | EPUB 分页：下一页；滚动：0.9 屏 | EPUB |
| ← / ↑ | EPUB 分页：上一页；滚动：80px | EPUB |
| Home / End | EPUB 滚动：顶/底 | EPUB |
| Enter / Shift+Enter | 发送 / 换行（中文输入法组合中不发送） | 对话输入框 |
| Esc | 对话：流式中停止生成 | 对话 |
| @ | 打开提及选择器；↑↓ 移动、Enter/Tab 选中、Esc 逐级关闭 | 对话输入框 |
| ⌘/Ctrl+Enter | 保存编辑并重新生成 | 编辑用户消息 |
| ← / → | 分隔条聚焦时移 16px | 壳层 |

移动端：无键盘等价物，全部动作走工具栏/手势；外接键盘可选映射翻页与音量键。

---

## 6. 迁移与兼容

### 6.1 书库与文件：零迁移

新应用直接读写 `{userData}` 下的同一目录树。Electron 的 `userData` 名称是 `AgentReader`（`identity.ts` 显式设置），因此新应用沿用同名目录即可，**不需要复制或转换书库**。

风险：两版同时运行时并发写同一文件。措施：
- 新应用写 `{userData}/.lock`（`FileLock`），桌面 Electron 过渡期文档提示「同一时间只开一个版本」；
- 原子写（临时文件 + `atomicMove`），老版本读到的永远是完整 JSON。

### 6.2 设置与密钥

`settings.json` 是扁平 string map，12 个键（不存在别的设置项）：

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `ocrLang` | `chi_sim+eng` | Tesseract 语言串 |
| `agentMaxTurns` | `8`（clamp 1–20） | 工具回合上限 |
| `ttsEngineMode` | `auto` | 五档策略 |
| `ttsVoice:<engineId>` | 各引擎第一个 | 逐引擎音色 |
| `webSearchEnabled` | 关（无值回退 models.json） | 联网开关 |
| `webSearchBackend` | `auto` | 8 种后端 |
| `webSearchMaxResults` | `5`（clamp 1–10） | 条数 |
| `updateAutoCheck` / `updateIncludePrerelease` / `updateAutoDownload` | 开 / 关 / 关 | 更新偏好 |
| `skillsExecutionEnabled` | 关 | 脚本技能总开关 |
| `updateRepo` | `whitestarlau/AgentReader` | 无 UI |
| （历史）`baseUrl` / `model` / `apiKey` | — | 旧版单模型配置，启动时迁移进 `models.json`/`auth.json` |

密钥与模型配置在别的文件：`auth.json`（provider key，safeStorage）、`models.json`（JSONC）、`custom-providers.json`、`model-overrides.json`、`models-cache.json`、`model-metadata.json`。新应用全部读写同一位置、同一 schema；`auth.json` 的 safeStorage 密文无法解密 → **首次启动提示重输一次**，之后写平台钥匙串。

- 一次性迁移清单在设置页展示（"已从旧版接管 N 项设置"）。
- 技能目录（`skills/`）、信任白名单（`skills-trust.json`）、每书启用（`library/{id}/skills.json`）同样直接复用。

### 6.3 标注

- PDF：`{page, rect, rects, text, color}` 完全兼容，直接渲染。
- EPUB：旧行只有 `cfi`。迁移算法（一次性、幂等）：
  1. 解析 CFI 取 spine 序号（`/6/N` → `N/2-1`）；
  2. 在对应章节文本里按 `text` 前 20 字符做精确/模糊匹配，得到字符区间；
  3. 写入新字段 `chapter/pageInChapter/quads/charStart/charEnd`，保留 `cfi`；
  4. 匹配失败 → 标记 `anchorLost: true`，在"待重定位"列表里让用户手动重挂，不丢弃原文。
- 写回时**保留未知字段**（`updatedAt/deviceId` 等同步戳），实现方式：先读旧 `JsonObject`，再与新的序列化结果合并。

### 6.4 阅读进度与本地偏好

- PDF：`doc.json.lastPage`（1-based）直接读；页内 offset 从 `reading.json`（新）取，旧版只存在 localStorage，接受"恢复到页首"的一次性退化。
- EPUB：`reader-chapter.json.chapter` 直接读；新应用写回 `chapter` 与 `at/dev` 戳（保持同步语义）。
- 新应用每次保存进度同时更新 `doc.json.lastPage/chapter/unit/numPages/positionUpdatedAt/positionDevice`，让 Electron 书架仍然显示正确进度（过渡期双向可读）。
- **localStorage 里的偏好无法迁移**（Electron 的 Chromium profile 是 LevelDB，不做逆向解析）：PDF 视图模式/缩放模式/自定义缩放、EPUB 单双栏、EPUB 翻页/滚动、导出选项、每本书上次会话、书架排序。这些在新应用里回到默认值（continuous / fit-width / double / paged / 默认导出选项）。一次性提示中可以说明"这些偏好已重置"。

### 6.5 同步

- 远端目录结构、`state.json`、`deleted/`、基线文件名称全部不变；新客户端与旧客户端可同时同步同一账号（格式相同）。
- `sync/config.json` 的 `deviceId` 复用（否则同一账号会出现新设备、触发大量冲突）；`secrets.json` 中 WebDAV 密码需重输（同 §6.2）。
- `sync/index.json`、`tombstones.json`、`queue.json` 直接读取；未知字段保留。

### 6.6 朗读缓存与模型

- 缓存 key 算法 1:1 移植，目录同为 `{userData}/tts-cache`；旧缓存可命中（省一次合成）。
- 本地模型目录沿用 `{userData}/tts-models`（以现状 `models.ts` 为准），避免重复下载百 MB 文件。

### 6.7 双跑与切回

- 过渡期（M1–M5）：Electron 为默认发行版；KMP 版以「AgentReader Beta」独立 appId（`com.agentreader.app.beta`）发布，但**共享同一 `{userData}`**，这样每一步都在真实数据上验证。
- Beta 启动时写 `.kmp.lock`（`FileLock`）；README/首启提示「同一时间只开一个版本」。Electron 不认这个锁，所以并发写只能靠文档约束 + 原子写降低风险；CI 与互通测试用 `--data-dir <copy>` 跑副本。
- 切回：每个里程碑发布 Beta；Electron 版本保持可下载，至少保留两个 minor 周期。

### 6.8 从现状代码提炼的硬约束（不要"优化"掉）

1. **docId = `sha256(完整字节)[0:16]` 的 hex**：它同时是目录名、同步身份、下载完整性校验值。换算法 = 所有已同步数据作废。
2. **书库目录就是数据库**：9 种文件的文件名、字段名、JSONL 行式结构被同步层、导出层、AI 层直接读取，不是实现细节。
3. **同步合并的判定顺序是外部契约**（两侧相同 → 单侧偏离基线 → 无基线缺席≠删除 → 删改冲突保留 → 无基线取远端 → HLC 全序），必须逐条复刻；`(at, dev)` 戳、`at` 单设备严格递增、启动时 `max(lastAt, now)` 兜时钟回拨。
4. **TTS 缓存 key 的字段与顺序**（engineId / tag / voice / rate(2 位) / pitch(2 位) / format / text）决定命中率；`cacheTag()` 是换模型后让旧音频失效的唯一机制。
5. **标注"内容未变不发新戳"**：保存时按除 `updatedAt/deviceId` 外的字段比较，否则每次保存都会把所有标注刷成刚改，同步冲突面板爆炸。
6. **朗读的句子队列即同步信号**（不依赖引擎时间戳）；`stop` 之后迟到的 `onended` 不得推进；预取 2 句是掩盖网络延迟的关键。
7. **PDF 页内位置存比例而非像素**；`offset==0` 与 `>0` 的恢复语义不同；fit-page 时必须丢弃 offset。
8. **EPUB 阅读位置不用 CFI**（epub.js 双栏下 CFI 回显会早一页）；用 `href + offset`；新引擎对应"章节 + 字符偏移 + 页内滚动位置"。
9. **云端书打开的"本地优先"判定**必须由状态机保证只有一个"下载→打开"路径，不能保留"下载完成后再判断一次"的回路（现状曾因此无限重复下载）。
10. **`doc:read` 现状没有路径白名单**（`readFileSync(path)` 直接读）：新应用顺手收紧为"只允许 library 内路径"，并在回归里覆盖。

---

## 7. 里程碑与排期

> 估算单位：人周（1 人 = 1 周全职）。含自测与评审，不含长期压测与商店审核等待。

| 里程碑 | 内容 | 退出标准 | 估算 |
| --- | --- | --- | --- |
| **M0 基础与验证** | Gradle 多模块、CI（jvm/android/ios）、KitePDF 门面、Library/标注/进度兼容、迁移读取器；**四个硬验证**：① compileSdk/AGP/Compose 1.13 与 KitePDF 的 alpha 依赖能否共存 ② 10 份真实文档的渲染/性能基线 ③ 四端各跑通一个 sherpa 中文模型 ④ Windows/macOS 的 MP3 播放与中文 IME | JVM 单测绿；Android 真机能打开/翻页/搜索/高亮；四个验证各有结论与报告 | 3–4 |
| **M1 Android 阅读器** | 书架、壳层（活动栏/侧栏/状态栏）、PDF/EPUB 阅读、目录/搜索、标注（划词/矩形/列表）、恢复、导入、阅读设置 | 内部 APK：10 份文档全流程可用；标注文件与桌面互通 | 5–6 |
| **M2 iOS 阅读器** | 同一 UI 的 iOS 宿主、文档选择器、分享进入、iPad 基础布局 | TestFlight 内测；与 Android 行为一致（同一套 UI 测试） | 3–4 |
| **M3 AI 对话** | 提供商/流式/会话/上下文/@/引用/工具/联网/导出、Markdown 渲染、设置页（模型/自定义/联网/技能/对话/配置文件） | 与 v0.4.0 同一提示词下回答质量与工具调用等价；导出文件 diff 无实质差异 | 5–7 |
| **M4 朗读** | 四引擎（含 sherpa 产物自建）、策略/熔断、切句/缓存、播放器、跟随/翻页、模型管理、后台播放、设置页（朗读） | 中文长文连续朗读 30 分钟不中断；断网时本地引擎可用；缓存命中率与现状一致 | 5–7 |
| **M5 桌面端** | Compose 窗口/菜单/快捷键/文件对话框/拖放、更新、安装包（未签名）、设置页（同步/更新）、Windows IME 与音频 | 未签名安装包在干净机器上可安装/升级/回滚（附 Gatekeeper/SmartScreen 绕行说明）；与 Electron 版逐项对照通过（§8.3） | 6–8 |
| **M6 云同步** | WebDAV/本地后端、合并/墓碑/冲突、原书、调度、状态 UI | 20+ 移植单测全绿；与 Electron 版交替同步 10 轮无漂移；真实网盘（坚果云）通过 | 4–6 |
| **M7 切换与发布** | 迁移向导、双跑 soak、商店提交、文档、回滚方案 | 默认下载切到 KMP 版；7 天内无 P0/P1；旧版仍可回滚 | 3–4 |

**总计 32–46 人周**。并行建议：M0 完成后即可由第二人并行推进 M3/M4/M6（纯逻辑 + 网络，不依赖 UI 完成）；M5 依赖 M3/M4/M6 全部就绪才能对齐。

依赖关系：

```
M0 ── M1 ── M2
      │
      ├── M3 ──┐
      ├── M4 ──┼── M5 ── M7
      └── M6 ──┘
```

---

## 8. 测试与质量

### 8.1 单测移植（作为「行为规约」）

现有 `node --test` 套件（约 55 个文件、300+ 断言）按模块 1:1 移植为 `kotlin.test`：

| 模块 | 现有测试 | 移植优先级 |
| --- | --- | --- |
| 同步 | `sync/*.test.ts`（20+） | P0（合并/墓碑/冲突/时钟是纯函数，最适合先行） |
| 朗读 | `tts/*.test.ts`（切句/管线/缓存/策略链/令牌/WAV） | P0 |
| 导出 | `export/render.test.ts`、`chat-export.test.ts` | P1 |
| 阅读状态 | `read-aloud.test.ts`、`readable.test.ts`、`toc.test.ts`、`shelf-state.test.ts` | P1 |
| 更新 | `update/*.test.ts` | P2 |
| 封面/文本 | `epub-cover.test.ts`、`cover-image.test.ts` | P2 |

### 8.2 渲染基线

- 用 20 份固定文档（含中文/英文/CJK 混排、扫描件、表格、公式、双栏论文、EPUB 图文）在四端渲染同页，截图与 pdf.js/现有 Electron 版做像素/结构对比；差异需逐项记录（字体替换、图片解码、抗锯齿）。
- 文本层对比：同一页 `extractText` 与 pdf.js `getTextContent` 的差异率 < 2%（以字符与坐标双重统计）。
- 性能基线：打开 300MB/1000 页 PDF ≤ 3 s 到首页；翻页 ≤ 100 ms；连续滚动 ≥ 55 fps；内存上限见 §3.5。

### 8.3 端到端验收（「对齐」的判定）

1. **功能清单签收**：§4 每行的「现状能力」在四端逐项打勾；不可用项必须有 D 编号决策记录。
2. **数据互通**：手机新建 PDF 标注 → 桌面显示；桌面删除 → 手机同步（同一文件）。
3. **进度互通**：手机读到 P42 → 桌面书架显示 42；EPUB 章节同理。
4. **同步互通**：KMP 与 Electron 交替推送/拉取 10 轮，`index.json`/远端 state 无漂移；冲突面板可裁决。
5. **AI 等价**：同一文档、同一问题、同一模型，输出结构（引用/工具调用/导出）一致；token 用量差异 < 10%。
6. **朗读等价**：同一句文本，四端引擎选择、缓存命中、跟随与翻页行为一致。
7. **安装包**：干净机器安装/卸载、升级覆盖、回滚；从浏览器下载的副本被 Gatekeeper/SmartScreen 拦截时有明确绕行说明，应用内更新不被拦（签名/公证是后续独立任务，不在 M5 验收内）。

### 8.4 CI 与设备矩阵

- GitHub Actions：`jvmTest`（Linux/macOS/Windows 各跑一遍纯逻辑）、`assembleDebug`（Ubuntu + Android SDK）、iOS framework 编译 + 模拟器测试（macOS runner）、桌面打包 **macOS runner 出 dmg、Windows runner 出 msi/exe（jpackage 不支持交叉编译）**。
- 设备：macOS 13/14/15（arm64）、Windows 10/11 x64、Android 10/12/14（arm64 + 模拟器）、iOS 16/17/18（iPhone + iPad）。
- 崩溃/日志：桌面本地日志 + 可选 Sentry/自建上报（D10 决定）。

---

## 9. 发布与分发

| 平台 | 产物 | 签名 | 更新通道 |
| --- | --- | --- | --- |
| macOS | `.dmg` + `.app`（arm64；x64 可选） | **ad-hoc 签名（免费，arm64 必需）+ 不公证**；分发说明「系统设置 → 隐私与安全性 → 仍要打开」或 `xattr -dr com.apple.quarantine`；正式签名时再加 `allow-jit` 等 entitlements | 自研更新（GitHub Releases；替换后清 quarantine） |
| Windows | `.msi` / `.exe`（jpackage 需 WiX） | **暂不签名**；SmartScreen 首次拦截，说明「更多信息 → 仍要运行」；后续补 OV/EV | 自研更新（静默安装 + 重启）或 MSIX |
| Android | `.apk` / `.aab` | keystore，Play App Signing | Play 商店或应用内提示 |
| iOS | `.ipa` | 描述文件 + TestFlight/App Store | App Store |

发布流水线：打 tag → 三平台并行构建 → 产物校验（sha256）→ 生成 Release notes → 上传 GitHub Release / 商店。

> **为什么现在可以不要公证**：Gatekeeper 只对带 `com.apple.quarantine` 标记的文件生效；本地构建、以及应用自己用 HTTP 下载的更新包都不带该标记（只有浏览器/邮件等"隔离感知"程序会打），所以本机运行和自更新从来不会触发检查。arm64 只要求"至少有签名"（ad-hoc 即可），不要求公证。
> 代价是：**从浏览器下载的副本**首次打开会被拦。实测当前 Electron 产物 `out/mac-arm64/AgentReader.app` 没有 `_CodeSignature`，`spctl` 直接判 `code has no resources but signature indicates they must be present`，所以被 quarantine 时提示是"已损坏"而不是"无法验证开发者"，只能用 `xattr -dr` 清标记；macOS 15 起"右键 → 打开"对隔离应用也不再可靠。建议 KMP 版至少做**整包 ad-hoc 签名**（免"已损坏"），公证作为后续独立任务。

灰度：桌面先发 Beta 通道（独立 appId 与更新源），稳定后切默认；保留上一版本安装包 30 天。

---

## 10. 风险登记册

| 编号 | 风险 | 影响 | 概率 | 缓解 |
| --- | --- | --- | --- | --- |
| R1 | KitePDF 0.x，API 可能变；Compose 依赖是 alpha02 | 中 | 高 | 锁定 0.14.x + 门面层（`engine` 只暴露自有类型）；升级走独立 PR + 基线回归；必要时维护小 patch |
| R2 | 1000 页扫描件性能/内存不如 pdf.js 调优后的实现 | 高 | 中 | M0 就用真实大文件压测；位图上限、分块栅格、提前释放 |
| R3 | 双击选词/三击选段无公开 API | 中 | 高 | 移动首发不需要；桌面实现自研选区层，或向上游提 PR/打本地 patch |
| R4 | EPUB CFI 无法映射，旧标注可能失锚 | 中 | 高 | §6.3 迁移算法 + 「待重定位」列表；新锚点用 `KiteTextRange` |
| R5 | Edge TTS 鉴权/接口随时变，且非正式 API | 中 | 中 | 熔断 + 本地引擎兜底；移植时加时钟校正与 403 重试；保留开关 |
| R6 | sherpa-onnx 的 KMP 绑定/各平台原生库不齐 | 高 | 中 | M0 验证四端各跑通一个中文模型；不齐则平台侧 expect/actual 直连官方 SDK |
| R7 | Windows OCR 只能走 WinRT（JVM 互操作麻烦） | 中 | 中 | 备选：内置 Tesseract（tess4j）或调用系统 OCR 的 COM；先做多模态兜底 |
| R8 | Compose 桌面端菜单/拖放/IME/无障碍细节不如 Electron | 中 | 中 | M5 专项打磨 + 键盘导航测试；接受与原生仍有差距并记录 |
| R9 | 桌面端更新链路是全新的；未签名分发带来安装摩擦 | 高 | 中 | 先做「可安装可升级」的最小闭环（未签名，与现状一致）；签名/公证作为后续独立任务，不阻塞 M5 |
| R10 | 同步 TLS 自定义证书在三个 Ktor 引擎行为不同 | 中 | 中 | 抽象 `TlsPolicy`，按引擎提供实现；真实自签名服务器测试 |
| R11 | 双版本并发写同一书库 | 高 | 低 | 锁文件 + 原子写 + 文档约束；CI/互通测试用 `--data-dir` 副本 |
| R12 | 移动端「脚本技能」无法执行 python/node | 中 | 高 | D3：桌面保留，移动只做提示词技能并在 UI 说明 |
| R13 | iOS 审核对「下载模型」的判断 | 中 | 中 | 只下载权重数据、不下载可执行代码；模型走应用内下载；不上 KiteJS/FFmpeg |
| R14 | Compose MP 1.13 在 Android 29/旧 GPU 的兼容 | 中 | 低 | 设备矩阵覆盖；降级 `Vectorized` 渲染或位图模式 |
| R15 | Compose 的 Markdown 渲染没有官方等价物 | 中 | 高 | M0 评估 `mikepenz/multiplatform-markdown-renderer` 等；不足则自研（CommonMark 子集 + 表格/代码） |
| R16 | Windows 桌面音频（MP3）与中文 IME 是"能用不能用"的分水岭 | 高 | 中 | M0/M5 在真机验证 mp3spi 播放与 IME 组合输入；备选 WinRT MediaPlayer 或改用 PCM |
| R17 | `compileSdk` 要求（Compose 1.13 的 Android 侧有 37 的说法）与本机 SDK 版本 | 中 | 中 | M0 先跑通 `assembleDebug`，按报错升 `compileSdk`/AGP；必要时用 36 + 保守依赖 |
| R18 | sherpa-onnx 无 Maven Central、无 KMP API | 高 | 高 | 自建产物仓（AAR/jar 镜像）；iOS 用 cinterop 包 xcframework；M0 四端各跑通一个模型 |
| R19 | 后续若加 `kitepdf-javascript`/`media`，会引入 MPL-2.0 / LGPL | 中 | 中 | 本计划排除；若产品要求，单独做许可评估（KiteJS 文件级 copyleft、FFmpeg 重新链接义务） |
| R20 | 本地偏好（视图/缩放/单双栏/导出选项）无法从 localStorage 迁移 | 低 | 高 | 一次性重置并在迁移提示里说明 |
| R22 | Kotlin/Native 预编译平台库与 Xcode SDK 版本不匹配，iOS 应用链接失败（静态框架不解析未定义符号，此前误以为通过） | **高** | **高** | 升级 Xcode 到 K/N 期望的版本；或等匹配 Xcode 16.4 的 K/N（需同版本 KitePDF）。已验证非代码问题：stash 掉 iOS 改动后基线同样报错 |
| R21 | jpackage 产物在 Apple Silicon 上是否自带 ad-hoc 签名未验证 | 高 | 中 | M0 实测启动；不签就用 `codesign -s - --force --deep` 补 ad-hoc（免费，无需证书）；仍不做公证 |

---

## 11. 需要拍板的决定

> D5 已定（签名/公证暂缓）。其余各项按「建议」列执行；有异议的单独提出，未提出的视为默认采纳。

| 编号 | 问题 | 建议 |
| --- | --- | --- |
| D1 | 桌面端是否最终切换为 Compose（末位切换、过渡期保留 Electron）？ | 是；过渡期双轨，M5 后 Beta，M7 切默认 |
| D2 | 移动端首发版本是否带 AI 对话？ | 带（M3 与 M1/M2 并行），否则「阅读器」价值不足 |
| D3 | 脚本技能（`run_skill_script`）移动端是否保留？ | 移动端放弃，桌面保留；提示词技能四端都有 |
| D4 | 最低系统版本 | iOS 16 / Android 10(29) / macOS 13 / Windows 10 1809 |
| D5 | 桌面签名与公证 | **已定：暂缓**，先出未签名包（macOS ad-hoc/未签名，Windows 不签名）；后续单独补：macOS Developer ID（$99/年）+ 免费公证；Windows 优先 Azure Trusted Signing（约 $10/月，需企业资质与 3 年经营记录）或 OV 证书（约 $200–400/年，含硬件 token）；M5 的退出标准不依赖它 |
| D6 | 过渡期 EPUB 标注的跨端可见性 | 接受「移动端新建 EPUB 标注在 Electron 端暂不显示」，桌面切换后统一 |
| D7 | 是否支持 Linux | 不支持（本计划外） |
| D8 | 密钥迁移方式 | 重输一次（API key / WebDAV 密码），之后进钥匙串 |
| D9 | iPad 分屏/多窗口是否首发 | 首发只做单窗口 + 基础横屏；分屏放 M7 后 |
| D10 | 崩溃上报/遥测 | 默认关闭，用户可开启；自建或 Sentry |
| D11 | 对话 Markdown 渲染方案 | 先评估 KMP 第三方库（表格/代码/引用/链接要齐）；不接受降级为纯文本 |
| D12 | 是否引入 KitePDF 的 JS/媒体模块 | 不引入（许可 + 体积 + 现状无此功能）；未来单独评估 |
| D13 | 桌面音频通道 | Java Sound + mp3spi（MP3）/原生 WAV；不在桌面背 FFmpeg |
| D14 | 桌面更新形态 | GitHub Releases 自研更新；Windows 可选 MSIX 作为第二条通道 |
| D15 | JDK 与 compileSdk 基线 | 构建/运行 JDK 21，打包下限 17；compileSdk 按 M0 实测（36 或 37） |

---

## 12. 第一批任务（两周内）

1. **构建硬验证（P0）**：现有 `kmp/` 脚手架能否在 `compileSdk 36/37` + AGP 9.5.1 + Kotlin 2.4.21 + Compose 1.13.0 下同时消费 `kitepdf` / `kitepdf-compose-viewer`；记录报错与最终版本组合（产出 `docs/kmp-build-matrix.md`）。
2. **KitePDF 行为 spike（P0）**：JVM + Android 真机跑「打开→首页→翻页→文本→搜索→高亮→矩形框选坐标」；用 10 份真实文档记录耗时/内存/渲染差异，含失败样本。重点验：三击选段的 `structuredText` 能否支撑段落重建、`hitTestDisplay` 的坐标精度、EPUB 重排后的 `KiteTextRange` 稳定性。
3. **桌面端三大未知（P0）**：Windows/macOS 的 MP3 播放（Java Sound + mp3spi）、Windows 中文 IME 在 Compose TextField 里的组合输入、jpackage 产出的安装包能否启动并加载原生库（含 arm64 的 ad-hoc 签名）。
4. **sherpa 产物（P0）**：四端各跑通一个中文模型（Android AAR / JVM jar+native-lib / iOS cinterop），确定自建产物仓方案与模型下载目录。
5. **上游缺口清单**：双击/三击选词、程序化选区、矩形框选、CFI 映射、EPUB 重排后的标注稳定性；整理成 issue/PR 草案（KitePDF 仓库），能自己 patch 的先 patch。
6. **数据契约冻结**：`doc.json`/`annotations.json`/`conversations.json`/`chats/*.jsonl`/`settings.json`/`auth.json`/`models.json`/`sync/*` 写成 schema 文档 + 用真实 userData 副本做往返测试（读→改→写→Electron 仍可读）。
7. **单测移植第一波**：`sync/clock`、`sync/merge-settings`、`sync/merge-records`、`sync/tombstones`、`tts/segment`、`tts/chain`、`tts/keys` 先移植，建立 Kotlin 测试骨架。
8. **CI 骨架**：JVM 单测 + Android `assembleDebug` + iOS framework 编译 + mac/win 桌面打包四条流水线跑通（macOS 与 Windows runner 分开）。
9. **UI 骨架**：Compose 壳层（标题栏/活动栏/侧栏/状态栏）+ 书架 + 阅读页（`KiteDocView`）在 Android 与桌面同时跑起来，对比同一套 UI 的双端差异。
10. **模块与命名定稿**：`kmp/` 内模块名、包名、版本目录（当前脚手架 `engine` 只是雏形，按 §3.2 重排）。

---

## 附：与现有文档的关系

- 本计划取代 `docs/plan.md` / `docs/plan-v0.2.md` 中与平台相关的部分；功能需求以 `docs/requirements.md` 与 README 为准。
- 朗读细节见 `docs/tts-architecture.md`；同步细节见 `docs/sync-implementation-plan.md`；更新流程见 `docs/update.md`。
- 进度记录继续写 `docs/progress.md`，每个里程碑结束追加一节。

---

## 12.5 功能对照（2026-12-04 审计）

对照 §4 的功能映射表逐条核对「Kotlin 侧现状」。**✅ 已完成并验证 / 🟡 部分 / ⬜ 未做**。

| 分区 | 状态 | 说明 |
| --- | --- | --- |
| 图书馆 L1–L7 | ✅ | 导入/去重/`doc.json` 兼容/封面/书架/云端徽标/标题推断；另加搜索与四种排序 |
| 阅读 R1–R5、R7–R10 | ✅ | 连续+分页+双页、缩放（双指+按钮）、位置恢复、目录（含当前节高亮）、全文搜索、划词菜单、布局偏好。**R6（EPUB 字号/主题）计划里写「不做」，实际做了**（字号/字体/行距/三主题） |
| 标注 A1、A3、A5–A9 | ✅ | 划词高亮、矩形框选、列表/跳转/删除、引用到对话、EPUB `KiteTextRange` 锚点、跨端字段 |
| 标注 A2、A4 | ⬜ | 桌面双击/三击选词（KitePDF 无程序化选区 API）、框选 OCR 兜底 |
| AI I1、I2、I4–I10、I12–I14 | 🟡 | 流式/工具循环/会话/导出 Markdown+HTML+JSON/@ 提及/5 个文档工具 + `web_search`。缺：钥匙串存 Key（I3，现在是明文 `settings.json`）、技能（I11）、`models.json` 编辑（I15）、MCP 提供商与 Edge 朗读 |
| 朗读 T5、T6、T8、T9、T12 | 🟡 | 切句、五档策略、逐句控制器、句子高亮、Android 后台+锁屏。缺：在线引擎（T1 Edge / T3 OpenAI TTS）、音频缓存（T7）、音色与试听（T10）、模型下载（T11）；sherpa（T2）按用户决定不做 |
| 同步 S1、S3、S4（设置）、S5、S8 | 🟡 | WebDAV 客户端（流式+重试）、HLC 合并、墓碑、按需原书、设置净化。缺：预设列表（S2）、定时/后台调度（S6）、自签 TLS（S7）、文档级冲突解决 UI（S4 只剩列表） |
| 系统 P1、P4、P5 | 🟡 | 桌面菜单栏+快捷键、设置三 Tab、关于面板。缺：窗口状态、单实例、文件关联、自动更新、日志落盘 |
| 分发 | 🟡 | `.app` + 可分发 zip 已产出并在包内验证；DMG 需正常登录终端（`hdiutil` 受限）；签名/公证按 D5 暂缓 |
| OCR（需求 4.7 整块） | ⬜ | 扫描版 PDF 无文本层时目前只能框选引用（无 OCR 文本） |

**没有验证过的**（代码就绪但本机跑不了）：iOS 运行时（Q22/R22：K/N 平台库与 Xcode 16.4 SDK 不匹配，
应用链接失败）、真机长按划词、真实网盘（坚果云等）联调、Windows 打包。

## 13. 实施进度

| 日期 | 内容 |
| --- | --- |
| 2026-12-02 | **M0-1 完成**：`:engine` 在 JVM / Android / iOS（arm64 + simulator）编译通过，JVM 单测 11 项全绿；`docId`、标注/进度 JSON 兼容、封面/栅格已验证。 |
| 2026-12-02 | **M1 第一片**：`:ui`（Compose 1.13.0 + kitepdf-compose-viewer）与 `:app-android` 跑通，产出 47 MB debug APK；iOS framework 链接通过；确认 alpha02 依赖被 1.13.0 覆盖、`compileSdk 37.2` 为必填。 |
| 2026-12-02 | **Android 模拟器运行验证**：安装启动、打开真实 PDF、翻页、进度落盘、杀进程后恢复均通过，无崩溃。SAF 导入自动化、EPUB、标注仍未验。 |
| 2026-12-02 | **M1 第二片**：目录面板、全文搜索（命中跳转 + 高亮）、划词高亮（`KiteSelectionMenu` → 桌面兼容标注）、已有标注渲染。修复 PDF 搜索命中被标成「第 1 章」。长按选区只能真机验证。 |
| 2026-12-02 | **M1 第三片**：矩形框选（`hitTestDisplay` + 透明拖拽层，框内文字用 `textInRect` 引用）、标注列表面板（跳转/删除）。PDF 标注不再写 `chapter=0`。`annotations.json` 与桌面 schema 保持一致。 |
| 2026-12-02 | **M1 第四片**：EPUB 阅读（章节标签、翻章、目录、恢复）与标注（`textRange` 锚点 + 章节/quads 兜底）；引擎新增内存 EPUB 夹具测试。模拟器用 Standard Ebooks 真书验证。 |
| 2026-12-02 | **M1 第五片**：SAF 导入端到端（DocumentsUI 选文件）与 Open-with（`ACTION_VIEW`/`ACTION_SEND`，`content://` + 读授权）跑通；应用清单补了 VIEW/SEND 过滤器与 singleTop。 |
| 2026-12-02 | **M2 起步**：iOS 宿主（SwiftUI + `AgentReaderKit.framework`）、iOS 文档选择器（`UIDocumentPickerViewController`）、Xcode 工程与静态 framework 链接。Swift 接口 typecheck 通过；本机缺 iOS 平台运行时，未能启动模拟器。 |
| 2026-12-02 | **M6 起步**：`:sync` 移植桌面端的 HLC 时钟、设置 key 级合并、书库记录级合并（标注/会话/消息/位置/章节）、净化规则与墓碑判定；`DocPort` 完成 `doc.json/annotations/conversations/chats/reader-chapter` 与同步体的双向映射。24 项单测全绿。 |
| 2026-12-02 | **M6 WebDAV**：Ktor 客户端（预检 Basic、Depth:1、条件写、MOVE），手写 multistatus 解析（命名空间/实体/百分号解码），自条目过滤与 ETag 归一化，状态码分类。MockEngine 单测覆盖 PROPFIND/PUT/404/401/MKCOL 405。 |
| 2026-12-02 | **M6 同步引擎**：`SyncEngine` 完成设置与书库的 pull→merge→写回→push，含基线、etag 索引、墓碑传播与远端独有书的笔记拉取。双设备 + 共享内存后端的端到端测试覆盖：设置/标注传播、双端改同一条标注的冲突、删书传播、设置冲突。36 项单测全绿。 |
| 2026-12-02 | **M6 接入 Android**：设置页新增「云同步」（地址/账号/应用密码/目录），`SyncController` 保存配置并跑同步；`tools/dav-server.py` 起本地 WebDAV，模拟器实测 4 本书推送、二次同步幂等（推送 4 / 拉取 0）、删书后远端墓碑与 state 删除。debug 包放行明文 HTTP，release 不放行。 |
| 2026-12-02 | **M6 收尾**：原书按需上传/下载（`books/{书名} [{docId}].{ext}`，下载校验 sha256 前缀）、书架「云端原书」标记与点开自动下载、设置冲突面板（保留本机/保留远端，重发戳后重同步）。模拟器实测：书籍上传、删本地原书后从远端下载并在第 4 页打开。 |
| 2026-12-02 | **M3 起步**：`:ai` 内核——OpenAI 兼容与 Anthropic 流式（SSE、tool_calls、usage）、工具循环（最多 8 轮）、文档工具（info/read_page/read_chapter/search_document/locate_text）、会话 `conversations.json` + JSONL；阅读页聊天界面（流式、工具状态、会话切换/新建）。模拟器用假模型验证「提问 → 调用 read_page → 引用页文作答」。 |
| 2026-12-02 | **M3 续**：设置页新增 AI 分区（地址/模型/Key/协议，写回 settings.json）；聊天每次发送重新读取配置；选区菜单「引用到对话」把原文带进输入框。模拟器验证设置回填、保存、同一会话连续两轮对话。 |
| 2026-12-02 | **M3 续**：自写轻量 Markdown 渲染（标题/段落/列表/引用/代码块/行内代码/粗斜/链接）；对话导出 MD/HTML/JSON，Android 走 SAF `CreateDocument` 保存。模拟器验证渲染与导出文件内容。 |
| 2026-12-02 | **M3 续**：@ 提及（`@P页码` / `@C章号` / `@A标注id`，输入时出候选，发送时把对应正文注入本轮 system 上下文）；会话重命名/删除（后端已有，UI 菜单接入）。模拟器验证提及候选与上下文注入（假模型日志 `has_context=True`）；重命名 UI 未在模拟器里点通。 |
| 2026-12-03 | **M3 联网搜索**：`web_search` 工具与四种后端（DuckDuckGo 无 key、Tavily/Brave/Exa 需 key），结果包 `<untrusted_web_result>`；设置页新增开关/后端/Key。模拟器验证工具被调用与错误回传（本机模拟器无外网，真实搜索未验）。 |
| 2026-12-03 | **全量回归与修整**：修掉设置页不可滚动（云同步字段够不着）、首次同步绕过净化器导致密码/Key 上云、设置改动不带戳、阅读页与对话页顶栏拥挤、搜索面板不聚焦、搜索结果只有匹配词、书架无封面；`:ai` 的 JVM-only API 让 iOS framework 自 M3 起一直编译失败，已修并恢复 `linkDebugFrameworkIosSimulatorArm64`。engine 13 / sync 39 / ai 13 单测全绿。 |
| 2026-12-03 | **M5 起步（桌面宿主）**：`:ui` 加 `jvm()` 目标，新增 `:app-desktop`（Compose Desktop，AWT 文件对话框）；直接读 Electron 版 `{userData}` 书库，实测 4 本真实书籍（910 页中文 PDF + 3 本 EPUB）全部打开、封面与目录正常，离屏渲染（`ImageComposeScene`）出的书架与阅读页截图与移动端一致。附 `--self-check` / `--render` 两个无头验证入口。 |
| 2026-12-03 | **桌面可用化**：菜单栏（导入/目录/搜索/标注/三种布局/关层）、快捷键（⌘O ⌘T ⌘F ⌘1-3 ⌘W、←→/PageUp/PageDown、Esc）、拖入文件即导入、窗口标题跟随书名；阅读布局写入 `settings.json` 的 `readerLayout` 并参与同步（`:ui` 新增 4 项单测）。离屏渲染证明命令总线直通阅读器（目录面板、翻页 804→807、两种布局读偏好后像素与显式指定一致）。`packageDmg` 因本机无 `jpackage` 受阻，留待发版前配完整 JDK。 |
| 2026-12-03 | **iOS 补平能力**：导出接 `UIDocumentPickerViewController(forExportingURLs:)`；`Info.plist` 声明 PDF/EPUB 文档类型，`onOpenURL` 走 `handleIncomingFile`（security-scoped 读取 + 冷启动排队 `IosIncoming`）；布局偏好与桌面/Android 共用。Kotlin 编译与 Swift typecheck 通过，运行仍需 iOS 平台运行时。 |
| 2026-12-03 | **三端同步联调**：桌面 `--sync-once` 与模拟器经本地 WebDAV 互通——4 本真实书（含 26 MB PDF）上传后手机端拉取并点开即下载、恢复到第 804 页、高亮复现。修掉两处同步真 bug：`syncDeviceId` 上云导致设备互换身份；`syncEndpoint/user/root` 互相覆盖（实测把桌面地址改成模拟器专用地址后 502）。`pulled` 计数语义修正，同步后刷新书单。 |
| 2026-12-03 | **基础加固**：书库/设置/同步/会话全部改为原子写（`.wip` → rename），启动清扫残留；导入改为流式（先哈希再 copy→rename），Android SAF 大文件不再整份进内存；WebDAV 客户端加指数退避重试（4 次、尊重 `Retry-After`、4xx 不重试）；新增 `.github/workflows/kmp.yml`（JVM+桌面 / Android APK / iOS framework+Swift typecheck）。engine 19、sync 48、ai 13、ui 4 共 84 项单测全绿。 |
| 2026-12-03 | **原书传输流式化**：`SyncBackend` 增加 `getTo/putFrom`，`WebDavBackend` 用 64 KB 分块 + `WriteChannelContent`（带 Content-Length）实现真流式；`Library` 提供 `beginOriginalWrite/commitOriginalWrite`（`.wip` → rename）；下载边收边校验 sha256，失败即丢弃、不覆盖本地原件。实测 27 MB 原书两端上传下载哈希一致、设备端打开在第 804 页。另加 `maxHeapBytes()` 守卫：超过可用堆一半的书给出明确提示而不是 OOM 崩溃（KitePDF 只能 `open(bytes)`，这是上游限制）。 |
| 2026-12-04 | **M4 起步（朗读）**：新增 `:tts` 模块——切句（偏移精确、中英混排、分页切点）、五档引擎策略链、逐句朗读控制器（暂停/继续/停止、页末自动翻页）；平台引擎用系统语音：Android `TextToSpeech`、iOS `AVSpeechSynthesizer`、桌面 `say`/`spd-say`。阅读页 ⋮ 菜单加「朗读这一页」，底部朗读条显示当前句与进度。实测 Android 模拟器自动翻页朗读、暂停恢复；桌面 `--speak-check` 4.5 s 朗读完成。单测 22 + 集成 3。 |
| 2026-12-04 | **M4 续**：句子高亮跟随朗读（引擎 `quadsForText` 与 `doc.text()` 共用同一字符串，偏移天然对齐；朗读句以橙色临时高亮渲染，不落盘）；设置页新增「朗读」Tab，语速 0.5–2.5×（七档快捷键）与五档引擎策略写入 `settings.json` 并参与同步。模拟器实测：高亮逐句移动、1.3× 与「仅本地」生效并落盘、「仅在线」给出可操作报错。 |
| 2026-12-04 | **M4 续**：朗读条加「上一句/下一句」，按句步进；语义修正两处——相对屏幕上那句回退（避免读完后退两句）、暂停时步进保持暂停。模拟器 15→16→15→14 全程 paused。单测 +5（逐句顺序、偏移、边界钳制、暂停步进、空页报错）。 |
| 2026-12-04 | **M4 续（后台播放）**：朗读改由应用级 `ReadAloudHost` 持有（不随 Activity 生死），Android 增加前台服务 + 通知（上一句/暂停/下一句/停止）+ `MediaSessionCompat`（锁屏、耳机线控同一路径）；通知按钮走广播以容忍服务重建。实测：按 Home 后朗读继续、通知进度推进、通知里暂停/播放生效、返回应用时页面已自动翻到第 4 页且朗读条一致、停止后服务与通知一起消失。另修 `TtsChain.mode` 需重启才生效的问题。 |
| 2026-12-04 | **M4 续（iOS）**：补 `AVAudioSession`（`.playback`+`.spokenAudio`）、`UIBackgroundModes: audio`、`MPNowPlayingInfoCenter` 与 `MPRemoteCommandCenter`（锁屏/耳机控制同一路径），Xcode 工程补 MediaPlayer/AVFAudio 链接。**同时查明一个从 M2 起就存在的阻塞**：Kotlin/Native 2.4.21 的平台库按更新的 Xcode SDK 生成，本机 Xcode 16.4 的 SDK 缺 `AVAssetExportPresetHEVC4320x2160` 等符号，iOS **应用**链接失败（用 stash 掉本轮改动后的基线复现，故非本轮引入）；静态框架不解析未定义符号，所以此前「framework 链接通过」是假象。解法：升级 Xcode，或等与 Xcode 16.4 匹配的 K/N（需同时换 KitePDF）。 |
| 2026-12-04 | **阅读器缩放**：打开 `KiteZoomSpec`（双指/双击/拖动，0.5–6×），⋮ 菜单加放大/缩小/重置（带当前百分比），副标题显示比例。模拟器实测 125% 生效。缩放比例暂不持久化；EPUB 字号/主题受限于 `KiteDocViewState.viewerTheme` 为 internal，待评估。 |
| 2026-12-04 | **阅读器主题与 EPUB 字号**：接入 `KiteDocViewColors.theme`（白纸/护眼/夜间）与 `EpubSettings.fontSize`（`DocumentEngine.open(…, typography)` + `EpubDocument.withSettings` 重排）；⋮「显示…」面板提供三主题与 `A-/A+`（80–180%），写入 `settings.json` 并同步；改字号后按 `reading.json` 位置重开。模拟器实测夜间+120% 生效且重启后保持。修 `Color(0xFFFFFF)` 全透明的坑（颜色常量必须带 alpha）。ui 新增 7 项单测，合计 140 项。 |
| 2026-12-04 | **阅读器主题补齐 PDF + 行距**：主题改为 PDF/EPUB 都传（此前 PDF 传 null，夜间成了「深底黑字」），非白纸主题用 `withImages(LineArt)` 让扫描件/文字图片也变浅；新增行距 1.0/1.2/1.4/1.6（`EpubSettings.lineHeightScale`，存 `readerLineHeight`）。模拟器实测 PDF 夜间可读、行距 1.4× 生效。ui 单测 +2，合计 142 项。 |
| 2026-12-04 | **书架搜索与排序**：顶栏搜索（按显示标题 + 原始文件名双匹配、空态提示）与四档排序（最近阅读/书名/导入时间/文件大小，`shelfSort` 落盘并同步）；「最近阅读」改为 `max(阅读时间, 导入时间)`，刚导入的书不会沉底。纯函数 `ShelfList` + 8 项单测，合计 150 项。 |
| 2026-12-04 | **字体选择与目录定位**：接入 `EpubSettings.fontFamily`（原书/衬线/无衬线/等宽，`readerFontFamily` 落盘）；目录改用 `currentOutlineIndex` 计算「所在小节」，打开时滚到该处并用主色标出。模拟器实测字体切换与目录高亮。单测 +5，合计 155 项。 |
| 2026-12-04 | **桌面打包打通**：下载 Temurin JDK 21 到工作区（gitignore），构建通过 `-PjdkHome` 指定打包 JDK；`createDistributable` 产出 138 MB `AgentReader.app`（自带 JRE、ad-hoc 签名、`com.agentreader.app`），在**打包产物内部**跑 `--self-check` 与 `--render` 均通过；新增 `zipApp` 任务产出 73 MB 可分发 zip（解压后签名保留、可运行）。`packageDmg` 因 `hdiutil` 在本环境被拒而无法执行，可在正常登录终端跑同一条命令。macOS bundle 版本必须 ≥1，桌面包改用 1.0.0 并在「关于」里说明与产品线 0.4 的关系。 |
| 2026-12-04 | **在线朗读 + 音频缓存**：`OpenAiTtsEngine`（`/audio/speech`，WAV 以避开 mp3 解码依赖）、`AudioCache`（内容寻址 + 256 MB LRU）、三端播放（MediaPlayer / AVAudioPlayer / javax.sound）；三端把系统语音与在线语音放进同一条 chain，Key 存钥匙串。模拟器用假服务端验证逐句合成、播放与缓存命中。单测 +10，合计 169 项。 |
