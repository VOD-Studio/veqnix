#!/usr/bin/env bash
# 在原生 Linux Docker 上用独立、无出口、无宿主机端口的项目演练。没有生产数据或凭据。
set -euo pipefail
[[ $EUID == 0 && $(uname -s) == Linux ]]
unset DOCKER_HOST DOCKER_CONTEXT COMPOSE_FILE COMPOSE_PROFILES LXQ_DEPLOY_LOCK_INHERITED
src=$(cd "$(dirname "$0")/.." && pwd)
tmp=$(mktemp -d)
export LXQ_ROOT=$tmp LXQ_ETC=$tmp/etc LXQ_RUNTIME_ENV=$tmp/etc/compose.env
export LXQ_PROJECT_NAME=rollout-test-${tmp##*.}
LXQ_PROJECT_NAME=${LXQ_PROJECT_NAME,,}
export LXQ_APP_IMAGE=nginx:1.27.5-alpine LXQ_KIZUNA_IMAGE=nginx:1.27.5-alpine
project=(docker compose --project-name "$LXQ_PROJECT_NAME" --env-file "$LXQ_RUNTIME_ENV" -f "$tmp/releases/aaaaaaa/compose.yml")
cleanup() {
    if [[ -n ${monitor:-} ]]; then touch "$tmp/stop"; wait "$monitor" || true; fi
    "${project[@]}" down --timeout 2 --remove-orphans >/dev/null
    rm -rf -- "$tmp"
}
mkdir -p "$tmp"/{etc,nginx/live,nginx/html,kizuna/config,data/uploadPath,logs,mysql}
touch "$tmp/etc"/{compose.env,database.env,kizuna.env,migration.cnf,mysql-root-password} "$tmp/.compose-enabled"
cp "$src/kizuna-config.yml.template" "$tmp/kizuna/config/config-streaming.yaml"
docker compose --project-name "$LXQ_PROJECT_NAME" -f "$src/compose.yml" --profile green config -q
trap cleanup EXIT
echo aaaaaaa > "$tmp/current-release"
echo ok > "$tmp/nginx/html/index.html"
echo file-ok > "$tmp/data/uploadPath/file.txt"
chmod 755 "$tmp/nginx/html" "$tmp/data/uploadPath"
cat > "$tmp/app.sh" <<'SH'
set -eu
sleep 1
dd if=/dev/zero of=/tmp/stream bs=1024 count=48 2>/dev/null
cat > /etc/nginx/conf.d/default.conf <<EOF
server {
    listen 9299;
    # 与生产 Tomcat 一致，拒绝包含下划线的 Host。
    if (\$http_host ~ "_") { return 400; }
    location = /ai/assistant/v1/stream { alias /tmp/stream; limit_rate 8192; }
    location /system/release/version { return 200 '{"version":"$VER"}'; }
    location /forum/browse/posts { return 200 '{"code":200}'; }
    location /internal/kizuna/adapter/v1 { return 200 '$VER'; }
    location / { return 404; }
}
EOF
touch /tmp/lxq-ready
(while [ ! -f /tmp/lxq-active ]; do sleep 0.1; done; touch /tmp/lxq-running) &
exec nginx -g 'daemon off;'
SH
echo 'server {listen 8448; location / {return 200 "ok";}}' > "$tmp/side.conf"
for pair in aaaaaaa:1.0.0 bbbbbbb:2.0.0 ccccccc:3.0.0 ddddddd:4.0.0 eeeeeee:5.0.0; do
    id=${pair%:*}
    version=${pair#*:}
    dir=$tmp/releases/$id
    mkdir -p "$dir"
    echo "$id" > "$dir/commit"
    echo "$version" > "$dir/version"
    echo "$LXQ_KIZUNA_IMAGE" > "$dir/kizuna-image"
    touch "$dir/activated"
    echo 'exit 0' > "$dir/migrate-db.sh"
    cp "$src"/{nginx-default.conf,nginx-kizuna.locations,kizuna.sh} "$dir/"
    if [[ $id == ccccccc ]]; then version=0.0.0; fi
    if [[ $id == ddddddd ]]; then
        # 新路由的二次验收失败，持续探测的 API 仍能观察到切流和恢复。
        sed -i '/listen       80;/a\    location = /.well-known/kizuna { return 503; }' "$dir/nginx-default.conf"
        sed -i 's|location = /.well-known/kizuna|location = /.well-known/disabled|' "$dir/nginx-kizuna.locations"
    fi
    cat > "$dir/compose.yml" <<EOF
x-base: &base
  image: nginx:1.27.5-alpine
  pull_policy: never
  mem_limit: 48m
  cpus: 0.25
  environment: {JWT_SECRET: mock, VER: "$version"}
  volumes: ["$tmp/app.sh:/app.sh:ro"]
  entrypoint: [sh, /app.sh]
  healthcheck:
    test: ["CMD", "curl", "-fsS", "http://127.0.0.1:9299/system/release/version"]
    interval: 1s
    retries: 5
services:
  mysql:
    image: nginx:1.27.5-alpine
    pull_policy: never
    mem_limit: 32m
    volumes: ["$tmp/mysql:/var/lib/mysql"]
    entrypoint: [sleep, "300"]
  redis:
    image: nginx:1.27.5-alpine
    pull_policy: never
    mem_limit: 32m
    entrypoint: [sleep, "300"]
  app: *base
  app-green: *base
  kizuna:
    image: nginx:1.27.5-alpine
    pull_policy: never
    mem_limit: 48m
    volumes: ["$tmp/side.conf:/etc/nginx/conf.d/default.conf:ro"]
  web:
    image: nginx:1.27.5-alpine
    pull_policy: never
    mem_limit: 48m
    volumes:
      - $tmp/nginx/html:/usr/share/nginx/html:ro
      - $tmp/data/uploadPath:/home/lxq/uploadPath:ro
      - $tmp/nginx/live:/etc/nginx/conf.d:ro
networks:
  default:
    internal: true
EOF
    if [[ $id == eeeeeee ]]; then sed -i 's|/system/release/version|/not-healthy|g; s/retries: 5/retries: 2/' "$dir/compose.yml"; fi
done
if [[ ${1:-} == legacy ]]; then
    sed '/^# 不映射/,/^    listen       80;/c\server {\n    listen 80;' "$src/nginx-default.conf" > "$tmp/original.conf"
    sed -i "s|$tmp/nginx/live:/etc/nginx/conf.d:ro|$tmp/original.conf:/etc/nginx/conf.d/default.conf:ro\\n      - $src/nginx-kizuna.locations:/etc/nginx/conf.d/kizuna.locations:ro|" "$tmp/releases/aaaaaaa/compose.yml"
else
    cp "$src/nginx-default.conf" "$tmp/nginx/live/default.conf"
    sed -i -e "/include .*kizuna.locations;/r $src/nginx-kizuna.locations" -e '/include .*kizuna.locations;/d' "$tmp/nginx/live/default.conf"
fi
"${project[@]}" up -d --wait app kizuna
"${project[@]}" up -d --wait web
addr=$(docker inspect --format '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$("${project[@]}" ps -q web)")
curl -fsS --noproxy '*' "$addr/screen-api/system/release/version"
python3 - "$tmp" "$addr" <<'PY' &
import http.client, pathlib, sys, time, collections
root, addr = pathlib.Path(sys.argv[1]), sys.argv[2]
counts = collections.Counter()
while not (root / 'stop').exists():
    for path in ['/screen-api/system/release/version','/prod-api/forum/browse/posts','/statics/file.txt','/']:
        try:
            c = http.client.HTTPConnection(addr, timeout=2)
            c.request('GET', path)
            r = c.getresponse()
            data = r.read().strip().decode()
            counts[(path,r.status,data[:32])] += 1
            c.close()
        except Exception as e:
            counts[(path,0,str(e))] += 1
    time.sleep(.05)
for key,n in counts.items(): print(key,n)
print('requests', sum(counts.values()), 'failures', sum(n for (_,s,_),n in counts.items() if s!=200))
assert all(k[1]==200 for k in counts)
assert all(any(v in k[2] for k in counts) for v in ['1.0.0','2.0.0','4.0.0'])
PY
monitor=$!
deploy() { bash "$src/deploy.sh" --rollback "$1"; }
before=$("${project[@]}" ps -q web)
curl --noproxy '*' -fsS --max-time 20 "$addr/screen-api/ai/assistant/v1/stream" -o "$tmp/stream" &
stream=$!
bash "$src/deploy.sh" --activate bbbbbbb
wait "$stream"
[[ $(wc -c < "$tmp/stream") == 49152 ]]
echo '跨切换的流式请求完整收取 49152 字节'
[[ $(cat "$tmp/current-slot") == app-green ]]
[[ $(curl -fsS --noproxy '*' "$addr:9299/internal/kizuna/adapter/v1") == 2.0.0 ]]
if deploy eeeeeee; then exit 1; fi
[[ $(cat "$tmp/current-slot") == app-green && ! -f $tmp/pending-release ]]
if deploy ccccccc; then exit 1; fi
[[ $(cat "$tmp/current-slot") == app-green && ! -f $tmp/pending-release ]]
if deploy ddddddd; then exit 1; fi
[[ $(cat "$tmp/current-slot") == app-green && ! -f $tmp/pending-release ]]
deploy aaaaaaa
[[ $(cat "$tmp/current-slot") == app && $before == "$("${project[@]}" ps -q web)" ]]
touch "$tmp/stop"
wait "$monitor"
monitor=
echo '切换、启动失败、版本拒绝、切换后自动恢复、回滚验收通过'
