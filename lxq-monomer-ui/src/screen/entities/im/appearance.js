export const IM_BUBBLE_THEMES = [
  { id: '', name: '季节', desc: '跟随当前门户主题' },
  { id: 'ink', name: '墨色', desc: '浓墨底 · 浅字' },
  { id: 'paper', name: '纸片', desc: '纸白底 · 细边' },
  { id: 'washi', name: '和纸', desc: '纤维纹理 · 温润' },
  { id: 'mint', name: '薄荷', desc: '青绿微光' },
  { id: 'sunset', name: '落霞', desc: '暖橙渐变' },
  { id: 'midnight', name: '午夜', desc: '深蓝底 · 星点' },
  { id: 'sakura', name: '樱粉', desc: '浅粉 · 柔和' },
  { id: 'ocean', name: '海盐', desc: '蓝白清爽' },
  { id: 'lavender', name: '紫藤', desc: '淡紫 · 安静' },
  { id: 'cat', name: '猫爪来信', desc: '奶油粉底 · 猫爪印花' },
  { id: 'dog', name: '小狗散步', desc: '饼干暖底 · 小骨头印花' }
]

export const MAX_EQUIPPED_TITLES = 3
export const titleColorKeys = ['gold', 'violet', 'cyan', 'rose', 'green', 'slate']
export const titleIconKeys = ['star', 'sparkles', 'shield', 'heart', 'music', 'gamepad', 'users', 'edit', 'message', 'moon']

const bubbleThemeIds = new Set(IM_BUBBLE_THEMES.map(({ id }) => id))
export const isKnownBubbleTheme = (id) => bubbleThemeIds.has(id)
export const isKnownTitle = (title) =>
  typeof title?.titleCode === 'string' && /^[a-z][a-z0-9-]{1,31}$/.test(title.titleCode) &&
  typeof title.titleName === 'string' && Boolean(title.titleName.trim()) &&
  titleColorKeys.includes(title.colorKey) && titleIconKeys.includes(title.iconKey)
