#!/usr/bin/env bash
# 一键运行 AgentReader 的 Kotlin 版本。
#
#   ./run.sh              # 桌面版：打包成 .app 再运行（Dock 里是 AgentReader 的名字和图标）
#   ./run.sh dev          # 桌面版快速启动：裸 JVM 直接开窗口（Dock 名字只能显示成 java）
#   ./run.sh android      # 构建 debug APK、装到连着的设备/模拟器并启动
#   ./run.sh ios          # 只编译 iOS framework（要真机跑需要 Xcode 工程 + 平台运行时）
#   ./run.sh test         # 五个模块的 JVM 单测
#
# 这台机器（本会话的沙盒）不允许往工作区外写，所以 Gradle/SDK/Kotlin/Native 的缓存都指到
# kmp/ 里；你自己的机器上这些变量可以整段删掉。
set -euo pipefail

cd "$(dirname "$0")"

# 这台机器的默认 java 是 11（Gradle 需要 17+），所以优先用 Android Studio 自带的 JBR 21；
# 没有 JBR 的机器上再退回已有的 JAVA_HOME。
JBR="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
if [ -x "$JBR/bin/java" ]; then
  export JAVA_HOME="$JBR"
fi
case "$("$JAVA_HOME/bin/java" -version 2>&1 | head -1)" in
  *\"1.\"*|*\"11\"*|*\"8\"*)
    echo "需要 JDK 17+，当前是：$JAVA_HOME" >&2
    echo "装一个（例如 brew install --cask temurin@21）或指定 JAVA_HOME=/path/to/jdk21 再跑。" >&2
    exit 1
    ;;
esac
export GRADLE_USER_HOME="$PWD/.gradle-home"
export ANDROID_USER_HOME="$PWD/.android-home"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export KONAN_DATA_DIR="$PWD/.konan"

# Skiko 会往 ~/.skiko 写锁文件；把 home 指到工作区，桌面版才起得来。
export AGENTREADER_DEV_HOME="$PWD/.dev-home"
mkdir -p "$AGENTREADER_DEV_HOME"

# 书库目录：默认用和 Electron 版同一个 userData（两边的书/标注/进度是同一份）。
# 如果那个目录不可写（受限机器上很常见），就复制一份到 kmp/.run-data 里跑，并在启动时说明。
if [ -z "${AGENTREADER_DATA_DIR:-}" ]; then
  REAL_DATA="$HOME/Library/Application Support/AgentReader"
  # 真写一次再删：`-w` 只看 POSIX 权限，沙盒/HIPS 会在这之后才拒绝写入。
  mkdir -p "$REAL_DATA" 2>/dev/null || true
  if ( : > "$REAL_DATA/.write-probe" ) 2>/dev/null; then
    rm -f "$REAL_DATA/.write-probe" 2>/dev/null || true
    AGENTREADER_DATA_DIR="$REAL_DATA"
  else
    AGENTREADER_DATA_DIR="$PWD/.run-data"
    if [ ! -d "$AGENTREADER_DATA_DIR/library" ]; then
      echo "真实书库不可写，复制一份到 $AGENTREADER_DATA_DIR（改动不会影响原书库）…"
      mkdir -p "$AGENTREADER_DATA_DIR"
      cp -R "$REAL_DATA/library" "$AGENTREADER_DATA_DIR/" 2>/dev/null || mkdir -p "$AGENTREADER_DATA_DIR/library"
      cp "$REAL_DATA/settings.json" "$AGENTREADER_DATA_DIR/" 2>/dev/null || true
    fi
  fi
fi

# 打包需要带 jpackage 的完整 JDK；Android Studio 的 JBR 没有。按顺序找一个。
find_packaging_jdk() {
  if [ -n "${AGENTREADER_PACKAGING_JDK:-}" ]; then
    echo "$AGENTREADER_PACKAGING_JDK"
    return
  fi
  local candidate
  for candidate in "$PWD"/.jdk-download/*/Contents/Home \
                   "$PWD"/.jdk-download/* \
                   /Library/Java/JavaVirtualMachines/*/Contents/Home; do
    if [ -x "$candidate/bin/jpackage" ]; then
      echo "$candidate"
      return
    fi
  done
}

case "${1:-desktop}" in
  desktop)
    # macOS 的 Dock 名字取自「启动这个进程的 bundle」：裸 JVM 被归到 JDK 自己的 java bundle 上，
    # 于是标签显示成 "java"，-Xdock:name 也救不了。只有真正的 .app 才能保证名字和图标，
    # 所以默认走打包版；要快就用 ./run.sh dev。
    JDK="$(find_packaging_jdk || true)"
    if [ -z "$JDK" ]; then
      echo "没找到带 jpackage 的 JDK，退回裸 JVM 启动（Dock 里会显示 java）。" >&2
      echo "想修：装一个完整 JDK 21，或设 AGENTREADER_PACKAGING_JDK=/path/to/jdk" >&2
      exec "$0" dev
    fi
    ./gradlew :app-desktop:createDistributable --console=plain -PjdkHome="$JDK"
    APP="$PWD/app-desktop/build/compose/binaries/main/app/AgentReader.app/Contents/MacOS/AgentReader"
    if [ ! -x "$APP" ]; then
      echo "打包产物找不到：$APP" >&2
      exit 1
    fi
    echo "书库：$AGENTREADER_DATA_DIR"
    AGENTREADER_DATA_DIR="$AGENTREADER_DATA_DIR" exec "$APP"
    ;;

  dev)
    echo "书库：$AGENTREADER_DATA_DIR"
    AGENTREADER_DATA_DIR="$AGENTREADER_DATA_DIR" \
    AGENTREADER_DEV_HOME="$AGENTREADER_DEV_HOME" \
      ./gradlew :app-desktop:run --console=plain
    ;;

  android)
    ./gradlew :app-android:assembleDebug --console=plain
    ADB="$ANDROID_HOME/platform-tools/adb"
    "$ADB" wait-for-device
    # 装之前先看空间：APK 有 ~55 MB，装不下时 adb 只会说 "Performing Streamed Install" 然后失败。
    "$ADB" install -r -t app-android/build/outputs/apk/debug/app-android-debug.apk
    "$ADB" shell am force-stop com.agentreader.mobile
    "$ADB" shell am start -n com.agentreader.mobile/.android.MainActivity
    echo "已启动。日志：$ADB logcat | grep agentreader"
    ;;

  ios)
    ./gradlew :ui:linkDebugFrameworkIosSimulatorArm64 --console=plain
    echo "framework: ui/build/bin/iosSimulatorArm64/debugFramework/AgentReaderKit.framework"
    ;;

  test)
    ./gradlew :engine:jvmTest :sync:jvmTest :ai:jvmTest :ui:jvmTest :tts:jvmTest --console=plain
    ;;

  *)
    echo "用法：$0 [desktop|android|ios|test]" >&2
    exit 2
    ;;
esac
