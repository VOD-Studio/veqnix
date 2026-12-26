import { readFileSync } from 'node:fs'
import { posix, resolve } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

export const root = fileURLToPath(new URL('../', import.meta.url))
export const changelogPath = 'release/changelog.json'
const versionPattern = /^\d+\.\d+\.\d+$/
const sectionTypes = new Set(['feature', 'improve', 'fix', 'security', 'other'])

export function readText(path) {
  return readFileSync(resolve(root, path), 'utf8')
}

export function readChangelog() {
  return JSON.parse(readText(changelogPath))
}

function requireValid(condition, message) {
  if (!condition) throw new Error(message)
}

function isVersion(value) {
  return typeof value === 'string' && value.length <= 32 && versionPattern.test(value)
}

function isText(value) {
  return typeof value === 'string' && value.trim().length > 0
}

function isDate(value) {
  if (typeof value !== 'string') return false
  const match = value.match(/^(\d{4}-\d{2}-\d{2})(?: (\d{2}):(\d{2}):(\d{2}))?$/)
  if (!match) return false
  const [, day, hours = '00', minutes = '00', seconds = '00'] = match
  if (Number(hours) > 23 || Number(minutes) > 59 || Number(seconds) > 59) return false
  const date = new Date(`${day}T${hours}:${minutes}:${seconds}Z`)
  return !Number.isNaN(date.getTime()) && date.toISOString().slice(0, 10) === day
}

function compareVersions(left, right) {
  const leftParts = left.split('.').map(BigInt)
  const rightParts = right.split('.').map(BigInt)
  for (let index = 0; index < leftParts.length; index += 1) {
    if (leftParts[index] > rightParts[index]) return 1
    if (leftParts[index] < rightParts[index]) return -1
  }
  return 0
}

function validateChangelog(changelog, pendingVersion) {
  requireValid(changelog && isVersion(changelog.currentVersion), 'currentVersion 必须是 MAJOR.MINOR.PATCH，且不超过 32 个字符')
  requireValid(Array.isArray(changelog.releases), 'releases 必须是数组')
  const versions = new Set()
  let previousVersion
  for (const note of changelog.releases) {
    requireValid(note && isVersion(note.version), '公告版本必须是 MAJOR.MINOR.PATCH，且不超过 32 个字符')
    requireValid(!versions.has(note.version), `公告版本重复：${note.version}`)
    requireValid(!previousVersion || compareVersions(previousVersion, note.version) > 0, '公告必须按版本号降序排列')
    requireValid(isDate(note.releasedAt), `v${note.version} 的发布日期必须是有效的 YYYY-MM-DD 或 YYYY-MM-DD HH:mm:ss`)
    requireValid(isText(note.title) && isText(note.summary), `v${note.version} 缺少标题或摘要`)
    requireValid(Array.isArray(note.sections), `v${note.version} 的 sections 必须是数组`)
    for (const section of note.sections) {
      requireValid(section && sectionTypes.has(section.type) && isText(section.title), `v${note.version} 的公告分组无效`)
      requireValid(Array.isArray(section.items) && section.items.every(isText), `v${note.version} 的公告条目必须是非空文本`)
    }
    if (note.version !== pendingVersion) {
      requireValid(note.sections.some(section => section.items.length > 0), `v${note.version} 至少需要一条更新公告`)
      const announcement = [note.title, note.summary, ...note.sections.flatMap(section => [section.title, ...section.items])]
      requireValid(announcement.every(value => !value.includes('待填写')), `v${note.version} 的公告还有占位文本`)
    }
    versions.add(note.version)
    previousVersion = note.version
  }
  requireValid(versions.has(changelog.currentVersion), 'currentVersion 在 releases 中没有对应公告')
}

// 根项目版本位于项目坐标中，子模块版本位于各自的 parent 节点中。
export const rootVersionPattern = /(<artifactId>lxq<\/artifactId>\s*<version>)([^<]+)(<\/version>)/
export const propertyVersionPattern = /(<lxq\.version>)([^<]+)(<\/lxq\.version>)/
export const parentVersionPattern = /(<parent>\s*<groupId>com\.lxq<\/groupId>\s*<artifactId>[^<]+<\/artifactId>\s*<version>)([^<]+)(<\/version>)/

function readPom(path) {
  return readText(path).replace(/<!--[\s\S]*?-->/g, '')
}

export function listPoms(path = 'pom.xml') {
  const modules = readPom(path).match(/<modules>([\s\S]*?)<\/modules>/)?.[1] ?? ''
  const children = [...modules.matchAll(/<module>\s*([^<]+?)\s*<\/module>/g)]
  return [path, ...children.flatMap(([, module]) => listPoms(posix.join(posix.dirname(path), module, 'pom.xml')))]
}

export function checkRelease({ pendingVersion } = {}) {
  const changelog = readChangelog()
  validateChangelog(changelog, pendingVersion)
  const version = changelog.currentVersion
  const frontend = JSON.parse(readText('lxq-monomer-ui/package.json'))
  const lock = JSON.parse(readText('lxq-monomer-ui/package-lock.json'))
  requireValid(frontend.version === version, `前端 package.json 的版本应为 ${version}`)
  requireValid(lock.version === version && lock.packages?.['']?.version === version,
    `前端 package-lock.json 的版本应为 ${version}`)

  const [rootPom, ...modules] = listPoms()
  const pom = readPom(rootPom)
  requireValid(pom.match(rootVersionPattern)?.[2] === version, `根 pom.xml 的项目版本应为 ${version}`)
  requireValid(pom.match(propertyVersionPattern)?.[2] === version, `根 pom.xml 的 lxq.version 应为 ${version}`)
  for (const path of modules) {
    requireValid(readPom(path).match(parentVersionPattern)?.[2] === version, `${path} 的 parent 版本应为 ${version}`)
  }
  return changelog
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  try {
    const { currentVersion } = checkRelease()
    console.log(`发布版本校验通过：v${currentVersion}`)
  } catch (error) {
    console.error(`发布版本校验失败：${error.message}`)
    process.exitCode = 1
  }
}
