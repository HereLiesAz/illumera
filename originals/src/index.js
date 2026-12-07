// Cloudflare Worker entry: Stremio protocol routes, plus the scheduled crawl.

import { buildManifest, catalogHandler } from './addon.js'
import { parseConfig } from './langs.js'
import { runCrawl } from './crawl.js'

const CORS = { 'access-control-allow-origin': '*', 'access-control-allow-headers': '*' }

function json(body, maxAge) {
  return new Response(JSON.stringify(body), {
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': `public, max-age=${maxAge}`, ...CORS },
  })
}

/** /[config/]catalog/type/id[/extra].json and /[config/]manifest.json. */
export function parsePath(pathname) {
  const m = /^(?:\/([^/]+?))??\/(manifest|catalog)(?:\/(movie|series)\/([^/]+?)(?:\/([^/]+))?)?\.json$/.exec(pathname)
  if (!m) return null
  const [, configSegment, resource, type, id, extraSegment] = m
  if (resource === 'catalog' && (!type || !id)) return null
  try {
    const extra = {}
    if (extraSegment) for (const [k, v] of new URLSearchParams(decodeURIComponent(extraSegment))) extra[k] = v
    return { config: parseConfig(configSegment), resource, type, id: id && decodeURIComponent(id), extra }
  } catch {
    return null // malformed percent-encoding is a 404, not a Worker error
  }
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url)
    if (request.method === 'OPTIONS') return new Response(null, { headers: CORS })
    if (url.pathname === '/') return json(buildManifest(parseConfig(null)), 3600)
    const req = parsePath(url.pathname)
    if (!req) return new Response('Not found', { status: 404, headers: CORS })
    if (req.resource === 'manifest') return json(buildManifest(req.config), 3600)
    try {
      return json(await catalogHandler(req, { kv: env.ORIGINALS }), 1800)
    } catch {
      return json({ metas: [] }, 60) // an unreadable index is "no results", never an addon error
    }
  },

  async scheduled(_event, env, ctx) {
    ctx.waitUntil(runCrawl(env))
  },
}
