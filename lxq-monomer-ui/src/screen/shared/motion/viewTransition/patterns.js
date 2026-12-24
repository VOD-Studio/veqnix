function segments(path) {
  return path.split('/').filter(Boolean)
}

export function routePath(route) {
  return typeof route === 'string' ? route.split(/[?#]/, 1)[0] : route?.path
}

// Both Vue Router's :param and Violet's $param match one segment.
// A trailing /* also matches the prefix itself.
export function matchPattern(pattern, path, params = {}) {
  if (typeof path !== 'string') return false
  const expected = segments(pattern)
  const actual = segments(path)
  const wildcard = expected.at(-1) === '*'
  if (wildcard) expected.pop()
  if (wildcard ? actual.length < expected.length : actual.length !== expected.length) return false

  return expected.every((segment, index) => {
    const value = actual[index]
    if (!segment.startsWith(':') && !segment.startsWith('$')) {
      return segment.toLowerCase() === value.toLowerCase()
    }
    const param = params[segment.slice(1)]
    return param == null || value === param || value === encodeURIComponent(param)
  })
}

export function matchesAny(patterns, path, params) {
  return patterns.some((pattern) => matchPattern(pattern, path, params))
}
