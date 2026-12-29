// 部署成功后为已发布版本补齐 Git 标签与 GitHub Release。重复执行只补缺失项。
import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

const SECTION_LABELS = { feature: '新增', improve: '优化', fix: '修复', security: '安全', other: '其他' }

export function releaseNotes(release) {
  const sections = release.sections.map((section) =>
    [`### ${SECTION_LABELS[section.type] || '更新'}：${section.title}`, '', ...section.items.map((item) => `- ${item}`)].join('\n'))
  return [release.summary, ...sections].join('\n\n') + '\n'
}

/** 从旧到新创建，当前版本最后处理并标为 Latest。历史版本失败只告警，不影响当前版本。 */
export function publishReleases(changelog, { hasTag, releaseCommit, hasRelease, create, warn }) {
  const created = []
  for (const release of [...changelog.releases].reverse()) {
    const tag = `v${release.version}`
    const current = release.version === changelog.currentVersion
    try {
      if (hasRelease(tag)) continue
      // 标签已存在时不传目标提交：GitHub 会校验它的工作流文件，与主分支不同就拒绝 GITHUB_TOKEN。
      const tagged = hasTag(tag)
      const target = tagged ? undefined : releaseCommit(release.version)
      // 没有标签也找不到发布提交的旧版本无从定位代码，跳过。
      if (!tagged && !target) {
        if (current) throw new Error(`找不到 ${tag} 的发布提交`)
        continue
      }
      create({ tag, target, title: `${tag} ${release.title}`, notes: releaseNotes(release), latest: current })
      created.push(tag)
    } catch (error) {
      if (current) throw error
      warn(`${tag} 未能补建 Release：${error.message}`)
    }
  }
  return created
}

function run(command, args, options = {}) {
  return execFileSync(command, args, { encoding: 'utf8', stdio: ['pipe', 'pipe', 'pipe'], ...options }).trim()
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const changelog = JSON.parse(readFileSync(new URL('../release/changelog.json', import.meta.url), 'utf8'))
  const published = new Set(run('gh', ['release', 'list', '--limit', '1000', '--json', 'tagName', '--jq', '.[].tagName']).split('\n'))
  const created = publishReleases(changelog, {
    hasRelease: (tag) => published.has(tag),
    hasTag: (tag) => Boolean(run('git', ['tag', '--list', tag])),
    // 当前发布直接对应已通过线上验收的提交，不依赖合并标题格式。
    releaseCommit: (version) => version === changelog.currentVersion
      ? run('git', ['rev-parse', 'HEAD'])
      : run('git', ['log', '--first-parent', '--format=%H', '--reverse',
        `-G"currentVersion"[[:space:]]*:[[:space:]]*"${version.replaceAll('.', '[.]')}"`,
        '--', 'release/changelog.json']).split('\n')[0],
    create: ({ tag, target, title, notes, latest }) => run('gh', ['release', 'create', tag,
      ...(target ? ['--target', target] : ['--verify-tag']), '--title', title, '--notes-file', '-', `--latest=${latest}`], { input: notes }),
    warn: (message) => console.log(`::warning::${message}`)
  })
  console.log(created.length ? `已创建：${created.join('、')}` : '标签与 Release 均已齐全')
}
