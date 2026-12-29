import { execFileSync } from 'node:child_process'
import { isDeepStrictEqual } from 'node:util'
import { writeFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { pathToFileURL } from 'node:url'
import { checkRelease, changelogPath } from './check-release.mjs'

function html(value) {
  return value.replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;')
}

// 公告标题最多 50 个字符。正文只接受文本，打包后不在 shell 中拼接用户文案。
export function noticePayload(note) {
  const title = `v${note.version} ${note.title}`
  if ([...title].length > 50) throw new Error('系统公告标题含版本号不能超过 50 字')
  const sections = note.sections.filter(section => section.items.length).map(section =>
    `<h3>${html(section.title)}</h3><ul>${section.items.map(text => `<li>${html(text)}</li>`).join('')}</ul>`)
  const content = `<p>${html(note.summary)}</p>${sections.join('')}`
  return [note.version, Buffer.from(title).toString('hex'), Buffer.from(content).toString('hex'), ''].join('\n')
}

export function checkPlan({ currentVersion, releases }, previous, { mode, hotfix, retry }) {
  if (currentVersion !== releases[0]?.version) throw new Error('当前版本必须对应最新一条公告')
  if (previous) {
    const history = releases.slice(-previous.releases.length)
    if (!isDeepStrictEqual(history, previous.releases)) throw new Error('已发布公告不可改写或删除，请新增版本')
    if (mode === 'full' && !retry && releases.length !== previous.releases.length + 1) {
      throw new Error('正式发布需递增版本并新增一条更新日志，请运行 node scripts/release.mjs prepare --minor 或 --patch')
    }
  }
  if (mode === 'frontend-only' || mode === 'backend-only') {
    if (!hotfix) throw new Error('单端部署会跳过版本公告。正式上线请升级版本并使用 [deploy:fullstack]，紧急修复请显式声明 [hotfix]')
    if (!previous || currentVersion !== previous.currentVersion || !isDeepStrictEqual(previous.releases, releases)) {
      throw new Error('热修复必须沿用最近发布的版本和公告，版本变更请走全栈发布')
    }
  }
  return noticePayload(releases[0])
}

function git(...args) {
  return execFileSync('git', args, { encoding: 'utf8', windowsHide: true }).trim()
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  const changelog = checkRelease()
  const [mode, option] = process.argv.slice(2)
  if (mode === 'pack') {
    writeFileSync(option, noticePayload(changelog.releases[0]))
  } else {
    const tag = git('tag', '--list', '--sort=-v:refname', 'v*').split('\n').find(t => /^v\d+\.\d+\.\d+$/.test(t))
    const previous = tag ? JSON.parse(git('show', `${tag}:${changelogPath}`)) : null
    const retry = Boolean(tag && git('rev-list', '-1', tag) === git('rev-parse', 'HEAD'))
    checkPlan(changelog, previous, { mode, retry, hotfix: option === 'hotfix' })
    console.log(`站点发布校验通过，基准 ${tag || '首次发布'}，目标 v${changelog.currentVersion}，模式 ${mode}`)
  }
}
