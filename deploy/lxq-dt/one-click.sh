#!/usr/bin/env bash
set -euo pipefail
umask 077

[[ $(uname -s) == Linux && $EUID == 0 ]] || {
    printf '请以 root 在 Linux Docker 主机运行 one-click.sh。\n' >&2
    exit 1
}
if (($#)); then
    printf '用法：sudo bash deploy/lxq-dt/one-click.sh\n'
    [[ $1 == --help || $1 == -h ]]
    exit
fi
unset DOCKER_CONTEXT DOCKER_HOST
docker=(docker --host unix:///var/run/docker.sock)
"${docker[@]}" info --format '{{.ServerVersion}}' >/dev/null
"${docker[@]}" compose version >/dev/null
repo=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)
export LXQ_ROOT=$(realpath -m -- "${LXQ_ROOT:-/opt/lxq-dt}")
export LXQ_ETC=$(realpath -m -- "${LXQ_ETC:-/etc/lxq-dt}")
project=${LXQ_PROJECT_NAME:-lxq-dt}
runtime_env=${LXQ_RUNTIME_ENV:-$LXQ_ETC/compose.env}
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT

fail() { printf 'LXQ 初始化失败：%s\n' "$*" >&2; exit 1; }
lock_id=$(printf '%s' "$LXQ_ROOT" | sha256sum | cut -d ' ' -f 1)
exec 7>"/run/lock/lxq-bootstrap-$lock_id"
flock -n 7 || fail '已有初始化或源码发布正在执行'

initialize_paths() {
    local ip
    [[ ! -e $LXQ_ROOT/monomer.jar && ! -e /etc/systemd/system/lxq-dt.service ]] ||
        fail '检测到旧版 LXQ。请先使用数据迁移手册'
    if [[ ! -f $LXQ_ROOT/.fresh-init ]]; then
        [[ ! -d $LXQ_ROOT || -z $(find "$LXQ_ROOT" -mindepth 1 -maxdepth 1 -print -quit) ]] ||
            fail "数据目录已存在且来源未确认：$LXQ_ROOT"
        install -d -m 0755 -- "$LXQ_ROOT"
        touch "$LXQ_ROOT/.fresh-init"
    fi

    install -d -m 0700 -- "$LXQ_ETC"
    install -d -m 0755 -- "$LXQ_ROOT/data/uploadPath" "$LXQ_ROOT/data/downloads" "$LXQ_ROOT/data/app-links" "$LXQ_ROOT/logs" "$LXQ_ROOT/nginx/html"
    install -d -m 0700 -- "$LXQ_ROOT/mysql" "$LXQ_ROOT/redis"
    ip=$(ip -4 route get 1.1.1.1 2>/dev/null | awk '{for (i=1;i<NF;i++) if ($i=="src") print $(i+1); exit}' || true)
    local port=${LXQ_WEB_PORT:-8080}
    local origin=${LXQ_PUBLIC_ORIGIN:-http://${ip:-127.0.0.1}:$port}
    local domain=${origin#*://}
    domain=${domain%%:*}
    [[ $origin =~ ^https?://[A-Za-z0-9][A-Za-z0-9.-]*(:[0-9]+)?$ ]] || fail 'LXQ_PUBLIC_ORIGIN 无效'
    [[ $port =~ ^[0-9]{1,5}$ ]] && ((10#$port >= 1 && 10#$port <= 65535)) || fail 'LXQ_WEB_PORT 无效'
    if [[ ! -f $runtime_env ]]; then
        cat > "$runtime_env" <<EOF
LXQ_WEB_BIND=${LXQ_WEB_BIND:-0.0.0.0}
LXQ_WEB_PORT=$port
LXQ_PUBLIC_ORIGIN=$origin
EOF
    fi

    if [[ ! -s $LXQ_ETC/mysql-root-password ]]; then
        openssl rand -hex 32 > "$LXQ_ETC/mysql-root-password"
    fi
    if [[ ! -s $LXQ_ETC/database.env ]]; then
        cat > "$LXQ_ETC/database.env" <<EOF
MYSQL_USER=lxq_runtime
MYSQL_PASSWORD=$(openssl rand -hex 24)
AI_READONLY_DB_USER=lxq_ai_ro
AI_READONLY_DB_PASSWORD=$(openssl rand -hex 24)
EOF
    fi
    if [[ ! -s $LXQ_ETC/migration.cnf ]]; then
        cat > "$LXQ_ETC/migration.cnf" <<EOF
[client]
host=127.0.0.1
port=3306
user=lxq_migrate
password=$(openssl rand -hex 24)
EOF
    fi
    if [[ ! -s $LXQ_ETC/music.env ]]; then
        cat > "$LXQ_ETC/music.env" <<EOF
MUSIC_STREAM_SIGNING_KEY=$(openssl rand -hex 32)
MUSIC_CREDENTIAL_KEY=$(openssl rand -hex 32)
EOF
    fi
    if [[ ! -s $LXQ_ETC/app.env ]]; then
        cat > "$LXQ_ETC/app.env" <<EOF
APP_CONFIG_ENCRYPTION_KEY=$(openssl rand -hex 32)
JWT_SECRET=$(openssl rand -hex 32)
MAIL_CONFIG_ENCRYPTION_KEY=$(openssl rand -hex 32)
HR_SHARE_SECRET=$(openssl rand -hex 32)
EOF
    fi
    bash "$repo/deploy/lxq-dt/kizuna.sh" init "$domain" "$origin"
}

initialize_accounts() {
    local runtime_pass ai_pass migrate_pass
    runtime_pass=$(sed -n 's/^MYSQL_PASSWORD=//p' "$LXQ_ETC/database.env")
    ai_pass=$(sed -n 's/^AI_READONLY_DB_PASSWORD=//p' "$LXQ_ETC/database.env")
    migrate_pass=$(sed -n 's/^password=//p' "$LXQ_ETC/migration.cnf")
    for pass in "$runtime_pass" "$ai_pass" "$migrate_pass"; do
        [[ $pass =~ ^[[:xdigit:]]{48}$ ]] || fail '初始 MySQL 密钥格式无效'
    done

    "${compose[@]}" up -d --no-recreate --wait --wait-timeout 180 mysql
    "${compose[@]}" exec -T mysql sh -ec '
        export MYSQL_PWD="$(cat /run/secrets/mysql-root-password)"
        exec mysql --protocol=socket -u root
    ' <<EOF
CREATE USER IF NOT EXISTS 'lxq_runtime'@'%' IDENTIFIED BY '$runtime_pass';
CREATE USER IF NOT EXISTS 'lxq_ai_ro'@'%' IDENTIFIED BY '$ai_pass';
CREATE USER IF NOT EXISTS 'lxq_migrate'@'%' IDENTIFIED BY '$migrate_pass';
GRANT ALL PRIVILEGES ON \`monomer-lxq-cloud\`.* TO 'lxq_runtime'@'%';
GRANT SELECT ON \`monomer-lxq-cloud\`.* TO 'lxq_ai_ro'@'%';
GRANT ALL PRIVILEGES ON \`monomer-lxq-cloud\`.* TO 'lxq_migrate'@'%';
EOF
    if [[ ! -s $LXQ_ROOT/kizuna/state/keys.json ]]; then
        "${compose[@]}" run --rm --no-deps kizuna keys init --config /etc/kizuna/config-streaming.yaml
    fi
    touch "$LXQ_ROOT/.compose-enabled"
}

project_containers=$("${docker[@]}" ps -aq --filter "label=com.docker.compose.project=$project")
if [[ -n $project_containers ]]; then
    mysql_container=$("${docker[@]}" ps -aq \
        --filter "label=com.docker.compose.project=$project" \
        --filter "label=com.docker.compose.service=mysql")
    [[ $mysql_container =~ ^[0-9a-f]+$ ]] || fail "Compose 项目 $project 已存在，请为另一套实例指定不同项目名"
    target=$("${docker[@]}" inspect --format '{{range .Mounts}}{{if eq .Destination "/var/lib/mysql"}}{{.Source}}{{end}}{{end}}' "$mysql_container")
    secret=$("${docker[@]}" inspect --format '{{range .Mounts}}{{if eq .Destination "/run/secrets/mysql-root-password"}}{{.Source}}{{end}}{{end}}' "$mysql_container")
    [[ $target == "$LXQ_ROOT/mysql" && $secret == "$LXQ_ETC/mysql-root-password" ]] ||
        fail "Compose 项目 $project 已关联其他数据目录"
fi
if [[ ! -f $LXQ_ROOT/.compose-enabled ]]; then initialize_paths; fi
commit=$(git -c "safe.directory=$repo" -C "$repo" rev-parse HEAD)
if [[ ! -f $LXQ_ROOT/releases/$commit/commit ]]; then
    mkdir -- "$tmp/source"
    git -c "safe.directory=$repo" -C "$repo" archive "$commit" | tar -x -C "$tmp/source"
    "${docker[@]}" run --rm --mount "type=bind,src=$tmp/source,dst=/workspace" -w /workspace \
        "${LXQ_MAVEN_IMAGE:-maven:3.9.9-eclipse-temurin-17}" \
        mvn -B clean package -Dmaven.test.skip=true -pl lxq-monomer -am
    "${docker[@]}" run --rm --mount "type=bind,src=$tmp/source,dst=/workspace" -w /workspace/lxq-monomer-ui \
        "${LXQ_NODE_IMAGE:-node:20.18.1-bookworm}" \
        sh -ec 'npm ci && npm run release:check && npm run build:prod'
    version=$(sed -nE 's/^[[:space:]]*"currentVersion"[[:space:]]*:[[:space:]]*"([0-9]+\.[0-9]+\.[0-9]+)".*$/\1/p' \
        "$tmp/source/release/changelog.json")
    md5sum "$tmp/source/lxq-monomer/target/monomer.jar" > "$tmp/source/lxq-monomer/target/monomer.jar.md5"
    tar czf "$tmp/frontend.tar.gz" -C "$tmp/source/lxq-monomer-ui" dist
    bash "$tmp/source/deploy/lxq-dt/deploy.sh" --prepare-only --commit "$commit" --version "$version" \
        --backend-dir "$tmp/source/lxq-monomer/target" --frontend-pkg "$tmp/frontend.tar.gz"
fi
release=$LXQ_ROOT/releases/$commit
if [[ ! -f $LXQ_ROOT/.compose-enabled ]]; then
    export LXQ_APP_IMAGE=lxq-monomer:$commit
    export LXQ_KIZUNA_IMAGE
    LXQ_KIZUNA_IMAGE=$(cat "$release/kizuna-image")
    compose=("${docker[@]}" compose --env-file "$runtime_env" -p "$project" -f "$release/compose.yml")
    initialize_accounts
fi
bash "$repo/deploy/lxq-dt/deploy.sh" --activate "$commit"
rm -f -- "$LXQ_ROOT/.fresh-init"
