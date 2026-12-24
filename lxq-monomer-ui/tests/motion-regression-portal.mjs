const account = {
  userId: 501, userName: 'motion-fixture', nickName: '动效验收',
  email: 'motion@example.test', emailVerified: '1',
}
const author = { userId: 701, userName: 'lin', nickName: '林清', signature: '记录阅读和创作。', online: true }
const timestamp = '2026-12-01T09:10:00+08:00'
const cover = '/statics/motion-fixture-cover.svg'
const position = {
  id: 41, name: '交互设计师', category: '设计', requirements: '产品原型、可用性测试与交互规范',
  description: '负责门户体验和内容设计。', salaryRange: '15–25K',
}
const positions = [
  position,
  ...Array.from({ length: 11 }, (_, index) => ({
    ...position, id: 42 + index, name: `开放职位 ${index + 2}`, category: index % 2 ? '研发' : '设计',
  })),
]
const post = {
  postId: 91, userId: author.userId, nickName: author.nickName, createTime: timestamp,
  title: '阅读与设计记录', content: Array.from({ length: 12 }, (_, index) =>
    `第 ${index + 1} 节。记录真实页面中的段落、排版、图像和阅读体验。`).join('\n\n'),
  attachments: [{ kind: 'image', name: '阅读配图', url: cover }],
}
const longPostWithPhotos = {
  ...post,
  content: ['阅读环境', '版式安排', '配图说明', '采集方法', '观察记录', '结语'].map((heading, index) => {
    const level = index === 2 ? '###' : '##'
    const paragraph = '对照记录保留段落、标题和图像的位置，便于逐节阅读和复查。'
    return `${level} ${heading}\n\n${Array(5).fill(paragraph).join('\n\n')}`
  }).join('\n\n'),
  attachments: Array.from({ length: 8 }, (_, index) => ({
    kind: 'image', name: `阅读配图 ${index + 1}`, url: `${cover}?photo=${index + 1}`,
  })),
}
const posts = [
  post,
  ...Array.from({ length: 7 }, (_, index) => ({
    ...post, postId: 92 + index, title: `论坛讨论 ${index + 2}`, content: '讨论日常工作与阅读。',
    attachments: [],
  })),
]
const conversation = {
  conversationId: 101, peerUserId: author.userId, peerUserName: author.userName, peerNickName: author.nickName,
  lastMessageContent: '欢迎来到协作空间。', lastMessageTime: timestamp,
}
const gameStats = { totalGames: 5, winGames: 3, winRate: 0.6, winRateRank: 2 }
const musicTrack = { id: '1', name: '雨后', artists: [{ id: '10', name: '测试音乐人' }], album: { id: '100', name: '春日纪行' } }
const musicPlaylist = { id: '11', name: '雨天书房', creator: '林清', trackCount: 1, cover }

export const portalRoutes = [
  { path: '/', ready: '#home-title' },
  { path: '/jobs', ready: '[data-job-id="41"]' },
  { path: '/job/41', ready: '.job-detail__name' },
  { path: '/forum', ready: '[data-forum-post="91"]' },
  { path: '/forum/91', ready: '.post-detail__title' },
  { path: '/music', ready: '.music-page__library [role="tablist"]' },
  { path: '/chat', ready: '.chat-page [data-conversation-id="101"]' },
  { path: '/assistant', ready: '.assistant-page__workspace textarea' },
  { path: '/game', ready: '#game-center-featured' },
  { path: '/game/ddz', ready: '.ddz-hall__room.is-open' },
  { path: '/game/nms', ready: '.nms-hall__room.is-open' },
  { path: '/login', ready: '.login-form #login-username', guest: true },
  { path: '/register', ready: '.auth-form input[autocomplete="username"]', guest: true },
  { path: '/me', ready: '.profile-page .profile-form', mobileReady: '.profile-page .profile-tabs [data-profile-tab="profile"]' },
  { path: '/moments/701', ready: '.moments-timeline > .moment-item:first-child .moment-card' },
]

function portalResponse(path, query, richForumPost) {
  switch (path) {
    case '/system/user/getInfo':
      return { user: account, roles: ['common'], permissions: [] }
    case '/system/user/profile':
    case '/api/im/users/501/profile':
      return account
    case '/api/im/users/701/profile':
      return author
    case '/code':
      return { captchaEnabled: false }
    case '/auth/login':
      return { access_token: 'portal-motion-fixture', expires_in: 900 }
    case '/auth/register/availability':
      return { username: true, email: true, phone: true }
    case '/auth/register':
    case '/auth/email/code':
      return null
    case '/auth/social/providers':
      return []
    case '/api/im/conversations':
      return [conversation]
    case '/api/im/unread/count':
      return { total: 0, conversations: {}, groups: {} }
    case '/api/im/messages':
      return { records: [
        { msgId: 1, conversationId: 101, senderId: author.userId, receiverId: account.userId,
          msgType: 1, status: 1, content: conversation.lastMessageContent, sendTime: timestamp },
      ], hasMore: false }
    case '/api/im/users':
      return { records: [author], hasMore: false, total: 1 }
    case '/resume/api/positions/enabled':
      return positions.slice(0, Number(query.get('limit')) || positions.length)
    case '/resume/api/positions/popular':
      return positions.slice(0, 3).map((item, index) => ({ ...item, applicationCount: 8 - index }))
    case '/resume/api/positions/enabled/41':
      return position
    case '/forum/browse/posts':
      return { records: posts, total: posts.length, hasMore: false }
    case '/forum/browse/hot-posts':
      return posts.slice(0, 3)
    case '/forum/browse/posts/91':
      return richForumPost ? longPostWithPhotos : post
    case '/forum/browse/posts/91/comments':
      return { records: [], total: 0, hasMore: false }
    case '/api/music/public/config':
      return { enabled: false, playlists: [] }
    case '/api/music/account':
      return { serviceEnabled: true, bindable: true, bound: false, provider: 'netease', providerName: '网易云音乐' }
    case '/api/music/hot':
      return [{ keyword: '雨后' }]
    case '/api/music/recommend/playlists':
      return [musicPlaylist]
    case '/api/music/recommend/new-songs':
      return [musicTrack]
    case '/assistant/v1/sessions':
      return [{ id: 42, sessionName: '项目周报', updateTime: timestamp }]
    case '/assistant/v1/sessions/42/generations':
      return { messages: [
        { id: 1, role: 'user', content: '帮我整理周报。' },
        { id: 2, role: 'assistant', content: '## 本周事项\n\n交互回归、内容排版与可访问性。' },
      ], generations: [], actions: [] }
    case '/api/game/types':
      return ['gomoku', 'ddz', 'nms'].map(typeCode => ({ typeCode }))
    case '/api/game/gomoku/stats/me':
    case '/api/game/ddz/stats/me':
    case '/api/game/nms/stats/me':
      return gameStats
    case '/api/game/ddz/rooms/open':
      return [{ roomId: 44, roomNo: 'A044', status: 'WAITING', mySeat: -1, playerMode: 3 }]
    case '/api/game/nms/rooms/open':
      return [{ roomId: 45, roomNo: 'A045', status: 'WAITING', mySeat: -1, playerMode: 4 }]
    default:
      return []
  }
}

export async function installPortalMotionFixtures(context, { baseUrl, guest = false, richForumPost = false } = {}) {
  if (!guest) await context.addCookies([{ url: baseUrl, name: 'Admin-Token', value: 'portal-motion-fixture' }])

  await context.route(url => url.pathname === cover, route => route.fulfill({
    contentType: 'image/svg+xml',
    body: '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 640 400"><rect width="640" height="400" fill="#41645d"/></svg>',
  }))
  await context.routeWebSocket('**/ws/chat', socket => {
    const send = (type, data) => socket.send(JSON.stringify({ type, data }))
    send('ready', { userId: account.userId })
    socket.onMessage(raw => {
      const frame = JSON.parse(String(raw))
      if (frame.type === 'heartbeat') send('heartbeat_ack', {})
    })
  })
  await context.routeWebSocket('**/ws/game', () => {})
  await context.route(/\/screen-api\//, route => {
    const { pathname, searchParams } = new URL(route.request().url())
    const path = pathname.slice('/screen-api'.length)
    const data = portalResponse(path, searchParams, richForumPost)
    return route.fulfill({ json: path.startsWith('/resume/') ? data : { code: 200, data } })
  })
}
