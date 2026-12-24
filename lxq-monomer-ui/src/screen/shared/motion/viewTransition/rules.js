import { START_LOCATION } from 'vue-router'
import { intentCovers } from './intent.js'
import { matchesAny, routePath } from './patterns.js'

const excludedPaths = ['/admin', '/admin/*', '/hr', '/hr/*']

export function resolveViewTransitionTypes({ from, to, intent }) {
  const fromPath = routePath(from)
  const toPath = routePath(to)
  if (from === START_LOCATION || !fromPath || !toPath || fromPath === toPath) return false
  if (matchesAny(excludedPaths, fromPath) || matchesAny(excludedPaths, toPath)) return false
  return [intentCovers(intent, fromPath, toPath) ? 'morph' : 'fade']
}
