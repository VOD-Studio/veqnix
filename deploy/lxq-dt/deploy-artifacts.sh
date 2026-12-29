#!/usr/bin/env bash
# 两种制品传输方式使用同一套参数。公告缺失不能自动降级为热修复。
set -euo pipefail
work=$1 mode=$2 commit=$3 version=$4
bundle=$work/scripts
args=(--commit "$commit" --version "$version")
if [[ -f $bundle/release/site-hotfix && ! -e $bundle/release/site-notice.txt ]]; then
    args+=(--hotfix)
elif [[ -s $bundle/release/site-notice.txt && ! -e $bundle/release/site-hotfix ]]; then
    args+=(--release-notice "$bundle/release/site-notice.txt")
else
    echo '发布包必须且只能携带公告或显式热修复标记' >&2
    exit 1
fi
case "$mode" in
    frontend-only) args+=(--frontend-only) ;;
    backend-only) args+=(--backend-only) ;;
    full) ;;
    *) exit 1 ;;
esac
if [[ $mode != backend-only ]]; then args+=(--frontend-pkg "$work/frontend.tar.gz"); fi
if [[ $mode != frontend-only ]]; then args+=(--backend-dir "$work" --sql-dir "$bundle/sql/monomer"); fi
exec bash "$bundle/deploy/lxq-dt/deploy.sh" "${args[@]}"
