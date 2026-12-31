# Dalan

Dalan is a lightweight YouTube client for Android 5.0 and later. It's built for older and low-end
devices: phones, tablets and TV boxes that the official app has dropped, or that run it badly.

It resolves streams with SmartTube's [MediaServiceCore](https://github.com/yuliskov/MediaServiceCore)
and plays them through SmartTube's ExoPlayer fork, which handles DASH, HLS and YouTube's SABR protocol.
No Google account or Google Play Services is needed (signing in is optional).

- Package `com.aktivesolutions.dalan`, version 0.12.0
- minSdk 21 (Android 5.0), targetSdk 25
- Native code: `armeabi-v7a`. This runs on 32-bit ARM devices and on 64-bit ARM devices that can run
  32-bit apps, which is most of them before about 2023. It won't run on 64-bit-only devices or on x86.

## Features (0.1)
- **Feeds that work without an account:** Music (the default when signed out), Gaming, News, Sports and Live.
  Every feed scrolls up and down: a grid, or a list on phones. Topics have a title above each group of videos and a Show more button below
  it. Home mixes its groups into one feed and shows each video once. More loads as you scroll.
- **Sign in with a code:** Settings > Account shows a code to enter at `yt.be/activate` (the YouTube TV
  device flow). Once signed in, the destinations are Home (the default), Subscriptions, History, Playlists and the five
  topic feeds. Tablets list every topic on the rail; phones fold them into one destination, Topics, with a tab for each.
  Sign out from the same place.
- **Subscriptions as videos or channels:** Subscriptions has two tabs, the newest videos or the list of your channels (those with new
  videos first, then by name). Dalan remembers which one you used.
- **Light and dark theme:** Settings > Appearance > Theme (System default, Light or Dark). System follows the
  device's night mode on Android 10+ and is dark on older versions. The Material 3 colour roles are generated from the
  icon's teal (`#209090`); the player's video area and controls look the same in both themes. A change applies when you return to the
  app, with no restart.
- **Material 3 on phones, tablets and TV boxes:** the layout follows the window's width. Under 600dp: a bottom bar, lists
  and bottom sheets. From 600dp: a navigation rail, a 3-column grid and dialogs. From 840dp: 4 columns and two-pane
  settings. Remotes and keyboards get a visible focus outline.
- **Loading:** one Material loading indicator, shown only when a load takes longer than 0.2 s.
- **Search** from a bar that is always visible, with suggestions, **channel pages** and **related videos**.
- **Channel tabs:** Videos, Shorts, Live, Playlists, Releases and Podcasts, whichever the channel has. Playlists, releases and podcasts
  open as a list with Play all. Music channels that YouTube gives no tabs show their uploads.
  Long-press any video and choose View channel to go there, also from search results and related videos.
- **Search in a channel:** the search button on a channel page finds that channel's videos, Shorts, streams and playlists.
  Music channels without tabs have no search.
- **Player:**
  - Landscape: the video fills the screen. Portrait: a 16:9 player with the title, channel, views and
    date, an expandable description and the related list below. Leaving fullscreen in landscape puts the related videos in a pane beside the video.
  - The title and channel of the tapped card show at once, before the video has loaded.
  - Double-tap the left or right side of the video to skip 10 s (keep tapping for more); hold it for 2× speed.
  - Slide a finger up or down over the video: the left half sets the brightness, the right half the volume. The brightness only applies
    to the player; the rest of the device keeps its own.
  - **Chapters:** marks on the seek bar, the name of the current chapter, and a list to jump to one.
  - Times and links in descriptions and comments can be tapped.
  - Vertical videos can fill the screen in portrait.
  - **Audio language:** for videos with more than one audio track. The original language plays unless you choose another.
  - Material slider as the seek bar, with the buffered part and a preview of the video (or the time) while dragging, and glyph controls: ±10 s, quality, captions (WebVTT; the icon fills when on),
    speed 0.5–2× (a text label) and fullscreen.
- **Background audio** through a foreground service, with a MediaStyle notification and a MediaSession
  (lock-screen and media-key control). It handles audio focus and pauses when headphones are unplugged.
- **Queue:** long-press a video for Play next or Add to queue. The queue plays before autoplay (also with autoplay off), then a mix it
  interrupted goes on. Open it from the player or the bar at the bottom to reorder it, take videos out or clear it. It is kept when the app closes.
  Next is in the player, the notification and on media keys.
- **Share** a video (from the start or the current moment), channel or playlist as a YouTube link: from the player, the long-press menu,
  and channel and playlist pages. Private lists such as Watch later have no link to share.
- **Sleep timer:** pauses playback after 10 to 60 minutes or at the end of the video, before the queue or autoplay goes on. It is in the player,
  below the title and in the fullscreen bar, and ends when you close the player session.
- **Picture-in-picture** (Android 8+): leave the app while a video plays and it goes on in a small window. When you close the window, the sound goes on if background play is on. Switch it off in Settings > Playback.
- **Search filters:** type, upload date, length, live, 4K, HDR, and sorting by views.
- **Live chat:** read a stream's chat below the video.
- **Comments:** open them below the video, with replies. Read only; no account needed.
- **Your playlists** (signed in): browse them, Play all (up to 200 videos), save a video to one or take it out, and create new ones.
- **Subscribe and unsubscribe** (signed in): the button is next to the channel's name in the player and on the channel page.
- **Watched progress:** a bar along the bottom of a thumbnail shows how much of the video you have watched, in Dalan or (signed in) elsewhere.
- **Rate videos** (signed in): Like and Dislike below the video. Long-press a card for "Not interested" or "Don't recommend this channel".
- **Resume position** for each video (500 most recent), and **autoplay** of the next related video.
- **Watch history** (signed in): videos you watch go to your YouTube history with the position, so other devices can resume them. Switch it off in
  Settings > Account > Save watch history. Videos you leave within 5 seconds and live streams are not reported.
- **Opens links:** videos (`youtube.com/watch`, `youtu.be`, `m.youtube.com`, `/shorts/`), channels (`/channel/`, `/@handle`, `/c/`, `/user/`) and
  playlists, also in text shared from other apps.
- **Content filters:** Settings > Content filters. Hide videos whose title or channel matches words you choose
  (whole words, accent- and case-insensitive; `zelda*` matches a prefix; several words match as a phrase), for
  example to avoid spoilers. Filters can be limited to titles or channel names and can expire. Long-press any
  video to hide its channel, start a filter from its title, or tell YouTube "Not interested" (signed in).
  Filtering applies to feeds, search, channel pages, related videos and autoplay, never to History or to a video
  you open yourself.
- **Hide AI slop (opt-in):** Settings > Content filters > Hide AI slop. Hides channels on the community
  [AiSList](https://github.com/Override92/AiSList) blocklist of AI-generated content (about 70,000 channels, CC BY-NC 4.0).
  The list is downloaded from GitHub only after you switch it on and is refreshed weekly. No AI model runs: Dalan looks up each new
  channel's @handle once (through YouTube's oEmbed) and checks it against the list. "How strict" can also hide suspected
  channels or titles with AI-generation words (`#aigenerated`, `ai cover`, `veo 3`…, editable). Long-press a video to report
  a channel as AI slop, or, where a listed channel is still shown (its own page), to always show it. It follows the content
  filter rules: never History or a video you open yourself.
- **Content language:** Settings > Content > Content language picks the language YouTube uses for recommendations,
  trending, search and search suggestions. Changing it reloads the current feed.
- **Content country:** Settings > Content > Content country picks the country for the Gaming, News, Live and Sports feeds. Search and Music
  mostly follow your network location. It does not unlock videos that are blocked where you are.
- **In-app updates:** checks the app registry (an F-Droid repo, see Install) once a day (switch off in Settings > Updates)
  and offers to download, verify and install the new APK. It checks the repo's signing key, the APK's SHA-256, and that the
  APK has the same package and signing key as the installed one. Settings > Updates > Check for updates runs it by hand.
- **Settings:** account (sign in / out), max quality (360–1080p), allow 60 fps, prefer VP9 (shown only when the device has a
  hardware VP9 decoder), background play, autoplay next, caption language, theme, clear the image cache, licences.

### Built for weak hardware
- **Track selection follows what the device can decode in hardware.** H.264 comes first. VP9 is used only
  with a hardware decoder, or in software at 480p or lower. AV1 is never used.
- **Audio prefers stereo AAC.** Surround and DRC (dynamic range compression) tracks are skipped.
- **The default cap is 720p at 30 fps.** When a video has no track within the cap (for example a
  60 fps-only upload), Dalan falls back to the best track the device can play.
- **Light on memory:** plain Views rather than Compose, small player buffers, and RGB_565 thumbnails
  scaled to card size. The image cache uses 1/8 of the heap.
- **Video decoding stops** while the app is in the background, so only audio is decoded.

## Tested on
| Device | OS | Notes |
|---|---|---|
| Samsung Galaxy Tab A 9.7 (SM-T550) | LineageOS 18.1 (Android 11), no GMS | Snapdragon 410, 1.4 GB RAM, hardware H.264/VP8 only. Feeds, SABR playback (H.264 + AAC), background audio and media controls work. Java heap is about 10 MB while playing. |

The remaining device checks are tracked in [#4](https://github.com/alkevintan/dalan/issues/4). Reports
from other devices are welcome. Open an issue with the model, Android version and what you saw.

## Architecture
```
app (Kotlin, platform Activities + plain Views + RecyclerView + Material Components)
 |- data/Repo          Rx wrapper over YouTubeServiceManager (io -> main thread)
 |- data/PlayQueue     the user's queue (VideoQueue: pure Kotlin), saved in SharedPreferences
 |- ui/*               MainActivity, SearchActivity, ChannelActivity, PlayerActivity, QueueActivity, SettingsActivity,
 |                     FeedView, SeekSlider, Ui (window size classes, shared widgets), ImageLoader (own: RGB_565, LruCache 1/8 heap, 4 workers, 20 MB disk cache)
 `- player/            PlaybackService (owns SimpleExoPlayer) + PlaybackController
                       MediaSourceBuilder  (port of SmartTube ExoMediaSourceFactory)
                       SourceOrder         (same decision order as SmartTube VideoLoaderController)
                       TrackPolicy         (pure Kotlin, tiered: H.264 within the caps, H.264 above, hardware VP9,
                                            software VP9 <= 480p, H.264 exceeding capabilities; never AV1;
                                            audio: no surround, non-DRC, itag 140>139>251>250)
                       DalanTrackSelector  (DefaultTrackSelector driven by TrackPolicy)
                       ErrorRecovery       (port of the key parts of ErrorFixerController, max 3 attempts)
third_party/           vendored, pinned upstream modules (see THIRD_PARTY.md)
 |- youtubeapi + mediaserviceinterfaces   MediaServiceCore: the stream *resolver*
 |- sharedutils, commons-io, j2v8         SharedModules (j2v8 runs YouTube's player JS: n-sig / PoToken)
 `- exoplayer/{core,dash,hls,sabr,ui}     SmartTube's ExoPlayer 2.10.6 fork: plays DASH, HLS and SABR
```

**Resolver:** `DalanApp.onCreate()` calls `GlobalPreferences.instance(app)`. That's the Context carrier
MediaServiceCore's `AppService`, `MediaServiceData`, `LocaleManager` and others read from. The locale
comes from the system configuration.

**Playback:** `formatInfo` → `SourceOrder` → `MediaSourceBuilder` → ExoPlayer. On a 403 or source error,
the controller calls `switchNextClient()`, fetches the format info again and resumes at the same position.
After 3 tries it shows an error with a Retry button.

## Build
Requirements: JDK 17+ (built with 21), the Android SDK with platform 37 and build-tools, and a
`local.properties` file containing `sdk.dir`.
```
./gradlew testDebugUnitTest assembleDebug assembleRelease
cp app/build/outputs/apk/release/app-release.apk Dalan-0.1.1.apk
```
- **Release APK:** R8-minified with obfuscation off and broad keep rules, because the resolver is driven
  by reflection. It's signed with the release key when `DALAN_RELEASE_*` is set (see Releasing), otherwise with the debug key.
- **Gradle memory:** R8 needs about 2 GB of heap and 1 GB of metaspace. If your global limit is lower,
  pass `./gradlew -Dorg.gradle.jvmargs="-Xmx2g -XX:MaxMetaspaceSize=1g" ...`.
- **Unit tests** (`app/src/test`, no network): URL parser, track policy, resume LRU, source order, error
  recovery, image scaling. `ScreensTest` (Robolectric) starts every screen with the real layouts at phone and tablet sizes
  in both themes; set `DALAN_SHOTS=<dir>` to save each one as a PNG.
- **Instrumented smoke test** (`app/src/androidTest`, `ResolverSmokeTest`): resolves a public video and
  asserts `containsMedia()`. Run it by hand on a device.

## Releasing
1. Bump `versionCode` **and** `versionName` in `app/build.gradle.kts`, commit and push to `main`. The registry and the
   updater compare `versionCode`.
2. Write release notes to a file and run `scripts/release.sh notes.md`. It runs the unit tests, builds the
   release APK, refuses to continue if it is debug-signed, and publishes it in two places:
   - **The app registry** (F-Droid repo), with `~/fdroid-repo/bin/publish`. This is what F-Droid clients and the in-app
     updater (0.2.0 and later) read. The first release pins the signing key. The listing text is `fdroid/com.aktivesolutions.dalan.yml`.
   - **GitHub**, as release `v<versionName>`. The updater in 0.1.3 and 0.1.4 only looks there, so keep this step until
     no device runs those builds.

Roll back with `~/fdroid-repo/bin/rollback <timestamp>`; devices that already updated need a fix with a higher
`versionCode`. `release.sh` lists the versions in the repo under `Builds:` in the registry's copy of the metadata: fdroidserver only
publishes release notes for versions listed there, and archives the others.
`app/src/test/resources/repo/` is a copy of the registry's public `entry.jar` and `index-v2.json`; recopy both if the
repo key changes (and update `RepoIndex.FINGERPRINT`).

The release key is `~/.android/dalan-release.jks` (alias `dalan`); its passwords are in
`~/.gradle/gradle.properties` as `DALAN_RELEASE_STORE_FILE`, `DALAN_RELEASE_STORE_PASSWORD`,
`DALAN_RELEASE_KEY_ALIAS` and `DALAN_RELEASE_KEY_PASSWORD`. **Back up both files somewhere safe:** if the key is
lost, nobody can update in place any more and everyone has to uninstall and reinstall. Without those properties
the release build falls back to the debug key with a warning, which `release.sh` rejects.

Users on the debug-signed 0.1.2 must uninstall once before installing 0.1.3 (Android refuses updates signed with
a different key), so in-app updating starts from 0.1.3 onwards.

## Install
Add this repo to an F-Droid client (F-Droid, Droid-ify, Neo Store) and install Dalan from it:
```
https://registry.aktivesolutions.com/repo?fingerprint=90A043263B2788E17BD12B9DAA12BDF2241912918A7B57DCBFCE7BA6EFF6132C
```
Or sideload the APK from [GitHub Releases](https://github.com/alkevintan/dalan/releases), for example:
```
adb install -r dalan-0.12.0.apk
```
Or copy it to the device (LocalSend, USB, a download) and open it with "Install unknown apps" allowed.

## Known limits
- **What signing in doesn't cover:** no writing or rating comments, and playlists can't be renamed, reordered or deleted.
  YouTube has no "Interested" signal that MediaServiceCore can send; Like is the closest. The refresh token is stored unencrypted in a file in the app's internal storage by
  MediaServiceCore (`allowBackup` is off).
- **The resolver depends on YouTube internals and *will* break when YouTube changes** (n-sig, PoToken,
  client versions, SABR). To refresh it:
  1. Clone newer MediaServiceCore, SharedModules and SmartTube.
  2. Copy the modules listed in `THIRD_PARTY.md` over `third_party/`.
  3. Re-apply every patch in that table (a 3-way merge against the old pinned commit does most of it), and compare
     SmartTube's `ExoMediaSourceFactory`, `ErrorFixerController` and `VideoLoaderController` with Dalan's `player/` ports.
  4. Update the commits in `THIRD_PARTY.md`, rebuild, and run the smoke test.

  SmartTube's player fork (`exoplayer/`) and MediaServiceCore are developed in lockstep, so update them
  together.
- **Cronet isn't shipped.** Networking uses only plain OkHttp / HttpURLConnection, which keeps the APK
  smaller and avoids depending on Play Services.
- **Not fully handled yet:** live streams, DVR and Shorts feeds are only lightly handled. Captions are
  side-loaded WebVTT; the list also has the automatic and translated ones that YouTube offers. Live chat is read only.
- **APK size:** about 12 MB, most of it the V8 engine (`libj2v8.so`).

## Licence
MIT; bundled components keep their own licences (see THIRD_PARTY.md).
