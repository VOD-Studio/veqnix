#!/bin/bash
# 经本机代理从 Docker Hub 按 Registry API 拉取镜像，组装成 OCI layout tar 供 docker load。
# 用法: bash deploy/dev/proxy-image-pull.sh <repo> <tag> <out.tar> [proxy]
#   例: bash deploy/dev/proxy-image-pull.sh library/mysql 8.4.13 /tmp/mysql.tar && docker load -i /tmp/mysql.tar
#   背景: Docker 引擎在 WSL NAT 里用不上 127.0.0.1:7890 代理，Docker Hub 直连和各加速源对冷层只有几十 KB/s；
#         Windows 侧 curl 走代理可达 10MB/s 以上，这里按 Registry API 下 blob 并校验 sha256 后打成 OCI layout。
#   依赖同目录的 proxy-image-parse.js（解析 manifest）。
set -euo pipefail
REPO=${1:?repo}; TAG=${2:?tag}; OUT_TAR=${3:?out tar}; PROXY=${4:-http://127.0.0.1:7890}
export https_proxy=$PROXY
WORK=$(dirname "$OUT_TAR")/oci-work-$TAG; rm -rf "$WORK"; mkdir -p "$WORK/blobs/sha256"
REG=https://registry-1.docker.io
ACC='application/vnd.docker.distribution.manifest.list.v2+json, application/vnd.oci.image.index.v1+json, application/vnd.docker.distribution.manifest.v2+json, application/vnd.oci.image.manifest.v1+json'
T=$(curl -s -m 30 "https://auth.docker.io/token?service=registry.docker.io&scope=repository:$REPO:pull" | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>console.log(JSON.parse(s).token))')
[[ ${#T} -gt 100 ]] || { echo "token failed"; exit 1; }
log() { echo "[$(date +%T)] $*"; }

fetch_blob() { # digest -> file
    local d=$1 f="$WORK/blobs/sha256/${1#sha256:}"
    for try in 1 2 3; do
        curl -s -L -m 3600 -C - --retry 2 -H "Authorization: Bearer $T" -o "$f" "$REG/v2/$REPO/blobs/$d" || true
        if [[ -f "$f" ]] && [[ "$(sha256sum < "$f" | cut -d' ' -f1)" == "${d#sha256:}" ]]; then log "ok $d ($(du -k "$f" | cut -f1)KB)"; return 0; fi
        log "retry $try $d"; sleep 2
    done
    log "FAILED $d"; return 1
}

log "fetch manifest list"
ML=$(curl -s -m 60 -H "Authorization: Bearer $T" -H "Accept: $ACC" "$REG/v2/$REPO/manifests/$TAG")
MDIG=$(printf '%s' "$ML" | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{const j=JSON.parse(s);if(!j.manifests){console.log("SELF");process.exit()}const m=j.manifests.find(x=>x.platform&&x.platform.architecture==="amd64"&&x.platform.os==="linux"&&(!x.platform.variant||x.platform.variant==="v8"));console.log(m.digest)})')
if [[ $MDIG == SELF ]]; then MDIG=$(printf '%s' "$ML" | sha256sum | cut -d' ' -f1); MDIG=sha256:$MDIG; printf '%s' "$ML" > "$WORK/blobs/sha256/${MDIG#sha256:}"; fi
log "amd64 manifest $MDIG"
[[ -f "$WORK/blobs/sha256/${MDIG#sha256:}" ]] || curl -s -m 60 -H "Authorization: Bearer $T" -H "Accept: $ACC" -o "$WORK/blobs/sha256/${MDIG#sha256:}" "$REG/v2/$REPO/manifests/$MDIG"
[[ "$(sha256sum < "$WORK/blobs/sha256/${MDIG#sha256:}" | cut -d' ' -f1)" == "${MDIG#sha256:}" ]] || { echo "manifest digest mismatch"; exit 1; }
MAN="$WORK/blobs/sha256/${MDIG#sha256:}"
eval "$(node "$(dirname "$0")/proxy-image-parse.js" "$MAN" | head -3)"
mapfile -t LAYER_LINES < <(node "$(dirname "$0")/proxy-image-parse.js" "$MAN" | tail -n +5 | grep -v '^)')
log "config $CFG  manifest mediaType $MMT  layers: ${#LAYER_LINES[@]}"
fetch_blob "$CFG" </dev/null &
pids=($!)
while read -r digest size _; do [[ -n "$digest" ]] && { fetch_blob "$digest" </dev/null & pids+=($!); }; done < <(printf '%s\n' "${LAYER_LINES[@]}")
fail=0; for p in "${pids[@]}"; do wait "$p" || fail=1; done
[[ $fail -eq 0 ]] || { echo "some blobs failed"; exit 1; }
MSIZE=$(stat -c %s "$MAN")
printf '{"imageLayoutVersion":"1.0.0"}' > "$WORK/oci-layout"
printf '{"schemaVersion":2,"mediaType":"application/vnd.oci.image.index.v1+json","manifests":[{"mediaType":"%s","digest":"%s","size":%s,"platform":{"architecture":"amd64","os":"linux"},"annotations":{"org.opencontainers.image.ref.name":"%s","io.containerd.image.name":"docker.io/%s:%s"}}]}' "$MMT" "$MDIG" "$MSIZE" "$TAG" "$REPO" "$TAG" > "$WORK/index.json"
rm -f "$OUT_TAR"; tar -cf "$OUT_TAR" -C "$WORK" oci-layout index.json blobs
log "wrote $OUT_TAR ($(du -m "$OUT_TAR" | cut -f1)MB)"
