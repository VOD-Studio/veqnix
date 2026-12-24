export const FORUM_CONTENT_LIMIT = 200_000

const numberFormat = new Intl.NumberFormat('zh-CN')

export function countForumCharacters(content) {
  let count = 0
  for (const _ of content) count++
  return count
}

export function forumContentCountLabel(count) {
  return `${numberFormat.format(count)} / ${numberFormat.format(FORUM_CONTENT_LIMIT)} 字`
}
