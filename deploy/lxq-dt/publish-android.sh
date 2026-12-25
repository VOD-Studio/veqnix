#!/usr/bin/env bash
# 在部署主机上把云门户 Android 正式包发布到 data/downloads，供 .github/workflows/android.yml 经 SSH 调用。
# 与 scripts/publish-android.ps1 的 Publish 语义一致：排它锁、前置校验、.history/pending.json、
# 不可变版本包、历史记录、稳定直链、latest.json；所有写入都是同目录临时文件 + 原子重命名。
# 本脚本只做文件层校验（摘要、记录、历史）；证书、包名和版本由 CI 在上传前用 apksigner/aapt2 核过。
#
# 用法：publish-android.sh --staging <目录> --site <https://站点源> [--root <downloads 目录>] [--check]
#   staging 目录须包含：yunmenhu-android-v<版本>-<编号>.apk、record.json、SHA256SUMS（前两者的 sha256）
#   --check 只做全部前置校验，不改动任何文件。
set -euo pipefail
umask 077

root=/opt/lxq-dt/data/downloads
staging=
site=
check=0

usage() {
    cat <<'EOF'
用法:
  publish-android.sh --staging <目录> --site <https://站点源> [--root <downloads 目录>] [--check]
  staging 目录须包含 yunmenhu-android-v<版本>-<编号>.apk、record.json、SHA256SUMS
EOF
}
log() { printf '[%s] %s\n' "$(date '+%F %T %z')" "$*"; }
fail() { printf 'Android 发布失败：%s\n' "$*" >&2; exit 1; }
field() { jq -r "$1 // empty" "$record"; }
cert_of() { jq -r '.certificateSha256 // empty' "$1" | tr -d ':' | tr 'a-f' 'A-F'; }
sha_of() { sha256sum < "$1" | cut -d' ' -f1; }
# atomic <mode> <src> <dst>：复制到目标同目录的隐藏临时文件，核对摘要后原子重命名。
atomic() {
    local mode=$1 src=$2 dst=$3 tmp
    tmp=$(dirname -- "$dst")/.$(basename -- "$dst").tmp
    cp -- "$src" "$tmp"
    chmod "$mode" "$tmp"
    [[ $(sha_of "$src") == "$(sha_of "$tmp")" ]] || { rm -f -- "$tmp"; fail "复制后摘要不符：$dst"; }
    sync -f "$tmp" 2>/dev/null || true
    mv -fT -- "$tmp" "$dst"
}

while [[ $# -gt 0 ]]; do
    case $1 in
        --staging) staging=${2:?}; shift 2 ;;
        --site) site=${2:?}; shift 2 ;;
        --root) root=${2:?}; shift 2 ;;
        --check) check=1; shift ;;
        -h|--help) usage; exit 0 ;;
        *) usage >&2; fail "未知参数：$1" ;;
    esac
done
[[ -n $staging && -n $site ]] || { usage >&2; exit 2; }
site=${site%/}
[[ $site =~ ^https://[A-Za-z0-9.-]+(:[0-9]+)?$ ]] || fail "站点源须为 HTTPS 源：$site"
for tool in jq sha256sum flock realpath; do
    command -v "$tool" >/dev/null 2>&1 || fail "部署主机缺少 $tool"
done
staging=$(realpath -m -- "$staging")
[[ -d $staging ]] || fail "暂存目录不存在：$staging"
record=$staging/record.json
[[ -s $record ]] || fail "缺少 record.json"
jq -e 'type == "object"' "$record" >/dev/null 2>&1 || fail "record.json 不是 JSON 对象"

code=$(field .versionCode)
version=$(field .versionName)
size=$(field .size)
sha=$(field .sha256)
cert=$(field .certificateSha256 | tr -d ':' | tr 'a-f' 'A-F')
apk_url=$(field .apkUrl)
name="yunmenhu-android-v$version-$code.apk"
[[ $code =~ ^[1-9][0-9]*$ ]] || fail "versionCode 无效：$code"
[[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fail "versionName 无效：$version"
[[ $size =~ ^[1-9][0-9]*$ ]] || fail "size 无效：$size"
[[ $sha =~ ^[0-9a-f]{64}$ ]] || fail "sha256 无效"
[[ $cert =~ ^[0-9A-F]{64}$ ]] || fail "certificateSha256 无效"
[[ $apk_url == "$site/downloads/$name" ]] || fail "apkUrl 与站点源或版本文件名不符：$apk_url"
jq -e '(.minSdk | type == "number" and . >= 1)
       and (.minAndroid | type == "string" and length > 0)
       and (.minWebView == 111)
       and (.publishedAt | type == "string" and test("^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z$"))
       and (.changelog | type == "array" and length >= 1 and length <= 50
            and all(.[]; type == "string" and length > 0 and length <= 500))' "$record" >/dev/null \
    || fail "记录字段 minSdk/minAndroid/minWebView/publishedAt/changelog 无效"

apk=$staging/$name
[[ -s $apk ]] || fail "缺少版本文件 $name"
[[ $(stat -c%s "$apk") == "$size" ]] || fail "安装包大小与记录不符"
[[ $(sha_of "$apk") == "$sha" ]] || fail "安装包摘要与记录不符"
[[ -s $staging/SHA256SUMS ]] || fail "缺少 SHA256SUMS"
(cd "$staging" && sha256sum -c --strict --quiet SHA256SUMS) || fail "SHA256SUMS 校验失败"

root=$(realpath -m -- "$root")
history=$root/.history
[[ -d $root && -d $history ]] || fail "下载目录或发布历史不存在：$root"
[[ ! -e $history/pending.json ]] || fail "存在未完成的发布事务，请先 Recover 或 Restore"
[[ ! -e $history/paused ]] || fail "发布已暂停，请先 Restore"
[[ -f $root/latest.json ]] || fail "缺少 latest.json"
current=$(jq -r '.versionCode // empty' "$root/latest.json")
[[ $current =~ ^[1-9][0-9]*$ ]] || fail "当前 latest.json 的 versionCode 无效：$current"
[[ -f $history/$current.json ]] || fail "缺少当前版本的历史记录 $history/$current.json"
cmp -s "$root/latest.json" "$history/$current.json" || fail "latest.json 与历史记录不一致"
[[ $(cert_of "$root/latest.json") == "$cert" ]] || fail "签名身份与当前发布不一致"
current_name=$(jq -r '.apkUrl // empty' "$root/latest.json")
[[ $current_name =~ /yunmenhu-android-v[0-9]+\.[0-9]+\.[0-9]+-[0-9]+\.apk$ ]] || fail "当前 apkUrl 无效"
current_name=${current_name##*/}
[[ -s $root/$current_name ]] || fail "当前版本文件缺失：$current_name"
[[ $(sha_of "$root/$current_name") == "$(jq -r '.sha256' "$root/latest.json")" ]] || fail "当前版本文件与其记录不一致"
(( code > current )) || fail "versionCode 必须高于当前版本 $current"

highest=$current
for file in "$history"/[0-9]*.json; do
    [[ -e $file ]] || continue
    [[ $(basename -- "$file") =~ ^([0-9]+)\.json$ ]] || continue
    past=${BASH_REMATCH[1]}
    [[ $(cert_of "$file") == "$cert" ]] || fail "历史记录 $(basename -- "$file") 的证书不匹配"
    (( past > highest )) && highest=$past
done
(( code > highest )) || fail "versionCode 必须高于历史最高版本 $highest"
[[ ! -e $root/$name ]] || fail "版本文件已存在：$name"
[[ ! -e $history/$code.json ]] || fail "历史记录已存在：$code.json"
for file in "$root"/yunmenhu-android-v*.apk; do
    [[ -e $file ]] || continue
    [[ $(basename -- "$file") =~ -([0-9]+)\.apk$ ]] || fail "版本文件命名异常：$file"
    [[ -f $history/${BASH_REMATCH[1]}.json ]] || fail "存在没有发布记录的版本文件：$file"
done

log "预检通过：$version（$code）<- 当前 $current（历史最高 $highest），证书 ${cert:0:16}…，摘要 $sha"
if (( check )); then
    log "--check：未改动任何文件"
    exit 0
fi

exec 9>"$history/publish.lock"
flock -x -w 30 9 || fail "无法获取发布锁"
[[ ! -e $history/pending.json && ! -e $history/paused && $(jq -r '.versionCode' "$root/latest.json") == "$current" ]] \
    || fail "获取锁后发布状态已变化，请重新执行"

log "写入 .history/pending.json"
atomic 600 "$record" "$history/pending.json"
log "写入版本文件 $name"
atomic 644 "$apk" "$root/$name"
[[ $(sha_of "$root/$name") == "$sha" ]] || fail "版本文件写入后摘要不符"
log "写入历史记录 $code.json"
atomic 600 "$record" "$history/$code.json"
log "切换稳定直链"
atomic 644 "$root/$name" "$root/yunmenhu-android-latest.apk"
log "切换 latest.json"
atomic 644 "$record" "$root/latest.json"
rm -f -- "$history/pending.json"
log "发布完成：$version（$code）"
(cd "$root" && sha256sum latest.json yunmenhu-android-latest.apk "$name" ".history/$code.json")
