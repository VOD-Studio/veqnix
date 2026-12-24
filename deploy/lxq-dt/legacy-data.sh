#!/usr/bin/env bash
# Capture and verify the LXQ data required for the first Docker cutover.
set -Eeuo pipefail
umask 077
export LC_ALL=C

readonly database=monomer-lxq-cloud
readonly accounts=(lxq_ai_ro lxq_migrate lxq_runtime)
readonly source_root=$(realpath -m -- "${LXQ_LEGACY_ROOT:-/opt/lxq-dt}")
readonly source_etc=$(realpath -m -- "${LXQ_LEGACY_ETC:-/etc/lxq-dt}")
readonly redis_container=lxq-redis
readonly kizuna_container=lxq-kizuna
readonly source_socket="${LXQ_LEGACY_MYSQL_SOCKET:-/var/lib/mysql/mysql.sock}"
readonly -a archives=(mysql.sql.gz mysql-users.sql mysql-grants.sql app.tar.gz kizuna.tar.gz redis.tar.gz config.tar.gz)
work=
error_log=
trap 'if [[ -n $work ]]; then rm -rf -- "$work"; fi' EXIT

die() { printf 'LXQ data: %s\n' "$*" >&2; exit 1; }
say() { printf 'LXQ data: %s\n' "$*"; }

usage() {
    cat <<'EOF'
用法:
  legacy-data.sh capture stage|final <新建的绝对备份目录>
  legacy-data.sh verify <备份目录>
  legacy-data.sh restore-files <备份目录> app|kizuna|redis|config <新建的绝对目标目录>
  legacy-data.sh restore-mysql <备份目录> <Docker Compose MySQL 容器 ID 或名称>
  legacy-data.sh verify-mysql <备份目录> <Docker Compose MySQL 容器 ID 或名称>

stage 可用于有流量时的隔离恢复演练。MySQL 与 Kizuna 分别取得一致快照。
final 前由部署操作者关闭 LXQ 入口、停机 lxq-dt 与 lxq-kizuna、停止其他写入者，
并保持 Redis 服务可用，以便脚本同步保存 RDB。final 另存业务表的精确行数和校验和。
备份含生产数据与凭据，使用 root 专用目录，例如 /var/backups/lxq-dt/。
EOF
}

source_mysql() {
    mysql --defaults-file=/dev/null --no-login-paths --protocol=SOCKET \
        --socket="$source_socket" --user=root --batch --skip-column-names \
        --raw --binary-mode --skip-force --skip-reconnect \
        --init-command="SET time_zone = '+00:00'" "$@"
}

target_mysql() {
    docker exec -i "$target" sh -ceu '
        MYSQL_PWD="$(cat /run/secrets/mysql-root-password)"
        export MYSQL_PWD
        exec mysql --defaults-file=/dev/null --no-login-paths --protocol=SOCKET \
            --user=root --batch --skip-column-names --raw --binary-mode --skip-force \
            --skip-reconnect --init-command="SET time_zone = \"+00:00\"" "$@"
    ' sh "$@"
}

private_backup() {
    local path owner_mode
    path=$(realpath -e -- "$1") || die "备份目录不存在"
    [[ -d $path ]] || die "备份路径必须为目录"
    owner_mode=$(stat -c '%u:%a' -- "$path")
    [[ $owner_mode == 0:700 ]] || die "备份目录必须是 root 所有且权限为 0700"
    printf '%s\n' "$path"
}

verify_backup() {
    local backup=$1 mode
    mode=$(<"$backup/mode")
    [[ $mode == stage || $mode == final ]] || die "备份模式无效"
    ( cd "$backup"; sha256sum --strict --status --check SHA256SUMS ) ||
        die "备份校验失败"
    gzip -t "$backup/mysql.sql.gz"
    say "备份 SHA-256 和 MySQL 压缩包校验通过 ($mode)"
}

capture_accounts() {
    local user lookup replace
    : > "$work/mysql-users.sql"
    : > "$work/mysql-grants.sql"
    for user in "${accounts[@]}"; do
        lookup="'$user'@'127.0.0.1'"
        replace="s/\x60$user\x60@\x60127\.0\.0\.1\x60/\x60$user\x60@\x60%\x60/g"
        source_mysql --execute "SHOW CREATE USER $lookup" |
            sed -e "$replace" -e 's/$/;/' >> "$work/mysql-users.sql"
        source_mysql --execute "SHOW GRANTS FOR $lookup" |
            sed -e "$replace" -e 's/$/;/' >> "$work/mysql-grants.sql"
    done
}

capture_integrity() {
    # Lists are generated from the source names. An extra table on the target
    # also changes the inventory query result.
    source_mysql --database="$database" > "$work/mysql-integrity.sql" <<'SQL'
SELECT 'SELECT TABLE_TYPE, TABLE_NAME, ENGINE, ROW_FORMAT FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() ORDER BY BINARY TABLE_NAME;';
SELECT CONCAT('SELECT ', QUOTE(TABLE_NAME), ', COUNT(*) FROM ',
    CHAR(96), REPLACE(TABLE_NAME, CHAR(96), REPEAT(CHAR(96), 2)), CHAR(96), ';',
    ' CHECKSUM TABLE ', CHAR(96), REPLACE(TABLE_NAME, CHAR(96), REPEAT(CHAR(96), 2)),
    CHAR(96), ' EXTENDED;')
  FROM information_schema.TABLES
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE'
  ORDER BY BINARY TABLE_NAME;
SELECT 'SELECT version, filename, sha256, state, applied_at FROM schema_migrations ORDER BY version;';
SQL
    source_mysql --database="$database" < "$work/mysql-integrity.sql" > "$work/mysql-integrity.tsv"
    [[ -s $work/mysql-integrity.tsv ]] || die "未取得业务表校验结果"
}

capture_redis() {
    local redis_data status tries
    redis_data=$(podman inspect --format '{{range .Mounts}}{{if eq .Destination "/data"}}{{.Source}}{{end}}{{end}}' "$redis_container")
    [[ -d $redis_data ]] || die "未找到旧 Redis /data 挂载"
    podman exec "$redis_container" redis-cli --raw INFO persistence | tr -d '\r' |
        awk -F: '$1 == "aof_enabled" && $2 == "0" { ok=1 } END { exit !ok }' ||
        die "旧 Redis 启用了 AOF 或无法读取持久化状态"
    [[ $(podman exec "$redis_container" redis-cli --raw CONFIG GET dir) == $'dir\n/data' &&
       $(podman exec "$redis_container" redis-cli --raw CONFIG GET dbfilename) == $'dbfilename\ndump.rdb' ]] ||
        die "旧 Redis 未使用 /data/dump.rdb"

    if [[ $mode == final ]]; then
        [[ $(podman exec "$redis_container" redis-cli --raw SAVE) == OK ]] || die "Redis SAVE 失败"
    else
        status=$(podman exec "$redis_container" redis-cli --raw BGSAVE)
        [[ $status == 'Background saving started' || ${status,,} == *'background save already in progress'* ]] ||
            die "Redis BGSAVE 失败"
        for ((tries = 0; tries < 60; tries++)); do
            status=$(podman exec "$redis_container" redis-cli --raw INFO persistence | tr -d '\r')
            if awk -F: '$1 == "rdb_bgsave_in_progress" && $2 == "0" { ok=1 } END { exit !ok }' <<< "$status"; then
                break
            fi
            sleep 1
        done
        (( tries < 60 )) || die "等待 Redis BGSAVE 超时"
        awk -F: '$1 == "rdb_last_bgsave_status" && $2 == "ok" { ok=1 } END { exit !ok }' <<< "$status" ||
            die "Redis BGSAVE 未完成"
    fi
    podman exec "$redis_container" redis-check-rdb /data/dump.rdb > "$work/redis-rdb-check.txt" ||
        die "Redis RDB 检查失败"
    tar --numeric-owner -czf "$work/redis.tar.gz" -C "$redis_data" dump.rdb
}

capture_kizuna() {
    local from="$source_root/kizuna" copy="$work/kizuna-copy"
    mkdir -- "$copy"
    [[ -s $from/state/keys.json && -s $from/state/kizuna.db && -s $from/config/config-streaming.yaml ]] ||
        die "缺少联邦签名密钥、SQLite 或运行配置"
    tar --numeric-owner --acls --xattrs \
        --exclude='state/kizuna.db' --exclude='state/kizuna.db-*' -cf - -C "$from" config state |
        tar --numeric-owner --acls --xattrs -xpf - -C "$copy"
    # SQLite backup reads committed pages visible through WAL as part of the snapshot.
    python3 - "$from/state/kizuna.db" "$copy/state/kizuna.db" <<'PY'
import pathlib
import sqlite3
import sys

source = pathlib.Path(sys.argv[1]).resolve()
with sqlite3.connect(source.as_uri() + '?mode=ro', uri=True, timeout=10) as current:
    with sqlite3.connect(sys.argv[2], timeout=10) as snapshot:
        current.backup(snapshot)
        if snapshot.execute('PRAGMA quick_check').fetchall() != [('ok',)]:
            raise SystemExit('Kizuna SQLite quick_check failed')
PY
    chown --reference="$from/state/kizuna.db" -- "$copy/state/kizuna.db"
    chmod --reference="$from/state/kizuna.db" -- "$copy/state/kizuna.db"
    tar --numeric-owner --acls --xattrs -czf "$work/kizuna.tar.gz" -C "$copy" config state
    rm -rf -- "$copy"
}

capture() {
    local requested=$1 parent dest running app_state integrity_files=()
    [[ $requested = /* ]] || die "备份目录必须是绝对路径"
    mkdir -p -m 0700 -- "$(dirname -- "$requested")"
    parent=$(private_backup "$(dirname -- "$requested")")
    dest="$parent/$(basename -- "$requested")"
    [[ $dest != "$source_root" && $dest != "$source_root/"* &&
       $dest != "$source_etc" && $dest != "$source_etc/"* ]] || die "备份必须与业务目录分开"
    [[ ! -e $dest && ! -L $dest ]] || die "备份目录已存在"
    exec 9>"$parent/.lxq-capture.lock"
    flock -n 9 || die "已有 LXQ 备份正在执行"
    work=$(mktemp -d "$parent/.lxq-capture.XXXXXXXX")
    printf '%s\n' "$mode" > "$work/mode"

    if [[ $mode == final ]]; then
        app_state=$(systemctl show --property=ActiveState --value lxq-dt.service)
        running=$(podman inspect --format '{{.State.Running}}' "$kizuna_container")
        [[ $app_state == inactive && $running == false ]] || die "最终备份要求旧后端和联邦容器已停止"
        local writers
        writers=$(source_mysql --execute "
            SELECT COUNT(*) FROM information_schema.PROCESSLIST
             WHERE USER IN ('lxq_migrate','lxq_runtime')
        ")
        [[ $writers == 0 ]] || die "旧 MySQL 仍有 LXQ 写账号连接"
    fi

    local non_transactional
    non_transactional=$(source_mysql --execute "
        SELECT COUNT(*) FROM information_schema.TABLES
         WHERE TABLE_SCHEMA = '$database' AND TABLE_TYPE = 'BASE TABLE' AND ENGINE <> 'InnoDB'
    ")
    [[ $non_transactional == 0 ]] || die "发现非 InnoDB 表，需要专门的锁表备份"
    mysqldump --defaults-file=/dev/null --no-login-paths --protocol=SOCKET \
        --socket="$source_socket" --user=root --default-character-set=utf8mb4 \
        --single-transaction --quick --routines --events --triggers --hex-blob \
        --no-tablespaces --set-gtid-purged=OFF --order-by-primary --databases "$database" |
        gzip > "$work/mysql.sql.gz"
    capture_accounts
    if [[ $mode == final ]]; then
        capture_integrity
        integrity_files=(mysql-integrity.sql mysql-integrity.tsv)
    fi
    capture_redis
    capture_kizuna
    tar --numeric-owner --acls --xattrs -czf "$work/app.tar.gz" -C "$source_root/data" .
    tar --numeric-owner --acls --xattrs -czf "$work/config.tar.gz" -C "$source_etc" .
    (
        cd "$work"
        sha256sum -- mode "${archives[@]}" redis-rdb-check.txt "${integrity_files[@]}" > SHA256SUMS
    )
    verify_backup "$work"
    mv -T --no-clobber -- "$work" "$dest"
    [[ ! -e $work ]] || die "目标在捕获期间被创建，备份未发布"
    work=
    say "备份保存于 $dest"
}

restore_files() {
    local backup=$1 section=$2 requested=$3 parent dest
    [[ $section == app || $section == kizuna || $section == redis || $section == config ]] || die "未知数据类别"
    [[ $requested = /* ]] || die "恢复目标必须为绝对路径"
    parent=$(realpath -e -- "$(dirname -- "$requested")") || die "恢复目标上级目录不存在"
    dest="$parent/$(basename -- "$requested")"
    [[ ! -e $dest && ! -L $dest ]] || die "文件恢复只接受不存在的目标目录"
    work=$(mktemp -d "$parent/.lxq-restore.XXXXXXXX")
    tar --numeric-owner --acls --xattrs -xzpf "$backup/$section.tar.gz" -C "$work"
    mv -T --no-clobber -- "$work" "$dest"
    [[ ! -e $work ]] || die "目标已在恢复期间被创建"
    work=
    say "已恢复 $section 到 $dest"
}

compare_mysql() {
    local backup=$1 user lookup expected
    : > "$work/mysql-users.sql"
    : > "$work/mysql-grants.sql"
    for user in "${accounts[@]}"; do
        lookup="'$user'@'%'"
        target_mysql --execute "SHOW CREATE USER $lookup" 2>>"$error_log" |
            sed -e 's/$/;/' >> "$work/mysql-users.sql"
        target_mysql --execute "SHOW GRANTS FOR $lookup" 2>>"$error_log" |
            sed -e 's/$/;/' >> "$work/mysql-grants.sql"
    done
    for expected in mysql-users.sql mysql-grants.sql; do
        cmp -s "$backup/$expected" "$work/$expected" ||
            die "恢复后的 MySQL 账号或授权不匹配 ($expected)，参见 $error_log"
    done
    if [[ $(<"$backup/mode") == final ]]; then
        target_mysql --database="$database" < "$backup/mysql-integrity.sql" \
            > "$work/mysql-integrity.tsv" 2>>"$error_log" || die "目标表校验失败，参见 $error_log"
        cmp -s "$backup/mysql-integrity.tsv" "$work/mysql-integrity.tsv" ||
            die "恢复后的业务表清单、精确行数、校验和或迁移历史不匹配，参见 $error_log"
        say "业务表清单、精确行数、校验和和迁移历史一致"
    fi
    say "MySQL 账号认证和授权与源一致"
}

mysql_action() {
    local action=$1 backup=$2 existing
    [[ $target =~ ^[[:alnum:]][[:alnum:]_.-]*$ ]] || die "无效的容器名称或 ID"
    docker inspect --type container \
        --format '{{index .Config.Labels "com.docker.compose.service"}} {{.State.Running}}' \
        "$target" | grep -qx 'mysql true' ||
        die "目标 MySQL 容器未运行"
    work=$(mktemp -d)
    error_log=$(mktemp "$backup/.mysql-$action.XXXXXXXX")
    if [[ $action == restore ]]; then
        existing=$(target_mysql --execute "
            SELECT
                (SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME NOT IN
                    ('information_schema','mysql','performance_schema','sys','$database'))
                + (SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = '$database')
                + (SELECT COUNT(*) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = '$database')
                + (SELECT COUNT(*) FROM information_schema.EVENTS WHERE EVENT_SCHEMA = '$database')
                + (SELECT COUNT(*) FROM mysql.user WHERE user IN ('lxq_ai_ro','lxq_migrate','lxq_runtime'))
        " 2>>"$error_log") || die "无法检查目标 MySQL，参见 $error_log"
        [[ $existing == 0 ]] || die "目标 MySQL 必须是空实例，避免覆盖现有业务数据或账号"
        target_mysql < "$backup/mysql-users.sql" 2>>"$error_log" ||
            die "恢复 MySQL 账号失败，参见 $error_log"
        gzip -dc "$backup/mysql.sql.gz" |
            target_mysql 2>>"$error_log" || die "恢复 MySQL 业务库失败，参见 $error_log"
        target_mysql < "$backup/mysql-grants.sql" 2>>"$error_log" ||
            die "恢复 MySQL 授权失败，参见 $error_log"
    fi
    compare_mysql "$backup"
    rm -f -- "$error_log"
}

case "${1:-}" in
    -h|--help|'') usage; exit 0 ;;
esac
[[ $EUID == 0 ]] || die "请使用 root 管理备份"
case "$1" in
    capture)
        [[ $# == 3 && ( $2 == stage || $2 == final ) ]] || { usage >&2; exit 2; }
        mode=$2
        capture "$3"
        ;;
    verify)
        [[ $# == 2 ]] || { usage >&2; exit 2; }
        archive=$(private_backup "$2")
        verify_backup "$archive"
        ;;
    restore-files)
        [[ $# == 4 ]] || { usage >&2; exit 2; }
        archive=$(private_backup "$2")
        verify_backup "$archive"
        restore_files "$archive" "$3" "$4"
        ;;
    restore-mysql|verify-mysql)
        [[ $# == 3 ]] || { usage >&2; exit 2; }
        archive=$(private_backup "$2")
        verify_backup "$archive"
        target=$3
        mysql_action "${1%-mysql}" "$archive"
        ;;
    *) usage >&2; exit 2 ;;
esac
