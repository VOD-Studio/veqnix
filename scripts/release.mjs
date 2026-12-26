import { spawnSync } from 'node:child_process'
import { writeFileSync } from 'node:fs'
import { resolve } from 'node:path'
import {
  changelogPath, checkRelease, listPoms, parentVersionPattern, propertyVersionPattern,
  readText, root, rootVersionPattern,
} from './check-release.mjs'

const frontendDir = 'lxq-monomer-ui'
const increments = ['--major', '--minor', '--patch']

function launch(program, args, cwd = root) {
  const settings = { cwd, encoding: 'utf8', windowsHide: true }
  if (process.platform === 'win32' && (program === 'mvn' || program === 'npm')) {
    const location = spawnSync('where.exe', [program], settings)
    if (location.status !== 0) {
      return { error: location.error ?? Object.assign(new Error(`PATH 中没有 ${program}`), { code: 'ENOENT' }) }
    }
    // Windows 的 Maven 和 npm 入口是批处理。这里的参数只包含固定选项与数字版本号。
    return spawnSync(process.env.ComSpec ?? 'cmd.exe', ['/d', '/c', program, ...args], settings)
  }
  return spawnSync(program, args, settings)
}

function requireSuccess(program, result) {
  if (result.error) throw result.error
  if (result.status !== 0) {
    const output = [result.stdout, result.stderr].filter(Boolean).join('\n').trim()
    throw new Error(output || `${program} 执行失败（${result.signal ?? result.status}）`)
  }
  return result.stdout.trim()
}

function run(program, args, cwd) {
  return requireSuccess(program, launch(program, args, cwd))
}

function releaseFiles(poms) {
  return [changelogPath, ...poms, `${frontendDir}/package.json`, `${frontendDir}/package-lock.json`]
}

function save(path, content) {
  writeFileSync(resolve(root, path), content, 'utf8')
}

function nextVersion(version, increment) {
  return version.split('.').map((part, index) => {
    if (index === increment) return BigInt(part) + 1n
    return index > increment ? 0 : part
  }).join('.')
}

function today() {
  const date = new Date()
  const year = date.getFullYear()
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  const hours = String(date.getHours()).padStart(2, '0')
  const minutes = String(date.getMinutes()).padStart(2, '0')
  const seconds = String(date.getSeconds()).padStart(2, '0')
  return `${year}-${month}-${day} ${hours}:${minutes}:${seconds}`
}

function updateVersion(xml, pattern, oldVersion, newVersion) {
  return xml.replace(pattern, (match, before, previous, after) =>
    previous === oldVersion ? `${before}${newVersion}${after}` : match)
}

function syncMaven(poms, oldVersion, newVersion) {
  const mavenOptions = ['-q', `-DnewVersion=${newVersion}`, '-DgenerateBackupPoms=false']
  const goals = [
    ['versions:set', ...mavenOptions, '-DprocessAllModules=true'],
    ['versions:set-property', ...mavenOptions, '-Dproperty=lxq.version'],
  ]
  for (const args of goals) {
    const result = launch('mvn', args)
    const output = `${result.stdout ?? ''}\n${result.stderr ?? ''}`
    if (result.error?.code === 'ENOENT' ||
        (result.status !== 0 && /NoPluginFoundForPrefixException|No plugin found for prefix 'versions'|versions-maven-plugin[^\r\n]+could not be resolved/i.test(output))) {
      console.log('Maven 或 Versions 插件不可用，改用项目版本字段同步。')
      for (const path of poms) {
        const xml = readText(path)
        const patterns = path === 'pom.xml' ? [rootVersionPattern, propertyVersionPattern] : [parentVersionPattern]
        save(path, patterns.reduce((content, pattern) => updateVersion(content, pattern, oldVersion, newVersion), xml))
      }
      return
    }
    requireSuccess('mvn', result)
  }
}

function prepare(option) {
  const increment = increments.indexOf(option)
  if (increment < 0) throw new Error('请选择 --major、--minor 或 --patch')
  if (run('git', ['status', '--porcelain'])) throw new Error('请提交或保存工作区改动后再准备发布')
  const changelog = checkRelease()
  const oldVersion = changelog.currentVersion
  const version = nextVersion(oldVersion, increment)
  const poms = listPoms()
  const originals = new Map(releaseFiles(poms).map(path => [path, readText(path)]))

  changelog.currentVersion = version
  changelog.releases.unshift({
    version,
    releasedAt: today(),
    title: '待填写：一句话概括',
    summary: '待填写：本次更新对用户意味着什么',
    sections: [],
  })
  try {
    save(changelogPath, `${JSON.stringify(changelog, null, 2)}\n`)
    syncMaven(poms, oldVersion, version)
    run('npm', ['version', version, '--no-git-tag-version', '--allow-same-version'], resolve(root, frontendDir))
    checkRelease({ pendingVersion: version })
  } catch (error) {
    for (const [path, content] of originals) save(path, content)
    throw error
  }
  console.log(`v${version} 已准备。填写 ${changelogPath} 后运行 node scripts/release.mjs commit。`)
}

function commit() {
  const changelog = checkRelease()
  const tag = `v${changelog.currentVersion}`
  const { title } = changelog.releases.find(note => note.version === changelog.currentVersion)
  if (run('git', ['tag', '--list', tag])) throw new Error(`标签 ${tag} 已存在`)
  const files = releaseFiles(listPoms())
  run('git', ['add', '--', ...files])
  console.log(run('git', ['commit', '--only', '-m', `chore(release): ${tag} [deploy]`, '--', ...files]))
  try {
    run('git', ['tag', '-a', tag, '-m', `Release ${tag} — ${title}`])
  } catch (error) {
    throw new Error(`发布提交已创建，但标签 ${tag} 未创建：${error.message}`)
  }
  console.log(`已创建 ${tag}。确认后执行：\n  git push origin lxq-monomer\n  git push origin ${tag}`)
}

try {
  const [command, option, extra] = process.argv.slice(2)
  if (command === 'prepare' && !extra) prepare(option)
  else if (command === 'commit' && !option) commit()
  else throw new Error('用法：node scripts/release.mjs prepare --major|--minor|--patch，或 release.mjs commit')
} catch (error) {
  console.error(`发布失败：${error.message}`)
  process.exitCode = 1
}
