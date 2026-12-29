#!/usr/bin/env bash
set -euo pipefail
umask 077

SCRIPT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
export LXQ_ROOT=$(realpath -m -- "${LXQ_ROOT:-/opt/lxq-dt}")
export LXQ_ETC=$(realpath -m -- "${LXQ_ETC:-/etc/lxq-dt}")
runtime_env=${LXQ_RUNTIME_ENV:-$LXQ_ETC/compose.env}
project=${LXQ_PROJECT_NAME:-lxq-dt}
releases=$LXQ_ROOT/releases
log_file=$LXQ_ROOT/DEPLOY.log
backend_dir=
frontend_pkg=
sql_dir=$SCRIPT_DIR/../../sql/monomer
version=
commit=
mode=deploy
target=
stage=
notice_sql=
notice_file=
hotfix=0

usage() {
    cat <<'EOF'
用法:
  deploy.sh --backend-dir <目录> --frontend-pkg <tar.gz> --version <版本> --commit <SHA> [--sql-dir <目录>] [--prepare-only]
  deploy.sh --frontend-only --frontend-pkg <tar.gz> --version <版本> --commit <SHA>
  deploy.sh --backend-only --backend-dir <目录> --version <版本> --commit <SHA> [--sql-dir <目录>]
  以上站点发布须附带 --release-notice <文件> 或 --hotfix（预备除外）
  deploy.sh --activate <SHA>
  deploy.sh --rollback [<SHA>]
  deploy.sh --status
EOF
}

log() {
    printf '[%s] %s\n' "$(date '+%F %T %z')" "$*" | tee -a "$log_file"
}
fail() { printf 'LXQ 发布失败：%s\n' "$*" >&2; exit 1; }
release_id() { [[ $1 =~ ^[0-9a-f]{7,64}$ ]]; }
read_pointer() { [[ ! -f $LXQ_ROOT/$1 ]] || cat "$LXQ_ROOT/$1"; }
write_pointer() {
    printf '%s\n' "$2" > "$LXQ_ROOT/.$1.new"
    mv -fT -- "$LXQ_ROOT/.$1.new" "$LXQ_ROOT/$1"
}

while (($#)); do
    case "$1" in
        --backend-dir|--frontend-pkg|--sql-dir|--version|--commit|--release-notice|--message|--activate)
            (($# >= 2)) || fail "$1 缺少参数"
            case "$1" in
                --backend-dir) backend_dir=$2 ;;
                --frontend-pkg) frontend_pkg=$2 ;;
                --sql-dir) sql_dir=$2 ;;
                --version) version=$2 ;;
                --release-notice) notice_file=$2 ;;
                --commit) commit=$2 ;;
                --activate) mode=activate; target=$2 ;;
            esac
            shift 2 ;;
        --prepare-only) mode=prepare; shift ;;
        --hotfix) hotfix=1; shift ;;
        --frontend-only) mode=frontend-only; shift ;;
        --backend-only) mode=backend-only; shift ;;
        --rollback)
            mode=rollback; shift
            if (($#)) && [[ $1 != -* ]]; then target=$1; shift; fi ;;
        --status) mode=status; shift ;;
        -h|--help) usage; exit 0 ;;
        *) fail "未知参数 $1" ;;
    esac
done

case "$mode" in
    deploy|frontend-only|backend-only)
        [[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fail '版本号格式无效'
        if ((hotfix)); then
            [[ -z $notice_file ]] || fail '热修复不得携带公告'
        else
            [[ -s $notice_file ]] || fail '正式发布缺少公告'
            notice_sql=$(bash "$SCRIPT_DIR/release-notice.sh" "$version" "$notice_file") || fail '发布公告预检失败'
        fi ;;
    *) [[ -z $notice_file && $hotfix == 0 ]] || fail '当前操作不能指定站点发布策略' ;;
esac

# 不使用调用者的远程 Docker context，发布始终面向本机 Linux Docker。
[[ $(uname -s) == Linux && $EUID == 0 ]] || fail '请以 root 在 Linux Docker 主机执行部署'
unset DOCKER_CONTEXT DOCKER_HOST
docker=(docker --host unix:///var/run/docker.sock)
[[ -d $LXQ_ROOT && -f $runtime_env ]] || fail "缺少运行配置 $runtime_env，请先初始化或迁移"
"${docker[@]}" info --format '{{.ServerVersion}}' >/dev/null
"${docker[@]}" compose version >/dev/null
mkdir -p -- "$releases"
if [[ "${LXQ_DEPLOY_LOCK_INHERITED:-0}" == 1 ]]; then
    inherited=$(stat -Lc '%d:%i' "/proc/$$/fd/8" 2>/dev/null) || fail '未继承发布锁'
    [[ $inherited == "$(stat -Lc '%d:%i' "$LXQ_ROOT/.deploy.lock")" ]] || fail '继承的发布锁路径不一致'
else
    exec 8>>"$LXQ_ROOT/.deploy.lock"
fi
flock -n 8 || fail '另一次发布、迁移或回滚正在执行'
# 旧站点首次挂载也需准备独立目录。保留已部署文件和目录权限。
if [[ $mode != status ]]; then
    for directory in "$LXQ_ROOT/data/downloads" "$LXQ_ROOT/data/app-links"; do
        [[ -d $directory ]] || install -d -m 0755 -- "$directory"
    done
fi
trap '[[ -z $stage ]] || rm -rf -- "$stage"' EXIT

compose() {
    local release=$1 config=$LXQ_ROOT/kizuna/config/config-streaming.yaml config_sha=
    shift
    if [[ -s $config ]]; then config_sha=$(sha256sum < "$config"); fi
    LXQ_KIZUNA_CONFIG_SHA="${config_sha%% *}" \
        LXQ_APP_IMAGE="${LXQ_DEPLOY_APP_IMAGE:-lxq-monomer:$(cat "$release/commit")}" LXQ_KIZUNA_IMAGE="$(cat "$release/kizuna-image")" \
        "${docker[@]}" compose --profile green --project-name "$project" --env-file "$runtime_env" \
        -f "$release/compose.yml" "$@" 8>&-
}

check_frontend() {
    local pkg=$1 member
    [[ -s $pkg ]] || return 1
    # CI 的制品结构固定为 dist，拒绝归档中的链接和越界路径。
    while IFS= read -r member; do
        [[ $member == dist || $member == dist/* ]] || return 1
        [[ "/$member/" != *'/../'* ]] || return 1
    done < <(tar -tzf "$pkg")
    tar -tvzf "$pkg" | awk 'substr($0,1,1)!="-" && substr($0,1,1)!="d"{bad=1} END{exit bad}' || return 1
    tar -xOzf "$pkg" dist/index.html | wc -c | grep -Eq '^[[:space:]]*[1-9][0-9]*[[:space:]]*$'
}

# 版本和前端制品共用同一指针。每个后端快照独立保留其最后一次前端发布。
site_snapshot() {
    if [[ -d $1/site/current ]]; then printf '%s/site/current\n' "$1"; else printf '%s\n' "$1"; fi
}
site_version() { cat "$(site_snapshot "$1")/version"; }
site_package() { printf '%s/frontend.tar.gz\n' "$(site_snapshot "$1")"; }

prepare_release() {
    local destination=$releases/$commit jar=$backend_dir/monomer.jar recorded actual reuse_frontend=0 existing_current
    local -a build_options=()
    [[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fail '版本号格式无效'
    release_id "$commit" || fail '提交号格式无效'
    [[ -s $jar && $(head -c 2 -- "$jar") == PK ]] || fail '后端 JAR 缺失或格式无效'
    [[ -s $backend_dir/monomer.jar.md5 ]] || fail '缺少后端制品校验和'
    read -r recorded _ < "$backend_dir/monomer.jar.md5"
    actual=$(md5sum < "$jar")
    [[ ${actual%% *} == "$recorded" ]] || fail '后端制品校验失败'
    if [[ $mode == backend-only && -z $frontend_pkg ]]; then
        existing_current=$(read_pointer current-release)
        if [[ -n $existing_current && -s $(site_package "$releases/$existing_current") ]]; then
            frontend_pkg=$(site_package "$releases/$existing_current")
            reuse_frontend=1
        fi
    else
        check_frontend "$frontend_pkg" || fail '前端制品缺失、损坏或目录结构无效'
    fi
    bash "$SCRIPT_DIR/migrate-db.sh" --check --sql-dir "$sql_dir"
    if [[ -d $destination ]]; then
        [[ $(cat "$destination/version") == "$version" &&
            $(cat "$destination/jar-md5") == "$recorded" ]] &&
            { [[ -z $frontend_pkg ]] || { [[ -f $destination/frontend.tar.gz ]] && cmp -s -- "$frontend_pkg" "$destination/frontend.tar.gz"; }; } &&
            diff -qr -- "$sql_dir/baseline" "$destination/baseline" >/dev/null &&
            diff -qr -- "$sql_dir/migrations" "$destination/migrations" >/dev/null &&
            "${docker[@]}" image inspect "lxq-monomer:$commit" >/dev/null ||
            fail "已预备发布 $commit 的内容或镜像与本次制品不符"
        return
    fi
    stage=$(mktemp -d "$releases/.prepare.XXXXXXXX")
    mkdir "$stage/site"
    cp -- "$SCRIPT_DIR"/{compose.yml,nginx-default.conf,nginx-kizuna.locations,migrate-db.sh,publish-frontend.sh,kizuna.sh,kizuna-config.yml.template} "$stage/"
    cp -R -- "$sql_dir"/{baseline,migrations} "$stage/"
    if [[ -n $frontend_pkg ]]; then
        cp -- "$frontend_pkg" "$stage/frontend.tar.gz"
    fi
    if [[ $mode == backend-only ]]; then
        printf '%s\n' "$reuse_frontend" > "$stage/skip-frontend-publish"
    fi
    printf '%s\n' "$version" > "$stage/version"
    printf '%s\n' "$commit" > "$stage/commit"
    printf '%s\n' "$recorded" > "$stage/jar-md5"
    bash "$SCRIPT_DIR/kizuna.sh" build > "$stage/kizuna-image" 8>&-
    mkdir -- "$stage/build"
    cp -- "$jar" "$stage/build/monomer.jar"
    cp -- "$SCRIPT_DIR/Dockerfile" "$stage/build/Dockerfile"
    if [[ -n ${LXQ_JRE_IMAGE:-} ]]; then
        build_options+=(--build-arg "LXQ_JRE_IMAGE=$LXQ_JRE_IMAGE")
    fi
    "${docker[@]}" build "${build_options[@]}" -t "lxq-monomer:$commit" "$stage/build" 8>&-
    rm -rf -- "$stage/build"
    compose "$stage" config --quiet
    mv -T -- "$stage" "$destination"
    stage=
    log "预备成功 $version ($commit)"
}

deploy_frontend_only() {
    local current release site previous= changelog=$SCRIPT_DIR/../../release/changelog.json
    release_id "$commit" || fail '提交号格式无效'
    check_frontend "$frontend_pkg" || fail '前端制品缺失、损坏或目录结构无效'
    current=$(read_pointer current-release)
    release_id "$current" && [[ -z $(read_pointer pending-release) ]] || fail '缺少稳定的当前后端版本'
    release=$releases/$current
    site=$release/site
    [[ -d $site && -s $changelog && -s $(site_package "$release") ]] || fail '需要先升级后端以支持独立前端发布'
    if [[ -L $site/current ]]; then previous=$(readlink "$site/current"); fi
    if [[ -d $site/$commit ]]; then
        cmp -s "$changelog" "$site/$commit/changelog.json" && [[ $(cat "$site/$commit/version") == "$version" ]] ||
            fail '同一提交的更新日志不一致'
    else
        stage=$(mktemp -d "$site/.prepare.XXXXXXXX")
        cp -- "$frontend_pkg" "$stage/frontend.tar.gz"
        cp -- "$changelog" "$stage/changelog.json"
        printf '%s\n' "$version" > "$stage/version"
        mv -T -- "$stage" "$site/$commit"
        stage=
    fi
    ln -sfnT -- "$commit" "$site/.next"
    mv -fT -- "$site/.next" "$site/current"
    if ! publish "$release" || ! verify_service "$release" || ! publish_notice "$release"; then
        if [[ -n $previous ]]; then
            ln -sfnT -- "$previous" "$site/.next"
            mv -fT -- "$site/.next" "$site/current"
        else
            rm -f -- "$site/current"
        fi
        publish "$release" && verify_service "$release" || fail '前端恢复失败，请检查当前站点'
        fail '前端发布验收失败，已恢复上一版页面和更新日志'
    fi
    write_pointer current-frontend "$commit"
    install -d -m 0750 -- "$LXQ_ROOT/bin"
    if [[ -s $LXQ_ROOT/runtime-release && ! $SCRIPT_DIR/deploy.sh -ef $LXQ_ROOT/bin/deploy.sh ]]; then
        install -m 0750 -- "$SCRIPT_DIR/deploy.sh" "$LXQ_ROOT/bin/.deploy.sh.new"
        mv -fT -- "$LXQ_ROOT/bin/.deploy.sh.new" "$LXQ_ROOT/bin/deploy.sh"
    fi
    log "仅前端发布已通过验收 $version ($commit)"
}

publish_notice() {
    local release=$1 count
    [[ -n $notice_sql ]] || return 0
    count=$(compose "$release" exec -T mysql mysql --defaults-file=/run/secrets/migration.cnf \
        --no-login-paths --protocol=TCP --get-server-public-key --connect-timeout=10 \
        --default-character-set=utf8mb4 --skip-force --skip-reconnect --batch --skip-column-names \
        --database=monomer-lxq-cloud <<< "$notice_sql") || return 1
    [[ $count == 1 ]] || { log "v$version 系统公告数量校验失败"; return 1; }
    log "v$version 系统公告已确认，仅一条"
}

verify_service() {
    local release=$1
    compose "$release" exec -T -e "LXQ_EXPECTED_VERSION=$(site_version "$release")" web sh -ec '
        url=http://127.0.0.1
        wget -qO /dev/null "$url/"
        wget -qO- "$url/screen-api/system/release/version" |
            grep -F "\"version\":\"$LXQ_EXPECTED_VERSION\"" >/dev/null
        wget -qO- "$url/prod-api/forum/browse/posts?pageNum=1&pageSize=1" |
            grep -Eq "\"code\"[[:space:]]*:[[:space:]]*200"
        wget -qO- "$url/.well-known/kizuna" | grep -q .
        if wget -qO /dev/null "$url/screen-api/internal/kizuna/adapter/v1" 2>/dev/null; then exit 1; fi
    '
}

# app 是原有蓝槽。绿槽只在发布脚本明确指定时启动。
check_capacity() {
    local available swap
    read -r available swap < <(awk '/^MemAvailable:/ {a=$2} /^SwapFree:/ {s=$2} END{print a,s+0}' /proc/meminfo)
    # 生产机后端常驻约 1.1 GiB。资源不足时保留原服务，不降级成停机发布。
    (( available >= 900*1024 && available + swap >= 1600*1024 )) ||
        fail "并行启动内存不足（可用 ${available} KiB，空闲交换区 ${swap} KiB）"
}

# 使用单文件原子替换。模板包含公网 API、WS、SSE、附件和仅在容器网络开放的联邦入口。
render_route() {
    local release=$1 slot=$2 live=$LXQ_ROOT/nginx/live
    [[ $slot == app || $slot == app-green ]] || return 1
    mkdir -p -- "$live" || return
    grep -q 'server app:9299;' "$release/nginx-default.conf" || return 1
    sed -e "s/server app:9299;/server $slot:9299;/" \
        -e "s/return 200 \"app\";/return 200 \"$slot\";/" \
        -e "/include .*kizuna.locations;/r $release/nginx-kizuna.locations" \
        -e '/include .*kizuna.locations;/d' "$release/nginx-default.conf" > "$live/.next" || return
    mv -fT -- "$live/.next" "$live/default.conf"
}

reload_route() {
    local release=$1 slot=$2
    # 旧容器只读挂载的是历史快照中的单个文件。保留原挂载和历史版本，
    # 仅在该容器可写层换主配置的 include。新容器直接读取 live 目录。
    compose "$release" exec -T web sh -ec '
        if [ -f /etc/nginx/conf.d/kizuna.locations ]; then
            cd /etc/nginx
            cat > lxq-live.new
            mv -f lxq-live.new lxq-live
            if ! grep -q "include /etc/nginx/lxq-live;" nginx.conf; then
                sed "s@include /etc/nginx/conf.d/\\*.conf;@include /etc/nginx/lxq-live;@" nginx.conf > nginx.next
                grep -q "include /etc/nginx/lxq-live;" nginx.next
                nginx -t -c /etc/nginx/nginx.next
                mv -f nginx.next nginx.conf
            fi
        fi
        nginx -t
        nginx -s reload
        for i in $(seq 1 50); do
            if [ "$(wget -T 1 -qO- http://127.0.0.1:9300/slot)" = "$1" ]; then exit 0; fi
            sleep 0.2
        done
        exit 1
    ' sh "$slot" < "$LXQ_ROOT/nginx/live/default.conf"
}

route_to() {
    local release=$1 slot=$2
    render_route "$release" "$slot" && reload_route "$release" "$slot"
}

start_candidate() {
    local release=$1 slot=$2
    LXQ_DEPLOY_APP_IMAGE="lxq-monomer:$(cat "$release/commit")" \
        compose "$runtime" up -d --no-deps --force-recreate --wait --wait-timeout 210 "$slot" || return
    if ((legacy)); then return 0; fi
    compose "$release" exec -T "$slot" sh -ec '
        test -n "$JWT_SECRET"
        for i in $(seq 1 30); do
            test ! -f /tmp/lxq-ready || break
            sleep 1
        done
        test -f /tmp/lxq-ready
        test ! -f /tmp/lxq-active
        curl -fsS --max-time 5 http://127.0.0.1:9299/system/release/version |
            grep -F "\"version\":\"$1\"" >/dev/null
    ' sh "$(site_version "$release")"
}

promote_tasks() {
    local release=$1 slot=$2
    compose "$release" exec -T "$slot" sh -ec '
        touch /tmp/lxq-active
        for i in $(seq 1 120); do
            test ! -f /tmp/lxq-running || exit 0
            sleep 0.5
        done
        exit 1
    '
}

check_route() {
    local release=$1
    compose "$release" exec -T web sh -ec '
        for i in 1 2 3; do
            wget -T 5 -qO- http://127.0.0.1/screen-api/system/release/version |
                grep -F "\"version\":\"$1\"" >/dev/null
            wget -T 5 -qO- "http://127.0.0.1:9299/forum/browse/posts?pageNum=1&pageSize=1" |
                grep -Eq "\"code\"[[:space:]]*:[[:space:]]*200"
            sleep 1
        done
    ' sh "$(site_version "$release")"
}

switch_runtime() {
    local release=$1
    start_candidate "$release" "$next" || return
    if [[ -n $current ]] && ((!legacy)); then
        # 仅在两个容器之间比较签名配置，不写入日志或命令参数。
        compose "$runtime" exec -T "$old" sh -ec 'test -n "$JWT_SECRET"; printf "%s\n" "$JWT_SECRET"' |
            compose "$runtime" exec -T "$next" sh -ec 'IFS= read -r key; test "$key" = "$JWT_SECRET"' ||
            { log '登录签名配置不一致，取消切换'; return 1; }
    fi
    log "候选 $next 已就绪，准备切换流量"
    if [[ -n $current ]]; then
        routed=1
        route_to "$runtime" "$next" || return
    else
        render_route "$release" "$next" || return
        publish "$release" || return
        compose "$release" up -d --no-deps --wait --wait-timeout 45 web || return
    fi
    check_route "$release" || return
    bash "$runtime/kizuna.sh" adapter || return
    compose "$runtime" up -d --no-deps --wait --wait-timeout 90 kizuna || return
    verify_service "$release" || return
    if [[ -n $current && ( $action == rollback || ! -f $release/skip-frontend-publish ) && -s $(site_package "$release") ]]; then
        published=1
        publish "$release" || return
        verify_service "$release" || return
    fi
    publish_notice "$release"
}

restore_runtime() {
    local previous=$1 slot=$2 discarded=$3 config=$runtime
    [[ -n $previous ]] || return 1
    if grep -q '^  app-green:' "$releases/$previous/compose.yml"; then config=$releases/$previous; fi
    if ((legacy || promoting)); then
        compose "$runtime" stop "$discarded" || return
        compose "$runtime" start --wait --wait-timeout 210 "$slot" || return
    fi
    if ((routed)); then
        route_to "$config" "$slot" || return
        compose "$config" up -d --no-deps --wait --wait-timeout 90 kizuna || return
    fi
    if ((published)); then
        publish "$releases/$previous" || return
    fi
    verify_service "$releases/$previous" || return
    compose "$runtime" stop "$discarded"
}

recover_pending() {
    local previous slot discarded pending
    read -r previous slot discarded pending < "$LXQ_ROOT/pending-slots" || fail '缺少待恢复的槽位记录'
    release_id "$previous" && release_id "$pending" &&
        [[ $slot:$discarded == app:app-green || $slot:$discarded == app-green:app ]] ||
        fail '待恢复槽位记录无效'
    runtime=$releases/$pending
    routed=1
    if [[ -s $releases/$previous/frontend.tar.gz ]]; then published=1; fi
    promoting=1
    restore_runtime "$previous" "$slot" "$discarded" || fail '恢复未完成'
    write_pointer current-slot "$slot"
    write_pointer current-release "$previous"
    rm -f -- "$LXQ_ROOT/pending-release"
    log "已恢复中断前版本 $previous ($slot)"
}

publish() {
    local release=$1 temp
    temp=$(mktemp -d "$LXQ_ROOT/.frontend.XXXXXXXX") || return 1
    if ! tar --no-same-owner -xzf "$(site_package "$release")" -C "$temp" ||
       ! bash "$release/publish-frontend.sh" "$temp/dist" "$LXQ_ROOT/nginx"; then
        rm -rf -- "$temp"
        return 1
    fi
    rm -rf -- "$temp"
}

migrate_database() {
    local release=$1
    LXQ_MIGRATION_MYSQL_CNF="$LXQ_ETC/migration.cnf" \
        LXQ_MIGRATION_BACKUP_DIR="$LXQ_ROOT/backup/database" \
        LXQ_MIGRATION_COMPOSE_FILE="$release/compose.yml" \
        LXQ_MIGRATION_COMPOSE_ENV="$runtime_env" \
        LXQ_MIGRATION_COMPOSE_PROJECT="$project" \
        LXQ_KIZUNA_IMAGE="$(cat "$release/kizuna-image")" LXQ_APP_IMAGE="lxq-monomer:${release##*/}" \
        bash "$release/migrate-db.sh" --sql-dir "$release" 8>&-
}

activate() {
    local id=$1 action=$2 release current mysql_container target runtime old next
    local legacy=0 routed=0 published=0 promoting=0
    release_id "$id" || fail '回滚或启用的提交号无效'
    release=$releases/$id
    [[ -s $release/version && -s $release/kizuna-image ]] || fail "发布 $id 尚未预备"
    [[ -f $LXQ_ROOT/.compose-enabled ]] || fail '请先完成存量迁移或初始化，缺少 Compose 启用标记'
    mysql_container=$("${docker[@]}" ps -aq \
        --filter "label=com.docker.compose.project=$project" \
        --filter "label=com.docker.compose.service=mysql")
    if [[ -n $mysql_container ]]; then
        [[ $mysql_container =~ ^[0-9a-f]+$ ]] || fail "Compose 项目 $project 有多个 MySQL 容器"
        target=$("${docker[@]}" inspect --format '{{range .Mounts}}{{if eq .Destination "/var/lib/mysql"}}{{.Source}}{{end}}{{end}}' "$mysql_container")
        [[ $target == "$LXQ_ROOT/mysql" ]] || fail "Compose 项目 $project 已关联其他 MySQL 数据目录"
    fi
    current=$(read_pointer current-release)
    if [[ -n $current ]]; then
        release_id "$current" && [[ -s $releases/$current/version ]] || fail '当前发布记录无效'
    fi
    if [[ $action == rollback && $id != "$current" && $id != "$(read_pointer previous-release)" ]]; then
        [[ -f $release/activated ]] || fail '回滚目标没有成功运行过'
    fi
    old=$(read_pointer current-slot)
    old=${old:-app}
    [[ $old == app || $old == app-green ]] || fail '当前槽位记录无效'
    next=app
    if [[ -n $current && $old == app ]]; then next=app-green; fi
    if [[ -n $(read_pointer pending-release) && -n $current ]]; then
        [[ $action == rollback && $id == "$current" ]] ||
            fail '上次发布未完成，请先执行 --rollback 恢复已验收版本'
        recover_pending
        return
    fi
    # 旧快照没有任务门控和可切换的 Nginx 模板。回退旧 JAR 时保留兼容的路由和边车。
    runtime=$release
    if ! grep -q '^  app-green:' "$release/compose.yml"; then
        [[ $action == rollback ]] || fail '请用支持双槽的发布包重新预备'
        runtime=$releases/$(read_pointer runtime-release)
        [[ -f $runtime/compose.yml ]] || fail '缺少双槽运行配置'
        legacy=1
    fi
    if [[ -n $current ]]; then
        local actual
        actual=$(compose "$runtime" exec -T web wget -qO- http://127.0.0.1:9300/slot 2>/dev/null || true)
        if [[ -z $actual && ! -f $LXQ_ROOT/current-slot ]]; then actual=app; fi
        [[ $actual == "$old" ]] || fail "Nginx 路由与槽位记录不一致，拒绝覆盖 $next"
        check_capacity
    fi
    if [[ -n $current && ! -f $LXQ_ROOT/current-slot ]]; then
        # 首次升级时固定入口仍是旧脚本。中断恢复需要保留支持双槽的新入口。
        install -d -m 0750 -- "$LXQ_ROOT/bin"
        if [[ ! $SCRIPT_DIR/deploy.sh -ef $LXQ_ROOT/bin/deploy.sh ]]; then
            install -m 0750 -- "$SCRIPT_DIR/deploy.sh" "$LXQ_ROOT/bin/.rollout.sh.new"
            mv -fT -- "$LXQ_ROOT/bin/.rollout.sh.new" "$LXQ_ROOT/bin/rollout.sh"
        fi
    fi
    if [[ $action != rollback ]]; then
        bash "$release/kizuna.sh" sync | tee -a "$log_file"
        compose "$release" up -d --no-recreate --wait --wait-timeout 180 mysql redis
        migrate_database "$release"
    fi

    write_pointer pending-slots "$current $old $next ${runtime##*/}"
    write_pointer pending-release "$id"
    if ((legacy)); then
        log "旧版本不支持待机，回退旧 JAR 必须先停用 $old 的调度器"
        compose "$runtime" stop "$old"
    fi
    if ! switch_runtime "$release"; then
        if [[ -n $current ]]; then
            restore_runtime "$current" "$old" "$next" ||
                fail "恢复失败，保留 pending-release；请检查 $log_file 与容器日志"
            rm -f -- "$LXQ_ROOT/pending-release"
            fail '候选发布失败，旧服务已恢复，数据库留在当前版本'
        fi
        compose "$runtime" stop "$next" || true
        rm -f -- "$LXQ_ROOT/pending-release"
        fail '首次启动失败'
    fi

    if [[ -n $current ]]; then
        # SIGTERM 由 Spring 优雅停机处理，旧 worker 继续转发正在进行的响应。
        compose "$runtime" stop "$old"
    fi
    if ((!legacy)); then
        promoting=1
        promote_tasks "$release" "$next" || {
            if [[ -z $current ]]; then
                compose "$runtime" stop "$next"
                rm -f -- "$LXQ_ROOT/pending-release"
                fail '首次接管后台任务失败'
            fi
            restore_runtime "$current" "$old" "$next" || fail '接管失败，需检查 pending-release'
            rm -f -- "$LXQ_ROOT/pending-release"
            fail '后台任务接管失败，已恢复旧服务'
        }
    fi
    if [[ -n $current && $id != "$current" ]]; then write_pointer previous-release "$current"; fi
    date -Is > "$release/activated"
    write_pointer runtime-release "${runtime##*/}"
    write_pointer current-slot "$next"
    write_pointer current-release "$id"
    install -d -m 0750 -- "$LXQ_ROOT/bin"
    if [[ ! $SCRIPT_DIR/deploy.sh -ef $LXQ_ROOT/bin/deploy.sh ]]; then
        install -m 0750 -- "$SCRIPT_DIR/deploy.sh" "$LXQ_ROOT/bin/.deploy.sh.new"
        mv -fT -- "$LXQ_ROOT/bin/.deploy.sh.new" "$LXQ_ROOT/bin/deploy.sh"
    fi
    rm -f -- "$LXQ_ROOT/pending-release"
    log "发布已通过验收 $(site_version "$release") ($id) 槽位=$next"
}

case "$mode" in
    status)
        current=$(read_pointer current-release)
        printf 'slot=%s\n' "$(read_pointer current-slot)"
        printf 'current=%s\nprevious=%s\npending=%s\nfrontend=%s\n' "$current" \
            "$(read_pointer previous-release)" "$(read_pointer pending-release)" "$(read_pointer current-frontend)"
        "${docker[@]}" ps -a --filter "label=com.docker.compose.project=$project" \
            --format 'table {{.Names}}\t{{.Image}}\t{{.Status}}\t{{.Ports}}'
        ;;
    rollback)
        current=$(read_pointer current-release)
        [[ -n $target ]] || {
            if [[ -n $(read_pointer pending-release) ]]; then target=$current
            else target=$(read_pointer previous-release); fi
        }
        [[ -n $target ]] || fail '没有可回滚的已运行版本'
        activate "$target" rollback
        ;;
    activate) activate "$target" deploy ;;
    frontend-only)
        [[ -n $frontend_pkg && -n $commit ]] || fail '缺少前端构建制品或提交号'
        deploy_frontend_only
        ;;
    backend-only)
        [[ -n $backend_dir && -n $version && -n $commit ]] || fail '缺少后端构建制品、版本或提交号'
        prepare_release
        activate "$commit" deploy
        ;;
    prepare|deploy)
        [[ -n $backend_dir && -n $frontend_pkg && -n $commit ]] || fail '缺少构建制品、版本或提交号'
        prepare_release
        if [[ $mode == deploy ]]; then activate "$commit" deploy; fi
        ;;
esac
