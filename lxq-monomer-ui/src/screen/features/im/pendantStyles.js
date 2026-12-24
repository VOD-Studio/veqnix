/**
 * 个人头像框预设。
 * code 与后端 ImChatAppearanceService.ALLOWED_AVATAR_FRAMES 白名单对应，
 * 展示样式由 AvatarPendant.vue 按类名 pendant-avatar--<code> 渲染（纯 CSS，无图片资源）。
 */
export const IM_AVATAR_FRAMES = [
  { code: '', name: '无挂件', desc: '不使用挂件' },
  { code: 'cyberpunk', name: '赛博朋克', desc: '霓虹光栅 · 夜之城' },
  { code: 'xianxia', name: '修仙因果', desc: '金丹宝光 · 因果轮转' },
  { code: 'ironman', name: '钢铁侠面具', desc: '方舟反应 · 战甲面罩' },
  { code: 'sakura', name: '樱花物语', desc: '落樱缤纷 · 春日庭院' },
  { code: 'aurora', name: '极光旅人', desc: '极光流彩 · 长夜漫游' },
  { code: 'flame', name: '烈焰行者', desc: '余烬未熄 · 淬火而行' },
  { code: 'cat', name: '猫耳相框', desc: '粉釉圆环 · 尖尖猫耳' },
  { code: 'dog', name: '小狗相框', desc: '饼干金环 · 垂垂狗耳' }
]

const FRAME_CODES = new Set(IM_AVATAR_FRAMES.map(({ code }) => code))

export const isKnownAvatarFrame = (code) => FRAME_CODES.has(String(code || ''))
