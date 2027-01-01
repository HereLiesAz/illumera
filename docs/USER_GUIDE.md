# illumera user guide

illumera is an Android TV streaming app. It finds titles through Stremio-compatible addons and plays them from the sources those addons return. This guide covers the everyday things; the About screen shows it too (Settings → About → User Guide).

## Getting started

1. **Pick or create a profile.** Each profile keeps its own addons, theme, layout and playback settings.
2. **Add addons.** Cinemeta, Streaming Catalogs and Torrentio come built in. Add more from **Add-ons** in the side menu, or connect a Stremio account under **Settings → Integrations** to import the addons you already use.
3. **Connect a debrid service (optional).** Under **Settings → Integrations → Debrid Service**. Torrent sources then play through the service instead of your own connection.

## Moving around

- **Side menu:** press **Left** at the left edge of any screen to open it. **Right** or **Back** closes it.
- **Back** steps out of whatever you are in: a panel, a dialog, then the screen.
- **Long-press** (or hold OK on) a card for its menu: add to the queue, mark watched, and **Love**, **Like** or **Don't like**. Those choices shape the suggestions you see.
- **Remove** (last item of the card menu) depends on where the card is. In **Continue Watching** it only takes the title out of that row; watched marks stay, and it returns if you watch it again. In your **Watchlist** it asks first, then forgets the title: watchlist entry, progress and remembered sources, and its Trakt progress and watched marks. Anywhere else (rows, search, More like this, studios) it hides the title from this profile's rows and results.
- **Search** takes typed or spoken queries (the mic beside the search field; typing uses the system keyboard) and remembers recent searches per profile.

## Browsing

- Every row on Home, Movies and Series has a **Hide Watched** eye on its title line (before the thumbs on a personal row). Home rows start with watched titles hidden, Movies and Series rows with them shown; the eye flips it for that row until the app restarts. When the eye hides every title in a row, the row stays put with dim shimmering placeholder cards while more titles load (and a quiet "Everything here is watched" line if none turn up) instead of disappearing and reappearing. Any card still waiting for its art shimmers the same way; all the shimmers move in unison. With the system animation scale at 0 they stay still.
- **Home** has the hero carousel, **Continue watching**, rows from your addons' catalogs and up to two personal rows built from what you watched and rated.
- **Movies** and **Series** are organised by genre, one row per genre that has something in it.
- **Hub rows** are your own collections of categories. Create and arrange them from the dashboard editor in Settings.
- **Watchlist** shows suggestions, your **Queue**, and your **Library** (bookmarks plus a connected Stremio library) with sort chips above the grid.

## Playing something

1. Open a title to see its **Details**. For a series, pick an episode.
2. Press **Play**. If you have watched part of it, you can resume.
3. illumera asks your addons for sources, ranks them, and tries the best one. Turn on automatic source selection in Settings to skip the list; otherwise you pick from **Select Source**.

When **Sort Sources** is enabled, illumera learns which sources start fastest on
your device. It uses actual first-frame waits and failed attempts, including
debrid/torrent resolution time, together with source metadata and connection
conditions. Existing sorting preferences guide the initial order and break ties;
quality/language filters and manual choices still apply. Turn sorting off to use
the add-ons' original order.

### The source list

Each row is one source. Torrent sources show where they stand in your debrid service:

- **In debrid · 100%**: already in your account, ready to play.
- **In debrid · N%** with a bar: your service is still downloading it.
- **Adding to debrid · 0%**: being sent to your service now.

Long-press a row to exclude it from the automatic queue.

### While it loads

The loading screen lists what is happening, step by step. For debrid it also lists **every source sent to your service for this title**, each with its own percentage and bar, so you can see which one is closest to ready. If an earlier source reaches 100% while a later one is still downloading, illumera switches to it automatically.

You do not have to wait. **Next source** and **More sources** are available while a source is still loading. A source you move on from yourself is not brought back on its own; one that simply ran out of time is, if it turns out to be ready, but only after the next source has been tried.

### In the player

Buttons along the bottom: play/pause, episodes and next episode (series), next source, audio and subtitle choices, **More sources**, aspect ratio and close. The last button, **Info**, shows or hides an info panel over the video while the controls are up: the title with its release date, a summary, and for a series the playing episode, plus cast and crew. Press Up from the buttons to the timeline, and Up again to the panel; Left and Right turn its pages (dots under the text show how many), Down returns to the timeline, and Back closes the controls as usual. The choice applies to every video and is remembered; it starts off. Subtitles can be resized, moved and delayed from the player. If a source fails, the player moves to the next one (unless you turned that off).

## Add-ons

**Add-ons** is a top-level screen. Tabs along the top:

- **All**, **Official**, **Community**, **3rd Party** and any custom repositories you enabled: browse what is available.
- **Installed**: what you have, with enable/disable, configure and uninstall.
- **Not installed**: hides everything you already have, so only new addons show.
- **Install URL**: paste a manifest URL, or send one from your phone.

Choose which repositories appear, and add your own, under **Settings → Integrations**.

## Settings

- **Personalization**: autoplay previews, preview sound, navigation sounds, theme and layout.
- **Playback**: player preference, subtitles, language defaults, **Disable 3D** for TVs without 3D.
- **Watchlist**: the queue and the default Library sort.
- **Integrations**: Stremio account, debrid services, addon repositories, TorrentClaw and Trakt.
- **About**: version, **Check for Update**, **Change Log**, this guide and a short description of the app.

## Updates

**Settings → About → Check for Update** looks for a newer version and shows the update dialog if there is one, or **No new updates** with a **Play Store** button. A copy installed from Google Play updates through Google Play; a copy installed from GitHub downloads and installs the release itself.

**Change Log** shows what changed in the version you have.

## When something goes wrong

- **A source will not play:** use **Next source**, or pick another from **More sources**.
- **"Your debrid service couldn't deliver this torrent":** the text in brackets says why. A download that is only slow reads "Debrid hasn't finished this one yet". Sources are tried in list order ("Sort By", after filters and language), Automatic play tries torrents your debrid account already holds complete first, and never returns by itself to a source you switched away from, and Settings can reset the smart source selection history. The next source is tried automatically.
- **Nothing shows up:** check that the addons you expect are installed and enabled under **Add-ons → Installed**.
- **Buttons or text look wrong:** tell us what you saw; a photo of the screen helps.

illumera does not host or provide any content. You are responsible for the addons you install and what you watch with them.

### Originals distributors

The bundled Originals addon adds broadcasters and streamers from all supported languages to Home and the Streaming service browser on Shows and Movies. Existing service cards combine their legacy Streaming Catalogs and Originals results when the service names match. The addon supplies catalogs, not playback streams. Disable it in Add-ons to hide its catalogs; existing profiles receive it once and a removed addon is not silently reinstalled. The About change log is generated from the installed build's Git history.

## Profiles

On the "Who is watching?" screen, choose **Add profile** (up to six profiles). **New Profile** starts a blank profile and walks you through setup. **Fork from Existing** duplicates a profile so you don't have to sign in or configure anything again: pick the profile to copy, name the new one (it defaults to "<name> (copy)"), and tick what to carry over. Everything you leave ticked is copied completely:

- Stremio account
- Addons, catalogs, home layout and hub rows
- Settings and preferences (player, source, subtitle and display settings, row sorts, genre and audio preferences, remembered source, track and episode picks)
- Library and watchlist (watchlist, Next Up, queue)
- Watch history and progress
- Trakt connection
- Debrid, TorrentClaw and wutch.tv connections
- Taste, recommendations, hidden titles and recent searches
- Avatar and theme (a custom picture is duplicated)

A fork is ready to use at once and returns you to the picker without signing in. It shares the source's accounts, not its future changes: later edits to either profile stay separate. Signing out of Trakt, Stremio or wutch.tv in one profile leaves the other profile signed in. If anything can't be copied (for example secure storage is unavailable) the new profile is removed and an error is shown.

## Downloads

In a sources list, torrents downloading to your debrid service are on top, with their percentage. The circle-slash button deletes one from your debrid account and drops it from the list until the app restarts. With Settings → Downloader Mode on, the start button downloads a source without playing it; pick several and the first ready one plays while the list is open. Debrid downloads can't be paused. Downloading to the device isn't available yet.

In long-press menus, Up on the first item or Down on the last pauses half a second, then wraps to the other end.

"Sort by" at the top of a sources list orders it by quality, size or seeds, highest first. < or > and a value then hide everything outside that limit, including sources that don't say. The limit also binds automatic picks and is remembered. Settings preferences only rank.

Without a debrid service, torrents can download to the device: long-press a source for Start, Pause and Remove, or use the buttons beside it. Start appears on new sources when Downloader Mode is on. With the sources list open, the first one with enough downloaded starts playing; other downloads pause unless "Pause Other Downloads While Playing" is off. "Keep Downloads After Watching" (on by default) decides whether a watched download stays. Downloads left unfinished when the app closes come back paused.

The player's buttons widen to show their names when focused, like those on the details screen.

The built-in browser's toolbar has Back, Forward, Reload, Copy, Paste and Close icons. Hold OK over a text field (or on a selected one) to highlight its text and open Copy / Paste there; elsewhere, holding OK still switches between the pointer and element selection.
