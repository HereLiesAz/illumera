import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { DISTRIBUTORS, distributorsFor, sourceLookup } from '../src/registry.js'
import { langCode, parseConfig, configSegment } from '../src/langs.js'
import { select, yearRange, toMeta, genresOf, PAGE_SIZE } from '../src/query.js'
import { buildManifest, catalogHandler, yearOptions, catalogId, ALL_ID } from '../src/addon.js'
import { parsePath } from '../src/index.js'
import { crawlTvmaze, crawlTmdb, foldTmdb, resolveImdb, tvmazeEntry, runCrawl, nameKey, makeFetchJson } from '../src/crawl.js'

const fakeKv = (seed = {}) => {
  const m = new Map(Object.entries(seed).map(([k, v]) => [k, JSON.stringify(v)]))
  return { m, get: async (k) => (m.has(k) ? JSON.parse(m.get(k)) : null), put: async (k, v) => { m.set(k, v) } }
}
const noSleep = async () => {}

const E = (i, n, extra = {}) => ({ i, n, d: '2000-01-01', r: 7, w: 10, g: ['Drama'], l: 'en', ...extra })

test('registry ids are unique and every distributor has a source', () => {
  const ids = DISTRIBUTORS.map((d) => d.id)
  assert.equal(new Set(ids).size, ids.length)
  for (const d of DISTRIBUTORS) assert.ok(d.tv.length + d.web.length + d.tmdbTv.length > 0, d.id)
  for (const d of DISTRIBUTORS.filter((x) => x.movies)) assert.ok(d.tmdbCo.length > 0, `${d.id} needs a movie source`)
})

test('language codes: names, locales, three-letter', () => {
  assert.equal(langCode('English'), 'en')
  assert.equal(langCode('pt-BR'), 'pt')
  assert.equal(langCode('nb'), 'no')
  assert.equal(langCode('jpn'), 'ja')
  assert.equal(langCode('Klingon'), null)
  assert.equal(langCode(null), null)
})

test('config: default English, list, all is opt-in, junk is ignored', () => {
  assert.deepEqual(parseConfig(undefined), { all: false, langs: ['en'] })
  assert.deepEqual(parseConfig(encodeURIComponent('lang=fr,es,xx')), { all: false, langs: ['fr', 'es'] })
  assert.deepEqual(parseConfig(encodeURIComponent('lang=all')), { all: true, langs: [] })
  assert.deepEqual(parseConfig('%E0%A4%A'), { all: false, langs: ['en'] })
  assert.deepEqual(parseConfig(configSegment({ all: false, langs: ['de', 'it'] })), { all: false, langs: ['de', 'it'] })
})

test('distributors follow the language set; global streamers are always in; all is everything', () => {
  const fr = distributorsFor({ all: false, langs: ['fr'] }).map((d) => d.id)
  assert.ok(fr.includes('tf1') && fr.includes('netflix') && !fr.includes('cbs'))
  assert.equal(distributorsFor({ all: true, langs: [] }).length, DISTRIBUTORS.length)
})

test('source lookup maps network and web-channel ids', () => {
  const l = sourceLookup()
  assert.deepEqual(l.get('n:2').map((d) => d.id), ['cbs'])
  assert.deepEqual(l.get('w:1').map((d) => d.id), ['netflix'])
  assert.ok(l.get('n:12').some((d) => d.id === 'bbc'))
})

// ---- query extras

const SAMPLE = [
  E('tt1', 'Bravo', { d: '1994-05-01', r: 9, w: 5, g: ['Drama', 'Crime'] }),
  E('tt2', 'alpha', { d: '1999-05-01', r: 6, w: 50, g: ['Comedy'] }),
  E('tt3', 'Charlie', { d: '2021-05-01', r: 8, w: 30, g: ['Drama'] }),
  E('tt4', 'Delta', { d: undefined, r: null, w: 1, g: [] }),
  E('tt5', 'No id', { i: undefined }),
  E('tt1', 'Bravo duplicate', { d: '1994-05-01' }),
]
const ids = (xs) => xs.map((e) => e.i)

test('sorts: popular (default), rating, newest, oldest, az', () => {
  assert.deepEqual(ids(select(SAMPLE, {})), ['tt2', 'tt3', 'tt1', 'tt4'])
  assert.deepEqual(ids(select(SAMPLE, { sort: 'popular' })), ['tt2', 'tt3', 'tt1', 'tt4'])
  assert.deepEqual(ids(select(SAMPLE, { sort: 'rating' })), ['tt1', 'tt3', 'tt2', 'tt4'])
  assert.deepEqual(ids(select(SAMPLE, { sort: 'newest' })), ['tt3', 'tt2', 'tt1', 'tt4'])
  assert.deepEqual(ids(select(SAMPLE, { sort: 'oldest' })), ['tt1', 'tt2', 'tt3', 'tt4'])
  assert.deepEqual(ids(select(SAMPLE, { sort: 'az' })), ['tt2', 'tt1', 'tt3', 'tt4'])
  assert.deepEqual(ids(select(SAMPLE, { sort: 'nonsense' })), ['tt2', 'tt3', 'tt1', 'tt4'])
})

test('genre filter is case-insensitive; entries without an IMDb id and duplicates never show', () => {
  assert.deepEqual(ids(select(SAMPLE, { genre: 'drama' })), ['tt3', 'tt1'])
  assert.ok(!ids(select(SAMPLE, {})).includes(undefined))
  assert.equal(ids(select(SAMPLE, {})).filter((x) => x === 'tt1').length, 1)
})

test('year filter: exact, decade, undated excluded', () => {
  assert.deepEqual(yearRange('1994'), [1994, 1994])
  assert.deepEqual(yearRange('1990s'), [1990, 1999])
  assert.equal(yearRange('soon'), null)
  assert.deepEqual(ids(select(SAMPLE, { year: '1990s', sort: 'oldest' })), ['tt1', 'tt2'])
  assert.deepEqual(ids(select(SAMPLE, { year: '2021' })), ['tt3'])
})

test('language filter keeps untagged and matching, drops others', () => {
  const mixed = [E('tt1', 'a', { l: 'en' }), E('tt2', 'b', { l: 'ja' }), E('tt3', 'c', { l: undefined })]
  assert.deepEqual(ids(select(mixed, { langs: ['en'] })).sort(), ['tt1', 'tt3'])
  assert.equal(select(mixed, {}).length, 3)
})

test('paging: skip + page size', () => {
  const many = Array.from({ length: 250 }, (_, k) => E(`tt${k + 1}`, `n${k}`, { w: 1000 - k }))
  assert.equal(select(many, {}).length, PAGE_SIZE)
  assert.equal(select(many, { skip: '200' }).length, 50)
  assert.equal(select(many, { skip: '250' }).length, 0)
  assert.equal(select(many, { skip: '-5' }).length, PAGE_SIZE)
})

test('metas carry what the app sorts on: name, releaseInfo, imdbRating', () => {
  const m = toMeta(E('tt9', 'Show', { d: '2011-04-17', r: 8.25, p: 'https://x/p.jpg' }), 'series')
  assert.deepEqual(m, { id: 'tt9', type: 'series', name: 'Show', poster: 'https://x/p.jpg', releaseInfo: '2011', imdbRating: '8.3', genres: ['Drama'] })
  const bare = toMeta({ i: 'tt1', n: 'x' }, 'movie')
  assert.equal(bare.imdbRating, undefined)
  assert.equal(bare.releaseInfo, undefined)
})

test('genresOf orders by frequency', () => {
  assert.deepEqual(genresOf(SAMPLE), ['Drama', 'Comedy', 'Crime'])
})

// ---- manifest and handlers

test('manifest: all-catalogs first, one per eligible distributor, every catalog has genre/sort/year/skip and none requires search', () => {
  const man = buildManifest({ all: false, langs: ['en'] })
  assert.equal(man.catalogs[0].id, ALL_ID('series'))
  assert.equal(man.catalogs[1].id, ALL_ID('movie'))
  assert.ok(man.catalogs.some((c) => c.id === catalogId('cbs', 'series') && c.name === 'CBS'))
  assert.ok(man.catalogs.some((c) => c.id === catalogId('netflix', 'movie')))
  assert.ok(!man.catalogs.some((c) => c.id === catalogId('tf1', 'series')))
  for (const c of man.catalogs) {
    assert.deepEqual(c.extra.map((x) => x.name), ['genre', 'sort', 'year', 'skip'])
    assert.ok(!c.extra.some((x) => x.isRequired))
    assert.deepEqual(c.extra[1].options, ['popular', 'rating', 'newest', 'oldest', 'az'])
  }
  assert.ok(buildManifest({ all: false, langs: ['fr'] }).catalogs.some((c) => c.id === catalogId('tf1', 'series')))
})

test('Android bundled Originals manifest matches all distributor catalog identities and extras', () => {
  const bundled = JSON.parse(readFileSync(new URL('../../app/src/main/assets/baked_addons/originals.json', import.meta.url), 'utf8'))
  const live = buildManifest({ all: true, langs: [] })
  const identities = (m) => m.catalogs.map((c) => [c.id, c.type, c.name, c.extra.map((e) => e.name)])
  assert.equal(bundled.id, live.id)
  assert.deepEqual(identities(bundled), identities(live))
})

test('year options: decades back to 1950 then the last 30 years', () => {
  const o = yearOptions(2026)
  assert.equal(o[0], '2020s')
  assert.ok(o.includes('1950s') && !o.includes('1940s'))
  assert.ok(o.includes('2026') && o.includes('1997') && !o.includes('1996'))
})

const kvWithIndexes = () => fakeKv({
  'idx:cbs': { series: [E('tt1', 'CBS Show', { w: 40 }), E('tt2', 'CBS Ja', { l: 'ja', w: 90 })], movie: [] },
  'idx:netflix': { series: [E('tt3', 'Net Show', { w: 80, g: ['Comedy'] })], movie: [E('tt4', 'Net Film', { w: 70 })] },
})

test('distributor catalog returns its own titles, filtered by the config language', async () => {
  const kv = kvWithIndexes()
  const en = await catalogHandler({ type: 'series', id: 'orig-cbs-series', extra: {}, config: { all: false, langs: ['en'] } }, { kv })
  assert.deepEqual(en.metas.map((m) => m.id), ['tt1'])
  const all = await catalogHandler({ type: 'series', id: 'orig-cbs-series', extra: {}, config: { all: true, langs: [] } }, { kv })
  assert.deepEqual(all.metas.map((m) => m.id), ['tt2', 'tt1'])
})

test('"all" catalog merges eligible distributors and applies genre/sort/year', async () => {
  const kv = kvWithIndexes()
  const cfg = { all: false, langs: ['en'] }
  const r = await catalogHandler({ type: 'series', id: ALL_ID('series'), extra: {}, config: cfg }, { kv })
  assert.deepEqual(r.metas.map((m) => m.id), ['tt3', 'tt1'])
  const c = await catalogHandler({ type: 'series', id: ALL_ID('series'), extra: { genre: 'Comedy' }, config: cfg }, { kv })
  assert.deepEqual(c.metas.map((m) => m.id), ['tt3'])
  const m = await catalogHandler({ type: 'movie', id: ALL_ID('movie'), extra: {}, config: cfg }, { kv })
  assert.deepEqual(m.metas.map((x) => x.id), ['tt4'])
})

test('unknown or mismatched catalog ids give nothing, not an error', async () => {
  const kv = kvWithIndexes()
  const cfg = { all: false, langs: ['en'] }
  for (const id of ['orig-nope-series', 'orig-cbs-movie', 'junk']) {
    assert.deepEqual(await catalogHandler({ type: 'series', id, extra: {}, config: cfg }, { kv }), { metas: [] })
  }
  assert.deepEqual(await catalogHandler({ type: 'tv', id: 'orig-cbs-series', extra: {}, config: cfg }, { kv }), { metas: [] })
})

test('paths: with and without a config segment; malformed encodings are rejected', () => {
  const a = parsePath('/manifest.json')
  assert.equal(a.resource, 'manifest')
  assert.deepEqual(a.config, { all: false, langs: ['en'] })
  const b = parsePath('/lang%3Den%2Cfr/manifest.json')
  assert.deepEqual(b.config.langs, ['en', 'fr'])
  const c = parsePath('/lang%3Dall/catalog/series/orig-cbs-series/genre%3DDrama%26sort%3Drating.json')
  assert.equal(c.config.all, true)
  assert.equal(c.id, 'orig-cbs-series')
  assert.deepEqual(c.extra, { genre: 'Drama', sort: 'rating' })
  const d = parsePath('/catalog/movie/orig-all-movie.json')
  assert.equal(d.type, 'movie')
  assert.equal(parsePath('/catalog.json'), null)
  assert.equal(parsePath('/catalog/series/x/%E0%A4%A.json'), null)
  assert.equal(parsePath('/stream/movie/tt1.json'), null)
})

// ---- crawler

const show = (id, name, net, extra = {}) => ({
  id, name, language: 'English', genres: ['Drama'], premiered: '2015-03-01', rating: { average: 7.5 }, weight: 80,
  network: net.n ? { id: net.n } : null, webChannel: net.w ? { id: net.w } : null,
  image: { medium: 'http://static.tvmaze.com/p.jpg' }, externals: { imdb: `tt${id}` }, ...extra,
})

test('tvmazeEntry needs an IMDb id and upgrades the poster to https', () => {
  assert.equal(tvmazeEntry(show(1, 'x', { n: 2 }, { externals: {} })), null)
  const e = tvmazeEntry(show(7, 'Seven', { n: 2 }))
  assert.equal(e.i, 'tt7'); assert.equal(e.p, 'https://static.tvmaze.com/p.jpg'); assert.equal(e.l, 'en')
})

test('tvmaze crawl: groups by distributor, skips others, resumes by page, finishes on 404', async () => {
  const pages = {
    0: [show(1, 'CBS One', { n: 2 }), show(2, 'Nobody', { n: 99999 }), show(3, 'Net One', { w: 1 })],
    1: [show(4, 'BBC Two-net', { n: 37 }), show(5, 'Both', { n: 2, w: 1 })],
  }
  const calls = []
  const fetchJson = async (url) => { calls.push(url); return pages[Number(url.split('page=')[1])] ?? null }
  const kv = fakeKv()
  const first = await crawlTvmaze({ fetchJson, kv, sleep: noSleep, pages: 1, now: 1e12 })
  assert.deepEqual([first.pages, first.finished], [1, false])
  const second = await crawlTvmaze({ fetchJson, kv, sleep: noSleep, pages: 10, now: 1e12 })
  assert.equal(second.finished, true)
  assert.deepEqual((await kv.get('idx:cbs')).series.map((e) => e.i).sort(), ['tt1', 'tt5'])
  assert.deepEqual((await kv.get('idx:netflix')).series.map((e) => e.i).sort(), ['tt3', 'tt5'])
  assert.deepEqual((await kv.get('idx:bbc')).series.map((e) => e.i), ['tt4'])
  assert.equal(await kv.get('idx:nobody'), null)
  // a finished crawl is not repeated for a week
  const again = await crawlTvmaze({ fetchJson, kv, sleep: noSleep, now: 1e12 + 1000 })
  assert.deepEqual(again, { skipped: true })
  const week = await crawlTvmaze({ fetchJson, kv, sleep: noSleep, now: 1e12 + 8 * 86_400_000 })
  assert.equal(week.skipped, undefined)
})

test('re-crawl keeps a TMDB-filled poster the new record lacks', async () => {
  const kv = fakeKv({ 'idx:cbs': { series: [{ i: 'tt1', n: 'CBS One', p: 'https://tmdb/p.jpg', r: 6, m: 55 }], movie: [] } })
  const fetchJson = async (u) => (u.endsWith('page=0') ? [show(1, 'CBS One', { n: 2 }, { image: null, rating: { average: null } })] : null)
  await crawlTvmaze({ fetchJson, kv, sleep: noSleep, now: 1e12 })
  const e = (await kv.get('idx:cbs')).series[0]
  assert.deepEqual([e.p, e.r, e.m], ['https://tmdb/p.jpg', 6, 55])
})

test('foldTmdb fills gaps on known titles and adds unknown ones unresolved', () => {
  const list = [{ i: 'tt1', n: 'The Wire', d: '2002-06-02', p: undefined, r: null }]
  const changed = foldTmdb(list, [
    { id: 10, name: 'Wire', first_air_date: '2002-06-02', poster_path: '/w.jpg', vote_count: 500, vote_average: 8.64, popularity: 40, genre_ids: [18, 80], original_language: 'en' },
    { id: 11, name: 'New Thing', first_air_date: '2024-01-01', vote_count: 3, vote_average: 9, popularity: 500, genre_ids: [10765], original_language: 'ko' },
  ], 'tv')
  assert.equal(changed, true)
  assert.equal(list.length, 2)
  assert.deepEqual([list[0].p, list[0].r, list[0].m], ['https://image.tmdb.org/t/p/w342/w.jpg', 8.6, 10])
  assert.deepEqual([list[1].i, list[1].m, list[1].r, list[1].w, list[1].g, list[1].l], [undefined, 11, null, 100, ['Science-Fiction'], 'ko'])
  assert.equal(foldTmdb(list, [], 'tv'), false)
})

test('nameKey ignores case, accents, "The" and punctuation', () => {
  assert.equal(nameKey('The Amélie & Co.'), nameKey('amelie and co'))
})

test('resolveImdb fills ids within its limit and marks dead ends', async () => {
  const list = [{ m: 1, n: 'a' }, { m: 2, n: 'b' }, { m: 3, n: 'c' }, { i: 'tt9', m: 4, n: 'd' }]
  const fetchJson = async (u) => (u.includes('/tv/1/') ? { imdb_id: 'tt100' } : { imdb_id: null })
  const spent = await resolveImdb({ list, kind: 'tv', fetchJson, key: 'K', limit: 2 })
  assert.equal(spent, 2)
  assert.equal(list[0].i, 'tt100'); assert.equal(list[1].x, true); assert.equal(list[2].i, undefined)
})

test('tmdb crawl: needs a key, spends within budget, resolves then pages, resumes', async () => {
  const kv = fakeKv()
  const urls = []
  const fetchJson = async (u) => {
    urls.push(u)
    if (u.includes('/discover/')) return { results: [{ id: 5, name: 'Only On TMDB', first_air_date: '2020-01-01', vote_count: 0, genre_ids: [], original_language: 'en' }], total_pages: 1 }
    return { imdb_id: 'tt555' }
  }
  assert.deepEqual(await crawlTmdb({ fetchJson, kv, key: '' }), { skipped: 'no TMDB key' })
  const r1 = await crawlTmdb({ fetchJson, kv, key: 'K', budget: 3, now: 1e12 })
  assert.ok(r1.calls <= 3 + 1) // the discover call that starts a job is the last one spent
  const first = (await kv.get('state:tmdb'))
  assert.ok(first.job >= 1 || first.page > 1)
  await crawlTmdb({ fetchJson, kv, key: 'K', budget: 200, now: 1e12 })
  const cbs = await kv.get('idx:cbs')
  assert.equal(cbs.series[0].i, 'tt555') // found by discover, resolved on the next pass of that job or the cycle
  assert.ok(urls.every((u) => u.includes('api_key=K')))
})

test('runCrawl: one source failing does not stop the other', async () => {
  const kv = fakeKv()
  const fetchJson = async (u) => { if (u.includes('tvmaze')) throw new Error('down'); return { results: [], total_pages: 1 } }
  const out = await runCrawl({ ORIGINALS: kv, TMDB_API_KEY: 'K' }, { fetchJson, sleep: noSleep })
  assert.match(out.tvmaze.error, /down/)
  assert.ok(out.tmdb.calls > 0)
})

test('makeFetchJson: 404 is null, 429 retries once, other errors throw', async () => {
  const seq = [{ status: 429 }, { status: 200, ok: true, json: async () => ({ ok: 1 }) }]
  const f1 = makeFetchJson(async () => seq.shift(), noSleep)
  assert.deepEqual(await f1('u'), { ok: 1 })
  assert.equal(await makeFetchJson(async () => ({ status: 404 }), noSleep)('u'), null)
  await assert.rejects(makeFetchJson(async () => ({ status: 500, ok: false }), noSleep)('u'), /HTTP 500/)
})
