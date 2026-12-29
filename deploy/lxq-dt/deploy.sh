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

usage() {
    cat <<'EOF'
用法:
  deploy.sh --backend-dir <目录> --frontend-pkg <tar.gz> --version <版本> --commit <SHA> [--sql-dir <目录>] [--prepare-only]
  deploy.sh --frontend-only --frontend-pkg <tar.gz> --commit <SHA>
  deploy.sh --backend-only --backend-dir <目录> --version <版本> --commit <SHA> [--sql-dir <目录>]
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

if [[ -n $notice_file ]]; then
    [[ $mode == deploy && -s $notice_file ]] || fail '仅正式发布可携带系统公告，且公告不得为空'
    notice_sql=$(bash "$SCRIPT_DIR/release-notice.sh" "$version" "$notice_file") || fail '发布公告预检失败'
fi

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
        LXQ_APP_IMAGE="lxq-monomer:$(cat "$release/commit")" LXQ_KIZUNA_IMAGE="$(cat "$release/kizuna-image")" \
        "${docker[@]}" compose --project-name "$project" --env-file "$runtime_env" \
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
        if [[ -n $existing_current && -s $releases/$existing_current/frontend.tar.gz ]]; then
            frontend_pkg=$releases/$existing_current/frontend.tar.gz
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
    local current temp
    release_id "$commit" || fail '提交号格式无效'
    check_frontend "$frontend_pkg" || fail '前端制品缺失、损坏或目录结构无效'
    temp=$(mktemp -d "$LXQ_ROOT/.frontend.XXXXXXXX") || fail '无法创建前端暂存目录'
    if ! tar --no-same-owner -xzf "$frontend_pkg" -C "$temp" ||
       ! bash "$SCRIPT_DIR/publish-frontend.sh" "$temp/dist" "$LXQ_ROOT/nginx"; then
        rm -rf -- "$temp"
        fail '前端静态资源原子发布失败'
    fi
    rm -rf -- "$temp"
    current=$(read_pointer current-release)
    if [[ -n $current && -f $releases/$current/compose.yml && -f $releases/$current/kizuna-image ]]; then
        compose "$releases/$current" exec -T web sh -ec 'wget -qO /dev/null http://127.0.0.1/' ||
            fail '前端发布后站点首页验收失败'
    fi
    write_pointer current-frontend "$commit"
    install -d -m 0750 -- "$LXQ_ROOT/bin"
    if [[ ! $SCRIPT_DIR/deploy.sh -ef $LXQ_ROOT/bin/deploy.sh ]]; then
        install -m 0750 -- "$SCRIPT_DIR/deploy.sh" "$LXQ_ROOT/bin/.deploy.sh.new"
        mv -fT -- "$LXQ_ROOT/bin/.deploy.sh.new" "$LXQ_ROOT/bin/deploy.sh"
    fi
    log "仅前端 / App 热更新发布已通过验收 ($commit)"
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
    compose "$release" exec -T -e "LXQ_EXPECTED_VERSION=$(cat "$release/version")" web sh -ec '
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

start_runtime() {
    local release=$1
    compose "$release" up -d --no-deps --wait --wait-timeout 210 app || return
    compose "$release" up -d --no-deps --wait --wait-timeout 90 kizuna || return
    if [[ ! -f $release/skip-frontend-publish && -s $release/frontend.tar.gz ]]; then
        publish "$release" || return
    fi
    compose "$release" up -d --no-deps --wait --wait-timeout 45 web || return
}

publish() {
    local release=$1 temp
    temp=$(mktemp -d "$LXQ_ROOT/.frontend.XXXXXXXX") || return 1
    if ! tar --no-same-owner -xzf "$release/frontend.tar.gz" -C "$temp" ||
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
    local id=$1 action=$2 release current mysql_container target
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
    if [[ $action != rollback ]]; then
        # 早于此机制预备的发布没有这份脚本，沿用现有配置；合并失败须在迁移数据库前中止。
        if [[ -f $release/kizuna.sh ]]; then bash "$release/kizuna.sh" sync | tee -a "$log_file"; fi
        compose "$release" up -d --no-recreate --wait --wait-timeout 180 mysql redis
        migrate_database "$release"
    fi

    write_pointer pending-release "$id"
    if start_runtime "$release" && verify_service "$release" && publish_notice "$release"; then
        if [[ -n $current && $id != "$current" ]]; then write_pointer previous-release "$current"; fi
        date -Is > "$release/activated"
        write_pointer current-release "$id"
        install -d -m 0750 -- "$LXQ_ROOT/bin"
        if [[ ! $SCRIPT_DIR/deploy.sh -ef $LXQ_ROOT/bin/deploy.sh ]]; then
            install -m 0750 -- "$SCRIPT_DIR/deploy.sh" "$LXQ_ROOT/bin/.deploy.sh.new"
            mv -fT -- "$LXQ_ROOT/bin/.deploy.sh.new" "$LXQ_ROOT/bin/deploy.sh"
        fi
        rm -f -- "$LXQ_ROOT/pending-release"
        log "发布已通过验收 $(cat "$release/version") ($id)"
        return
    fi
    if [[ -n $current && $current != "$id" ]]; then
        log "候选发布失败，恢复上一套应用、前端和联邦镜像 ($current)"
        if start_runtime "$releases/$current" &&
           verify_service "$releases/$current"; then
            rm -f -- "$LXQ_ROOT/pending-release"
            fail '候选发布失败，上一套应用已恢复，数据库留在当前版本'
        fi
    fi
    fail "运行或验收失败，保留 pending-release；请检查 $log_file 与容器日志"
}

case "$mode" in
    status)
        current=$(read_pointer current-release)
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
