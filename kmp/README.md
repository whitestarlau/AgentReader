# AgentReader KMP 工程

Kotlin Multiplatform 版本的工程根目录。设计见 [`docs/kmp-plan.md`](../docs/kmp-plan.md)，
构建验证记录见 [`docs/kmp-build-matrix.md`](../docs/kmp-build-matrix.md)。

## 模块

| 模块 | 状态 | 说明 |
| --- | --- | --- |
| `:engine` | ✅ 三端编译 | KitePDF 门面、Library（桌面同款书库）、标注/进度、封面/栅格 |
| `:ui` | ✅ 书架 + 阅读器骨架 | Compose Multiplatform 界面，`KiteDocView` 阅读 PDF/EPUB |
| `:app-android` | ✅ debug APK | 宿主 + SAF 导入（书架 → 阅读 → 返回） |
| `:app-desktop` | ⏳ M5 | Compose Desktop 宿主 |
| `:bridge` | ⏳ 可选 | JVM sidecar（仅在需要时） |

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

## 约定

- 书库格式与桌面版一致（`library/{docId}/doc.json`、`annotations.json`、`chats/*.jsonl` 等），不转换。
- `docId = sha256(原始字节) 前 16 位十六进制`，与桌面版相同。
- 写 JSON 时保留未知字段与 `updatedAt`/`deviceId` 同步戳。
