#!/usr/bin/env bash
# 仅在 GitHub 托管的临时 Linux 测试机上运行。使用独立测试库，不接触部署凭据。
set -euo pipefail
[[ ${CI_HOST:-} == github-hosted && ${RUNNER_OS:-} == Linux ]]
temp=$(mktemp -d)
trap 'rm -rf -- "$temp"' EXIT
node scripts/site-release.mjs pack "$temp/notice"
version=$(head -n 1 "$temp/notice")
script=deploy/lxq-dt/release-notice.sh
if bash "$script" "invalid" "$temp/notice"; then exit 1; fi
if bash "$script" "$version" <(printf "%s\nXX\nff\n" "$version"); then exit 1; fi
bash "$script" "$version" "$temp/notice" > "$temp/notice.sql"
sudo systemctl start mysql
export MYSQL_PWD=root
mysql -uroot -e 'CREATE DATABASE release_notice_test CHARACTER SET utf8mb4'
db=(mysql -uroot -N -B --default-character-set=utf8mb4 release_notice_test)
sed -n '/^CREATE TABLE `sys_notice` (/,/^).*;$/p' sql/monomer/baseline/V040__initial_schema.sql | "${db[@]}"
[[ $("${db[@]}" < "$temp/notice.sql") == 1 ]]
[[ $("${db[@]}" -e "SELECT COUNT(*) FROM sys_notice WHERE notice_type='2' AND status='0' AND HEX(notice_title)=UPPER('$(sed -n '2p' "$temp/notice")') AND HEX(notice_content)=UPPER('$(sed -n '3p' "$temp/notice")')") == 1 ]]
"${db[@]}" -e "UPDATE sys_notice SET status='1'"
[[ $("${db[@]}" < "$temp/notice.sql") == 1 ]]
[[ $("${db[@]}" -e "SELECT status FROM sys_notice") == 1 ]]
