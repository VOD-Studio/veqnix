#!/usr/bin/env bash
# 构建并核验签名的 Android 正式包，供 .github/workflows/android.yml 使用，不负责发布。
# 用法：build-android-release.sh <输出目录> [Gradle 参数...]
# 环境变量：KEYSTORE_FILE KEYSTORE_PASSWORD KEY_ALIAS KEY_PASSWORD CERT_SHA256 ANDROID_HOME
set -euo pipefail

fail() { echo "::error::$1" >&2; exit 1; }

for name in KEYSTORE_FILE KEYSTORE_PASSWORD KEY_ALIAS KEY_PASSWORD CERT_SHA256 ANDROID_HOME; do
  [[ -n "${!name:-}" ]] || fail "缺少配置：$name"
done
[[ $# -ge 1 ]] || fail "缺少输出目录"
mkdir -p "$1"
output=$(cd "$1" && pwd)
shift

cd "$(dirname "${BASH_SOURCE[0]}")/../lxq-android"
[[ ! -e signing.properties ]] || fail "signing.properties 已存在，为避免覆盖已停止"
trap 'rm -f signing.properties' EXIT
# Properties 文件中的反斜杠需要转义，否则口令会被改写。
(umask 077; printf '%s=%s\n' \
  storeFile "${KEYSTORE_FILE//\\/\\\\}" storePassword "${KEYSTORE_PASSWORD//\\/\\\\}" \
  keyAlias "${KEY_ALIAS//\\/\\\\}" keyPassword "${KEY_PASSWORD//\\/\\\\}" > signing.properties)
./gradlew --no-daemon assembleRelease "$@"

apk=app/build/outputs/apk/release/app-release.apk
tools="$ANDROID_HOME/build-tools/35.0.0"
expected=$(tr -d ':' <<< "$CERT_SHA256" | tr 'A-F' 'a-f')
report=$("$tools/apksigner" verify --verbose --print-certs "$apk")
grep -qx 'Number of signers: 1' <<< "$report" || fail "需要唯一的签名证书"
actual=$(sed -nE 's/^Signer #1 certificate SHA-256 digest: ([a-f0-9]{64})$/\1/p' <<< "$report")
[[ -n "$actual" && "$actual" == "$expected" ]] || fail "签名证书与预期指纹不符"

badging=$("$tools/aapt2" dump badging "$apk")
package=$(sed -nE "s/^package: name='([^']+)'.*/\1/p" <<< "$badging")
code=$(sed -nE "s/^package: .* versionCode='([0-9]+)'.*/\1/p" <<< "$badging")
name=$(sed -nE "s/^package: .* versionName='([^']+)'.*/\1/p" <<< "$badging")
[[ "$package" == com.lxq.yunmenhu ]] || fail "包名不符：$package"
[[ "$code" =~ ^[1-9][0-9]*$ && "$name" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fail "版本信息无效：$name（$code）"
if grep -q '^application-debuggable' <<< "$badging"; then fail "正式包不能带可调试标记"; fi

file="yunmenhu-android-v${name}-${code}.apk"
cp "$apk" "$output/$file"
(cd "$output" && sha256sum "$file" > SHA256SUMS)
printf '### 云门户 Android %s（%s）\n\n```\n%s\n证书 %s\n```\n' \
  "$name" "$code" "$(cat "$output/SHA256SUMS")" "$actual" | tee -a "${GITHUB_STEP_SUMMARY:-/dev/null}"
