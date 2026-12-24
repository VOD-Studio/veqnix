#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C
shopt -s nullglob dotglob
umask 077

SCRIPT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
SQL_DIR="$SCRIPT_DIR/../../sql/monomer"
DATABASE=monomer-lxq-cloud
BASELINE_VERSION=40
MYSQL_CNF=${LXQ_MIGRATION_MYSQL_CNF:-/etc/lxq-dt/migration.cnf}
BACKUP_DIR=${LXQ_MIGRATION_BACKUP_DIR:-/opt/lxq-dt/backup/database}
CHECK_ONLY=0

log() { printf '[database] %s\n' "$*"; }
fail() { log "$*" >&2; exit 1; }

while [[ $# -gt 0 ]]; do
    case "$1" in
        --sql-dir) [[ $# -ge 2 ]] || fail "--sql-dir 需要目录"; SQL_DIR="$2"; shift 2 ;;
        --check)   CHECK_ONLY=1; shift ;;
        *) fail "用法: bash migrate-db.sh [--check] [--sql-dir <目录>]" ;;
    esac
done

baseline="$SQL_DIR/baseline/V040__initial_schema.sql"
[[ -f "$baseline" && -s "$baseline" && ! -L "$baseline" ]] || fail "缺少基线文件: $baseline"
baseline_tables=$(sed -nE 's/^CREATE TABLE (IF NOT EXISTS )?`([a-z0-9_]+)`.*/\2/p' "$baseline")
[[ -n "$baseline_tables" ]] || fail "基线文件没有可识别的建表语句"
[[ -d "$SQL_DIR/migrations" ]] || fail "缺少迁移目录: $SQL_DIR/migrations"
files=("$baseline")
for file in "$SQL_DIR"/migrations/*; do
    name=${file##*/}
    [[ "$name" != .gitkeep ]] || continue
    [[ -f "$file" && -s "$file" && ! -L "$file" ]] || fail "迁移必须是非空 SQL 文件: $file"
    expected=$((BASELINE_VERSION + ${#files[@]}))
    [[ "$name" =~ ^V([0-9]{3})__[a-z][a-z0-9_]*\.sql$ ]] || fail "迁移文件名无效: $name"
    [[ $((10#${BASH_REMATCH[1]})) -eq $expected ]] || fail "期望版本 V$(printf '%03d' "$expected")，实际文件 $name"
    files+=("$file")
done

checksums=()
for file in "${files[@]}"; do
    checksum=$(sha256sum < "$file")
    checksums+=("${checksum%% *}")
done
if [[ $CHECK_ONLY -eq 1 ]]; then
    log "已校验 V040 基线及 $(("${#files[@]}" - 1)) 个增量文件"
    exit 0
fi

for command in flock gzip; do
    command -v "$command" >/dev/null || fail "缺少命令: $command"
done
[[ -f "$MYSQL_CNF" && -r "$MYSQL_CNF" && -O "$MYSQL_CNF" && ! -L "$MYSQL_CNF" ]] ||
    fail "请配置当前部署用户所有的 MySQL 客户端文件: $MYSQL_CNF"
mode=$(stat -c '%a' -- "$MYSQL_CNF")
[[ "$mode" == 600 || "$mode" == 400 ]] || fail "MySQL 客户端文件权限应为 600 或 400: $MYSQL_CNF"

mkdir -p -m 700 -- "$BACKUP_DIR"
exec 9>"$BACKUP_DIR/.migration.lock"
flock -n 9 || fail "已有数据库迁移正在执行"

client_prefix=()
client_cnf=$MYSQL_CNF
client_transport=()
if [[ -n ${LXQ_MIGRATION_COMPOSE_FILE:-} ]]; then
    client_prefix=(docker --host unix:///var/run/docker.sock compose
        -f "$LXQ_MIGRATION_COMPOSE_FILE" --env-file "${LXQ_MIGRATION_COMPOSE_ENV:?}"
        -p "${LXQ_MIGRATION_COMPOSE_PROJECT:?}" exec -T mysql)
    client_cnf=/run/secrets/migration.cnf
    client_transport=(--protocol=TCP --get-server-public-key)
    log "使用 Compose 内部 MySQL 客户端"
elif ! command -v mysql >/dev/null || ! command -v mysqldump >/dev/null; then
    command -v docker >/dev/null || fail "请安装 MySQL 8.4 的 mysql 和 mysqldump，或配置 Docker 客户端容器"
    image=${LXQ_MIGRATION_MYSQL_IMAGE:-mysql:8.4}
    if ! docker image inspect "$image" >/dev/null 2>&1; then
        docker pull "$image" >/dev/null || fail "无法拉取 MySQL 客户端镜像: $image"
    fi
    client_cnf=/run/lxq-migration.cnf
    client_prefix=(docker run --rm -i --network host
        --volume "$(realpath -- "$MYSQL_CNF"):$client_cnf:ro" "$image")
    client_transport=(--protocol=TCP)
    log "使用 Docker MySQL 客户端: $image"
fi

mysql_client=("${client_prefix[@]}" mysql "--defaults-file=$client_cnf" --no-login-paths "${client_transport[@]}" --connect-timeout=10
    --default-character-set=utf8mb4 --binary-mode --skip-force --skip-reconnect --batch --raw --skip-column-names)
dump_client=("${client_prefix[@]}" mysqldump "--defaults-file=$client_cnf" --no-login-paths "${client_transport[@]}")

query() {
    "${mysql_client[@]}" --database="$DATABASE" --execute "$1"
}

verify_baseline() {
    local table db_tables
    local -A present=()
    db_tables=$(query "SELECT TABLE_NAME FROM information_schema.TABLES
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE';")
    while IFS= read -r table; do
        [[ -z "$table" ]] || present["$table"]=1
    done <<< "$db_tables"
    while IFS= read -r table; do
        [[ ${present[$table]:-} ]] || fail "现有库不满足 V040 基线，缺少表 $table"
    done <<< "$baseline_tables"

    local column db_columns
    local -A columns=()
    db_columns=$(query "SELECT CONCAT(TABLE_NAME, '.', COLUMN_NAME) FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE();")
    while IFS= read -r column; do
        [[ -z "$column" ]] || columns["$column"]=1
    done <<< "$db_columns"
    for column in ai_message.attachments ai_message.reasoning_content ai_message.steps_json \
        ai_model_config.model_type ai_model_config.dimensions im_notify.detail_json im_group_member.muted \
        im_group_message.mention_json sys_user.im_signature sys_user.pat_suffix sys_user.email_verified \
        music_site_playlist.provider kb_document.chunk_strategy kb_document.chunk_params \
        kb_chunk.embedding_model kb_chunk.enabled kb_chunk.edited kb_chunk.image_id; do
        [[ ${columns[$column]:-} ]] || fail "现有库不满足 V040 基线，缺少列 $column"
    done
    [[ "$(query "SELECT COUNT(*) FROM sys_role_menu WHERE role_id = 109 AND menu_id IN (2108,2109,2110);")" == 3 ]] ||
        fail "现有库不满足 V040 基线，缺少 40 号 AI 模型按钮授权"
}

backup_database() {
    local stamp backup
    stamp=$(date -u '+%Y%m%dT%H%M%S%N')
    backup="$BACKUP_DIR/$DATABASE-$stamp.sql.gz"
    backup_tmp=$(mktemp "$BACKUP_DIR/.dump.XXXXXX")
    trap 'rm -f -- "$backup_tmp"' EXIT
    log "备份现有数据库"
    "${dump_client[@]}" --skip-force --default-character-set=utf8mb4 \
        --single-transaction --quick --skip-lock-tables --no-tablespaces --set-gtid-purged=OFF \
        --databases "$DATABASE" | gzip > "$backup_tmp" || fail "数据库备份失败"
    mv -- "$backup_tmp" "$backup"
    trap - EXIT
    log "备份已保存: $backup"

    local backups=("$BACKUP_DIR/$DATABASE-"*.sql.gz)
    local index
    for (( index=0; index < ${#backups[@]} - 2; index++ )); do
        rm -f -- "${backups[index]}"
    done
}

apply_sql() {
    local index=$1 version file
    version=$((BASELINE_VERSION + index))
    file=${files[index]}
    log "执行 ${file##*/}"
    query "INSERT INTO schema_migrations (version, filename, sha256, state)
        VALUES ($version, '${file##*/}', '${checksums[index]}', 'running');"
    "${mysql_client[@]}" --database="$DATABASE" < "$file" ||
        fail "${file##*/} 执行失败，版本 $version 已标记 running，请核对数据库与部署日志"
    if [[ $index -eq 0 ]]; then
        verify_baseline
    fi
    query "UPDATE schema_migrations SET state = 'applied', applied_at = CURRENT_TIMESTAMP
        WHERE version = $version AND state = 'running';"
}

schema_exists=$("${mysql_client[@]}" --execute "SELECT COUNT(*) FROM information_schema.SCHEMATA
    WHERE SCHEMA_NAME = '$DATABASE';")
if [[ "$schema_exists" == 0 ]]; then
    "${mysql_client[@]}" --execute "CREATE DATABASE IF NOT EXISTS \`$DATABASE\`
        DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;"
fi

has_history=$(query "SELECT COUNT(*) FROM information_schema.TABLES
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'schema_migrations';")
has_data=$(query "SELECT EXISTS (SELECT 1 FROM information_schema.TABLES
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME <> 'schema_migrations');")
if [[ "$has_history" == 0 ]]; then
    if [[ "$has_data" == 1 ]]; then
        verify_baseline
    fi
    query "CREATE TABLE IF NOT EXISTS schema_migrations (
        version INT UNSIGNED NOT NULL PRIMARY KEY,
        filename VARCHAR(255) NOT NULL,
        sha256 CHAR(64) NOT NULL,
        state ENUM('running', 'applied') NOT NULL,
        started_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
        applied_at TIMESTAMP NULL DEFAULT NULL
    ) ENGINE=InnoDB;"
fi

history=$(query "SELECT version, filename, sha256, state FROM schema_migrations ORDER BY version;")
next=0
if [[ -n "$history" ]]; then
    while IFS=$'\t' read -r version name checksum state; do
        [[ "$state" == applied ]] || fail "版本 $version 状态为 $state，请先处理上一次未完成的数据库迁移"
        [[ "$version" == "$((BASELINE_VERSION + next))" && $next -lt ${#files[@]} ]] ||
            fail "数据库台账与本次发布的版本序列不匹配: $version"
        [[ "$name" == "${files[next]##*/}" && "$checksum" == "${checksums[next]}" ]] ||
            fail "已应用的迁移文件发生变更: $name"
        next=$((next + 1))
    done <<< "$history"
elif [[ "$has_data" == 1 ]]; then
    if [[ "$has_history" == 1 ]]; then
        verify_baseline
    fi
    query "INSERT INTO schema_migrations (version, filename, sha256, state, applied_at)
        VALUES ($BASELINE_VERSION, '${baseline##*/}', '${checksums[0]}', 'applied', CURRENT_TIMESTAMP);"
    log "已核验现有数据库并登记 V040"
    next=1
fi

if [[ $next -eq ${#files[@]} ]]; then
    log "数据库已更新至 V$(printf '%03d' "$((BASELINE_VERSION + next - 1))")"
    exit 0
fi

if [[ "$has_data" == 1 ]]; then
    backup_database
fi
for (( index=next; index < ${#files[@]}; index++ )); do
    apply_sql "$index"
done
log "数据库已更新至 V$(printf '%03d' "$((BASELINE_VERSION + ${#files[@]} - 1))")"
