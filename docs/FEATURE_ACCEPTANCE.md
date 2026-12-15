# Illumera feature acceptance — 2026-10-14

This is the source-of-truth checklist for the requested Home, Movies, Series, Addons, and Watchlist work. **Source changes alone do not count as verified completion.** Main contains feature PRs #221–#233; PR #234 addresses missing integration behavior.

| Request | Code state | Verification still required |
|---|---|---|
| Long-press menus open after 1 second and remain open after release | Poster/landscape cards use independent timers; PR #234 replaces key-repeat shortcuts in episode/source menus | Android TV: hold Center ~1 second, release, move to another option and select; ensure release does not click/dismiss |
| Native addon manager with Official, Community and stremio-addons.net | Present in the addon browser and catalog repository | Verify stremio-addons.net endpoint parsing, browsing, install, uninstall, and custom addon URLs |
| Default enabled addons: Cinemeta, Trailer, Streaming Catalogs, TMDB, SeedSphere, Stremio Stats | PR #234 seeds new profiles and one-time upgrades existing profiles | Check endpoint reachability and catalog/stream availability. Stremio Stats requires *personal account authorization*: generic preinstallation cannot create a valid per-user stats manifest |
| Home: top Hero + row-local cinematic previews | Implemented; PR #234 changes unset Hero to automatic, with explicit Disable | TV: Hero visible on a fresh profile; moving focus changes the preview above the corresponding row |
| Art shows until trailer first frame, trailer from requested addon | Trailer extraction and first-render-frame gating present; PR #234 keeps original backdrop during TMDB enrichment and adds conservative non-IMDb title mapping | Verify trailers on both IMDb and alternate provider IDs; unavailable trailer must never erase art or freeze focus |
| **Superseded** (row shapes: see "Active-row cinematic hierarchy"): Movies and Series: same dual cinematic layout | Shared cinematic layout with top Hero, automatic unified source in PR #234 | TV focus/back behavior and scroll restoration |
| No Illumera Discover screen | No Discover tab; catalog sources feed Movies/Series | Verify no extra Discover item in navigation and no duplicate content heading |
| Combine enabled movie/series catalogs lazily **within each genre row**, with dedup; no unfiltered All Movies/All Series row | PR #234 introduced aggregation; follow-up genre-first branch removes the combined row and gives each enabled genre an independently lazy source cursor | Test addons with pagination and non-genre required extras; when an addon needs a missing configurable credential/argument, its catalog cannot be queried without setup |
| Every Stremio genre enabled by default, user can disable each genre from Settings → Screen Editor | 19 official movie genres, 22 series genres, plus addon-specific genuine genres; independent profile-screen disabled sets, scrolling checklist and enable/disable all | Verify selection persists across restarts and profile copies and appears only in chosen screen |
| **Superseded** (see "Watchlist reorganization"): Watchlist: Queue first + Stremio Library content and sorting | Main Watchlist uses Queue then Library with type and sorting controls | TV focus/scroll behavior, disconnected/offline state, sorting for watched/unwatched/times watched |
| Watchlist setup under Settings → Watchlist | Cloud-storage controls and default sort moved | Verify cloud play/delete routing, D-pad access |
| Two-way Stremio Library sync includes unplayed saved-only titles | PR #234 includes bookmarks in outbound reconciliation and baseline snapshots | Stremio sign-in and multi-profile integration tests, remote deletes, and local re-add protection |

**Reading this file:** later sections correct earlier ones. Entries marked **Superseded** describe behavior that has since changed; they stay for history and must not be used as acceptance criteria. The current descriptions are in "Active-row cinematic hierarchy" (row shapes), "Watchlist reorganization" (Watchlist layout) and `docs/ARCHITECTURE.md`.

**Current Watchlist order (October 15):** Suggested Next → Queue → compact Library sorting → poster grid; earlier Queue-first/Library-rail descriptions below are historical and superseded by the October 15 Watchlist follow-up.

## Release gate

Before describing this as done:

1. Merge only after reviewing PR #234's diff and all review comments.
2. Run `testDebugUnitTest`, `compileDebugKotlin`, `compileReleaseKotlin`, `compilePlayKotlin`, `lintRelease`, and APK/AAB packaging (using the repository's centralized CI workflow).
3. Install an APK on an actual Android TV device. Verify every D-pad, menu-release, Hero, trailer, genre, Library and settings case above.
4. Connect a test Stremio account and verify **both directions** of Library sync, including never-watched saved titles and series.
5. Verify stock addon endpoints in the currently deployed environment. If a provider requires user authentication (especially Stremio Stats), present configuration rather than silently pretending the addon is usable.

All items above still require runtime verification unless an attached successful CI log/device test says otherwise.

## October 14 regression follow-up (same PR)

Reported from an actual device: trailers never auto-play, episode lists absent from both Details and Player, and cinematic panels did not expand with row focus.

Source-level remedies added:
- The trailer resolver no longer cancels the extractor after 12 seconds; it allows the bounded multi-request extraction pipeline, caches signed URLs briefly, and prefers Android-TV-compatible H.264 previews. The first-frame observer no longer depends on making the player surface invisible, and pause/resume no longer clears the first-frame state. Art stays on screen while the new source loads.
- Series Details now enriches title-only metadata with a full Cinemeta episode index (only matching IMDb IDs or conservative title/year matches). Episode sidebar retry shows a loading state and an explicit missing-provider message. The same recovery is used by Player after a missing episode-list handoff.
- Cinematic previews are expanded via AnimatedVisibility directly above the newly focused poster row; active row changes trigger a one-time vertical scroll to reveal the expansion, rather than rendering a single persistent preview at the top.
- Unit tests cover episode recovery with numbered episodes and unknown IDs.

**Still unverified:** APK build/Media3 lint, actual YouTube extractor availability (the trailer addon can return a *YouTube search page*, not a playable trailer), Android TV video decoding and first-frame overlays, Details/Player on-device D-pad navigation and episode switching. A provider cannot conjure an episode or trailer that its upstream sources do not expose.

## Genre-first browsing regression correction

The previous combined All Movies/All Series row was explicitly **not** requested. Movies and Series now render a separate row per enabled Stremio genre and no catch-all or per-addon category rows. All genres are enabled by default; Settings → Screen Editor → Movies/Series → Manage Genres allows disabling each genre or all genres. Every genre row merges title results from every eligible enabled catalog source, deduplicates titles and fetches more batches as the row is browsed. Unseen rows defer network loading until they enter the vertical viewport.

TV acceptance: fresh install defaults to 19 Movie and 22 Series genre rows; no All Movies/All Series row is visible; disabling e.g. Horror only hides Horror on the chosen screen and persists after relaunch; no options that are actually years are displayed as genres; Movies and Series have separate choices; Home remains unchanged.

## Paired-category Home and mixed Watchlist Library

> **Superseded in part:** the Home category pairing still holds; the Watchlist layout (Queue first, one Library row) was replaced by "Watchlist reorganization".

Home must preserve one row per distinct category, merging paired movies and series within it rather than combining all categories into a single row: Latest Movies + Latest Series → Latest, Popular Movies + Popular Series → Popular, Netflix Movies + Netflix Series → Netflix, etc. Identically named categories from enabled providers are combined and deduplicated within the row. Each category has independent lazy paging. Continue Watching, Hero and custom Hubs remain in place. Movies and Series tabs retain their genre-first rows.

In Watchlist, Queue remains first, followed by **one** deduplicated Movies & Series Library row, keeping saved titles and synchronized Stremio history together with its existing sort modes.

**Acceptance checks:** Distinct Latest/Popular/Trending/Netflix/HBO Max rows remain distinct; each contains both media types when available; same-title duplicates across addon sources appear once; a movie and series adaptation never collapse into one item; one-sided categories still appear; paginating one category does not modify another; Watchlist maintains one sortable combined rail and restores D-pad focus after removing a title. Build and on-device verification remain outstanding.

## Cinematic aspect ratio, gap and genre-filter regression

> **Superseded in part:** all-16:9 rows, the 184dp preview and the Watchlist rows described here were replaced by "Active-row cinematic hierarchy" and "Watchlist reorganization". The genre-filter rule still holds.

- Cinematic Home, Movies and Series content rows all render horizontal 16:9 cards, including Continue Watching and custom Hub rows. The Simple layout retains its own preferences.
- October 14 shortened the row-local preview from 360dp to 282dp; October 15 further shortened it to **184dp** without inflating its artwork. Title/description remain bottom-aligned; the landscape poster rail reserves 122dp rather than an unused 210dp.
- Movie/Series genre rows are restricted to genuine film/TV genres. Addon-supplied language, country, video-quality and release-recency options are not genres and must not appear as rows or Screen Editor choices. Separate regression tests cover these examples.
- Watchlist itself has Queue, Movies and Series Library rows, not a discover/genre-row source. No Watchlist titles should be removed to solve this issue.

Check the focused panel-to-card distance with short and long descriptions and with a TV remote. Android build/device validation is still outstanding.

## Paired Home categories and mixed Watchlist acceptance

> **Superseded in part:** the paired Home categories still hold; the single combined Library row under Queue was replaced by "Watchlist reorganization".

- Home does **not** display one giant Movies & Series row. Latest Movies + Latest Series produce one **Latest** row; Popular Movies + Popular Series produce one **Popular** row; Netflix Movie + Netflix Series produce one **Netflix** row, etc. Unrelated categories and providers remain separate.
- Every paired row preserves the two original catalog URLs and its own pagination progress per source, deduplicates provider aliases and retains each item's original movie/series type.
- Watchlist Queue remains above a **single combined Library row**, which keeps the Stremio sorting controls and optional type filter. Series episode history must become one show card; movie and show with the same name must not merge.
- Acceptance requires CI plus Android TV focus, paging, sorting and profile-switch verification. These changes are committed but not runtime-verified.

## October 15 cinematic/genre/trailer fixes — verification pending

- Movies and Series omit empty genre rows from the vertical LazyColumn and D-pad focus chain; the original row index remains stable for poster focus keys. Three background lanes probe all enabled genres instead of requiring a user to focus empty rows to load later content. Initial genre probes cover up to two source layers, where paging is supported.
- Catalog items are routed to only their lead genre, prioritizing public Cinemeta metadata by IMDb ID or verified title/year instead of addon genre order. Items found in secondary-genre catalogs are transferred to their primary-genre row rather than disappearing; cross-row transfers deduplicate against existing destination cards. When the central lookup is unavailable, a stable sorted addon-genre fallback prevents relying on the first addon label. Unclassified items are withheld rather than duplicated across multiple rows.
- Cinematic previews are 184dp tall. Autoplay trailer candidates use the enabled addon, TMDB video metadata when configured, and public Cinemeta trailer records. Silent previews prefer muxed hardware-compatible video when available.
- Regression unit tests cover canonical vs addon genre order, canonical-source retry after network failure, and exact title/year matching for non-IMDb IDs.

**Unverified:** Android Gradle compilation, APK/AAB CI, real addon catalog availability, first-frame trailer playback on Android TV, and D-pad focus/restoration while rows appear asynchronously. Keep this release gate open until those checks pass.

## Inline cinematic poster follow-up (October 15, 2026)

> **Superseded in part:** the Hero behavior still holds; "all rows use portrait posters" was replaced by "Active-row cinematic hierarchy" (only the active row is portrait).

The Hero Carousel remains the first ordinary LazyColumn item: it must scroll entirely away as the user navigates into the rows, and must **not** be pinned or persist above them. Home, Movies, and Series cinematic media rows (including Continue Watching) use portrait 140×210dp posters rather than 16:9 mini-backdrops. When a title receives focus its **existing** Surface widens up to 340dp (bounded by screen width) and displays the compact cinematic trailer/backdrop, title and metadata **in that poster slot**. There is no additional full-width preview above any row. When focus moves, the former item returns to its portrait poster and the newly active poster expands; focusing another row collapses the old row. Long-press menus, selection, D-pad focus restoration, lazy pagination, and finite/looping View More cards must behave exactly as before. The separate simple layout remains unchanged.

**Device acceptance:** From the Hero, press Down repeatedly: the Hero disappears with normal vertical scrolling, no sticky carousel remains, and the active poster widens without dislodging focus or adding vertical blank space. Move horizontally, then vertically, return from Details, test after dynamic genre insertion and across all three rail modes. Verify trailer first-frame/art fallback and menu-on-release behavior. Build, tests, and on-device confirmation are outstanding.

### Review fixes for PR #245

- Losing focus to the navigation drawer or top bar clears the active inline preview and unmounts its muted ExoPlayer; moving within the row does not.
- Finite/infinite View More end padding uses the terminal card's actual width (120dp portrait; 190dp landscape), independent of the expanded 340dp poster width.
- Continue Watching and other portrait rails select cached enriched posters when original history/suggestion cards lack artwork; no blank collapsed card after asynchronous enrichment.

Android compilation and TV D-pad/end-of-row focus require device verification before release.
### Review fixes for PR #243

- Distinct canonical IMDb IDs never read one another's title/year genre cache; same-name/same-year IMDb collision covered by a fixed-data regression test.
- Non-IMDb catalog entries resolve TMDB trailers through a conservatively matched IMDb ID when available, not through their unrecognized addon prefix.
- When later aggregate catalog pages return empty/duplicate/reclassified results, up to four later source pages are probed so pagination does not stall.
- Primary genres are classified in six-item batches and appended to the correct visible row as each batch finishes. Slow Cinemeta metadata must not keep an entire 100-title page hidden.
- Trailer extraction gives at most one addon candidate, one TMDB candidate, and two Cinemeta candidates 15 seconds each, preserving time for later sources within the resolver deadline.

These are source-reviewed fixes, not proof of Android TV playback; Gradle and device validation remain required.

## Grid focus and loading policy (October 29, 2026) — device verification pending

- Netflix, other streaming services and ordinary sortable movie/series grids: while on first poster row, Up focuses the currently selected sort chip instead of skipping to Back; Up from sort reaches Back; Down from sort returns to the poster that led to it; left/right navigates the chip row; D-pad Select changes the ordering and the Originals filter when available. Non-sortable grids still go directly to Back.
- GridView's extra poster prefetch radius is at most three forward and three backward, not twelve each way. The grid remains lazy and its on-demand pagination near the loaded tail remains active; scrolling and sort selection must not cause eager whole-catalog loading.
- Watchlist Library remains a single lazy vertical grid with Queue/Cloud/Sort full-span cells. Metadata enrichment is **not** launched for all Library entries or for the first two rows unconditionally: it uses actual visible poster *keys*, excludes Queue/Cloud/Sort, allows at most four **schedulable** candidates per viewport batch and at most two concurrent network requests. On every completion it drains the next visible batch without requiring focus or scrolling; in-flight, successful-but-recent, failed-on-cooldown and fully enriched items do not occupy the four-slot budget. Focused blank-artwork posters can still request enrichment; profile switch and previously failed requests remain isolated.
- JVM regression tests: `GridFocusNavigationTest` and `WatchlistViewModelTest` cover focus destinations, bounded prefetch and metadata key/filter budgets. Test on a physical Android TV with large Watchlist, held D-pad directions and loading failures before considering it runtime-verified.

## Prevent phantom Continue Watching and personal recommendations (October 29, 2026) — runtime validation pending

- Import a Stremio Library movie or series with state `timeOffset=0`, `timesWatched=0`, `flaggedWatched=0`: it stays bookmarked in Watchlist/Library and synchronizes back to Stremio but **does not** enter `watch_history`, Continue Watching, Queue history suggestions, or the More Like This / Because You Watched seed list. A later bookmark metadata update may not replace valid local playback with zero progress.
- Start playback and reach at least 5,000 ms: save true progress and allow Continue Watching; completion or an explicit Mark Watched remains watch history even at 0/0. A partial progress marker below 5,000 ms is not a history event.
- Load an older profile or restore a crash snapshot containing bogus zero-progress movies/episodes: remove those records from the database and prevent them from being resurrected on the next profile switch. Do not delete real watchlist bookmarks, watched markers or measured-progress records. Personalized rows must recompute using only confirmed watch evidence.
- Trakt `/sync/playback` percentages without a measured runtime must not create fake 0/0 local history; existing local Trakt scrobble reconciliation and explicit watched import still work. Wutch Up Next entries lacking resume position or a recorded last-watched timestamp must not imply a play.
- Run `StremioLibrarySyncManagerTest`, `WatchHistoryEntityTest`, `ContinueWatchingItemsTest`, `AddonDaoIntegrationTest`, and live profile-switch, Stremio/Trakt/Wutch and Home recommendation checks before treating this as device-verified.

## Watchlist reorganization (October 15, 2026) — awaiting device verification

- Suggested Next, with **Refresh** directly beside the heading, is the first screen element. It remains visible even when there are no suggestions; the refresh control still accepts focus when suggestions are disabled and explains where to enable them.
- Queue follows Suggested Next, preserving manual reordering and removal. Suggestion thumbs, moving, dismissals, and refresh behavior are unchanged. All seven queue option controls formerly above the cards (enabled, movie, episode, whole-show, play-history, Trakt and unseen-only toggles) now live in Settings → Watchlist; the same QueueManager updates them.
- Library uses a responsive **vertical grid** of posters in the parent LazyColumn rather than a horizontal rail, with 122dp poster slots on compact screens and 140dp on TV. The sort buttons above the Library are smaller (11sp labels, 8dp horizontal × 5dp vertical padding), keeping all existing sort modes.
- Profile sorting, mixed movie/series identities, watched badges, lazy metadata enrichment, card actions and saved focus keys must remain intact. The parent vertical grid scroll state is retained in WatchlistViewModel. Every poster is a first-class stable-keyed LazyVerticalGrid item, so focused titles do not lose their card state when sorting moves them across row boundaries.
- Unit assertions cover column capacity for small phone, ordinary phone, compact tablet and TV widths; expected values are fixed independently from implementation arithmetic.

**Still required:** Android build, FOSS variant unit tests, cold adversarial GLEE review, Android TV/device D-pad and focus restoration, empty/disabled-suggestions scenarios, large libraries and sort changes. Do not treat this as device-verified completion.

### PR #246 review follow-ups

- QueueManager persists empty suggestions as soon as a source, unseen-only, or allowed-content preference changes; Watchlist `ensureSuggestions` reconstructs the row after Settings is dismissed, even when a view-local coroutine was cancelled and the previous row had ten suggestions. Existing manual Queue items and per-profile preferences remain intact.
- Left-arrow navigation in the poster grid shares one repeat debounce across cells. Reaching column zero by holding Left does not immediately escape to the drawer; a fresh deliberate press does.
- Grid children are composed with stable `key(media.type, media.id)` identities, preserving card/long-press state across reorders or deduplication within a row.
- QueueManager regression tests cover persisted invalidation, manual-queue retention, and in-flight refresh results rejected after a preference switch; the old async request cannot resurrect titles from a now-disabled source. Full Android builds and remote-device verification remain required.

- Review follow-up: Suggested Next and Refresh stack vertically on compact screens while retaining a horizontal header on TV.
- Review follow-up: disabled suggestions retain a visibly focused Refresh control; last Library card consumes Right when top navigation is active.

## Follow-up to the post-merge #244 adversarial review

- The earlier Hero Down requester issue is already corrected in the merged inline-poster layout: CinematicLayout attaches it to `firstVisibleRowIndex` for both Category and Hub rows (not the original empty genre index).
- IMDb IDs inferred from provider-specific catalog entries must have a matching release year. Bare title matches are ambiguous across remakes and no longer identify metadata or TMDB trailers.
- Autoplay trailer extraction prioritizes direct YouTube video IDs, skips addon search-result links, and tries up to two addon candidates before TMDB/Cinemeta. Candidate budgets remain bounded; a bad first addon entry must not starve a later playable one.
- When authoritative Cinemeta genre classification recovers after a temporary outage, the title migrates out of any previous fallback genre row before being appended to its canonical destination. The existing cross-provider dedup identity helper is reused.
- Regression checks cover title-without-year and the search-page-before-video-ID case; TV playback, Android build and full integration remain release gates.

## Active-row cinematic hierarchy (October 15, 2026) — supersedes earlier row-shape descriptions

- Home, Movies and Series: on initial entry, only the restored/focused content row uses portrait posters; **all other media rows render 190dp-wide landscape thumbnails at 116dp rail height**. Continue Watching follows the same rule. When focus changes rows, the former row immediately condenses and the new one expands. The active row reserves 220dp and keeps its compact inline trailer on the focused poster; there is no dedicated preview panel.
- The vertical LazyColumn uses a **positive 20dp row gap** (replaces -12dp), so poster focus scaling does not overlap the next row title. The 175dp focus pivot leaves most of the preceding inactive rail visible. The Hero scrolls away normally.
- A row-mode switch restores focus to the same media card after landscape/portrait recomposition; left/right navigation, View More, hold-to-open menus and progress decorations remain available.
- Settings → Screen Editor → Home no longer has Simple/Cinematic buttons; Personalization no longer has the Continue Watching poster/landscape selector. Stored preferences are preserved to avoid database migrations, but cinematic geometry is not user-overridable.
- Regression unit assertions cover active row selection, inactive rows, Hero/Hub focus, and restored keys. TV D-pad and release build are still required before publication.

## Preview autoplay, audio and crop-to-fill (October 15, 2026) — device verification pending

- Settings → Personalization exposes independently persisted, per-profile **Autoplay previews**, **Preview sound**, and **Navigation sounds**. Defaults: autoplay enabled, trailers silent, D-pad sound feedback enabled. Turn autoplay off and verify no trailer URL lookup, ExoPlayer allocation, or autoplay in Hero or inline poster; backdrop remains visible. Sound toggle changes the current player's volume without discarding the frame. Profile switching must restore that profile's choices.
- D-pad Up/Down/Left/Right invoke Android's built-in navigation click through the MainShell preview-key listener, returning `false` so key focus movement/held-key behavior is preserved. Throttle repeated sounds to 110ms; Enter/Center/Back must not play navigation clicks.
- Both Hero and inline cards use Media3 `RESIZE_MODE_ZOOM` to eliminate letterboxing, intentionally cropping edges of wider/taller trailers. Hero remains full screen width and scrolls away. Leaving the Hero's viewport or entering a content row stops its trailer; it must not play sound behind the active row.
- Inline preview width is ~373dp on large screens (for a 210dp-tall 16:9 video), or the available screen width minus navigation inset and 20dp. Unit tests assert fixed TV/phone/minimum values, preference keys, and direction-to-sound mappings; physical TV, video aspect-ratio, lifecycle pause/resume, and sound routing still require device tests.

## Cross-row left-edge navigation (October 15, 2026)

- From the wide focused inline preview, press Up/Down into an adjacent compact landscape row. Focus must land on the title whose **left edge** aligns most closely with the preview's left edge—not the second title at the preview's horizontal center.
- Repeat when coming back to a portrait row, when horizontal rows have different scroll offsets, and in linear, finite and looping rails. Candidate positions are measured in window coordinates, not inferred from poster width or saved indexes.
- Genre rows with disabled/empty predecessors and intervening Hub rows must not be skipped. Hero, Hub, View More, and offscreen targets retain normal focus fallback.
- Unit assertions use fixed left-edge coordinates (120/330/540dp, and independently offset rows) so a center-based selection fails the test; physical Android TV D-pad validation remains required.

## Movies/Series genre reload and D-pad crash regression (October 15, 2026)

- Genre batches no longer write the **destination** HomeRow into every CategoryRow: mixed rows are projected from the HomeRow matching **their own configId**. Canonical reclassification removes only duplicate media identities from other genres, leaving unrelated cards, category titles, IDs, and LazyColumn item keys untouched.
- Idempotent catalog batches preserve unchanged HomeRow object references and do not emit a new StateFlow value. A fallback page cannot reintroduce an item already classified into its primary row.
- Aggregate genres are initially probed only by the ViewModel's bounded lanes; remounting a visible LazyColumn item no longer retriggers empty-genre fetches. Horizontal paging is not restarted by changed item counts; a new visible scroll index must cross the end threshold. A failed source logs a warning instead of terminating the screen coroutine.
- Regression fixtures assert canonical moves, unchanged unrelated rows, duplicate-batch replay, fallback suppression, and provider aliases. Additional TV checks: open Movies and Series, allow all genres to populate, navigate between rows in either direction, verify active portrait/inactive landscape switching, inspect empty/late rows, and leave/re-enter via drawer without crashing or repeated reloads.

## Genre row stability and crash prevention (October 15, 2026)

- Genre reclassification must update every row by its **own** config ID. Never copy the destination row into unrelated mixed rows; the old implementation did so when canonical classification arrived, making rows repeatedly disappear/reappear and invalidating D-pad focus identities.
- Source-page identities are remembered even if their titles are classified into other genre rows. A full source layer returning no unseen candidates marks that row exhausted until the screen is invalidated (profile change, screen reload, catalog settings change). No sources means immediate exhaustion. Empty-row visibility/recomposition cannot automatically retry these pages.
- The ViewModel warms enabled genre rows once in bounded lanes. Later fetches require focusing a card near the **end** of the horizontal row; initial layoutInfo emission must not automatically fetch more. A stable row ID retains the same LazyColumn key while other rows populate.
- Three pure unit regressions assert canonical reclassification does not clone titles into unrelated genres, repeated updates do not change rows, and noncanonical source discoveries leave existing genres unchanged.
- **Remaining release gates:** FOSS Debug/Release Gradle unit tests, installed-device focus switching, and full Movies/Series scrolling with slow/failing addons. Avoid claiming the crash is fixed on-device without logcat.


**Merged conflict resolution:** Main's catalog exhaustion tracking and regression fixtures are retained alongside the active/inactive cinematic row focus work in PR #250. Android device validation is still required.

## Cinematic row clearance and center-cropped trailers (October 15, 2026)

- Inactive Home/Movies/Series media rows, including Continue Watching, must show 190dp-wide landscape thumbnails; active row only shows posters. This applies regardless of grid/loop mode or caller landscape configuration.
- The active rail reserves 238dp plus 8dp after it; the inactive rail reserves 116dp. Heading below an active row must not overlap its focus-scaled poster.
- Video must cover the entire available viewport and crop symmetrically. At 1920×420dp, a 16:9 video must be measured at 1920×1080dp, cropping 330dp top and bottom. Inline previews use the same center crop. The TextureView allows this clipping on Android TV.
- Full release validation remains outstanding: FOSS Gradle tests, device playback and screenshot comparison.

## Release gate: canonical genre reconciliation (October 15, 2026)

The centralized Google Play build for commit `7119e8e` compiled Kotlin and Android resources, but failed two of 509 JVM unit tests in `GenreRowReconciliationTest`. Root causes were (1) authoritative moves compared incoming canonical titles with every other genre row before moving them, so the destination incorrectly rejected its own incoming title; (2) filtering unrelated genre rows rebuilt unchanged list objects, violating focus-state preservation. `reconcileGenreRows` now deduplicates canonical arrivals only against the destination, while fallback arrivals still deduplicate across all rows, and returns the original collection for unaffected rows. Existing fixed-value regression tests verify moving only the targeted title and replaying the same canonical batch without replacing any card row.

**Release constraint:** Require successful unit tests and the signed AAB build before marking the Google Play release complete. Device-level genre focus and cinematic-video visual validation remain unverified.

## Hero return and Add-ons navigation (October 15, 2026) — verification pending

- Navigate down until the Hero scrolls away. Navigate up through content: Up from the first row (Continue Watching, Hub, or first populated genre) must scroll back to the Hero and focus it, even when earlier genres were hidden. Hero remains nonsticky.
- Add-ons is a root item in side and top navigation with a saved back-stack key; Settings no longer contains an Add-ons section. From Add-ons, Back at the root opens main navigation; Back inside Installed restores Browse.
- The former browse modal fills its own new screen. Its source tabs, including renamed **3rd Party**, scroll horizontally; the search results scroll vertically. Configure/install/uninstall are icon-only, with TV-focus and accessibility labels; uninstall is confirmed. Installed addons, collections, manifest URL input and remote paste remain available.
- FOSS Debug/Release unit tests and Android TV focus/scroll/installation checks remain required before release.

## Play test regression: canonical genre transfers (October 15, 2026)

The Play release for commit `7119e8e` failed two of 509 unit tests in `GenreRowReconciliationTest` (unchanged neighbour row references and idempotent replay). Canonical transfers now compare an existing row title against the incoming batch in the same direction as the deduper's `existing, incoming` contract, retaining unrelated and empty rows without copying them. Validate both named tests and the full FOSS unit suite before treating the Play release as published.

## Side-drawer D-pad boundary regression (October 15, 2026)

- The Android Play release build for 0.12.42.1 stopped at `NavDrawerFocusTest.menuCannotBeLeftByUpDownTraversal` (510 tests, one failure); signed-AAB upload was not reached. A previous run on the preceding patch failed the same assertion.
- The `NavDrawerRail` focus group still restricts entry to an explicit drawer open or Left from focused content. Individual boundaries now additionally set `down = FocusRequester.Cancel` on Exit and `up = FocusRequester.Cancel` on Profile; this prevents Compose's focus-search from leaving the menu at its ends while retaining Up/Down movement *within* the rail.
- Robolectric regression asserts that explicitly opening Exit succeeds, Down cannot leave it, Up reaches Settings, and Down returns to Exit. Right, Back, tap-to-dismiss and focus restoration remain unchanged.
- Acceptance gate: `testDebugUnitTest testReleaseUnitTest testPlayUnitTest --continue` (the project has debug, release and play build types, no flavors), and actual Android TV D-pad focus transitions must pass before declaring delivery.

## Follow-up review fixes for PRs #254 and #257 (October 15, 2026)

- Opening Add-ons from the side or top navigation must move focus to Browse; returning from a detail/back-stack entry should also land on Browse if no better saved control exists.
- Back from the Installed subview and pressing Browse restores Browse focus after recomposition instead of leaving focus on the removed Installed list or inactive control.
- A catalog removal with an exact configured URL selects that URL. When multiple installations share a manifest ID without an exact URL match, no instance is chosen automatically: show Installed, with each complete URL visible for explicit deletion.
- At compact available widths (230dp/300dp), the Browse, Installed and phone-link actions remain reachable without horizontal overflow; wider widths retain the original row.
- Hero return targets the first **focusable** populated row, not a retained but empty previously revealed genre. Focus keys preserve their original indices.
- The navigation drawer boundary regression asserts that Search opens and is focused before exercising its Up/Top boundary.
- Device-focused checks still required: TV D-pad focus across Add-ons transitions, phone header width, Installed deletion dialog; Android FOSS tests and release build before publication.


## Add-ons, Hero, genre ordering and menu review follow-up (October 15, 2026) — device verification pending

- The old header above **Browse Add-ons** is gone. The compact tabs beneath the heading start with All then Installed, followed by enabled Official, Community, 3rd Party and named custom repository tabs; search is compact. All combines sources without making one failed provider fatal. Installed list, configured URL installation and remote paste remain available.
- A catalog uninstall requires a normalized **exact configured transport** including query parameters, never a shared manifest ID. Back/All/Installed remain focusable and bookmarked in FocusMemory; switching to Installed from a catalog removal requests its persistent tab only when no newer target has focus.
- From Hero, Down scrolls to the first genuinely focusable content row before requesting it; Up from that first row scrolls back to Hero and restores focus, including with empty genre shells. The drawer Profile boundary test checks the focused control both before and after the extra Up attempt.
- Every enabled movie/series genre is kept as a stable row while remote content loads. Rows rank by watched and watchlisted titles per profile; Screen Editor allows an independent catalog/rating/date/title sort for the titles **within** each genre.
- Menu selection navigates and dismisses the menu. Details' source/episode glyphs match Player's. Trailer-preview and trailer-only player audio are capped at 60%.
- **Still required:** Android FOSS Debug and Release unit tests, a successful CI build, Android TV focus checks (especially Hero↔later genres, Installed selection and menu closure), and live addon/trailer verification. Do not claim the changes are device-verified on source review alone.


## Update popup and install-source routing (October 15, 2026) — tests/device verification pending

- Launch or return to foreground with a GitHub-installed build behind a signed GitHub release: an update popup is shown after splash; selecting Update downloads/verifies the release APK, while Later suppresses only this version. Compare the four-component `versionName` in the APK filename; a three-component tag alone cannot determine a build-level update.
- A later GitHub release must notify again, even if the previous version was dismissed. Stop checking every frame; foreground checks are capped at 30-minute intervals unless requested in About.
- Play builds must never install a GitHub APK. When Play Core confirms an update, offer its in-app install. Where Play Core can't answer (TV), a newer published `versionCode` or latest GitHub release raises the dialog; pressing Update opens the Play listing. An unreadable GitHub response shows nothing.
- For announced updates without a Play versionCode, dismissals key on the announced version, so a later version still pops up.
- Existing opt-out preference for GitHub automatic popups remains functional. Verify offline/error handling does not claim an update exists.
- Gates: Android FOSS debug/release unit tests, Play build compile, GitHub APK release build, Android TV with Play and GitHub installations, and actual Google Play release visibility.
## Fast navigation and deferred previews (October 15, 2026) — validation pending

- Home and genre screen shells should become navigable without waiting on selected-Hero catalog network requests; configured Hero previews populate afterward.
- The first two Home rows begin loading after the initial screen state is published. All Movies/Series genre rows are eventually probed with no more than three concurrent workers, distributing completed work across later rows even if an early provider times out.
- D-pad held Left/Right/Up/Down must accept every Android `repeatCount > 0` event. Separate zero-repeat duplicate presses still respect the gate; exiting to the navigation rail remains subject to existing boundaries.
- While any directional input is active, poster/hero art stays visible and trailer extraction is disabled/cancelled. Resume only after 750ms idle plus the trailer preview's startup delay. Scrolling never waits for the trailer resolver's long network timeout.
- Run `testDebugUnitTest testReleaseUnitTest testPlayUnitTest --continue` and confirm on Android TV with slow/failing trailer providers, long-press D-pad movement, source pagination and a custom Hero selection.


## Native VPN: first engine implementation (removed)

- Removed (Google Play VpnService policy). Settings → Integrations has no Native VPN entry, and no build declares a VpnService.

## Torrin debrid and TorrentClaw integration (October 29, 2026) — validation pending

- Settings → Integrations → Debrid Service offers Torrin. Validates the API key at `/rest/1.0/user`, stores it encrypted per profile, lists Torrin cloud torrents, resolves their streams through `/rest/1.0/unrestrict/link`, and deletes them using Torrin endpoints. Does not call Real-Debrid or invent RD's separate downloads list.
- A primary Torrin connection must not inject its key into Torrentio or appear in Torrentio's native provider picker. Previously supported providers remain unchanged.
- Settings → Integrations offers an independent TorrentClaw enable switch, off by default. Anonymous search needs no key; an optional encrypted key is sent as a bearer header, not a query string. Search merges IMDb-linked movies/series, removes duplicates and shows installed-addon results before a slow TorrentClaw request completes; it preserves addon search if TorrentClaw fails or returns 429. No magnets are automatically submitted or presented as playable URLs.
- Profile switching isolates the TorrentClaw setting and key, and deleting the profile clears them. Tests: `DebridProvidersParsingTest`, `TorrentClawIntegrationTest` and `SearchViewModelTest`. Gradle compilation, real service credentials, TV D-pad behavior, and cold GLEE review remain release gates.

## Third-party repository management in Integrations (October 29, 2026) — TV and CI verification pending

- On short-height Android TV and phone layouts, open **Settings → Integrations**: **Third-party Add-on Repositories** follows Debrid Service in the original order and is reachable by scrolling beneath other services. Up/Down traverses all integration entries; the section itself scrolls, preserving the existing Left/Back behavior.
- In its dialog, built-in Official/Community/3rd Party sources and each saved custom URL have independent enable switches. Add supports validated HTTP(S)/Stremio repository URLs (including clipboard paste), visibly reports invalid/time-out responses, and does not save a failed source. Custom sources can be reordered and removed without changing installed addons.
- An existing saved URL starts enabled. Disabling a saved URL persists across relaunch and still lists it in Integrations, but removes its named Add-ons browse tab and excludes it from **All** network requests. Re-enable restores its original order; re-adding a disabled URL also re-enables it. A disabled repository cannot be fetched directly.
- Add-ons has **no Collections button**, **+ Collection**, or **Forget collection** action. Enabled custom sources are named browse tabs, not repository-management controls. Installed and manual Install URL behavior stays unchanged.
- **AIOMetadata** shows an explicit setup link to `https://aiometadata.elfhosted.com/configure` rather than a false Install action. **GitHub Add-ons** uses the `stremio-addon` topic search and exposes repository links (not guessed manifests); archived/bad URLs are omitted, and rate-limited lookups retain the topic-directory link. Both choices have independent Integrations toggles.
- Every Settings category must remain reachable when content exceeds the viewport: the section sidebar scrolls on phone/TV, Integrations scrolls independently, Theme header and cards scroll as one grid, compact Theme tabs scroll horizontally, and the wide Theme editor scrolls its color controls without losing its preview. Existing scrollable Playback, Personalization, Sort & Filter, About, Watchlist, Screen Editor, and compact Theme editor must not introduce nested scrolling failures.
- Robolectric regression: `AddonCatalogRepositoryTest` (legacy data, toggle persistence, enabled-only aggregation, direct rejection, re-add, order, removal, project discovery and API fallback). Verify Android TV focus/scroll, phone input and clipboard, online manifest validation, and build variants before claiming release verification.

## Player exit, queue history, and cinematic TV sizing (October 29, 2026) — device validation pending

- Start a movie whose current position is inside the watched threshold with Queue enabled. Press Back before automatic player dismissal: progress must be saved, no queue item auto-starts, and focus returns to the current title's Details. Repeat through the X at the right end of the player controls; X exits immediately, even when Back would otherwise hide controls or open the sources list.
- At natural media completion with Queue enabled, the next queued title can still advance automatically. After several automatic hand-offs, exit the player: only the current queued item's Details, plus any originally opened different title, may be in Back history. A chain of unplayed generated Details screens must never appear. Same-show queue transitions must not duplicate the show page. On restored older stacks, earlier auto-generated Details are collapsed on the next queue transition.
- Next-episode autoplay within a series should continue inside Player without adding Details to navigation history. Manual episode selection, trailer return, and non-queue debrid-library playback retain existing behavior.
- On Android TV in persistent cinematic mode, the preview stays fully visible (up to the normal 420dp stage), the row headings are smaller, and the final visible row may be clipped at the bottom of the viewport. Focus/scrolling can still bring that row fully into view. Verify a small viewport, landscape Hubs and genres, and both top/side navigation layouts.
- Regression sources: `AppBackStackTest` and `PersistentPreviewHeightTest`; compile and Android TV D-pad/real-source playback confirmation are still required before marking release validated.

## Torrents: debrid routing by VPN state (November 8, 2026) — compile and device validation pending

- Settings → Playback → Torrents has **Require VPN for torrents** (existing) and **Prefer debrid while on a VPN** (off by default, app-wide).
- With a debrid service that can take magnets linked and **no VPN**: every torrent goes through debrid with the full wait (`DEBRID_RESOLVE_WAIT_SECONDS`, 120 s). If debrid can't deliver, the source fails and ranked fallback moves on; the local engine is never used.
- With a linked debrid service and a **VPN up**: **Prefer debrid off** runs the torrent locally. **Prefer debrid on** tries debrid first for `DEBRID_PREFERRED_WAIT_SECONDS` (15 s); a cached or already-added title plays at once, any other switches to the local torrent ("Debrid didn't deliver in time, starting the torrent").
- With no debrid service linked, torrents run locally; Require VPN still gates them.
- Regression sources: `PlaybackSessionActionsTest` ("Debrid and the VPN") and the existing debrid-first tests. Run on a device with and without a VPN to confirm; not compiled in the authoring environment (no Android SDK).

## Home streaming-service sort chips and Search keyboard (November 8, 2026) — device validation pending

- **Home → Netflix / HBO Max / Disney+ / Prime Video / Apple TV+ / Paramount+ / Hulu / Peacock rows:** the row title is followed by sort chips (Default, Rating, Newest, Oldest, A–Z, Z–A). Selecting one re-orders that row only; the choice is kept per profile and survives restarts (`RowSortStore`). Rows with any other title have no chips.
- **Reaching header controls:** D-pad Up from a card in such a row stops on its chips first (Left/Right move between them, Enter selects, Down returns to the cards, another Up goes to the row above). The same stop now exists for the thumbs up / down on the "More like …" / "Because you watched …" rows, which Up used to skip past.
- **Search keyboard (TV):**
  - Layout: mic key on top, then letters and digits, then Space / Backspace / System keyboard, then a full-width **Search** key (it replaces the mic key at the bottom).
  - Left/Right: a tap at a row's end wraps to the other end. Holding for 0.8 s (`SEARCH_LONG_PRESS_MS`, a guess to tune on a device) leaves the keyboard: Left to the rail, Right to the recent searches or results. Holding Left to run along a row and arriving at its end does not leave until held there.
  - Up/Down: move between rows and wrap top to bottom and back; holding does nothing more than keep wrapping (Up on the top row no longer goes to the top nav).
  - Back (remote) on the keyboard goes to the rail; from the results it returns to the keyboard first. It no longer clears the query.
  - Search with nothing typed goes to the recent searches. With a query it runs the search at once (no typing delay) and goes to the results when they arrive; if there are none, focus stays on the key.
- Regression sources: `SearchKeyboardNavTest`, `RowSortChipsTest`, `SearchViewModelTest` (`searchNow`, `completedQuery`). Focus behaviour needs a D-pad check on Android TV.

## Search keyboard, browser mode toggle, web-page video, Hide Watched (December 7, 2026) — device validation pending

- **Search (TV):** the on-screen keyboard column is gone. The field takes the system keyboard like every other text field (OK on it opens the keyboard; the keyboard's Search key runs the query and goes to the results). A mic button sits beside the field. Left reaches the rail, Down the recent searches or results, Up from the first results row returns to the field; Back goes results → field → rail. `SearchKeyboardNav` and its test were removed with the keyboard.
- **In-app browser:** hold OK for 600 ms to swap the pointer for element selection and back; a toast names the mode. In element mode the arrows outline the nearest link/button/field, OK activates it, a field opens the keyboard. The pointer's stuck-cursor cause found in review: after typing, the `WebView` stayed focusable and took the arrow keys. Fixed, and focus is reclaimed after page loads. Tests: `BrowserLinksTest` (`CenterHold`, `BrowseMode`, `ElementResult`, script shape). The pointer and element script need a D-pad check on a TV with real pages.
- **Web-page video:** `WebViewVideoSniffer` is the fallback when `WebPageVideoResolver` finds nothing in a page's HTML; a link-only (`externalUrl`) source is resolved the same way when picked in Details, and opens in the browser only if no video is found. Tests: `WebPageVideoResolverTest` (`isSniffableVideoUrl`, `NUDGE_SCRIPT`). The sniffer itself (a live `WebView`) needs a device and a real site; DRM, logins and captchas are not bypassed.
- **Hide Watched:** an eye on each row's title line, before the thumbs. Home rows default to hidden (as before), Movies/Series to shown; the viewer's choice is per row for the session. Tests: `HomeDisplayTest` (per-row override on Home and Movies).

## Home focus, personal-row seeds and debrid startup (December 15, 2026) — device validation pending

- **Home → launch or return:** focus lands on the first Continue Watching card, never on the first catalog row (New). Focus waits for watch history and next-up to report (at most two seconds); with no Continue Watching it settles on the first catalog row as before.
- **Home → More like / Because you watched:** seeds are only titles you chose to play. A title the queue or its suggestions started is never a seed, and the queue playing the next episode of a show you picked does not remove that show as a seed.
- **Playback → debrid torrent:** the source's startup is timed to 100% at your debrid service, not to its first frame. If an earlier source sent to debrid reaches 100% while a later one is still downloading, playback switches to the earlier one (status line: "Another source reached 100% in your debrid service first"). A source you left yourself never returns.
