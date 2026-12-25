#!/usr/bin/env bash
# publish-android.sh 的文件层回归：正常发布、--check 零改动、各类拒绝且不留残余。
set -euo pipefail

script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
publish=$script_dir/../publish-android.sh
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
for tool in jq flock sha256sum; do
    command -v "$tool" >/dev/null 2>&1 || { echo "缺少 $tool" >&2; exit 1; }
done

root=$tmp/data/downloads
site=https://downloads.example
CERT=$(printf 'AB:%s\n' "$(printf 'AB%.0s' {1..31})")
mkdir -p "$root/.history"

# record <code> <version> <apk> [origin] [cert]：生成与 publish-android.ps1 同格式的发布记录。
record() {
    local code=$1 version=$2 apk=$3 origin=${4:-$site} cert=${5:-$CERT} changelog=${6:-}
    [[ -n $changelog ]] || changelog='["测试条目"]'
    jq -n --argjson code "$code" --arg version "$version" --arg origin "$origin" \
        --argjson size "$(stat -c%s "$apk")" --arg sha "$(sha256sum < "$apk" | cut -d' ' -f1)" \
        --arg cert "$cert" --arg published "$(date -u +%Y-%m-%dT%H:%M:%SZ)" --argjson changelog "$changelog" \
        '{versionCode: $code, versionName: $version,
          apkUrl: ($origin + "/downloads/yunmenhu-android-v" + $version + "-" + ($code | tostring) + ".apk"),
          size: $size, sha256: $sha, publishedAt: $published, minSdk: 24, minAndroid: "Android 7.0",
          minWebView: 111, changelog: $changelog, certificateSha256: $cert}'
}
# stage <目录> <记录文件> <apk>：模拟 CI 上传到暂存目录的内容。
stage() {
    local dir=$1 rec=$2 apk=$3 name
    name=$(jq -r '.apkUrl' "$rec" | sed 's#.*/##')
    mkdir -p "$dir"
    cp -- "$apk" "$dir/$name"
    cp -- "$rec" "$dir/record.json"
    (cd "$dir" && sha256sum "$name" record.json > SHA256SUMS)
}
snapshot() { (cd "$root" && sha256sum latest.json yunmenhu-android-latest.apk .history/*.json | sha256sum | cut -d' ' -f1); }
expect_reject() {
    local expect=$1 staging=$2 before; shift 2
    before=$(snapshot)
    if bash "$publish" --staging "$staging" --site "$site" --root "$root" "$@" >"$tmp/reject.log" 2>&1; then
        echo "应当失败但成功了：$expect" >&2; exit 1
    fi
    grep -q -- "$expect" "$tmp/reject.log" || { echo "错误信息不符，期望包含 [$expect]：" >&2; cat "$tmp/reject.log" >&2; exit 1; }
    [[ ! -e $root/.history/pending.json ]] || { echo "拒绝后残留 pending.json" >&2; exit 1; }
    [[ $(snapshot) == "$before" ]] || { echo "拒绝后目录被改动：$expect" >&2; exit 1; }
}

# 初始状态：1.0.0（10）已发布。
initial=$tmp/initial.apk; head -c 5000 /dev/urandom > "$initial"
record 10 1.0.0 "$initial" > "$root/.history/10.json"
cp -- "$root/.history/10.json" "$root/latest.json"
cp -- "$initial" "$root/yunmenhu-android-v1.0.0-10.apk"
cp -- "$initial" "$root/yunmenhu-android-latest.apk"

# 正常发布 1.1.0（11）。
next=$tmp/next.apk; head -c 7000 /dev/urandom > "$next"
record 11 1.1.0 "$next" > "$tmp/11.json"
stg=$tmp/stage-ok; stage "$stg" "$tmp/11.json" "$next"
bash "$publish" --staging "$stg" --site "$site" --root "$root" > "$tmp/ok.log"
grep -q '发布完成' "$tmp/ok.log"
cmp "$root/latest.json" "$root/.history/11.json"
cmp "$root/yunmenhu-android-v1.1.0-11.apk" "$next"
cmp "$root/yunmenhu-android-latest.apk" "$next"
cmp "$root/yunmenhu-android-v1.0.0-10.apk" "$initial"
[[ ! -e $root/.history/pending.json ]]
leftovers=$(ls -A "$root" | grep -v -x '.history' | grep -E '^\.|\.tmp$' || true); [[ -z $leftovers ]] || { echo "发布后残留临时文件：$leftovers" >&2; exit 1; }
[[ $(stat -c%a "$root/latest.json") == 644 && $(stat -c%a "$root/yunmenhu-android-latest.apk") == 644 ]]
[[ $(stat -c%a "$root/.history/11.json") == 600 ]]

# --check：有效的 1.2.0（12）只校验，不改动。
newer=$tmp/newer.apk; head -c 8000 /dev/urandom > "$newer"
record 12 1.2.0 "$newer" > "$tmp/12.json"
stg_check=$tmp/stage-check; stage "$stg_check" "$tmp/12.json" "$newer"
before=$(snapshot)
bash "$publish" --staging "$stg_check" --site "$site" --root "$root" --check > "$tmp/check.log"
grep -q -- '--check：未改动任何文件' "$tmp/check.log"
[[ $(snapshot) == "$before" ]]
[[ ! -e $root/yunmenhu-android-v1.2.0-12.apk ]]
# --check 对无效输入同样拒绝，且不改动。
expect_reject '必须高于当前版本' "$stg" --check

# 拒绝场景。
same=$tmp/same.apk; head -c 9000 /dev/urandom > "$same"
record 11 1.1.0 "$same" > "$tmp/11-again.json"
stg=$tmp/stage-same; stage "$stg" "$tmp/11-again.json" "$same"; expect_reject '必须高于当前版本 11' "$stg"
record 9 0.9.0 "$same" > "$tmp/9.json"
stg=$tmp/stage-lower; stage "$stg" "$tmp/9.json" "$same"; expect_reject '必须高于当前版本 11' "$stg"
record 15 1.5.0 "$same" > "$root/.history/15.json"   # 历史最高编号高于当前清单
stg=$tmp/stage-12; stage "$stg" "$tmp/12.json" "$newer"; expect_reject '必须高于历史最高版本 15' "$stg"
rm -- "$root/.history/15.json"
other_cert=$(printf 'CD:%s\n' "$(printf 'CD%.0s' {1..31})")
record 12 1.2.0 "$newer" "$site" "$other_cert" > "$tmp/12-cert.json"
stg=$tmp/stage-cert; stage "$stg" "$tmp/12-cert.json" "$newer"; expect_reject '签名身份与当前发布不一致' "$stg"
record 12 1.2.0 "$newer" https://other.example > "$tmp/12-url.json"
stg=$tmp/stage-url; stage "$stg" "$tmp/12-url.json" "$newer"; expect_reject 'apkUrl 与站点源或版本文件名不符' "$stg"
record 12 1.2.0 "$newer" "$site" "$CERT" '[]' > "$tmp/12-notes.json"
stg=$tmp/stage-notes; stage "$stg" "$tmp/12-notes.json" "$newer"; expect_reject '记录字段' "$stg"
record 12 1.2.0 "$newer" > "$tmp/12-sha.json"
stg=$tmp/stage-sha; stage "$stg" "$tmp/12-sha.json" "$newer"
jq '.sha256 = "0000000000000000000000000000000000000000000000000000000000000000"' "$stg/record.json" > "$stg/record.new"
mv -- "$stg/record.new" "$stg/record.json"
(cd "$stg" && sha256sum yunmenhu-android-v1.2.0-12.apk record.json > SHA256SUMS)
expect_reject '安装包摘要与记录不符' "$stg"
record 12 1.2.0 "$newer" > "$tmp/12-size.json"
stg=$tmp/stage-size; stage "$stg" "$tmp/12-size.json" "$newer"
jq '.size = 1' "$stg/record.json" > "$stg/record.new"; mv -- "$stg/record.new" "$stg/record.json"
(cd "$stg" && sha256sum yunmenhu-android-v1.2.0-12.apk record.json > SHA256SUMS)
expect_reject '安装包大小与记录不符' "$stg"
stg=$tmp/stage-corrupt; stage "$stg" "$tmp/12.json" "$newer"
printf 'x' >> "$stg/yunmenhu-android-v1.2.0-12.apk"; expect_reject '安装包大小与记录不符' "$stg"
record 13 1.3.0 "$newer" > "$tmp/13.json"
stg=$tmp/stage-pending; stage "$stg" "$tmp/13.json" "$newer"
before=$(snapshot); touch "$root/.history/pending.json"   # 未完成事务必须阻断发布且不得被清除
if bash "$publish" --staging "$stg" --site "$site" --root "$root" >"$tmp/reject.log" 2>&1; then echo "应当拒绝存在 pending.json 的发布" >&2; exit 1; fi
grep -q '未完成的发布事务' "$tmp/reject.log" || { cat "$tmp/reject.log" >&2; exit 1; }
[[ -e $root/.history/pending.json ]] || { echo "pending.json 不应被脚本清除" >&2; exit 1; }
rm -- "$root/.history/pending.json"
[[ $(snapshot) == "$before" && ! -e $root/yunmenhu-android-v1.3.0-13.apk ]] || { echo "拒绝 pending 后目录被改动" >&2; exit 1; }
cp -- "$root/latest.json" "$tmp/latest.bak"; jq '.versionCode = 10' "$root/latest.json" > "$tmp/latest.mod"; cp -- "$tmp/latest.mod" "$root/latest.json"
stg=$tmp/stage-inconsistent; stage "$stg" "$tmp/13.json" "$newer"; expect_reject 'latest.json 与历史记录不一致' "$stg"; cp -- "$tmp/latest.bak" "$root/latest.json"
stg=$tmp/stage-http; stage "$stg" "$tmp/13.json" "$newer"
if bash "$publish" --staging "$stg" --site http://downloads.example --root "$root" >/dev/null 2>&1; then echo '应当拒绝非 HTTPS 站点源' >&2; exit 1; fi
stg=$tmp/stage-norecord; mkdir -p "$stg"; cp -- "$newer" "$stg/yunmenhu-android-v1.3.0-13.apk"; expect_reject '缺少 record.json' "$stg"

# 多次拒绝后目录仍可正常发布 1.3.0（13）。
record 13 1.3.0 "$newer" > "$tmp/13.json"
stg=$tmp/stage-13; stage "$stg" "$tmp/13.json" "$newer"
bash "$publish" --staging "$stg" --site "$site" --root "$root" > "$tmp/ok13.log"
cmp "$root/latest.json" "$root/.history/13.json"
cmp "$root/yunmenhu-android-latest.apk" "$newer"
[[ $(jq -r .versionCode "$root/latest.json") == 13 ]]
[[ ! -e $root/.history/pending.json ]]

printf 'Android 发布脚本：正常发布、--check 零改动、12 类拒绝且无残余，验证通过。\n'
