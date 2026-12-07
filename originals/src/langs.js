// Language handling: ISO 639-1 codes everywhere inside the addon.

const NAMES = {
  english: 'en', french: 'fr', german: 'de', spanish: 'es', italian: 'it', japanese: 'ja', korean: 'ko',
  portuguese: 'pt', swedish: 'sv', norwegian: 'no', danish: 'da', finnish: 'fi', polish: 'pl', hindi: 'hi',
  chinese: 'zh', mandarin: 'zh', cantonese: 'zh', dutch: 'nl', russian: 'ru', turkish: 'tr', arabic: 'ar',
}

const KNOWN = new Set([...Object.values(NAMES), 'th', 'he', 'cs', 'hu', 'ro', 'el', 'id', 'vi', 'uk', 'bg', 'hr', 'sr', 'sk', 'ca', 'is', 'fa', 'ta', 'te', 'bn', 'ml', 'tl'])

/** "English" (TVmaze) or "en"/"en-US"/"eng" (anything else) → "en"; null when unknown. */
export function langCode(value) {
  if (!value) return null
  const v = String(value).trim().toLowerCase()
  if (NAMES[v]) return NAMES[v]
  const base = v.split(/[-_]/)[0]
  const two = base === 'nb' || base === 'nn' ? 'no' : base === 'cn' ? 'zh' : base
  if (/^[a-z]{2}$/.test(two)) return KNOWN.has(two) ? two : null
  const three = { eng: 'en', fra: 'fr', fre: 'fr', deu: 'de', ger: 'de', spa: 'es', ita: 'it', jpn: 'ja', kor: 'ko', por: 'pt', zho: 'zh', chi: 'zh' }
  return three[base] ?? null
}

/**
 * The addon's configuration from the URL segment: "lang=en,es" or "lang=all" (opt-in).
 * No configuration means English only; unknown codes are dropped.
 */
export function parseConfig(segment) {
  const out = { all: false, langs: ['en'] }
  if (!segment) return out
  let params
  try { params = new URLSearchParams(decodeURIComponent(segment)) } catch { return out }
  const raw = (params.get('lang') ?? '').split(',').map((s) => s.trim().toLowerCase()).filter(Boolean)
  if (raw.includes('all')) return { all: true, langs: [] }
  const langs = [...new Set(raw.map(langCode).filter(Boolean))]
  return langs.length ? { all: false, langs } : out
}

/** The path segment for a config; the inverse of {@link parseConfig}. */
export function configSegment({ all, langs }) {
  return encodeURIComponent(`lang=${all ? 'all' : langs.join(',')}`)
}
