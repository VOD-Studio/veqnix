#!/usr/bin/env bash
set -euo pipefail
umask 077

script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
version=0.4.1
root=${LXQ_ROOT:-/opt/lxq-dt}
config_dir=$root/kizuna/config
state_dir=$root/kizuna/state
env_file=${LXQ_ETC:-/etc/lxq-dt}/kizuna.env
fail() { printf 'Kizuna：%s\n' "$*" >&2; exit 1; }

verify_archive() {
    local arch=$1 checksum actual
    case "$arch" in
        amd64) checksum=7cd4c038fd11ad34861b0aaa36a679732d688d3c83893bf33783fb108c3c8776 ;;
        arm64) checksum=d93f6999c9e091cd0b1769846d65a7ea3a93d752f153fae76913596f85a372d6 ;;
        *) fail "不支持的平台 $arch" ;;
    esac
    archive=$script_dir/vendor/kizuna/kizuna_${version}_linux_$arch.tar.gz
    [[ -s $archive ]] || fail '缺少仓库内的 Kizuna 制品'
    actual=$(sha256sum < "$archive")
    [[ ${actual%% *} == "$checksum" ]] || fail 'Kizuna 制品 SHA-256 不匹配'
    archive_sha=$checksum
}

build_image() (
    local arch tag ca build_dir
    case $(uname -m) in
        x86_64) arch=amd64 ;;
        aarch64) arch=arm64 ;;
        *) fail '不支持的 CPU 架构' ;;
    esac
    verify_archive "$arch"
    tag=lxq-kizuna:$version-$arch-web-ready
    if ! docker --host unix:///var/run/docker.sock image inspect "$tag" >/dev/null 2>&1; then
        for ca in /etc/pki/tls/certs/ca-bundle.crt /etc/ssl/certs/ca-certificates.crt; do
            [[ ! -s $ca ]] || break
        done
        [[ -s $ca ]] || fail '缺少宿主机 CA 信任证书'
        build_dir=$(mktemp -d)
        trap 'rm -rf -- "$build_dir"' EXIT
        tar -xzf "$archive" -C "$build_dir" kizuna
        install -m 0644 -- "$ca" "$build_dir/ca-certificates.crt"
        chmod 0755 "$build_dir/kizuna"
        cat > "$build_dir/wait-for-app.sh" <<'EOF'
#!/bin/sh
set -eu
if [ "${1:-}" = serve ]; then
    while ! wget -T 4 -qO- 'http://web:9299/forum/browse/posts?pageNum=1&pageSize=1' |
        grep -Eq '"code"[[:space:]]*:[[:space:]]*200[,}]'; do
        sleep 2
    done
fi
exec /usr/local/bin/kizuna "$@"
EOF
        chmod 0755 "$build_dir/wait-for-app.sh"
        cat > "$build_dir/Dockerfile" <<'EOF'
FROM busybox:1.37.0-musl
COPY kizuna /usr/local/bin/kizuna
COPY ca-certificates.crt /etc/ssl/certs/ca-certificates.crt
USER 65532:65532
COPY wait-for-app.sh /usr/local/bin/wait-for-app
ENTRYPOINT ["/usr/local/bin/wait-for-app"]
EOF
        docker --host unix:///var/run/docker.sock build --network=none \
            --label "io.lxq.kizuna.release-sha=$archive_sha" -t "$tag" "$build_dir" >&2
    fi
    [[ $(docker --host unix:///var/run/docker.sock image inspect \
        --format '{{index .Config.Labels "io.lxq.kizuna.release-sha"}}' "$tag") == "$archive_sha" ]] ||
        fail '现有镜像与仓库中的发布制品不一致'
    printf '%s\n' "$tag"
)

init_config() {
    local domain=$1 public_origin=$2 secret
    [[ $domain =~ ^[A-Za-z0-9][A-Za-z0-9.-]*$ &&
        $public_origin =~ ^https?://[A-Za-z0-9][A-Za-z0-9.-]*(:[0-9]+)?$ ]] || fail '无效的 Kizuna 域名或站点 URL'
    install -d -m 0750 -o root -g 65532 -- "$config_dir"
    install -d -m 0700 -o 65532 -g 65532 -- "$state_dir" "$state_dir/snapshots"
    if [[ ! -s $config_dir/adapter-secret ]]; then
        openssl rand -hex 32 > "$config_dir/adapter-secret"
        chown 65532:65532 "$config_dir/adapter-secret"
    fi
    if [[ ! -s $config_dir/config-streaming.yaml ]]; then
        sed -e "s#@LXQ_DOMAIN@#$domain#g" -e "s#@LXQ_PUBLIC_ORIGIN@#$public_origin#g" \
            "$script_dir/kizuna-config.yml.template" > "$config_dir/config-streaming.yaml"
        chown 65532:65532 "$config_dir/config-streaming.yaml"
    fi
    if [[ ! -s $env_file ]]; then
        secret=$(cat "$config_dir/adapter-secret")
        [[ $secret =~ ^[[:xdigit:]]{64}$ ]] || fail '无效的 Kizuna 适配密钥'
        cat > "$env_file" <<EOF
LXQ_IM_FEDERATION_ENABLED=true
LXQ_IM_FEDERATION_DOMAIN=$domain
LXQ_IM_FEDERATION_ADAPTER_SECRET=$secret
LXQ_IM_FEDERATION_CONTROL_SECRET=$secret
EOF
    fi
}

# 输出 media.allowed_mime 块列表中的类型，每行一个。
list_mime() {
    awk '
        { sub(/\r$/, "") }
        /^[^[:space:]#]/ { media = /^media:/; listing = 0; next }
        !media { next }
        /^[[:space:]]+allowed_mime:/ { listing = 1; next }
        !listing || /^[[:space:]]*(#.*)?$/ { next }
        /^[[:space:]]*-[[:space:]]/ {
            sub(/^[[:space:]]*-[[:space:]]+/, ""); sub(/[[:space:]]+#.*$/, ""); sub(/[[:space:]]+$/, "")
            gsub(/["\047]/, ""); print tolower($0); next
        }
        { listing = 0 }
    ' "$1"
}

# 把模板新增的媒体类型补进存量配置；只增不删，保留 peers 等现场改动。
sync_config() {
    local config=$config_dir/config-streaming.yaml template=$script_dir/kizuna-config.yml.template missing staged
    [[ -s $config ]] || fail "缺少边车配置 $config"
    missing=$(LC_ALL=C comm -13 <(list_mime "$config" | LC_ALL=C sort -u) <(list_mime "$template" | LC_ALL=C sort -u))
    [[ -n $missing ]] || return 0
    grep -Eq '^media:[[:space:]]*(#.*)?$' "$config" &&
        grep -Eq '^[[:space:]]+allowed_mime:[[:space:]]*(#.*)?$' "$config" ||
        fail "$config 的 media.allowed_mime 不是块列表，请手工补充：${missing//$'\n'/ }"
    staged=$(mktemp "$config_dir/.config-streaming.XXXXXXXX")
    if ! MISSING=$missing awk '
        function flush(   i, n, items) {
            n = split(ENVIRON["MISSING"], items, "\n")
            for (i = 1; i <= n; i++) print indent "- " items[i]
            pending = 0
        }
        # 缓冲空行与注释：列表结束后才知道它们属于列表还是后续配置。
        pending && /^[[:space:]]*(#.*)?$/ { held = held $0 "\n"; next }
        pending && !/^[[:space:]]*-[[:space:]]/ { flush() }
        { printf "%s", held; held = "" }
        /^[^[:space:]#]/ { media = /^media:/ }
        media && /^[[:space:]]+allowed_mime:/ {
            match($0, /^[[:space:]]+/); indent = substr($0, 1, RLENGTH) "  "; pending = 1
        }
        pending && /^[[:space:]]*-[[:space:]]/ { match($0, /^[[:space:]]*/); indent = substr($0, 1, RLENGTH) }
        { print }
        END { if (pending) flush(); printf "%s", held }
    ' "$config" > "$staged" ||
        [[ -n $(LC_ALL=C comm -13 <(list_mime "$staged" | LC_ALL=C sort -u) <(list_mime "$template" | LC_ALL=C sort -u)) ]]; then
        rm -f -- "$staged"
        fail "无法合并 $config 的媒体类型，原文件未改动"
    fi
    chown --reference="$config" -- "$staged"
    chmod --reference="$config" -- "$staged"
    mv -fT -- "$staged" "$config"
    printf 'Kizuna：已补充媒体类型 %s\n' "${missing//$'\n'/ }"
}

sync_adapter() {
    local config=$config_dir/config-streaming.yaml staged
    # 只迁移旧模板的固定内网地址，保留现场自定义地址。
    if grep -Eq '^  adapter_url: http://app:9299/internal/kizuna/adapter/v1[[:space:]]*$' "$config"; then
        staged=$(mktemp "$config_dir/.config-streaming.XXXXXXXX")
        sed -E 's|^(  adapter_url: http://)app(:9299/internal/kizuna/adapter/v1[[:space:]]*)$|\1web\2|' "$config" > "$staged"
        chown --reference="$config" -- "$staged"
        chmod --reference="$config" -- "$staged"
        mv -fT -- "$staged" "$config"
    fi
}

case ${1:-} in
    verify) verify_archive amd64; verify_archive arm64 ;;
    build) build_image ;;
    init) [[ $# == 3 ]] || fail '用法：kizuna.sh init <域名> <站点 URL>'; init_config "$2" "$3" ;;
    sync) sync_config ;;
    adapter) sync_adapter ;;
    *) fail '用法：kizuna.sh verify | build | init <域名> <站点 URL> | sync' ;;
esac
