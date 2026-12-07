// The crawler. TVmaze is the primary source (free, complete for TV, per-network); TMDB fills
// gaps (shows TVmaze lacks, movies), covers missing posters and ratings, and verifies by
// agreeing on a title. Everything is written as per-distributor indexes in KV: `idx:<id>` →
// { series: [entry], movie: [entry] }. Each run does a bounded slice of work, so a cron tick
// stays under the Worker subrequest cap; state in KV carries the cursor between ticks.
//
// Entry: { i: imdb id, m: tmdb id, n: name, d: first-air/release date, r: rating, w: weight 0-100,
//          p: poster url, g: [genres], l: language code, x: true when no IMDb id could be found }

import { DISTRIBUTORS, BY_ID, sourceLookup } from './registry.js'
import { langCode } from './langs.js'

const DAY = 86_400_000
const FULL_CRAWL_EVERY = 7 * DAY
const TMDB_CYCLE_EVERY = 3 * DAY
const TVMAZE_PAGES_PER_RUN = 40
const TMDB_CALLS_PER_RUN = 40
const TMDB_PAGES_PER_JOB = 5

const TMDB = 'https://api.themoviedb.org/3'
const TVMAZE = 'https://api.tvmaze.com'

const TMDB_GENRES = {
  tv: { 10759: 'Action', 16: 'Animation', 35: 'Comedy', 80: 'Crime', 99: 'Documentary', 18: 'Drama', 10751: 'Family', 10762: 'Kids', 9648: 'Mystery', 10763: 'News', 10764: 'Reality', 10765: 'Science-Fiction', 10766: 'Drama', 10767: 'Comedy', 10768: 'War', 37: 'Western' },
  movie: { 28: 'Action', 12: 'Adventure', 16: 'Animation', 35: 'Comedy', 80: 'Crime', 99: 'Documentary', 18: 'Drama', 10751: 'Family', 14: 'Fantasy', 36: 'History', 27: 'Horror', 10402: 'Music', 9648: 'Mystery', 10749: 'Romance', 878: 'Science-Fiction', 10770: 'Drama', 53: 'Thriller', 10752: 'War', 37: 'Western' },
}

export const nameKey = (name) => (name ?? '').toLowerCase().normalize('NFKD').replace(/[̀-ͯ]/g, '').replace(/&/g, 'and').replace(/^the\s+/, '').replace(/[^a-z0-9]/g, '')
const yearOf = (d) => Number(String(d ?? '').slice(0, 4)) || null
const https = (url) => (url ? url.replace(/^http:/, 'https:') : undefined)

/** fetch → JSON; null on 404 (end of TVmaze paging); one polite retry on 429. */
export function makeFetchJson(fetchImpl = fetch, sleep = (ms) => new Promise((r) => setTimeout(r, ms))) {
  const headers = { 'user-agent': 'OriginalsStremioAddon/0.1 (+https://github.com/HereLiesAz/illumera)', accept: 'application/json' }
  return async function fetchJson(url) {
    for (let attempt = 0; ; attempt++) {
      const res = await fetchImpl(url, { headers })
      if (res.status === 404) return null
      if (res.status === 429 && attempt < 2) { await sleep(2500); continue }
      if (!res.ok) throw new Error(`HTTP ${res.status}`)
      return res.json()
    }
  }
}

export function tvmazeEntry(show) {
  const imdb = show.externals?.imdb
  if (!imdb) return null
  return {
    i: imdb,
    n: show.name,
    d: show.premiered || undefined,
    r: show.rating?.average ?? null,
    w: show.weight ?? 0,
    p: https(show.image?.medium),
    g: show.genres ?? [],
    l: langCode(show.language),
  }
}

/** Replace by IMDb id; keep a poster or rating the new record lacks. */
export function mergeEntry(list, entry) {
  const at = list.findIndex((e) => e.i && e.i === entry.i)
  if (at < 0) { list.push(entry); return }
  const old = list[at]
  list[at] = { ...old, ...entry, p: entry.p ?? old.p, r: entry.r ?? old.r, m: entry.m ?? old.m }
}

async function readIdx(kv, id) {
  return (await kv.get(`idx:${id}`, 'json')) ?? { series: [], movie: [] }
}

/** One slice of the TVmaze crawl: up to TVMAZE_PAGES_PER_RUN pages, then merge into the indexes. */
export async function crawlTvmaze({ fetchJson, kv, sleep, now = Date.now(), pages = TVMAZE_PAGES_PER_RUN }) {
  const state = (await kv.get('state:tvmaze', 'json')) ?? { running: false, page: 0, lastFull: 0 }
  if (!state.running) {
    if (now - state.lastFull < FULL_CRAWL_EVERY) return { skipped: true }
    state.running = true
    state.page = 0
  }
  const lookup = sourceLookup()
  const touched = new Map() // distributor id → entries gathered this slice
  let finished = false
  for (let n = 0; n < pages; n++) {
    if (n > 0) await sleep(550) // TVmaze allows 20 calls / 10 s
    const shows = await fetchJson(`${TVMAZE}/shows?page=${state.page}`)
    if (!shows) { finished = true; break }
    for (const show of shows) {
      const keys = []
      if (show.network?.id != null) keys.push(`n:${show.network.id}`)
      if (show.webChannel?.id != null) keys.push(`w:${show.webChannel.id}`)
      const dists = new Set(keys.flatMap((k) => lookup.get(k) ?? []))
      if (!dists.size) continue
      const entry = tvmazeEntry(show)
      if (!entry) continue
      for (const d of dists) touched.set(d.id, [...(touched.get(d.id) ?? []), entry])
    }
    state.page += 1
  }
  for (const [id, entries] of touched) {
    const idx = await readIdx(kv, id)
    for (const e of entries) mergeEntry(idx.series, e)
    await kv.put(`idx:${id}`, JSON.stringify(idx))
  }
  if (finished) { state.running = false; state.lastFull = now }
  await kv.put('state:tvmaze', JSON.stringify(state))
  return { pages: state.page, finished, distributors: touched.size }
}

/** The TMDB discover jobs, in a fixed order: [distributor id, 'tv'|'movie', tmdb id]. */
export function tmdbJobs() {
  return DISTRIBUTORS.flatMap((d) => [
    ...d.tmdbTv.map((id) => [d.id, 'tv', id]),
    ...d.tmdbCo.map((id) => [d.id, 'movie', id]),
  ])
}

function tmdbEntry(item, kind) {
  const movie = kind === 'movie'
  return {
    m: item.id,
    n: movie ? item.title : item.name,
    d: (movie ? item.release_date : item.first_air_date) || undefined,
    r: item.vote_count >= 20 ? Math.round(item.vote_average * 10) / 10 : null,
    w: Math.min(100, item.popularity ?? 0),
    p: item.poster_path ? `https://image.tmdb.org/t/p/w342${item.poster_path}` : undefined,
    g: [...new Set((item.genre_ids ?? []).map((g) => TMDB_GENRES[kind][g]).filter(Boolean))],
    l: langCode(item.original_language),
  }
}

/** Same title within a year of each other. */
function sameTitle(a, b) {
  if (nameKey(a.n) !== nameKey(b.n)) return false
  const ya = yearOf(a.d), yb = yearOf(b.d)
  return !ya || !yb || Math.abs(ya - yb) <= 1
}

/**
 * Fold TMDB items into a list: a title TVmaze already has only gets its missing poster and
 * rating filled (and its TMDB id recorded); a new one is added unresolved (no IMDb id yet).
 */
export function foldTmdb(list, items, kind) {
  let changed = false
  for (const item of items) {
    const e = tmdbEntry(item, kind)
    if (!e.n) continue
    const same = list.find((x) => sameTitle(x, e))
    if (same) {
      if (!same.p && e.p) { same.p = e.p; changed = true }
      if (same.r == null && e.r != null) { same.r = e.r; changed = true }
      if (!same.m) { same.m = e.m; changed = true }
    } else {
      list.push(e)
      changed = true
    }
  }
  return changed
}

/** Look up IMDb ids for unresolved entries, at most `limit`; returns calls spent. */
export async function resolveImdb({ list, kind, fetchJson, key, limit }) {
  let spent = 0
  for (const e of list) {
    if (spent >= limit) break
    if (e.i || e.x || !e.m) continue
    const data = await fetchJson(`${TMDB}/${kind}/${e.m}/external_ids?api_key=${key}`)
    spent += 1
    if (data?.imdb_id) e.i = data.imdb_id
    else e.x = true // nothing a client could resolve; do not ask again
  }
  return spent
}

/** One slice of TMDB work, resuming at the saved cursor. */
export async function crawlTmdb({ fetchJson, kv, key, now = Date.now(), budget = TMDB_CALLS_PER_RUN }) {
  if (!key) return { skipped: 'no TMDB key' }
  const jobs = tmdbJobs()
  const state = (await kv.get('state:tmdb', 'json')) ?? { job: 0, page: 1, lastCycle: 0, running: true }
  if (!state.running) {
    if (now - state.lastCycle < TMDB_CYCLE_EVERY) return { skipped: true }
    Object.assign(state, { running: true, job: 0, page: 1 })
  }
  let calls = 0
  while (state.job < jobs.length && calls < budget) {
    const [distId, kind, tmdbId] = jobs[state.job]
    const idx = await readIdx(kv, distId)
    const list = idx[kind === 'movie' ? 'movie' : 'series']
    const at = `${state.job}:${state.page}`

    // 1. Resolve what is pending for this distributor; stay here until it is all resolved.
    const spent = await resolveImdb({ list, kind, fetchJson, key, limit: budget - calls })
    calls += spent
    if (spent > 0) await kv.put(`idx:${distId}`, JSON.stringify(idx))
    if (list.some((e) => !e.i && !e.x && e.m)) break // budget gone mid-way: resume here next run

    if (state.fetched !== at) {
      // 2. Fetch this page and fold it in; the next pass resolves what it added.
      const param = kind === 'movie' ? 'with_companies' : 'with_networks'
      const data = await fetchJson(`${TMDB}/discover/${kind}?${param}=${tmdbId}&sort_by=popularity.desc&page=${state.page}&api_key=${key}`)
      calls += 1
      if (foldTmdb(list, data?.results ?? [], kind)) await kv.put(`idx:${distId}`, JSON.stringify(idx))
      state.fetched = at
      state.lastPage = Math.min(data?.total_pages ?? 1, TMDB_PAGES_PER_JOB)
    } else {
      // 3. Page done and resolved: advance.
      if (state.page >= state.lastPage) { state.job += 1; state.page = 1 } else state.page += 1
    }
  }
  if (state.job >= jobs.length) Object.assign(state, { running: false, lastCycle: now })
  await kv.put('state:tmdb', JSON.stringify(state))
  return { calls, job: state.job, of: jobs.length }
}

/** The cron entry: a TVmaze slice, then a TMDB slice; one failing source does not stop the other. */
export async function runCrawl(env, deps = {}) {
  const fetchJson = deps.fetchJson ?? makeFetchJson()
  const sleep = deps.sleep ?? ((ms) => new Promise((r) => setTimeout(r, ms)))
  const kv = env.ORIGINALS
  const out = {}
  try { out.tvmaze = await crawlTvmaze({ fetchJson, kv, sleep }) } catch (e) { out.tvmaze = { error: String(e) } }
  try { out.tmdb = await crawlTmdb({ fetchJson, kv, key: env.TMDB_API_KEY }) } catch (e) { out.tmdb = { error: String(e) } }
  return out
}

export { BY_ID }
