#!/usr/bin/env bash
#
# build-apk.sh — 编译 AgentReader 的 Android 安装包，一条命令出可安装的产物。
#
#   ./build-apk.sh                   # release APK（默认），产物复制到仓库根目录
#   ./build-apk.sh debug             # debug APK
#   ./build-apk.sh release --clean   # 先清掉 :app-android 的构建目录再编
#   ./build-apk.sh --bundle          # AAB（给 Play / 分发用，本机装不上）
#   ./build-apk.sh --install         # 编完顺手 adb install -r 并启动
#   ./build-apk.sh --check           # 只体检工具链，不编译
#   ./build-apk.sh --init-keystore   # 生成 release keystore 并写进 local.properties
#   ./build-apk.sh -h
#
# 和 ./run.sh android 的分工：run.sh 是「编 + 装 + 起」的开发循环；这个脚本面向出包 ——
# 变体/产物格式可选，签名用 apksigner 复核，产物按 AgentReader-<版本>-<变体>.apk 归档，
# 并打印包名、versionCode、签名证书指纹，适合发给别人或留档。
#
# 工具链自己找：JDK 17+（优先 Android Studio 的 JBR 21）、Android SDK、build-tools 里最新的
# apksigner/aapt2。这台机器的沙盒不许往工作区外写，所以 Gradle/SDK/Kotlin-Native 的缓存默认
# 指到 kmp/ 下；普通开发机可以设 AGENTREADER_GLOBAL_CACHES=1 用系统默认目录。
#
# 签名材料只从本地来：local.properties 的 agentreader.release*，或 AGENTREADER_RELEASE_* 环境
# 变量。四项齐全才签字，缺一项就退回 debug 签名（assembleRelease 永远出得来能装的包）。
set -euo pipefail

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
cd "$SCRIPT_DIR"
REPO_ROOT=$(cd "$SCRIPT_DIR/.." && pwd)

if [ -t 1 ]; then
  C_RED=$'\033[31m'; C_YELLOW=$'\033[33m'; C_CYAN=$'\033[36m'; C_GREEN=$'\033[32m'; C_OFF=$'\033[0m'
else
  C_RED=; C_YELLOW=; C_CYAN=; C_GREEN=; C_OFF=
fi

# ── 参数 ────────────────────────────────────────────────────────────────────────
VARIANT=release
DO_CLEAN=0
DO_INSTALL=0
DO_BUNDLE=0
DO_COPY=1
DO_CHECK=0
DO_INIT_KEYSTORE=0
VERBOSE=0
NO_DAEMON=0
OUT_DIR="$REPO_ROOT"
EXTRA_GRADLE=()
PKG_NAME=com.agentreader.mobile
VERSION=

usage() {
  cat <<'EOF'

用法
  ./build-apk.sh                   # release APK（默认），产物复制到仓库根目录
  ./build-apk.sh debug             # debug APK
  ./build-apk.sh release --clean   # 先清掉 :app-android 的构建目录再编
  ./build-apk.sh --bundle          # AAB（给 Play / 分发用，本机装不上）
  ./build-apk.sh --install         # 编完顺手 adb install -r 并启动
  ./build-apk.sh --check           # 只体检工具链，不编译
  ./build-apk.sh --init-keystore   # 生成 release keystore 并写进 local.properties

参数
  [debug|release]        构建变体，默认 release；写前面后面都行
  -v, --variant NAME     同上（debug / release）
  --debug                等价于 debug
  --release              等价于 release
  --bundle               出 AAB（bundle<Variant>）而不是 APK
  --clean                先把 :app-android:clean 跑一遍
  --install              构建后 adb install -r -t 并启动主 Activity（仅 APK）
  --no-copy              只构建，不往 --out-dir 复制归档
  --out-dir DIR          归档目录，默认仓库根目录
  --init-keystore        生成 release 签名材料，写入 local.properties 与 .gitignore
  --check                只检查 JDK / SDK / build-tools / 签名配置，不编译
  -i, --verbose          Gradle 加 --info
  --no-daemon            不用 Gradle daemon（CI 或排障时用）
  -- ARGS...             -- 之后的参数原样传给 gradlew
  -h, --help             本帮助

环境变量
  JAVA_HOME                           优先使用的 JDK（需 17+）
  ANDROID_HOME / ANDROID_SDK_ROOT     Android SDK；也可写在 local.properties 的 sdk.dir
  AGENTREADER_RELEASE_STORE_FILE      签名 keystore 路径（相对 kmp/）
  AGENTREADER_RELEASE_STORE_PASSWORD  签名口令
  AGENTREADER_RELEASE_KEY_ALIAS       签名 key alias
  AGENTREADER_RELEASE_KEY_PASSWORD    key 口令（PKCS12 与 store 口令相同）
  AGENTREADER_GLOBAL_CACHES=1         不把 Gradle/SDK/Kotlin-Native 缓存指到 kmp/ 下

产物
  kmp/app-android/build/outputs/apk/<variant>/app-android-<variant>.apk
  <out-dir>/AgentReader-<版本>-<variant>.apk（--no-copy 时跳过）
EOF
}

die()  { printf '%s✗ %s%s\n' "$C_RED" "$*" "$C_OFF" >&2; exit 1; }
warn() { printf '%s! %s%s\n' "$C_YELLOW" "$*" "$C_OFF" >&2; }
info() { printf '%s\n' "$*"; }
step() { printf '%s▸ %s%s\n' "$C_CYAN" "$*" "$C_OFF"; }
ok()   { printf '%s✓ %s%s\n' "$C_GREEN" "$*" "$C_OFF"; }

need_value() { [ $# -ge 2 ] && [ -n "$2" ] || die "参数 $1 需要一个值"; }

while [ $# -gt 0 ]; do
  case "$1" in
    -h|--help)          usage; exit 0 ;;
    debug)              VARIANT=debug ;;
    release)            VARIANT=release ;;
    -v|--variant)       need_value "$1" "${2:-}"; VARIANT=$2; shift ;;
    --variant=*)        VARIANT=${1#*=} ;;
    --debug)            VARIANT=debug ;;
    --release)          VARIANT=release ;;
    --bundle)           DO_BUNDLE=1 ;;
    --clean)            DO_CLEAN=1 ;;
    --install)          DO_INSTALL=1 ;;
    --no-copy)          DO_COPY=0 ;;
    --out-dir)          need_value "$1" "${2:-}"; OUT_DIR=$2; shift ;;
    --out-dir=*)        OUT_DIR=${1#*=} ;;
    --init-keystore)    DO_INIT_KEYSTORE=1 ;;
    --check)            DO_CHECK=1 ;;
    -i|--verbose)       VERBOSE=1 ;;
    --no-daemon)        NO_DAEMON=1 ;;
    --)                 shift; while [ $# -gt 0 ]; do EXTRA_GRADLE[${#EXTRA_GRADLE[@]}]=$1; shift; done; break ;;
    *)                  die "未知参数：$1（-h 看用法）" ;;
  esac
  shift
done

case "$VARIANT" in
  debug)   VARIANT_CAP=Debug ;;
  release) VARIANT_CAP=Release ;;
  *)       die "构建变体只能是 debug 或 release，收到：$VARIANT" ;;
esac

[ "$DO_BUNDLE" = 1 ] && [ "$DO_INSTALL" = 1 ] && die "--bundle 出的是 AAB，装不进设备；二选一。"
[ "$DO_INSTALL" = 1 ] && DO_COPY=1

START_SECONDS=$SECONDS
BUILD_LOG="$SCRIPT_DIR/build-apk.log"

# ── JDK ────────────────────────────────────────────────────────────────────────
java_major() {
  local home=$1
  [ -x "$home/bin/java" ] || return 1
  "$home/bin/java" -version 2>&1 |
    sed -nE 's/.* version "([0-9]+).*/\1/p' | sed -n '1p'
}

setup_jdk() {
  local cand m
  for cand in \
    "${JAVA_HOME:-}" \
    "/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
    "$PWD"/.jdk-download/*/Contents/Home \
    "$PWD"/.jdk-download/* \
    /Library/Java/JavaVirtualMachines/*/Contents/Home; do
    [ -n "$cand" ] || continue
    [ -x "$cand/bin/java" ] || continue
    m=$(java_major "$cand" || true)
    if [ -n "$m" ] && [ "$m" -ge 17 ] 2>/dev/null; then
      export JAVA_HOME=$cand
      JAVA_VERSION=$("$cand/bin/java" -version 2>&1 | sed -n '1p')
      return 0
    fi
  done
  if command -v java >/dev/null 2>&1; then
    m=$(java -version 2>&1 | sed -nE 's/.* version "([0-9]+).*/\1/p' | sed -n '1p')
    if [ -n "$m" ] && [ "$m" -ge 17 ] 2>/dev/null; then
      # apksigner / keytool 都看 JAVA_HOME，PATH 里的 java 也要能反查出 home。
      local from_path
      from_path=$(java -XshowSettings:properties -version 2>&1 |
        sed -n 's/^ *java\.home = //p' | sed -n '1p')
      if [ -n "$from_path" ] && [ -x "$from_path/bin/java" ]; then
        export JAVA_HOME=$from_path
      fi
      JAVA_VERSION=$(java -version 2>&1 | sed -n '1p')
      return 0
    fi
  fi
  die "找不到 JDK 17+（当前 JAVA_HOME=${JAVA_HOME:-未设}）。装一个：brew install --cask temurin@21，或设 JAVA_HOME=/path/to/jdk21。"
}

# ── Android SDK / build-tools ──────────────────────────────────────────────────
local_prop() {
  [ -f local.properties ] || return 0
  sed -n "s/^$(printf '%s' "$1" | sed 's/\./\\./g')=//p" local.properties | tail -1
}

pick_sdk_dir() {
  local cand
  for cand in \
    "$(local_prop sdk.dir)" \
    "${ANDROID_HOME:-}" \
    "${ANDROID_SDK_ROOT:-}" \
    "$HOME/Library/Android/sdk" \
    "$HOME/Android/Sdk" \
    "$PWD/.android-sdk"; do
    [ -n "$cand" ] || continue
    if [ -d "$cand/platforms" ] || [ -d "$cand/build-tools" ]; then
      printf '%s\n' "$cand"
      return 0
    fi
  done
  return 1
}

pick_build_tools() {
  local root=$1 ver
  [ -d "$root/build-tools" ] || return 1
  ver=$(ls -1 "$root/build-tools" 2>/dev/null | grep -E '^[0-9]+\.[0-9]+\.[0-9]+$' |
    sort -t. -k1,1n -k2,2n -k3,3n | tail -1)
  [ -n "$ver" ] || return 1
  printf '%s\n' "$root/build-tools/$ver"
}

setup_sdk() {
  SDK_DIR=$(pick_sdk_dir) || die "找不到 Android SDK（试过 local.properties 的 sdk.dir、ANDROID_HOME、~/Library/Android/sdk、kmp/.android-sdk）。装 Android Studio 或设 ANDROID_HOME。"
  export ANDROID_HOME=${ANDROID_HOME:-$SDK_DIR}
  export ANDROID_SDK_ROOT=${ANDROID_SDK_ROOT:-$SDK_DIR}
  BUILD_TOOLS_DIR=$(pick_build_tools "$SDK_DIR" || true)
  [ -n "${BUILD_TOOLS_DIR:-}" ] || warn "SDK 里没有可用的 build-tools，签名复核与包信息会跳过。"
}

# ── 缓存目录（沙盒机器必须留在工作区内）────────────────────────────────────────
setup_caches() {
  if [ "${AGENTREADER_GLOBAL_CACHES:-0}" = 1 ]; then
    return 0
  fi
  export GRADLE_USER_HOME=${GRADLE_USER_HOME:-$PWD/.gradle-home}
  export ANDROID_USER_HOME=${ANDROID_USER_HOME:-$PWD/.android-home}
  export KONAN_DATA_DIR=${KONAN_DATA_DIR:-$PWD/.konan}
  mkdir -p "$GRADLE_USER_HOME" "$ANDROID_USER_HOME" 2>/dev/null || true
}

# ── 签名 ───────────────────────────────────────────────────────────────────────
signing_field() {
  # 顺序和 app-android/build.gradle.kts 一致：local.properties 优先，其次环境变量。
  local key=$1 value
  value=$(local_prop "agentreader.$key" || true)
  if [ -z "$value" ]; then
    case "$key" in
      releaseStoreFile)     value=${AGENTREADER_RELEASE_STORE_FILE:-} ;;
      releaseStorePassword) value=${AGENTREADER_RELEASE_STORE_PASSWORD:-} ;;
      releaseKeyAlias)      value=${AGENTREADER_RELEASE_KEY_ALIAS:-} ;;
      releaseKeyPassword)   value=${AGENTREADER_RELEASE_KEY_PASSWORD:-} ;;
    esac
  fi
  printf '%s\n' "$value"
}

signing_state() {
  SIGN_STORE=$(signing_field releaseStoreFile)
  SIGN_STORE_PASS=$(signing_field releaseStorePassword)
  SIGN_ALIAS=$(signing_field releaseKeyAlias)
  SIGN_KEY_PASS=$(signing_field releaseKeyPassword)
  SIGN_READY=0
  if [ -n "$SIGN_STORE" ] && [ -n "$SIGN_STORE_PASS" ] && [ -n "$SIGN_ALIAS" ] && [ -n "$SIGN_KEY_PASS" ]; then
    SIGN_READY=1
  fi
}

init_keystore() {
  local ks_rel=".keystore/agentreader-release.jks"
  local ks_abs="$PWD/$ks_rel"
  local alias_name=agentreader
  local pass="${AGENTREADER_RELEASE_STORE_PASSWORD:-}"

  step "生成 release 签名材料"
  KEYTOOL="${JAVA_HOME:-}/bin/keytool"
  [ -x "$KEYTOOL" ] || KEYTOOL=$(command -v keytool || true)
  [ -n "$KEYTOOL" ] || die "找不到 keytool（应该在 JDK 的 bin 里）。"

  if [ -f "$ks_abs" ]; then
    die "$ks_abs 已存在。换签名会改变证书指纹、老用户没法覆盖安装；要重来先自己删掉它。"
  fi

  if [ -z "$pass" ]; then
    [ -t 0 ] || die "非交互环境：请用 AGENTREADER_RELEASE_STORE_PASSWORD=口令 ./build-apk.sh --init-keystore"
    read -rsp "给新 keystore 设个口令（至少 6 位）：" pass; printf '\n'
    local again
    read -rsp "再输一遍：" again; printf '\n'
    [ "$pass" = "$again" ] || die "两次口令不一致。"
  fi
  [ ${#pass} -ge 6 ] || die "口令至少 6 位（keytool 的硬要求）。"

  mkdir -p "$(dirname "$ks_abs")"
  "$KEYTOOL" -genkeypair -noprompt \
    -keystore "$ks_abs" -storetype PKCS12 -alias "$alias_name" \
    -keyalg RSA -keysize 4096 -validity 10000 \
    -dname "CN=AgentReader, OU=Mobile, O=AgentReader, L=Beijing, ST=Beijing, C=CN" \
    -storepass "$pass" -keypass "$pass" >/dev/null 2>&1
  chmod 600 "$ks_abs"

  # 写 local.properties：先剔掉旧的 agentreader.release*，再追加，避免出现两份打架的配置。
  local tmp="$PWD/local.properties.tmp.$$"
  {
    if [ -f local.properties ]; then
      grep -v -E '^agentreader\.release' local.properties || true
    fi
    printf 'agentreader.releaseStoreFile=%s\n' "$ks_rel"
    printf 'agentreader.releaseStorePassword=%s\n' "$pass"
    printf 'agentreader.releaseKeyAlias=%s\n' "$alias_name"
    printf 'agentreader.releaseKeyPassword=%s\n' "$pass"
  } > "$tmp"
  mv "$tmp" local.properties
  chmod 600 local.properties

  if ! grep -qxF '.keystore/' .gitignore 2>/dev/null; then
    printf '\n# release 签名材料（本地生成，绝不入库）\n.keystore/\n' >> .gitignore
  fi

  keytool_sha=$("$KEYTOOL" -list -v -keystore "$ks_abs" -storepass "$pass" -alias "$alias_name" 2>/dev/null |
    sed -n 's/.*SHA256: *//p' | sed -n '1p')
  ok "keystore：$ks_rel（alias=$alias_name，SHA-256 $keytool_sha）"
  info "  口令已写进 local.properties（在 .gitignore 里）。keystore 本身请自己备份 —— 丢了这个文件就再也发不出"
  info "  能覆盖安装的升级包了。之后直接 ./build-apk.sh release 就会用它签字。"
}

# ── 构建 ───────────────────────────────────────────────────────────────────────
run_build() {
  local tasks=("$PWD/gradlew")
  if [ "$DO_CLEAN" = 1 ]; then
    tasks+=(":app-android:clean")
  fi
  if [ "$DO_BUNDLE" = 1 ]; then
    tasks+=(":app-android:bundle$VARIANT_CAP")
  else
    tasks+=(":app-android:assemble$VARIANT_CAP")
  fi
  tasks+=(--console=plain)
  [ "$VERBOSE" = 1 ] && tasks+=(--info)
  [ "$NO_DAEMON" = 1 ] && tasks+=(--no-daemon)
  if [ ${#EXTRA_GRADLE[@]} -gt 0 ]; then
    tasks+=("${EXTRA_GRADLE[@]}")
  fi

  step "Gradle：${tasks[*]:1}"
  local rc=0
  "${tasks[@]}" 2>&1 | tee "$BUILD_LOG" || rc=$?
  if [ "$rc" -ne 0 ]; then
    printf '\n' >&2
    warn "构建失败（退出码 $rc）。完整日志：$BUILD_LOG"
    if grep -qE '^e: |error:|FAILURE: Build failed' "$BUILD_LOG"; then
      info "最后几条错误：" >&2
      grep -nE '^e: |error:|FAILURE: Build failed|Caused by:' "$BUILD_LOG" | tail -8 >&2 || true
    fi
    exit "$rc"
  fi
  rm -f "$BUILD_LOG"
}

find_artifact() {
  if [ "$DO_BUNDLE" = 1 ]; then
    ARTIFACT="app-android/build/outputs/bundle/$VARIANT/app-android-$VARIANT.aab"
  else
    ARTIFACT="app-android/build/outputs/apk/$VARIANT/app-android-$VARIANT.apk"
  fi
  [ -f "$ARTIFACT" ] || die "构建成功但找不到产物：$PWD/$ARTIFACT。看看 app-android/build/outputs/ 下的实际路径。"
  ARTIFACT_ABS="$PWD/$ARTIFACT"
}

file_size() {
  du -h "$1" | cut -f1 | tr -d ' '
}

file_sha256() {
  if command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "$1" | cut -d' ' -f1
  else
    sha256sum "$1" | cut -d' ' -f1
  fi
}

report() {
  local vc vn min_sdk target_sdk badging="" dn="" cert_sha="" schemes="" arch=""
  local label="APK"
  [ "$DO_BUNDLE" = 1 ] && label="AAB"

  if [ "$DO_BUNDLE" = 0 ] && [ -n "${BUILD_TOOLS_DIR:-}" ] && [ -x "$BUILD_TOOLS_DIR/aapt2" ]; then
    badging=$("$BUILD_TOOLS_DIR/aapt2" dump badging "$ARTIFACT_ABS" 2>/dev/null || true)
    PKG_NAME=$(printf '%s\n' "$badging" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | sed -n '1p')
    vc=$(printf '%s\n' "$badging" | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" | sed -n '1p')
    vn=$(printf '%s\n' "$badging" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p" | sed -n '1p')
    min_sdk=$(printf '%s\n' "$badging" | sed -n "s/^minSdkVersion:'\([^']*\)'.*/\1/p" | sed -n '1p')
    target_sdk=$(printf '%s\n' "$badging" | sed -n "s/^targetSdkVersion:'\([^']*\)'.*/\1/p" | sed -n '1p')
    arch=$(printf '%s\n' "$badging" | sed -n "s/^native-code: \(.*\)/\1/p" | sed -n '1p')
  fi
  [ -n "${PKG_NAME:-}" ] || PKG_NAME=com.agentreader.mobile
  [ -n "${vn:-}" ] || vn=$(sed -n 's/^agentreader\.version=//p' gradle.properties | tail -1)
  # AAB 里 aapt2 读不到 badging（要 bundletool），versionCode 就按 build.gradle.kts 的同一公式推。
  if [ -z "${vc:-}" ] && [ -n "${vn:-}" ]; then
    vc=$(printf '%s' "$vn" | awk -F. '{printf "%d", ($1+0)*10000 + ($2+0)*100 + ($3+0)}')
  fi
  VERSION=$vn

  if [ "$DO_BUNDLE" = 0 ] && [ -n "${BUILD_TOOLS_DIR:-}" ] && [ -x "$BUILD_TOOLS_DIR/apksigner" ]; then
    local verify
    if verify=$("$BUILD_TOOLS_DIR/apksigner" verify --print-certs "$ARTIFACT_ABS" 2>&1); then
      dn=$(printf '%s\n' "$verify" | sed -n 's/^Signer #1 certificate DN: //p' | sed -n '1p')
      cert_sha=$(printf '%s\n' "$verify" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p' | sed -n '1p')
      schemes=$(printf '%s\n' "$verify" | sed -n 's/^Verified using v\([0-9.]*\) scheme.*/v\1/p' | paste -sd, - | sed 's/,/, /g')
    else
      warn "apksigner 校验没通过："
      printf '%s\n' "$verify" | tail -5 >&2
      exit 1
    fi
  fi

  info ""
  info "──────────────────────────── $label ────────────────────────────"
  info "  路径        $ARTIFACT"
  info "  大小        $(file_size "$ARTIFACT_ABS")"
  info "  包名        $PKG_NAME"
  info "  版本        ${vn:-?}（versionCode ${vc:-?}）"
  [ -n "${min_sdk:-}" ] && info "  SDK         min ${min_sdk} / target ${target_sdk:-?}（compileSdk 见 build.gradle.kts）"
  [ -n "$arch" ] && info "  架构        $arch"
  if [ -n "$dn" ]; then
    case "$dn" in
      *"Android Debug"*)
        info "  签名        debug 证书 —— $dn"
        info "              自测能装，不能发布；正式包先跑 ./build-apk.sh --init-keystore。"
        ;;
      *)
        info "  签名        $dn"
        ;;
    esac
    [ -n "$cert_sha" ] && info "  证书 SHA-256 $cert_sha"
    [ -n "$schemes" ] && info "  签名方案    $schemes"
  elif [ "$DO_BUNDLE" = 1 ]; then
    info "  签名        AAB 由 Play App Signing 接管，本地不校验；上传前请确认 keystore 已配好。"
  fi
  info "──────────────────────────────────────────────────────────────"

  if [ "$DO_COPY" = 1 ]; then
    mkdir -p "$OUT_DIR"
    local ext=apk
    [ "$DO_BUNDLE" = 1 ] && ext=aab
    local dest="$OUT_DIR/AgentReader-${vn:-dev}-$VARIANT.$ext"
    cp -f "$ARTIFACT_ABS" "$dest"
    info ""
    ok "已归档：$dest"
    info "  SHA-256 $(file_sha256 "$dest")"
  fi
}

do_install() {
  local apk=$1 adb pkg=${2:-com.agentreader.mobile}
  adb="${SDK_DIR:-}/platform-tools/adb"
  [ -x "$adb" ] || adb=$(command -v adb || true)
  [ -n "$adb" ] || die "找不到 adb：装 platform-tools，或把 ANDROID_HOME 指对。"
  local devices
  devices=$("$adb" devices | sed -n '2,$p' | awk 'NF && $2=="device"{print $1}')
  [ -n "$devices" ] || die "没有处于 device 状态的设备/模拟器。先开模拟器或插上手机（adb devices 看看）。"
  step "安装到 $(printf '%s' "$devices" | tr '\n' ' ')"
  "$adb" install -r -t "$apk"
  "$adb" shell am force-stop "$pkg" || true
  "$adb" shell am start -n "$pkg/.android.MainActivity" >/dev/null
  ok "已启动。日志：$adb logcat | grep -i agentreader"
}

preflight() {
  [ -x "$SCRIPT_DIR/gradlew" ] || die "找不到可执行的 gradlew：$SCRIPT_DIR/gradlew"
  local free_kb
  free_kb=$(df -k "$PWD" | awk 'NR==2{print $4}')
  if [ -n "$free_kb" ] && [ "$free_kb" -lt 2097152 ]; then
    warn "磁盘剩余 $((free_kb / 1024)) MB，低于 2 GB；构建可能因空间不足失败。"
  fi
}

print_environment() {
  local version signing_line
  version=$(sed -n 's/^agentreader\.version=//p' gradle.properties | tail -1)
  signing_state
  if [ "$SIGN_READY" = 1 ]; then
    signing_line="local.properties / 环境变量里的 release keystore（alias $SIGN_ALIAS，$SIGN_STORE）"
    case "$SIGN_STORE" in
      /*) [ -f "$SIGN_STORE" ] || warn "签名配置指向 $SIGN_STORE，但这个文件不存在。" ;;
      *)  [ -f "$PWD/$SIGN_STORE" ] || warn "签名配置指向 $SIGN_STORE，但这个文件在 kmp/ 下不存在。" ;;
    esac
  else
    signing_line="未配置 —— release 会退回 debug 签名（能自测，不能发布）"
  fi
  info "  JDK          ${JAVA_HOME:-PATH 上的 java}（$JAVA_VERSION）"
  info "  Android SDK  $SDK_DIR"
  info "  build-tools  ${BUILD_TOOLS_DIR:-未找到}${BUILD_TOOLS_DIR:+（apksigner / aapt2）}"
  info "  Gradle 缓存  ${GRADLE_USER_HOME:-系统默认}"
  info "  产品版本     ${version:-?}（gradle.properties 的 agentreader.version）"
  info "  签名         $signing_line"
}

# ── main ───────────────────────────────────────────────────────────────────────
setup_jdk
setup_caches

if [ "$DO_INIT_KEYSTORE" = 1 ]; then
  init_keystore
fi

setup_sdk
signing_state
preflight

if [ "$DO_CHECK" = 1 ]; then
  step "工具链体检"
  print_environment
  info ""
  ok "可以编译：./build-apk.sh $VARIANT"
  exit 0
fi

step "编译 :app-android:$([ "$DO_BUNDLE" = 1 ] && echo bundle || echo assemble)$VARIANT_CAP"
info "  JDK ${JAVA_HOME:-PATH}｜SDK $SDK_DIR"
if [ "$VARIANT" = release ] && [ "$SIGN_READY" = 0 ]; then
  warn "没配 release keystore，这次 release 会退回 debug 签名（和手机上那个 debug 包同签名，可覆盖安装）。"
  info "     要正式签名：./build-apk.sh --init-keystore"
fi

run_build
find_artifact
report

if [ "$DO_INSTALL" = 1 ]; then
  do_install "$ARTIFACT_ABS" "$PKG_NAME"
fi

elapsed=$((SECONDS - START_SECONDS))
info ""
ok "完成，用时 $((elapsed / 60)) 分 $((elapsed % 60)) 秒。"
