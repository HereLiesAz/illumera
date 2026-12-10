# Originals: Stremio addon

One catalog per broadcaster and streamer (CBS, ABC, NBC, FOX, The CW, PBS, Comedy Central, HBO, Netflix, Prime Video, Apple TV+, Hulu, Disney+, Peacock, Paramount+, BBC, ITV, Channel 4, and the equivalents for French, German, Spanish, Italian, Japanese, Korean, Portuguese, Nordic, Polish, Hindi and Chinese), each holding that distributor's own shows (and, for streamers with a production company, films). Plus `Originals · Shows` and `Originals · Movies`, which mix every distributor in the configured languages.

Illumera bundles the all-language manifest, adds Originals to new and existing profiles once, and discovers its individual distributors in Home, Shows and Movies. Existing addon settings and Cinemeta metadata/search are preserved. Overlapping Streaming Catalogs services share one hub card.

## Catalogs

| Catalog id | Content |
|---|---|
| `orig-all-series`, `orig-all-movie` | Every eligible distributor, de-duplicated by IMDb id. |
| `orig-<distributor>-series`, `orig-<distributor>-movie` | One distributor. Movies exist for distributors with a TMDB production company (`movies: true` in `src/registry.js`). |

Every catalog takes these extras, none required (so Illumera and Stremio show them as rows):

| Extra | Values |
|---|---|
| `genre` | Action, Adventure, Animation, Anime, Comedy, Crime, Documentary, Drama, … |
| `sort` | `popular` (default), `rating`, `newest`, `oldest`, `az` |
| `year` | `2024` or a decade, `1990s` |
| `skip` | Paging, 100 per page |

Metas carry `name`, `releaseInfo`, `imdbRating`, `poster`, `genres`: the fields Illumera's own sorting reads.

## Language

The configuration is a path segment: `https://<worker>/lang%3Den%2Ces/manifest.json` (`lang=en,es`).

- No segment: English.
- `lang=all` lists every distributor and every language. It is opt-in and never the default.
- Global streamers (Netflix and the like) are in every language set; their titles are filtered by original language.
- Illumera installs the all-language configuration so the complete broadcaster registry is visible. Standalone Stremio users can still select a language configuration.

## Data

TVmaze is the primary source: free, complete for TV, and it names each show's network or web channel. A cron crawl pages `/shows`, 40 pages per tick, and repeats weekly. TMDB (`discover/tv` by network, `discover/movie` by company) fills what TVmaze lacks (shows, all films) and supplies missing posters and ratings; a title counts as the same only when name and year agree. TMDB items get their IMDb id through `external_ids`; a title with none is dropped, since clients can't resolve it. Indexes live in KV as `idx:<distributor>`.

Adding a distributor: add a line to `src/registry.js` with its TVmaze network or web-channel ids (`https://api.tvmaze.com/search/shows?q=…` shows a show's `network.id`) and TMDB ids. The registry test checks the ids are unique and every entry has a source. Regenerate the Android bundled manifest from the all-language manifest when changing the registry; the parity test checks catalog identities and extras.

## Develop

~~~sh
npm test                            # offline unit tests (no network)
npx wrangler dev --test-scheduled   # then GET /__scheduled to run a crawl tick
~~~

## Deploy

Central: `.github/workflows/originals-deploy.yml` is a tracker for HereLiesAz/workflows. Its profile (`scripts/semantic_catalog.py` there) tests `originals/`, deploys it, and forwards the central `TMDB_API_KEY` to the Worker. Wrangler creates the KV namespace on the first deploy.
