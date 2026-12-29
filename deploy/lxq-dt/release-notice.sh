#!/usr/bin/env bash
# 只生成 SQL。由持有站点部署锁的 deploy.sh 在版本探测成功后执行。
set -euo pipefail
version=${1:?缺少版本号}
file=${2:?缺少公告文件}
mapfile -t fields < "$file"
if [[ ! $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ || ${#fields[@]} != 3 ||
      ${fields[0]} != "$version" || ! ${fields[1]} =~ ^([a-f0-9]{2})+$ ||
      ! ${fields[2]} =~ ^[a-f0-9]+$ ]] || (( ${#fields[2]} % 2 )); then
    echo '公告缺失、编码非法或版本与部署包不一致' >&2
    exit 1
fi

# 同版本重试不覆盖管理员编辑或关闭的公告，也不重置公告已读记录。
cat <<SQL
INSERT INTO sys_notice (notice_title, notice_type, notice_content, status, create_by, create_time, remark)
SELECT CONVERT(UNHEX('${fields[1]}') USING utf8mb4), '2', UNHEX('${fields[2]}'), '0', '系统发布', NOW(), 'release:v$version'
FROM (SELECT 1) AS seed
LEFT JOIN sys_notice AS existing ON existing.remark = 'release:v$version'
WHERE existing.notice_id IS NULL;
SELECT COUNT(*) FROM sys_notice WHERE remark = 'release:v$version';
SQL
