#!/usr/bin/env bash
# 本地全栈预览（docker-compose.preview.yml）的空库初始化：在 mysql 容器内执行。
# 用法（仓库根目录，mysql 已启动；可重复执行，已登记的版本会跳过）：
#   docker compose -f deploy/dev/docker-compose.preview.yml exec -T mysql bash -s < deploy/dev/init-preview-db.sh
#
# 与 deploy/lxq-dt/migrate-db.sh 的空库路径保持一致：V040 基线 + migrations/ 全部增量，
# 逐个登记 schema_migrations（版本/文件名/sha256/状态），之后 migrate-db.sh --check 或正式迁移都能接上。
# 另建 AI 只读账号 lxq_ai_ro（compose 里 AI_READONLY_DB_* 指向它）和默认管理员 admin / admin123（手册 §3 步骤 2）。
set -euo pipefail
export MYSQL_PWD="${MYSQL_ROOT_PASSWORD:?mysql 容器未设置 MYSQL_ROOT_PASSWORD}"
DB=monomer-lxq-cloud
SQL=${SQL_DIR:-/sql}
BASELINE_VERSION=40

mysqlc() { mysql --protocol=socket -uroot --default-character-set=utf8mb4 --binary-mode --batch --raw --skip-column-names "$@"; }

mysqlc --execute="CREATE DATABASE IF NOT EXISTS \`$DB\` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;"
mysqlc --database="$DB" --execute="CREATE TABLE IF NOT EXISTS schema_migrations (
    version INT UNSIGNED NOT NULL PRIMARY KEY,
    filename VARCHAR(255) NOT NULL,
    sha256 CHAR(64) NOT NULL,
    state ENUM('running', 'applied') NOT NULL,
    started_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    applied_at TIMESTAMP NULL DEFAULT NULL
) ENGINE=InnoDB;"

files=("$SQL/baseline/V040__initial_schema.sql")
for file in "$SQL"/migrations/*.sql; do
    name=${file##*/}
    [[ "$name" != .gitkeep ]] || continue
    files+=("$file")
done

applied=$(mysqlc --database="$DB" --execute="SELECT COUNT(*) FROM schema_migrations WHERE state = 'applied';")
for index in "${!files[@]}"; do
    file=${files[index]}
    version=$((BASELINE_VERSION + index))
    name=${file##*/}
    if [[ "$(mysqlc --database="$DB" --execute="SELECT COUNT(*) FROM schema_migrations WHERE version = $version AND state = 'applied';")" == 1 ]]; then
        continue
    fi
    checksum=$(sha256sum < "$file")
    echo "[$version] $name"
    mysqlc --database="$DB" --execute="INSERT INTO schema_migrations (version, filename, sha256, state)
        VALUES ($version, '$name', '${checksum%% *}', 'running')
        ON DUPLICATE KEY UPDATE filename = VALUES(filename), sha256 = VALUES(sha256), state = 'running', started_at = CURRENT_TIMESTAMP, applied_at = NULL;"
    mysqlc --database="$DB" < "$file"
    mysqlc --database="$DB" --execute="UPDATE schema_migrations SET state = 'applied', applied_at = CURRENT_TIMESTAMP
        WHERE version = $version AND state = 'running';"
done

AI_RO_PASS="${AI_READONLY_DB_PASSWORD:-preview-ro-only}"
mysqlc --execute="CREATE USER IF NOT EXISTS 'lxq_ai_ro'@'%' IDENTIFIED BY '${AI_RO_PASS}';
    GRANT SELECT ON \`$DB\`.* TO 'lxq_ai_ro'@'%'; FLUSH PRIVILEGES;"
# 管理员：预留 user_id=1 + 管理员角色 1；哈希为 admin123 的 BCrypt（RuoYi 默认值）。已存在则跳过。
mysqlc --database="$DB" --execute="INSERT INTO sys_user (user_id, dept_id, user_name, nick_name, email, password, email_verified, pwd_update_date)
    SELECT 1, 100, 'admin', '平台管理员', 'admin@lxq.local', '\$2a\$10\$7JB720yubVSZvUI0rEqK/.VqGOZTH.ulu33dHOiBE8ByOhJIrdAu2', '1', NOW()
    FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE user_id = 1);
    INSERT IGNORE INTO sys_user_role (user_id, role_id) VALUES (1, 1);"

echo "done: $(mysqlc --database="$DB" --execute="SELECT CONCAT('applied=', COUNT(*), ' max=V', MAX(version)) FROM schema_migrations WHERE state = 'applied';") (before this run: applied=$applied)"
