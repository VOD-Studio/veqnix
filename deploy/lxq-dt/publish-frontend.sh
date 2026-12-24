#!/usr/bin/env bash
set -euo pipefail

FRONTEND_ROOT=$1
NGINX_ROOT=$2
HTML_DIR=$NGINX_ROOT/html
FRONTEND_MANIFEST_DIR=$NGINX_ROOT/.frontend-releases
[[ -s $FRONTEND_ROOT/index.html && -z $(find "$FRONTEND_ROOT" -type l -print -quit) ]]
mkdir -p -- "$HTML_DIR" "$FRONTEND_MANIFEST_DIR"
DEPLOY_TMP=$(mktemp -d "$FRONTEND_MANIFEST_DIR/.prepare.XXXXXXXX")
FRONTEND_STAGE=
trap 'if [[ -n $FRONTEND_STAGE ]]; then rm -rf -- "$FRONTEND_STAGE"; fi; rm -rf -- "$DEPLOY_TMP"' EXIT

frontend_manifest() (
    cd -- "$1"
    find . -path './.publish.*' -prune -o -type f \
        ! -path './index.html.gz' ! -path './index.html.br' -print0 | LC_ALL=C sort -z
)

current=$FRONTEND_MANIFEST_DIR/current
previous=$FRONTEND_MANIFEST_DIR/previous
older=$FRONTEND_MANIFEST_DIR/older
next=$DEPLOY_TMP/next
expired=$DEPLOY_TMP/expired

# HTML_DIR 已挂载在 Nginx 中。同一文件系统分阶段铺资源，最后原子替换 index。
FRONTEND_STAGE=$(mktemp -d "$HTML_DIR/.publish.XXXXXXXX")
cp -a -- "$FRONTEND_ROOT/." "$FRONTEND_STAGE/"
frontend_manifest "$FRONTEND_STAGE" > "$next"
if [[ ! -f $current ]]; then frontend_manifest "$HTML_DIR" > "$current"; fi

if [[ -f $older && -f $previous ]]; then
    LC_ALL=C sort -zu "$next" "$current" "$previous" > "$DEPLOY_TMP/retained"
    LC_ALL=C comm -z -23 "$older" "$DEPLOY_TMP/retained" > "$expired"
fi

while IFS= read -r -d '' file; do
    [[ $file != ./index.html ]] || continue
    target=$HTML_DIR/$file
    install -d -m 0755 -- "$(dirname -- "$target")"
    mv -fT -- "$FRONTEND_STAGE/$file" "$target"
done < "$next"

rm -f -- "$HTML_DIR/index.html.gz" "$HTML_DIR/index.html.br"
mv -fT -- "$FRONTEND_STAGE/index.html" "$HTML_DIR/index.html"

if [[ -f $previous ]]; then cp -- "$previous" "$older"; fi
cp -- "$current" "$previous"
mv -f -- "$next" "$current"
if [[ -f $expired ]]; then
    while IFS= read -r -d '' file; do
        [[ $file == ./* && "/$file/" != *'/../'* && $file != ./index.html ]] || continue
        rm -f -- "$HTML_DIR/$file" || printf '旧前端资源清理失败：%s\n' "$file" >&2
    done < "$expired"
fi
