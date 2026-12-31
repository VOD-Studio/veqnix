import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'
import { syncAppearance, PORTAL_THEMES } from '../src/screen/shared/theme/appearance.js'

test('web ink activation is reversible for every other theme and follows system night mode', () => {
  const root = { dataset: {}, style: {} }
  for (const {value:theme} of PORTAL_THEMES) {
    if (theme === 'ink') continue
    syncAppearance({theme:'ink', appearance:'system'}, true, root)
    assert.equal(root.dataset.yundu, '')
    assert.equal(root.dataset.resolvedAppearance, 'dark')
    assert.ok(!('portalTheme' in root.dataset))
    syncAppearance({theme, appearance:'light'}, false, root)
    assert.ok(!('yundu' in root.dataset))
    assert.equal(root.dataset.portalTheme, theme)
  }
})

test('the ink artwork catalogue has local production assets and no demonstration portraits', async () => {
  for (const name of ['a.webp','b.webp','marks.webp','moonlight.webp','cloudbank.webp','proof.webp','cat.svg','brush.woff2','OFL.txt']) {
    const data = await readFile(new URL('../public/images/yundu/' + name, import.meta.url))
    assert.ok(data.length > 0, name)
    if (name.endsWith('.webp')) assert.equal(data.toString('ascii',8,12),'WEBP')
  }
  const home = await readFile(new URL('../src/screen/pages/candidate/YunduDashboard.vue',import.meta.url), 'utf8')
  assert.doesNotMatch(home,/portraits\.|designs\/yundu|\/jobs['"]|\/hr['"]/)
})
