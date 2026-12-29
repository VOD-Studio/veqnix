#!/usr/bin/env bash
set -euo pipefail
src=$(cd "$(dirname "$0")/.." && pwd)
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
mkdir -p "$tmp/scripts"/{deploy/lxq-dt,release}
echo 'printf "%s\n" "$@"' > "$tmp/scripts/deploy/lxq-dt/deploy.sh"
run() { bash "$src/deploy-artifacts.sh" "$tmp" "$1" abcdef0 1.2.3; }
notice=$tmp/scripts/release/site-notice.txt
marker=$tmp/scripts/release/site-hotfix
for mode in frontend-only backend-only full; do
    if run "$mode"; then exit 1; fi
    echo valid > "$notice"
    normal=$(run "$mode")
    [[ $normal == *--release-notice* && $normal == *--version* && $normal != *--hotfix* ]]
    if [[ $mode == frontend-only ]]; then [[ $normal != *--backend-dir* ]]; fi
    if [[ $mode == backend-only ]]; then [[ $normal != *--frontend-pkg* ]]; fi
    touch "$marker"
    if run "$mode"; then exit 1; fi
    rm "$notice"
    hotfix=$(run "$mode")
    [[ $hotfix == *--hotfix* && $hotfix != *--release-notice* ]]
    rm "$marker"
done

# 复用发布函数，用本地静态文件模拟新版本及公告失败恢复，不连接生产服务。
[[ $(uname -s) == Linux ]] || exit 0
source <(sed -n '/^site_snapshot()/,/^prepare_release()/ { /^prepare_release()/!p; }
    /^deploy_frontend_only()/,/^}/p; /^publish()/,/^}/p' "$src/deploy.sh")
LXQ_ROOT=$tmp
SCRIPT_DIR=$tmp/scripts/deploy/lxq-dt
releases=$tmp/releases
base=$releases/aaaaaaa
mkdir -p "$base/site" "$tmp/dist"
cp "$src/publish-frontend.sh" "$base/"
read_pointer() { if [[ $1 == current-release ]]; then echo aaaaaaa; fi; }
write_pointer() { echo "$2" > "$tmp/$1"; }
release_id() { [[ $1 =~ ^[0-9a-f]{7,64}$ ]]; }
check_frontend() { test -s "$1"; }
fail() { echo "$*" >&2; exit 1; }
log() { echo "$*"; }
verify_service() { [[ $(site_version "$1") == "$(cat "$tmp/nginx/html/index.html")" ]]; }
publish_notice() { [[ $version != 1.2.5 ]]; }
pack() {
    echo "$1" > "$tmp/dist/index.html"
    tar -C "$tmp" -czf "$2" dist
}
echo 1.2.3 > "$base/version"
pack 1.2.3 "$base/frontend.tar.gz"
frontend_pkg=$tmp/frontend.tar.gz
echo '{}' > "$tmp/scripts/release/changelog.json"
version=1.2.4 commit=bbbbbbb
pack "$version" "$frontend_pkg"
deploy_frontend_only
deploy_frontend_only
[[ $(site_version "$base") == 1.2.4 && $(cat "$tmp/current-frontend") == bbbbbbb ]]
version=1.2.5 commit=ccccccc
pack "$version" "$frontend_pkg"
if (deploy_frontend_only); then exit 1; fi
[[ $(site_version "$base") == 1.2.4 && $(cat "$tmp/nginx/html/index.html") == 1.2.4 ]]
