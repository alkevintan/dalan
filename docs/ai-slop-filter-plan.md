# AI slop filter — plan

Goal: hide AI-generated "slop" videos (channels that mass-produce AI voice-over, AI visuals or AI music) from
feeds, search, related videos and autoplay. **No model runs on the device or anywhere else.** Detection uses a
community blocklist, simple title signals and the user's own reports. It builds on the existing content filters
(`data/ContentFilter.kt`, `data/Filters.kt`) and follows the same rules: it respects the master switch, and never
applies to History or to a video the user opened directly.

## Findings that shape the design

- **Blocklist source:** [AiSList](https://github.com/Override92/AiSList) (`AiSList/aislist_blocklist.txt`) is the
  largest maintained list: about 71,700 entries, 1.2 MB, updated several times a week, licensed **CC BY-NC 4.0**.
  A smaller `aislist_warnlist.txt` (23 KB) holds lower-confidence channels.
- **Every entry is an `@handle`**. None are `UC…` channel IDs, and Dalan's `MediaItem` only carries
  `channelId` and `author` (the display name). The handle is in InnerTube responses
  (`…browseEndpoint.canonicalBaseUrl` = `/@handle`), and the v1 `VideoItem` already reads it, but the v2 `gen`
  parsers used by most feeds don't expose it. **Exposing the handle is the prerequisite for everything else.**
- **Synchronous filtering:** `FeedView`, `PlayerActivity` and `PlaybackController` call `Filters.filter` and
  `isHidden` on the main thread, so the slop check has to be O(1) or O(log n) and allocation-free.
- **Memory:** 71.7k handles as a `HashSet<String>` cost about 8 MB of a 192 MB heap. Stored as 64-bit hashes in a
  sorted `LongArray`, they take about 570 KB and a lookup is about 17 comparisons.
- **License:** CC BY-NC conflicts with bundling the list in an MIT APK. Download it at runtime from the list's
  own repo instead (the user's device fetches it, nothing is redistributed), and credit it in Licences and
  `THIRD_PARTY.md`.

## Design

Three signals feed one built-in **"AI slop"** entry on the Content filters screen:

1. **Community list (channels):** the downloaded AiSList handles, matched on the video's channel handle.
2. **Title signals (opt-in):** a built-in, editable term list run through the existing `FilterMatcher`, for
   example `#ai`, `#aiart`, `#aigenerated`, `ai generated`, `ai cover`, `ai voice`, `sora`, `veo 3`,
   `midjourney`, `suno`, `udio`. It doesn't include a bare `ai`, which would also hide real AI news.
3. **Your reports:** the long-press menu gets **"AI slop — hide channel"**. It adds the channel (ID and handle)
   to a local slop list kept separately from "Blocked channels", so reports can be undone and exported.

There's also an **allow list**: "Not AI slop — always show" on a hidden-video menu or the channel page
overrides the community list for that channel, because a crowd-sourced list will have false positives.

Strictness setting: **Blocklist** (default) / **Blocklist + warnlist** / **+ title signals**.

## Phases

## Phase 1: Channel handle on MediaItem
- [x] Spike: live responses (5 Dec 2026). TV feeds (`FEtopics_*` via TVHTML5) carry **no** handles; WEB search (55) and WEB next/related (11) do. `navigation/resolve_url` returns no handle; the WEB channel page has it but is ~1.3 MB even compact. **oEmbed** (`/oembed?url=…watch?v=ID`) returns `author_url` = `https://www.youtube.com/@handle` in ~440 B / ~0.1 s → resolve one video per unknown channel.
- [x] ~~Patch the v2 parsers for `canonicalBaseUrl`~~ dropped: Dalan's search and related lists also use TVHTML5 (`createQueryTV`), so no surface would gain a handle. No vendored code changes.
- [x] `data/HandleCache.kt`: persistent `channelId → handle` map (LRU ~5k), filled from cards that carry a handle and from oEmbed lookups (max 4 in flight, only while the slop filter is on); `Repo.feed` waits up to ~1.5 s for the first page's lookups, the rest finish in the background and bump `Filters.version`
- [x] Unit test the handle extraction (oEmbed `author_url`, `canonicalBaseUrl`) and the LRU (`SlopListTest`)

## Phase 2: Slop list storage and sync
- [x] `data/SlopList.kt`: streaming parser (skip `!` comments, `@handle` → 64-bit FNV-1a of the lowercased handle), sorted `LongArray`, binary-search `contains`
- [x] Binary cache file in `filesDir` (header: version, source ETag, fetch time, count) loaded off the main thread at startup; a no-op until loaded, then `Filters.version++`
- [x] Sync over OkHttp with `If-None-Match`, at most weekly, piggybacking on the `Updater` daily-check scheduling; Wi-Fi friendly, silent on failure, keeps the last good copy
- [x] Optional warnlist download, used only at the "+ warnlist" strictness level
- [x] Tests: parsing, no false positives on a large synthetic set, truncated / foreign files rejected (`SlopListTest`)

## Phase 3: Filter integration
- [x] `Filters.hiddenBy` order: allow list → local reports → community list (handle, falling back to the cached handle) → title signals; returns a synthetic `FilterRule` named "AI slop" so existing toasts and counts work
- [x] Respect `titleOnly` (a channel page the user opened is never emptied; there the long-press menu offers "Not AI slop — always show" instead of a notice) and the master switch
- [x] Autoplay (`PlaybackController` next-pick) and related list skip slop through the existing `Filters.isHidden` path; no new call sites
- [ ] Extend `ContentFilterTest`-style tests for precedence and allow-list overrides

## Phase 4: UI
- [x] Settings > Content filters (preferences rather than a row on the rules screen): an "AI slop" row with on/off, strictness, list size and last update, "Update now", and an editable title-signal list
- [x] Long-press menu (`FilterUi.showItemMenu`): "AI slop — hide channel"; on the channel page: "Not AI slop — always show"
- [x] "Your AI slop choices" dialog (instead of a sub-screen): lists locally reported and allowed channels, with remove buttons
- [x] Optional "Suggest to AiSList" link that opens the list's submission page in the browser (user-initiated only)
- [x] Credit AiSList (CC BY-NC 4.0) in Settings > Licences and `THIRD_PARTY.md`

## Phase 5: Verify and ship
- [ ] On the SM-T550: measure feed-bind time with the filter on vs off, sync parse time, and the heap after load
- [ ] Spot-check false positives across the Music, Gaming and News feeds; tune the default title signals
- [ ] README feature entry, version bump, `scripts/release.sh`; update the static site's Dalan page

## Decisions (owner, 5 Dec 2026)
- **Opt-in.** Off until switched on in Content filters; nothing is downloaded before that.
- AiSList is fetched at runtime (not bundled) and credited.
- Title signals are off at the default strictness.
