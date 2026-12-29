#!/usr/bin/env bash
set -euo pipefail

script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
export LXQ_ROOT=$tmp LXQ_ETC=$tmp/etc
config=$tmp/kizuna/config/config-streaming.yaml
template=$script_dir/../kizuna-config.yml.template
mkdir -p "${config%/*}"
sync() { bash "$script_dir/../kizuna.sh" sync; }

# 存量配置：缺少音频，带现场互信配置、自定义类型和列表后的其他字段。
cat > "$config" <<'YAML'
server:
  domain: "site-a.example"
peers:
  - domain: site-b.example
    endpoint: https://site-b.example
media:
  max_file_bytes: 1024
  allowed_mime:
    - image/png
    # 现场追加
    - "video/x-custom" # 保留

  # 后续字段说明
  fetch_timeout: 5m
log:
  level: info
YAML
chmod 0640 "$config"
cp "$config" "$tmp/before"
sync
[[ $(stat -c %a "$config") == 640 ]]
# 缺少的类型紧跟在原列表末尾，其余内容逐字保留。
grep -E '^    - ' "$template" | grep -vx '    - image/png' | LC_ALL=C sort > "$tmp/missing"
sed '/video\/x-custom/r '"$tmp/missing" "$tmp/before" > "$tmp/expected"
diff "$tmp/expected" "$config"

# 已齐全时不改写文件，避免无故重建容器。
inode=$(stat -c %i "$config")
[[ -z $(sync) && $(stat -c %i "$config") == "$inode" ]]

# 列表位于文件末尾，且与键同级缩进。
printf 'media:\n  allowed_mime:\n  - image/png\n' > "$config"
sync
grep -qx '  - audio/ogg' "$config"
if grep -q '^    ' "$config"; then echo '新增条目缩进与原列表不一致' >&2; exit 1; fi

# 无法安全合并的写法须报错并保留原文件。
printf 'media:\n  allowed_mime: [image/png]\n' > "$config"
cp "$config" "$tmp/before"
if sync 2>/dev/null; then echo '行内列表应当报错' >&2; exit 1; fi
cmp "$tmp/before" "$config"
[[ -z $(find "${config%/*}" -name '.config-streaming.*') ]]
# 首次切流只迁移原有模板的地址。自定义地址、互信配置保持原样。
sed 's|http://web:9299|http://app:9299|' "$template" > "$config"
bash "$script_dir/../kizuna.sh" adapter
cmp "$template" "$config"
sed 's|http://web:9299|http://custom:9090|' "$template" > "$config"
cp "$config" "$tmp/before"
bash "$script_dir/../kizuna.sh" adapter
cmp "$tmp/before" "$config"
echo 'kizuna 配置合并测试通过'

# 只读容器必须给 SQLite 可写的临时目录，否则较大的批次整批失败，跨站消息堵住。
awk '/^  kizuna:/ {on=1; next} on && /^  [a-z]/ {exit} on' "$script_dir/../compose.yml" > "$tmp/service"
if grep -q '^    read_only: true' "$tmp/service"; then
    grep -q '^      SQLITE_TMPDIR: /var/lib/kizuna$' "$tmp/service"
fi
