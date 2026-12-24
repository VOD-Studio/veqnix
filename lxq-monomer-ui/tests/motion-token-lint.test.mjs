import assert from 'node:assert/strict'
import { readdir, readFile } from 'node:fs/promises'
import { join, relative, resolve, sep } from 'node:path'
import test from 'node:test'
import postcss from 'postcss'
import { parse } from 'vue/compiler-sfc'

const src = resolve(import.meta.dirname, '../src')
const globalStyles = /^(?:screen\/app\/styles|assets\/styles)\//
const explicitAll = /(?:^|[\s,])all(?=$|[\s,!])/i
const timeLiteral = /(?<![\w.-])[+-]?(?:\d*\.)?\d+(?:e[+-]?\d+)?(?:ms|s)\b/i

// These five parameters belong to the tech decoration catalogue. Its individual
// offsets and oscillator periods preserve the phase of independent effects.
const techFxTimings = new Set([
  '--fx-beam-duration', '--fx-delay', '--fx-duration', '--fx-entry-delay', '--fx-hover-duration',
])

async function* styleFiles(directory) {
  for (const entry of await readdir(directory, { withFileTypes: true })) {
    const path = join(directory, entry.name)
    if (entry.isDirectory()) yield* styleFiles(path)
    else if (/\.(?:vue|s?css)$/i.test(entry.name)) yield path
  }
}

test('styles declare transition properties and use central timing tokens', async () => {
  const violations = []
  for await (const path of styleFiles(src)) {
    const name = relative(src, path).split(sep).join('/')
    const source = await readFile(path, 'utf8')
    const styles = name.endsWith('.vue') ? parse(source, { filename: name }).descriptor.styles : [{
      content: source, lang: name.endsWith('.scss') ? 'scss' : 'css',
    }]
    for (const style of styles) {
      const content = style.lang === 'scss'
        ? style.content.replace(/(^[\t ]*|[;{}][\t ]*)\/\/[^\r\n]*/gm, '$1')
          .replace(/#\{[^{}\r\n]*\}/g, 'sass-interpolation')
        : style.content
      postcss.parse(content, { from: name }).walkDecls((declaration) => {
        const property = declaration.prop.toLowerCase().replace(/^-(?:webkit|moz|o)-/, '')
        const value = declaration.value.replace(/\/\*[\s\S]*?\*\//g, ' ')
        const line = declaration.source.start.line + (style.loc?.start.line ?? 1) - 1
        const location = `${name}:${line} (${property}: ${value})`

        if (/^transition(?:-property)?$/.test(property) && explicitAll.test(value)) {
          violations.push(`Specify the transitioned properties in ${location}`)
        }
        if (!globalStyles.test(name) || !timeLiteral.test(value)) return
        if (name === 'screen/app/styles/motion.css' && property.startsWith('--motion-')) return
        if (name === 'screen/app/styles/tech-fx.css' && techFxTimings.has(property) &&
            declaration.parent.selector?.includes("[data-portal-theme='tech']")) return
        violations.push(`Use a motion token in ${location}`)
      })
    }
  }
  assert.deepEqual(violations, [])
})
