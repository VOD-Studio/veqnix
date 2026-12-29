export function rangeStart(today, range) {
  if (range === 'month') return today.slice(0, 7) + '-01'
  if (range === 'all') return ''
  const date = new Date(today + 'T00:00:00Z')
  date.setUTCDate(date.getUTCDate() - Number(range) + 1)
  return date.toISOString().slice(0, 10)
}

export function summarize(entries, from) {
  const models = new Map()
  let tokens = 0
  const cost = {}
  for (const entry of entries) {
    if (entry.day < from) continue
    const { provider, model } = entry
    const key = JSON.stringify([provider, model])
    const row = models.get(key) || { provider, model, tokens: 0, input: 0, output: 0, calls: 0, cached: 0, cost: null }
    for (const field of ['tokens', 'input', 'output', 'calls', 'cached']) row[field] += Number(entry[field])
    tokens += Number(entry.tokens)
    if (entry.cost != null) {
      row.cost = (row.cost || 0) + Number(entry.cost)
      cost[provider] = (cost[provider] || 0) + Number(entry.cost)
    }
    models.set(key, row)
  }
  return { tokens, cost, rows: [...models.values()].sort((a, b) => b.tokens - a.tokens) }
}

export function trend(entries, today, days) {
  const values = new Map()
  for (const e of entries) values.set(e.day, (values.get(e.day) || 0) + Number(e.tokens))
  return Array.from({ length: days }, (_, i) => {
    const day = rangeStart(today, days - i)
    return { day, tokens: values.get(day) || 0 }
  })
}
