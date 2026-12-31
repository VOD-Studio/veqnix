// 门户游戏注册表：游戏中心卡片 / 门户路由 / 大厅与房间页统一从这里出。
// 新增游戏 = 在此注册一项（hall/room/history 三页 + 棋盘组件）+ 后端实现 GameRuleService，
// 通用代码（路由装配、游戏中心渲染、邀请/房间/历史框架）零改动。
// 路由 name 必须带 Portal 前缀（避开后台动态菜单命名空间，见 router/index.js 注释）。

export const gameRegistry = {
  gomoku: {
    typeCode: 'gomoku',
    inkScene: 'chess',
    scene: '/images/games/gomoku-scene.webp?v=2',
    players: '2 人',
    tagline: '执黑先行，横、竖或斜向连成五子即胜。',
    name: '五子棋',
    icon: 'gamepad',
    cover: '/images/games/gomoku.webp?v=2',
    coverPalette: 'jade',
    category: '棋盘对弈',
    description: '15×15 棋盘，黑先轮流落子，横竖斜先连五子者胜',
    hallPath: '/game/gomoku',
    roomPath: (roomId) => `/game/gomoku/room/${roomId}`,
    historyPath: '/game/gomoku/history',
    hallComponent: () => import('@/screen/pages/game/GomokuHallPage.vue'),
    /** 房间页与历史回放共用同一棋盘组件（中立位置，后台审计页也复用） */
    boardComponent: () => import('@/components/GomokuBoard/index.vue')
  },
  ddz: {
    typeCode: 'ddz',
    inkScene: 'pavilion',
    scene: '/images/games/ddz-scene.webp?v=2',
    players: '3 / 4 人',
    tagline: '叫分抢地主，抢先出完手中的牌。',
    name: '斗地主',
    icon: 'star',
    cover: '/images/games/ddz.webp?v=2',
    coverPalette: 'cinnabar',
    category: '经典牌局',
    description: '3 人一副牌或 4 人两副牌，叫分定地主，先出完手牌的一方获胜',
    hallPath: '/game/ddz',
    roomPath: (roomId) => `/game/ddz/room/${roomId}`,
    historyPath: '/game/ddz/history',
    hallComponent: () => import('@/screen/pages/game/DdzHallPage.vue'),
    /** 房间页/历史回放/后台审计共用的中立牌面组件 */
    boardComponent: () => import('@/components/DdzCards/index.vue')
  },
  nms: {
    typeCode: 'nms',
    inkScene: 'books',
    scene: '/images/games/nms-scene.webp?v=2',
    players: '4–8 人',
    tagline: '老板亮明身份，暗中找出你的同盟。',
    name: '牛马杀',
    icon: 'clipboard',
    cover: '/images/games/nms.webp?v=2',
    coverPalette: 'indigo',
    category: '身份推理',
    description: '4~8 人职场身份推理卡牌：老板明牌，忠臣/牛马/间谍暗置，支持机器人补位',
    hallPath: '/game/nms',
    roomPath: (roomId) => `/game/nms/room/${roomId}`,
    historyPath: '/game/nms/history',
    hallComponent: () => import('@/screen/pages/game/NmsHallPage.vue'),
    /** 中立牌面组件（房间页共用） */
    boardComponent: () => import('@/components/NmsCards/index.vue')
  },
  mahjong: {
    typeCode: 'mahjong',
    inkScene: 'bamboo',
    scene: '/images/games/mahjong-scene.webp?v=2',
    players: '4 人',
    tagline: '红中当赖子，摸一手好牌，等一张自摸。',
    name: '红中麻将',
    icon: 'star',
    cover: '/images/games/mahjong.webp?v=2',
    coverPalette: 'jade',
    category: '经典牌局',
    description: '4 人休闲麻将：红中固定为赖子，可选是否加入东南西北发白（112/136 张），默认仅自摸，可选吃牌和点炮胡，支持机器人补位',
    hallPath: '/game/mahjong',
    roomPath: (roomId) => `/game/mahjong/room/${roomId}`,
    historyPath: '/game/mahjong/history',
    hallComponent: () => import('@/screen/pages/game/MahjongHallPage.vue'),
    /** 中立牌面组件（房间页/后台审计共用） */
    boardComponent: () => import('@/components/MahjongTiles/index.vue')
  },
  werewolf: {
    typeCode: 'werewolf',
    inkScene: 'moon',
    scene: '/images/games/werewolf-scene.webp?v=2',
    players: '6–12 人',
    tagline: '入夜隐藏身份，天亮用发言找出狼人。',
    name: '狼人杀',
    icon: 'gamepad',
    cover: '/images/games/werewolf.webp?v=2',
    coverPalette: 'indigo',
    category: '身份推理',
    description: '6~12 人社交推理：狼人夜袭、预言家查验、女巫用药、猎人开枪、守卫守护，白天发言投票放逐，支持机器人补位',
    hallPath: '/game/werewolf',
    roomPath: (roomId) => `/game/werewolf/room/${roomId}`,
    historyPath: '/game/werewolf/history',
    hallComponent: () => import('@/screen/pages/game/WerewolfHallPage.vue'),
    /** 中立身份牌组件（房间页/后台审计共用） */
    boardComponent: () => import('@/components/WerewolfRoles/index.vue')
  }
}

// 单人游戏仅供游戏中心展示，不参与多人房间、邀请和排行榜。
export const pelicanGame = {
  typeCode: 'pelican',
  inkScene: 'river',
  name: '鹈鹕狂飙',
  category: '街头骑行',
  players: '单人',
  tagline: '沿海飞驰，抢辆好车，甩掉巡逻队。',
  scene: '/images/games/pelican-scene.webp',
  cover: '/images/games/pelican.webp',
  hallPath: '/game/pelican'
}

export const gameCatalog = { ...gameRegistry, pelican: pelicanGame }

/** 按 typeCode 取注册项（通知跳转/聊天卡片按 gameType 寻路；未注册返回 null） */
export function gameOf(typeCode) {
  return gameRegistry[typeCode] || null
}

/** 注册表驱动的门户路由段（router/index.js 的 '/' children 展开） */
export const gameRoutes = [
  // 游戏中心：所有游戏入口（卡片由注册表渲染）
  {
    path: 'game',
    name: 'PortalGame',
    component: () => import('@/screen/pages/game/GameCenterPage.vue'),
    meta: { title: '游戏中心', requiresAuth: true }
  },
  {
    path: 'game/pelican',
    name: 'PortalPelican',
    component: () => import('@/screen/pages/game/PelicanPage.vue'),
    meta: { title: pelicanGame.name, requiresAuth: true, immersiveGame: true }
  },
  {
    path: 'game/gomoku',
    name: 'PortalGameHall',
    component: gameRegistry.gomoku.hallComponent,
    meta: { title: '五子棋大厅', requiresAuth: true }
  },
  {
    path: 'game/gomoku/room/:roomId',
    name: 'PortalGameRoom',
    component: () => import('@/screen/pages/game/GameRoomPage.vue'),
    meta: { title: '五子棋对战', requiresAuth: true }
  },
  {
    path: 'game/gomoku/history',
    name: 'PortalGameHistory',
    component: () => import('@/screen/pages/game/GameHistoryPage.vue'),
    meta: { title: '我的对局', requiresAuth: true }
  },
  {
    path: 'game/ddz',
    name: 'PortalDdzHall',
    component: gameRegistry.ddz.hallComponent,
    meta: { title: '斗地主大厅', requiresAuth: true }
  },
  {
    path: 'game/ddz/room/:roomId',
    name: 'PortalDdzRoom',
    component: () => import('@/screen/pages/game/DdzRoomPage.vue'),
    meta: { title: '斗地主对战', requiresAuth: true }
  },
  {
    path: 'game/ddz/history',
    name: 'PortalDdzHistory',
    component: () => import('@/screen/pages/game/DdzHistoryPage.vue'),
    meta: { title: '我的斗地主', requiresAuth: true }
  },
  {
    path: 'game/nms',
    name: 'PortalNmsHall',
    component: gameRegistry.nms.hallComponent,
    meta: { title: '牛马杀大厅', requiresAuth: true }
  },
  {
    path: 'game/nms/room/:roomId',
    name: 'PortalNmsRoom',
    component: () => import('@/screen/pages/game/NmsRoomPage.vue'),
    meta: { title: '牛马杀对局', requiresAuth: true }
  },
  {
    path: 'game/nms/history',
    name: 'PortalNmsHistory',
    component: () => import('@/screen/pages/game/NmsHistoryPage.vue'),
    meta: { title: '我的牛马杀', requiresAuth: true }
  },
  {
    path: 'game/mahjong',
    name: 'PortalMahjongHall',
    component: gameRegistry.mahjong.hallComponent,
    meta: { title: '麻将大厅', requiresAuth: true }
  },
  {
    path: 'game/mahjong/room/:roomId',
    name: 'PortalMahjongRoom',
    component: () => import('@/screen/pages/game/MahjongRoomPage.vue'),
    meta: { title: '红中麻将对局', requiresAuth: true }
  },
  {
    path: 'game/mahjong/history',
    name: 'PortalMahjongHistory',
    component: () => import('@/screen/pages/game/MahjongHistoryPage.vue'),
    meta: { title: '我的麻将', requiresAuth: true }
  },
  {
    path: 'game/werewolf',
    name: 'PortalWerewolfHall',
    component: gameRegistry.werewolf.hallComponent,
    meta: { title: '狼人杀大厅', requiresAuth: true }
  },
  {
    path: 'game/werewolf/room/:roomId',
    name: 'PortalWerewolfRoom',
    component: () => import('@/screen/pages/game/WerewolfRoomPage.vue'),
    meta: { title: '狼人杀对局', requiresAuth: true }
  },
  {
    path: 'game/werewolf/history',
    name: 'PortalWerewolfHistory',
    component: () => import('@/screen/pages/game/WerewolfHistoryPage.vue'),
    meta: { title: '我的狼人杀', requiresAuth: true }
  }
]
