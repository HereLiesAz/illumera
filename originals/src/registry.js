// The distributors. Ids are stable: they appear in catalog ids (`orig-<id>-series`).
//
//   tv / web  TVmaze network and web-channel ids (shows on the distributor)
//   tmdbTv    TMDB TV network ids, tmdbCo  TMDB production companies (movie originals)
//   langs     the languages its own output is in; '*' = global streamer, every language
//   movies    true when it has a movie catalog (needs tmdbCo)
const D = (id, name, kind, langs, src) => ({ id, name, kind, langs, movies: false, tv: [], web: [], tmdbTv: [], tmdbCo: [], ...src })

export const DISTRIBUTORS = [
  // United States
  D('cbs', 'CBS', 'broadcaster', ['en'], { tv: [2], tmdbTv: [16] }),
  D('abc', 'ABC', 'broadcaster', ['en'], { tv: [3], tmdbTv: [2] }),
  D('nbc', 'NBC', 'broadcaster', ['en'], { tv: [1], tmdbTv: [6] }),
  D('fox', 'FOX', 'broadcaster', ['en'], { tv: [4], tmdbTv: [19] }),
  D('cw', 'The CW', 'broadcaster', ['en'], { tv: [5], tmdbTv: [71] }),
  D('pbs', 'PBS', 'broadcaster', ['en'], { tv: [85], web: [420], tmdbTv: [14] }),
  D('comedycentral', 'Comedy Central', 'broadcaster', ['en'], { tv: [23], tmdbTv: [47] }),
  D('hbo', 'HBO', 'broadcaster', ['en'], { tv: [8], web: [329], tmdbTv: [49, 3186] }),
  D('amc', 'AMC', 'broadcaster', ['en'], { tv: [20], web: [453], tmdbTv: [174] }),
  D('fx', 'FX', 'broadcaster', ['en'], { tv: [13], tmdbTv: [88] }),
  D('showtime', 'Showtime', 'broadcaster', ['en'], { tmdbTv: [67] }),
  D('starz', 'Starz', 'broadcaster', ['en'], { tmdbTv: [318] }),
  D('adultswim', 'Adult Swim', 'broadcaster', ['en'], { tv: [10] }),
  // Streamers (global)
  D('netflix', 'Netflix', 'streamer', ['*'], { web: [1], tmdbTv: [213], tmdbCo: [178464], movies: true }),
  D('prime', 'Prime Video', 'streamer', ['*'], { web: [3], tmdbTv: [1024], tmdbCo: [20580], movies: true }),
  D('appletv', 'Apple TV+', 'streamer', ['*'], { web: [310], tmdbTv: [2552], tmdbCo: [151347], movies: true }),
  D('hulu', 'Hulu', 'streamer', ['*'], { web: [2], tmdbTv: [453] }),
  D('disney', 'Disney+', 'streamer', ['*'], { web: [287], tmdbTv: [2739] }),
  D('peacock', 'Peacock', 'streamer', ['*'], { web: [347], tmdbTv: [3353] }),
  D('paramount', 'Paramount+', 'streamer', ['*'], { web: [107], tmdbTv: [4330] }),
  D('crunchyroll', 'Crunchyroll', 'streamer', ['ja', 'en'], { web: [20] }),
  // United Kingdom
  D('bbc', 'BBC', 'broadcaster', ['en'], { tv: [12, 37, 49, 51], web: [71], tmdbTv: [4, 332] }),
  D('itv', 'ITV', 'broadcaster', ['en'], { tv: [35, 54], tmdbTv: [9] }),
  D('channel4', 'Channel 4', 'broadcaster', ['en'], { tv: [45], web: [52], tmdbTv: [26] }),
  D('sky', 'Sky', 'broadcaster', ['en'], { tv: [63, 113, 1848] }),
  // Canada, Australia, New Zealand
  D('cbc', 'CBC', 'broadcaster', ['en'], { tv: [36] }),
  D('ctv', 'CTV', 'broadcaster', ['en'], { tv: [48] }),
  D('globalca', 'Global', 'broadcaster', ['en'], { tv: [67] }),
  D('abcau', 'ABC Australia', 'broadcaster', ['en'], { tv: [114] }),
  D('seven', 'Seven Network', 'broadcaster', ['en'], { tv: [251] }),
  D('nine', 'Nine Network', 'broadcaster', ['en'], { tv: [120] }),
  D('sbsau', 'SBS Australia', 'broadcaster', ['en'], { tv: [140] }),
  D('stan', 'Stan', 'streamer', ['en'], { web: [64] }),
  D('tvnz', 'TVNZ', 'broadcaster', ['en'], { tv: [1031, 452], web: [65] }),
  // France
  D('tf1', 'TF1', 'broadcaster', ['fr'], { tv: [129] }),
  D('francetv', 'France Télévisions', 'broadcaster', ['fr'], { tv: [106, 249] }),
  D('canalplus', 'Canal+', 'broadcaster', ['fr'], { tv: [105], web: [394] }),
  D('m6', 'M6', 'broadcaster', ['fr'], { tv: [478] }),
  // Germany
  D('ard', 'ARD', 'broadcaster', ['de'], { tv: [360] }),
  D('zdf', 'ZDF', 'broadcaster', ['de'], { tv: [109] }),
  D('rtlde', 'RTL', 'broadcaster', ['de'], { tv: [164] }),
  D('prosieben', 'ProSieben', 'broadcaster', ['de'], { tv: [348] }),
  D('sat1', 'Sat.1', 'broadcaster', ['de'], { tv: [397] }),
  // Spain, Latin America
  D('antena3', 'Antena 3', 'broadcaster', ['es'], { tv: [97] }),
  D('rtve', 'RTVE', 'broadcaster', ['es'], { tv: [146] }),
  D('telecinco', 'Telecinco', 'broadcaster', ['es'], { tv: [96] }),
  D('cuatro', 'Cuatro', 'broadcaster', ['es'], { tv: [98] }),
  D('movistar', 'Movistar+', 'streamer', ['es'], { web: [169] }),
  D('televisa', 'Las Estrellas', 'broadcaster', ['es'], { tv: [529] }),
  D('telemundo', 'Telemundo', 'broadcaster', ['es'], { tv: [219] }),
  D('univision', 'Univision', 'broadcaster', ['es'], { tv: [226] }),
  D('telefe', 'Telefe', 'broadcaster', ['es'], { tv: [422] }),
  // Italy
  D('rai', 'Rai', 'broadcaster', ['it'], { tv: [390, 437] }),
  D('mediaset', 'Mediaset', 'broadcaster', ['it'], { tv: [364, 1272] }),
  // Portugal, Brazil
  D('globo', 'Globo', 'broadcaster', ['pt'], { tv: [374], web: [131] }),
  // Japan, Korea
  D('nhk', 'NHK', 'broadcaster', ['ja'], { tv: [281] }),
  D('fujitv', 'Fuji TV', 'broadcaster', ['ja'], { tv: [131] }),
  D('tvasahi', 'TV Asahi', 'broadcaster', ['ja'], { tv: [263] }),
  D('tbsjp', 'TBS', 'broadcaster', ['ja'], { tv: [159] }),
  D('tvtokyo', 'TV Tokyo', 'broadcaster', ['ja'], { tv: [76, 132] }),
  D('kbs', 'KBS', 'broadcaster', ['ko'], { tv: [128, 262] }),
  D('mbc', 'MBC', 'broadcaster', ['ko'], { tv: [166] }),
  D('sbskr', 'SBS Korea', 'broadcaster', ['ko'], { tv: [127] }),
  D('tvn', 'tvN', 'broadcaster', ['ko'], { tv: [280] }),
  // Nordics, Poland
  D('svt', 'SVT', 'broadcaster', ['sv'], { tv: [155, 1341] }),
  D('nrk', 'NRK', 'broadcaster', ['no'], { tv: [91] }),
  D('dr', 'DR', 'broadcaster', ['da'], { tv: [115] }),
  D('yle', 'Yle', 'broadcaster', ['fi'], { tv: [534, 1385] }),
  D('viaplay', 'Viaplay', 'streamer', ['sv', 'no', 'da', 'fi'], { web: [103] }),
  D('tvp', 'TVP', 'broadcaster', ['pl'], { tv: [336, 333] }),
  // India, China
  D('zee', 'Zee', 'broadcaster', ['hi'], { tv: [500], web: [358] }),
  D('hotstar', 'JioHotstar', 'streamer', ['hi'], { web: [164] }),
  D('colors', 'Colors', 'broadcaster', ['hi'], { tv: [438] }),
  D('hunan', 'Hunan TV', 'broadcaster', ['zh'], { tv: [276] }),
  D('cctv', 'CCTV', 'broadcaster', ['zh'], { tv: [297, 1282] }),
  D('tvb', 'TVB', 'broadcaster', ['zh'], { tv: [241, 279] }),
  D('youku', 'Youku', 'streamer', ['zh'], { web: [118] }),
]

export const BY_ID = new Map(DISTRIBUTORS.map((d) => [d.id, d]))

/** Distributors offered for a config: the language-matched ones, plus global streamers. */
export function distributorsFor({ all, langs }) {
  if (all) return DISTRIBUTORS
  return DISTRIBUTORS.filter((d) => d.langs.includes('*') || d.langs.some((l) => langs.includes(l)))
}

/** "n:<tvmaze network>" / "w:<web channel>" → the distributors that carry it. */
export function sourceLookup() {
  const map = new Map()
  const add = (key, d) => map.set(key, [...(map.get(key) ?? []), d])
  for (const d of DISTRIBUTORS) {
    d.tv.forEach((id) => add(`n:${id}`, d))
    d.web.forEach((id) => add(`w:${id}`, d))
  }
  return map
}
