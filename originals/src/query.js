// Filter, sort and page an index. Pure, so every catalog extra is unit-testable.

export const PAGE_SIZE = 100
export const SORTS = ['popular', 'rating', 'newest', 'oldest', 'az']

const byName = (a, b) => (a.n ?? '').localeCompare(b.n ?? '', 'en', { sensitivity: 'base' })
const num = (v, fallback) => (Number.isFinite(v) ? v : fallback)

const COMPARATORS = {
  popular: (a, b) => num(b.w, 0) - num(a.w, 0) || byName(a, b),
  rating: (a, b) => num(b.r, -1) - num(a.r, -1) || num(b.w, 0) - num(a.w, 0),
  newest: (a, b) => (b.d ?? '').localeCompare(a.d ?? '') || num(b.w, 0) - num(a.w, 0),
  // Undated titles sort last in both date orders.
  oldest: (a, b) => (a.d ? (b.d ? a.d.localeCompare(b.d) : -1) : b.d ? 1 : 0) || num(b.w, 0) - num(a.w, 0),
  az: byName,
}

/** "1994" → exact year; "1990s" → that decade; anything else → no filter. */
export function yearRange(value) {
  const m = /^(\d{4})(s?)$/.exec(String(value ?? '').trim())
  if (!m) return null
  const from = Number(m[1])
  return m[2] ? [from, from + 9] : [from, from]
}

/** Entries with an IMDb id (the only ones clients can resolve), de-duplicated, in the requested order. */
export function select(entries, { genre, year, sort, skip, langs } = {}) {
  const range = yearRange(year)
  const g = genre?.toLowerCase()
  const seen = new Set()
  const out = []
  for (const e of entries) {
    if (!e.i || seen.has(e.i)) continue
    if (langs && e.l && !langs.includes(e.l)) continue
    if (g && !(e.g ?? []).some((x) => x.toLowerCase() === g)) continue
    if (range) {
      const y = Number((e.d ?? '').slice(0, 4)) || null
      if (!y || y < range[0] || y > range[1]) continue
    }
    seen.add(e.i)
    out.push(e)
  }
  out.sort(COMPARATORS[SORTS.includes(sort) ? sort : 'popular'])
  const start = Math.max(0, Number.parseInt(skip, 10) || 0)
  return out.slice(start, start + PAGE_SIZE)
}

/** Stremio meta preview for an index entry. */
export function toMeta(e, type) {
  return {
    id: e.i,
    type,
    name: e.n,
    poster: e.p || undefined,
    releaseInfo: e.d ? e.d.slice(0, 4) : undefined,
    imdbRating: e.r != null ? e.r.toFixed(1) : undefined,
    genres: e.g?.length ? e.g : undefined,
  }
}

/** Genres present in a set of entries, most common first (the manifest-facing genre list). */
export function genresOf(entries) {
  const counts = new Map()
  for (const e of entries) for (const g of e.g ?? []) counts.set(g, (counts.get(g) ?? 0) + 1)
  return [...counts.entries()].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0])).map(([g]) => g)
}
