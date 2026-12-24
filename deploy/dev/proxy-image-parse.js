// 解析 OCI/Docker v2 manifest，输出 bash 可 eval 的赋值：CFG/CFGMT/MMT/LAYERS（digest 与 size 成对，空白分隔）
const fs = require('fs')
const j = JSON.parse(fs.readFileSync(process.argv[2], 'utf8'))
const lines = [
  `CFG=${j.config.digest}`,
  `CFGMT=${j.config.mediaType}`,
  `MMT=${j.mediaType || 'application/vnd.docker.distribution.manifest.v2+json'}`,
]
const layers = j.layers.map(l => `${l.digest} ${l.size} ${l.mediaType || ''}`).join('\n')
process.stdout.write(lines.join('\n') + '\nLAYERS=(\n' + layers + '\n)\n')
