# AgentReader KMP 工程

Kotlin Multiplatform 版本的工程根目录。设计见 [`docs/kmp-plan.md`](../docs/kmp-plan.md)，
构建验证记录见 [`docs/kmp-build-matrix.md`](../docs/kmp-build-matrix.md)。

## 模块

| 模块 | 状态 | 说明 |
| --- | --- | --- |
| `:engine` | ✅ 三端编译 | KitePDF 门面、Library（桌面同款书库）、标注/进度、封面/栅格 |
| `:ui` | ✅ 书架 + 阅读器骨架 | Compose Multiplatform 界面，`KiteDocView` 阅读 PDF/EPUB |
| `:app-android` | ✅ debug APK | 宿主 + SAF 导入 + Open-with |
| `:app-ios` | ✅ 工程 + Swift 宿主 | SwiftUI 包一层 `MainViewController()`；iOS 平台运行时需本机安装 |
| `:app-desktop` | ✅ Compose Desktop 宿主 | 读同一份 `{userData}/library`；AWT 文件对话框；`--self-check` / `--render` 便于无头验证 |
| `:tts` | ✅ 逻辑 + 三端引擎 | 切句、五档引擎策略、逐句朗读控制器；Android/iOS/桌面用系统语音 |
| `:sync` | ✅ 逻辑 + WebDAV + 引擎 | HLC 时钟、三方合并、墓碑、`DocPort`、WebDAV 客户端、`SyncEngine`；Android 设置页有最小同步入口 |
| `:ai` | ✅ 内核 + 聊天页 | OpenAI 兼容/Anthropic 流式、工具循环、文档工具、会话 JSONL；阅读页有聊天界面 |
| `:bridge` | ⏳ 可选 | JVM sidecar（仅在需要时） |

## 界面重设计原型

[`design/`](design/) 是界面重设计的 UI/UX 原型（纯静态 HTML，双击 `design/index.html` 即可）：
移动端一套（手机与平板共用，按宽度自适应）、桌面端一套，另有与现状的差异清单、
设计令牌到 Compose 的映射和组件清单。原型不参与构建。

### 三套界面由宿主决定，不由窗口宽度决定

原型里手机和平板是同一个文件、按宽度自适应，桌面是另一个窗口——所以「窗口宽度」单独说不清该画哪一套：
一个拉窄了的 macOS 窗口还是桌面窗口，一台 1024dp 的 iPad 也还是平板。KMP 里的规则写在
[`ArDevicePolicy`](ui/src/commonMain/kotlin/com/agentreader/mobile/ui/ArTheme.kt)：

| 宿主 | `devicePolicy` | 结果 |
| --- | --- | --- |
| Android / iOS | `ArDevicePolicy.Mobile`（默认） | < 600dp 手机，≥ 600dp 平板；永远不会出现桌面外壳 |
| macOS / Windows / Linux | `ArDevicePolicy.Desktop` | 永远是桌面外壳，窗口再窄也不降级（最小窗口 1000×640，AI 右栏在 < 1180dp 时默认收起） |
| 截图 / 测试 | `ArDevicePolicy.Width` 或 `Fixed(...)` | 按宽度三选一，或强制某一套 |

定义处：[`ArTheme.kt`](ui/src/commonMain/kotlin/com/agentreader/mobile/ui/ArTheme.kt) 的 `ArDevicePolicy`
与 `AgentReaderApp(devicePolicy = ...)`。截图时用 `--device` 指定，别让宽度和密度猜：

```bash
./gradlew :app-desktop:run --args="--render shot.png --doc 0 --device desktop --width 2560 --height 1750 --density 2"
# 输出会打印 device=/layout=/window=…dp；--device phone|tablet|desktop|width
```

### 桌面端的操作面

| 位置 | 能做什么 |
| --- | --- |
| 书架 | 网格 / 列表切换（记在 `settings.json` 的 `shelfView`）；**单击选中、双击打开**；右侧检查器显示封面、进度、格式、标注数与最近三条标注 |
| ⌘K（或侧栏「命令」、帮助菜单） | 命令面板：搜索书名或命令，↑↓ 选择、↵ 执行、esc 关闭 |
| 选中文字 | 浮动工具条：复制 / 引用到对话 / 朗读选中文本；平板与桌面另有「解释」「翻译」直接发起对话 |
| 阅读器（手机 / 平板） | 标题栏与底部工具浮在页面上，停手 4 秒自动收起，**点一下页面**收起 / 唤出（翻页、开面板期间不收起）；朗读迷你条常驻，页面在底部为它留出 52 dp，不压正文 |
| 阅读器（EPUB） | 正文按阅读区宽度重排：窗口拉宽拉窄、开合左右栏都会重新分页，并停在原来那句话上。字号是绝对的 12 pt（× A± 比例），不随窗口变大变小；PDF 不重排 —— 它是一张固定版式的页，用缩放 |
| 阅读器（平板） | 进度条与五个工具变成底部悬浮胶囊，页面露出四角 |
| 阅读器左栏 | 标签行末尾有一个「‹」：在栏内直接收起目录/搜索/标注/显示/朗读，不用再跑到右上角工具栏的同一个开关；右栏 AI 标题行的 ✕ 同理 |
| 对话栏 | 右上角常驻「**新建对话**」按钮（会话列表第一行也有一条）；点标题切换、⋯ 里重命名/删除/导出；新对话发第一句后自动用那句话命名（引用原文开头的会跳过引用），列表里不再是一排「新对话」 |
| 设置 → AI 对话 | 提供商预设（OpenAI / Anthropic / DeepSeek / OpenCode Zen / OpenCode Go）一键填好地址；**模型列表取自提供商自己的 `/models`**（OpenCode 免 Key 就 32–83 个），离线时退回内置常用模型；改动**自动保存**；「测试连接」真的发一条 1 token 的消息；搜索后端用 chip 选（DuckDuckGo 免 Key） |
| 从 Electron 版迁移 | `settings.json` 里只有 `model: "opencode-go/xxx"`（Electron 的存法）时，首次启动自动换算成 KMP 的 `aiBaseUrl` / `aiModel` / `aiApi`，不用重配 |
| 环境变量 | 桌面版会读 `OPENAI_API_KEY` / `ANTHROPIC_API_KEY` / `DEEPSEEK_API_KEY` / `OPENCODE_API_KEY`（以及搜索的 `TAVILY_API_KEY` / `BRAVE_API_KEY` / `EXA_API_KEY`），Key 只放环境变量也行 |
| 凭据存放 | 默认写 `{userData}/secrets.properties`（`0600`，**不弹系统授权窗**，沙箱里也能用）；`AGENTREADER_KEYCHAIN=1` 才改走登录钥匙串，写入会**回读校验**，被拒时退回文件而不再静默丢失。以前的钥匙串条目仍能读到。TTS Key、WebDAV 密码同一个存储 |

诊断：`--models <baseUrl>` 打印我们的客户端在 `/models` 实际看到什么（模型列表不对时先跑这个）。

截图入口新增 `--tab`（`Shelf`/`Notes`/`Chats`/`Settings`）、`--settings`（`Library`/`Ai`…）、`--select <索引>`
（预选一本书，让检查器有内容）、`--palette`（直接画出命令面板）、`--panel chat`（连同 `--doc <索引>`
打开某本书的对话栏，用来核对三种机型的对话界面）。

## 书库在哪

桌面版默认读写 Electron 版的 `{userData}`，两版共用一份书库（标注、进度、朗读缓存也在里面）：

| 系统 | 目录 |
| --- | --- |
| macOS | `~/Library/Application Support/AgentReader/` |
| Windows | `%APPDATA%\AgentReader\` |
| Linux | `~/.config/AgentReader/`（或 `$XDG_CONFIG_HOME`） |

`AGENTREADER_DATA_DIR=/path/to/data` 覆盖它，并且**永远不会被二次改道**。**不是当前工作目录**：打包成 `.app`
后 CWD 是 `/`，把书库放在仓库里也会被 `git clean` 清掉。

默认目录不可写时（锁定卷、沙盒 shell、受管 Mac），桌面版会自己按顺序退让，保证还能保存：

| 顺序 | 目录 | 说明 |
| --- | --- | --- |
| 1 | `AGENTREADER_DATA_DIR` | 显式指定，只读也只提示，不改道 |
| 2 | `{userData}` | 和 Electron 版共用，正常情况 |
| 3 | `<当前目录>/.run-data/` | 本次运行的本地目录；首次会**复制一份书库**过去，原书库不动 |
| 4 | 系统临时目录 | 最后保底，横幅会提醒重启后可能被清理 |

`./run.sh` 也会先探一次真实书库，不能写就把 `AGENTREADER_DATA_DIR` 指向 `kmp/.run-data/`；两者都用同一个目录名，
且都在 `.gitignore` 里。启动第一行会打印 `书库：<实际用到的目录>`，落在 3 或 4 时应用底部还会有一条横幅说明原因。

**换目录不用碰环境变量**：设置 → 本机书库 → 数据目录，能看到当前路径（等宽字体、可选中复制）、可写/只读状态、
以及这个目录是怎么来的；点「更改位置…」选一个新文件夹，会写进宿主自己的偏好文件
（`{userData}/host.properties`，不可写时退到 `~/.agentreader/host.properties`，和书库无关，所以坏掉的书库也能逃出去），
然后「立即重启」即可生效。`AGENTREADER_DATA_DIR` 存在时优先级最高，那时界面里的更改按钮会禁用并说明原因。
决策背景见 [`docs/kmp-plan.md`](../docs/kmp-plan.md) 的「数据策略」。

## 一键运行

```bash
cd kmp
./run.sh              # 桌面版：先打包成 AgentReader.app 再运行（Dock 名字与图标都对）
./run.sh dev          # 桌面版快速启动：裸 JVM 开窗口，跳过打包（Dock 里名字是 java）
./run.sh android      # 构建 APK、装到设备/模拟器并启动
./run.sh ios          # 只编译 iOS framework
./run.sh test         # 五个模块的 JVM 单测
```

`./run.sh` 为什么要先打包：macOS 的 Dock 标签取自**启动这个进程的 bundle**。裸 JVM 的宿主 bundle
是 JDK 自己的 `java`，所以标签永远显示 `java`（`-Xdock:name`、`apple.awt.application.name`
都改不了它，后者只影响应用菜单）。打包成 `.app` 之后 `CFBundleName` 说了算，图标也从 icns 来。
打包要带 `jpackage` 的完整 JDK 21（Android Studio 的 JBR 没有），脚本会依次找
`AGENTREADER_PACKAGING_JDK`、`kmp/.jdk-download/*`、`/Library/Java/JavaVirtualMachines/*`，
找不到就退回 `dev` 并说明原因。改代码时用 `./run.sh dev` 更快。

脚本自己会设好 `JAVA_HOME`（优先 Android Studio 的 JBR 21）、把 Gradle/SDK/Kotlin-Native 缓存指到
工作区内，并挑一个可写的书库目录：默认用 Electron 版那份 `{userData}`；不可写时复制一份到
`kmp/.run-data/` 并在启动时说明（改动不会影响原书库）。

## 构建

需要 JDK 21（Android Studio 自带的 JBR 即可）、Android SDK（platform 36、build-tools 36）、Xcode 16。

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
# 本机沙盒把工作区外写入挡掉了，这三个变量指到工作区内；
# 普通开发机可以省略，Gradle/Kotlin/Native/Android 会用默认目录。
export GRADLE_USER_HOME="$PWD/.gradle-home"
export ANDROID_USER_HOME="$PWD/.android-home"
export ANDROID_HOME="$PWD/.android-sdk"
export KONAN_DATA_DIR="$PWD/.konan"

./gradlew :engine:jvmTest                      # 单测
./gradlew :engine:assemble                     # Android AAR + iOS klib
./gradlew :app-android:assembleDebug           # debug APK
./gradlew :ui:linkDebugFrameworkIosSimulatorArm64  # iOS framework
```

首次构建会下载 Gradle、Kotlin/Native、Android platform 36 与 build-tools 36（约 1–2 GB）。

### 一键出 Android 包

`build-apk.sh` 把上面那串环境变量和 Gradle 任务都包好了，并且比 `assembleDebug` 多做了三件事：
用 `apksigner` 复核签名、用 `aapt2` 读出包名/版本/架构、把产物按 `AgentReader-<版本>-<变体>.apk`
归档到仓库根目录。

```bash
./build-apk.sh --check           # 先体检：JDK / SDK / build-tools / 签名配置
./build-apk.sh                   # release APK（默认）
./build-apk.sh debug --clean     # debug APK，先清 :app-android/build
./build-apk.sh --bundle          # AAB（Play 用，本机装不上）
./build-apk.sh --install         # 编完 adb install -r 并启动
./build-apk.sh --init-keystore   # 生成 release keystore，写进 local.properties
./build-apk.sh -h                # 全部参数
```

签名：`local.properties` 里的 `agentreader.release*` 四项齐全才会用正式证书，否则 release
退回 debug 签名（同签名可覆盖安装，适合自测）。`--init-keystore` 会用 `keytool` 生成一个
PKCS12 keystore 到 `kmp/.keystore/`（已在 `.gitignore` 里）并填好 `local.properties`；
这个文件要自己备份，丢了就发不出能覆盖安装的升级包。

## CI

`.github/workflows/kmp.yml`：JVM 单测 + 桌面宿主编译、Android debug APK、macOS 上的
iOS framework + Swift typecheck。本地等价命令见上面的「构建」。

## 版本号

唯一来源是 `gradle.properties` 的 `agentreader.version`（当前 `0.5.0`），三端都读它：

| 用到的地方 | 怎么拿到 |
| --- | --- |
| 设置 → 关于 / 设置首页 | `:ui` 生成 `AppVersion.kt`（`APP_VERSION`），不是手写 |
| Android | `versionName = agentreader.version`；`versionCode` 由版本号推导（0.5.0 → 500） |
| macOS 包 | jpackage 拒绝第一位为 0 的 app-version，因此 bundle 先打成 1.0.0（`CFBundleVersion`），打包后回写 `CFBundleShortVersionString = 0.5.0` |
| iOS | `iosApp/Info.plist` 的 `CFBundleShortVersionString` |

升版本：改 `gradle.properties` 一处 + iOS 的 Info.plist，`AppVersionTest` 会盯着「关于」页别掉队。

## 约定

- 书库格式与桌面版一致（`library/{docId}/doc.json`、`annotations.json`、`chats/*.jsonl` 等），不转换。
- `docId = sha256(原始字节) 前 16 位十六进制`，与桌面版相同。
- 写 JSON 时保留未知字段与 `updatedAt`/`deviceId` 同步戳。
- **所有改写都走 `writeAtomically`**（同目录 `.wip` → rename）：书库与 Electron 版共用，
  半截文件等于把书写坏、还会被同步传播。
- **导入与同步传输都走流式**：`Library.import(fileName, Path)` 先算 sha256 再 copy 到 `.wip`、
  rename 落地；原书上传/下载经 `SyncBackend.putFrom/getTo`（64 KB 分块），下载边收边校验哈希。
  注意：**打开文档仍需要整份进内存**（KitePDF 的 API 是 `open(bytes)`），超过可用堆一半的书
  会被拒绝并给出提示，而不是 OOM 崩溃。

## 桌面宿主（M5 起步）

```bash
./gradlew :app-desktop:run                      # 1280×880 窗口，直接打开 Electron 版同一份书库
./gradlew :app-desktop:run --args="--open ~/Downloads/x.pdf"   # 导入并打开
./gradlew :app-desktop:run --args="--self-check"               # 只读自检：列书、开首页、渲封面、打一段正文
./gradlew :app-desktop:run --args="--render /tmp/shot.png --doc 0"  # 离屏渲染真实 UI 成 PNG
./gradlew :app-desktop:run --args="--speak-check"                # 用系统语音读一句，确认朗读链路
./gradlew :app-desktop:run --args="--fetch <docId>"              # 提前把云端原书拉到本机
```

`{userData}`：macOS `~/Library/Application Support/AgentReader`、Windows `%APPDATA%\AgentReader`、
Linux `~/.config/AgentReader`，与 Electron 版一致；`AGENTREADER_DATA_DIR` 可覆盖（测试用）。

沙盒机器上两个额外变量（Skiko 会往 `~/.skiko` 写锁文件）：

```bash
AGENTREADER_DEV_HOME=$PWD/.dev-home     # 作为 -Duser.home 传给 app JVM
AGENTREADER_DATA_DIR=$PWD/.desktop-test # 用书库副本，别动真实数据
```

## 图标

三端的应用图标都从同一张母版生成，母版是 `branding/icon-1024.png`（Electron 版
`packages/app/build/icon.png` 的副本，两版看起来才是同一个产品）：

```bash
python3 tools/make-icons.py          # 重新生成下面这些
python3 tools/make-icons.py --check  # 只报告缺了什么，不写文件
```

| 产物 | 用在哪 |
| --- | --- |
| `branding/icon.icns` | macOS 打包（`macOS.iconFile`），Dock / 访达里的图标 |
| `branding/icon.ico` | Windows 安装包（16–256 多尺寸） |
| `branding/icon-512.png` | Linux 打包 |
| `app-desktop/src/main/resources/icon.png` | `./run.sh` 直接跑时的窗口图标 + Dock（`Taskbar.setIconImage`），不然 Dock 里是 Java 的咖啡杯 |
| `app-android/src/main/res/mipmap-*` | 桌面图标：`ic_launcher`（旧式 PNG）+ `ic_launcher_foreground` + `mipmap-anydpi-v26/ic_launcher.xml`（自适应） |
| `app-ios/iosApp/Assets.xcassets/AppIcon.appiconset` | iOS/iPadOS 图标（21 个尺寸，铺白底，App Store 不接受透明） |

换了母版就重跑一次脚本，把生成的差分一起提交；不要手改生成出来的文件。

应用名分两层：Dock 标签来自启动进程的 bundle 名，只有 `.app` 能保证（`CFBundleName`）；应用菜单
（"关于 …"）和进程名则由 `apple.awt.application.name` 决定，`main()` 里设成 AgentReader，
所以 `./run.sh dev` 的菜单里也不会再出现 `MainKt`。窗口标题始终是 `AgentReader` /
`<书名> — AgentReader`。

## 朗读

按句推进，翻页后自动接着读。三个引擎串成一条链（`TtsChain`），失败自动降级：

| 引擎 | 平台 | 条件 | 说明 |
| --- | --- | --- | --- |
| Edge 朗读 | 全平台 | 默认开启，可在设置里关 | 微软的免费 read-aloud 端点，免 Key，中文自然；句子会发到微软服务器 |
| 在线语音（OpenAI 兼容） | 全平台 | 填了地址 + Key 才启用 | `/audio/speech`，音色与模型自定 |
| 本机语音 | 各平台 | 装好语音包即可 | Android `TextToSpeech`、iOS `AVSpeechSynthesizer`、macOS `say` |

「引擎策略」决定顺序（自动 / 在线优先 / 本地优先 / 仅本地 / 仅在线）。合成的音频按内容缓存
（`{userData}/tts-cache`，默认上限 500 MB，LRU 裁剪），重复读同一页不再请求，Edge 的 MP3 与
OpenAI 的 WAV 用不同的扩展名——播放器是按扩展名判格式的。

Edge 的令牌方案未公开（`Sec-MS-GEC` v2，五位分钟取整 + CS64/SHA-256），实现与桌面版逐字一致，
`EdgeTokenTest` 用桌面版算出的向量做交叉验证；协议实测脚本见 `EdgeTtsLiveTest`
（`EDGE_TTS_LIVE=1 ./gradlew :tts:jvmTest --tests '*EdgeTtsLiveTest*'`）。

## 本地 WebDAV 验证

`tools/dav-server.py` 是一个只用于本地验证的小型 WebDAV 服务（PROPFIND/GET/PUT/DELETE/MKCOL/MOVE）：

```bash
DAV_ROOT=/tmp/agentreader-dav python3 tools/dav-server.py   # http://127.0.0.1:8080
python3 tools/mock-llm.py                                   # http://127.0.0.1:8081/v1（聊天假模型）
# Android 模拟器里填 http://10.0.2.2:8080，同步目录 AgentReader
```

调试包的 `src/debug/AndroidManifest.xml` 允许明文 HTTP；release 包不允许。

## iOS

1. 先构建 framework（`AgentReaderKit`，静态）：

```bash
./gradlew :ui:linkDebugFrameworkIosSimulatorArm64
```

2. 打开 `app-ios/AgentReader.xcodeproj`，或命令行构建：

```bash
cd app-ios
xcodebuild -project AgentReader.xcodeproj -scheme AgentReader \
  -configuration Debug -derivedDataPath .build/dd \
  -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO build
```

需要本机装好 iOS 平台（Xcode → Settings → Components，或 `xcodebuild -downloadPlatform iOS`）。
工程里 framework 的搜索路径指向 `../ui/build/bin/iosSimulatorArm64/debugFramework`；
真机编译时改成 `iosArm64` 的对应目录并配签名。
