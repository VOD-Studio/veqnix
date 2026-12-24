#!/usr/bin/env bash
set -euo pipefail

script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
export LXQ_TEST_WEBROOT=$tmp/nginx/html
export LXQ_TEST_REAL_MV
LXQ_TEST_REAL_MV=$(command -v mv)

mkdir -p "$tmp/bin" "$LXQ_TEST_WEBROOT/static/js"
printf 'first' > "$LXQ_TEST_WEBROOT/index.html"
printf 'first' > "$LXQ_TEST_WEBROOT/static/js/index-first.js"
printf 'old compressed entry' > "$LXQ_TEST_WEBROOT/index.html.gz"

cat > "$tmp/bin/mv" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
if [[ ${!#} == "$LXQ_TEST_WEBROOT/index.html" ]]; then
    [[ $(cat "$LXQ_TEST_WEBROOT/index.html") == "$LXQ_TEST_PREVIOUS" ]]
    [[ -s "$LXQ_TEST_WEBROOT/static/js/index-$LXQ_TEST_PREVIOUS.js" ]]
    [[ -s "$LXQ_TEST_WEBROOT/static/js/index-$LXQ_TEST_NEXT.js" ]]
    [[ ! -e "$LXQ_TEST_WEBROOT/index.html.gz" && ! -e "$LXQ_TEST_WEBROOT/index.html.br" ]]
fi
exec "$LXQ_TEST_REAL_MV" "$@"
EOF
chmod +x "$tmp/bin/mv"
export PATH="$tmp/bin:$PATH"

publish() {
    local name=$1 previous=$2
    local fixture=$tmp/package-$name
    mkdir -p "$fixture/static/js"
    printf '%s' "$name" > "$fixture/index.html"
    printf '%s' "$name" > "$fixture/static/js/index-$name.js"
    printf 'bundled compressed entry' > "$fixture/index.html.gz"
    LXQ_TEST_PREVIOUS="$previous" LXQ_TEST_NEXT="$name" \
        bash "$script_dir/../publish-frontend.sh" "$fixture" "$tmp/nginx"
    [[ $(cat "$LXQ_TEST_WEBROOT/index.html") == "$name" ]]
    [[ ! -e "$LXQ_TEST_WEBROOT/index.html.gz" ]]
}

publish second first
publish third second
[[ -s "$LXQ_TEST_WEBROOT/static/js/index-first.js" ]]
publish fourth third
[[ ! -e "$LXQ_TEST_WEBROOT/static/js/index-first.js" ]]
for name in second third fourth; do
    [[ -s "$LXQ_TEST_WEBROOT/static/js/index-$name.js" ]]
done
publish third fourth
[[ -s "$LXQ_TEST_WEBROOT/static/js/index-fourth.js" ]]

printf '前端资源保留、入口原子替换、预压缩入口清理和回滚验证通过。\n'
