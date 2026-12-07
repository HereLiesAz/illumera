// Stremio addon handlers: pure functions of (request, kv) so they test without a network.

import { distributorsFor, BY_ID } from './registry.js'
import { PAGE_SIZE, SORTS, select, toMeta } from './query.js'

export const GENRES = [
  'Action', 'Adventure', 'Animation', 'Anime', 'Comedy', 'Crime', 'Documentary', 'Drama', 'Family', 'Fantasy',
  'History', 'Horror', 'Kids', 'Music', 'Mystery', 'News', 'Reality', 'Romance', 'Science-Fiction', 'Thriller',
  'War', 'Western',
]

const thisYear = () => new Date().getUTCFullYear()
/** Decades back to 1950, then each of the last 30 years. */
export function yearOptions(now = thisYear()) {
  const decades = []
  for (let d = Math.floor(now / 10) * 10; d >= 1950; d -= 10) decades.push(`${d}s`)
  const years = Array.from({ length: 30 }, (_, k) => String(now - k))
  return [...decades, ...years]
}

const extras = () => [
  { name: 'genre', options: GENRES },
  { name: 'sort', options: SORTS },
  { name: 'year', options: yearOptions() },
  { name: 'skip' },
]

export const catalogId = (distributorId, type) => `orig-${distributorId}-${type}`
export const ALL_ID = (type) => `orig-all-${type}`

/** The manifest for a configuration: an "all" catalog per type, then one per eligible distributor. */
export function buildManifest(config) {
  const eligible = distributorsFor(config)
  const catalogs = []
  for (const type of ['series', 'movie']) {
    catalogs.push({ type, id: ALL_ID(type), name: type === 'series' ? 'Originals · Shows' : 'Originals · Movies', extra: extras() })
  }
  for (const d of eligible) {
    catalogs.push({ type: 'series', id: catalogId(d.id, 'series'), name: d.name, extra: extras() })
    if (d.movies) catalogs.push({ type: 'movie', id: catalogId(d.id, 'movie'), name: d.name, extra: extras() })
  }
  return {
    id: 'com.hereliesaz.originals',
    version: '0.1.0',
    name: 'Originals',
    description: 'Each broadcaster and streamer\'s own shows and films, one catalog per distributor, by language.',
    resources: ['catalog'],
    types: ['series', 'movie'],
    idPrefixes: ['tt'],
    catalogs,
    behaviorHints: { configurable: true, configurationRequired: false },
  }
}

const emptyIndex = { series: [], movie: [] }

async function readIndex(kv, id) {
  return (await kv.get(`idx:${id}`, 'json')) ?? emptyIndex
}

/** Entries for a catalog id, restricted to the config's languages unless it opted into all. */
export async function catalogHandler({ type, id, extra, config }, { kv }) {
  if (type !== 'series' && type !== 'movie') return { metas: [] }
  const langs = config.all ? undefined : config.langs
  let entries
  if (id === ALL_ID(type)) {
    const eligible = distributorsFor(config).filter((d) => type === 'series' || d.movies)
    entries = (await Promise.all(eligible.map((d) => readIndex(kv, d.id)))).flatMap((ix) => ix[type] ?? [])
  } else {
    const m = /^orig-(.+)-(series|movie)$/.exec(id)
    const d = m && m[2] === type ? BY_ID.get(m[1]) : null
    if (!d) return { metas: [] }
    entries = (await readIndex(kv, d.id))[type] ?? []
  }
  const page = select(entries, { genre: extra?.genre, year: extra?.year, sort: extra?.sort, skip: extra?.skip, langs })
  return { metas: page.map((e) => toMeta(e, type)) }
}

export { PAGE_SIZE }
