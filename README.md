<h1 align="center">Radikall</h1>

<p align="center">
  <img src=".github/assets/logo3.png" alt="Radikall logo" width="260" />
</p>

<p align="center">
  A Japanese radio client for Windows, Android and the web (iPhone / Mac). Listen to every Radiko station from anywhere in the world, replay anything from the past 7 days, follow along with subtitles, and play podcasts.
</p>

<p align="center">
  <a href="https://baudstudio.com">baudstudio.com</a>
</p>

<p align="center">
  <a href="README.md">English</a> | <a href="README.zh-CN.md">简体中文</a> | <a href="README.zh-TW.md">繁體中文</a> | <a href="README.ja.md">日本語</a> | <a href="README.ko.md">한국어</a>
</p>

## A Note Before You Start

I built this app primarily so I could listen to Tatsuro Yamashita's Rakuten Card Sunday Songbook (山下達郎の楽天カード サンデー・ソングブック) more conveniently. Summer is almost here — time to revisit the Big Wave album.

Also: Claude, you really are stingy with those usage limits.

### 2026.12.25 Update (1.0.3)

Merry Christmas. Once replay worked, the problem left was understanding what was being said. This version puts Chinese subtitles on both live radio and replays, and lays out what each program talked about, who was on and which songs were played, minute by minute. A timetable of all stations, today's topics, a genre dial and podcasts moved in along the way. So what Tatsuro actually says on Sunday Songbook is finally no longer a secret.

### 2026.12.05 Update (1.0.2)

Replay is finally here. Missed Sunday Songbook on Sunday afternoon? You have a whole week to catch up, and you can jump straight to the song you want. Search, saves and start-of-broadcast reminders came along too, and the first time you open the new version, a short tour shows you where everything is.

### 2026.11.15 Update (1.0.1)

It's only 1.0.0 to 1.0.1 on paper, but this is a genuinely huge update. From the UI all the way down to low-level networking bugs, we gave almost everything a fresh coat of paint. No, scratch that: we tore it down to the studs and rebuilt it. Winter is here. Have you figured out how you're spending Christmas and New Year's yet?

## Screenshots

<table>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/en/home.webp" width="260" alt="Home" /><br /><sub>Home: a record shelf of features, and what's on now</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/table.webp" width="260" alt="Timetable" /><br /><sub>Timetable: every station on one page</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/genre.webp" width="260" alt="Find by genre" /><br /><sub>Find by genre, like turning a radio dial</sub></td>
  </tr>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/en/player.webp" width="260" alt="Player" /><br /><sub>Player: blue means live</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/replay.webp" width="260" alt="Replay" /><br /><sub>Replay: red, with subtitles below</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/log.webp" width="260" alt="Timeline" /><br /><sub>Timeline: start from any part or any song</sub></td>
  </tr>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/en/topic.webp" width="260" alt="Today's topics" /><br /><sub>Today's topics: play programs on the same subject in a row</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/podcasts.webp" width="260" alt="Podcasts" /><br /><sub>Podcasts: charts and categories</sub></td>
    <td align="center"><img src=".github/assets/screenshots/en/library.webp" width="260" alt="Library" /><br /><sub>Library: listen later, saved songs and people</sub></td>
  </tr>
</table>

<p align="center">
  <img src=".github/assets/screenshots/en/desktop-player.webp" width="880" alt="Player on a wide screen" /><br />
  <sub>Player on a wide screen: the program, subtitles and the timeline</sub>
</p>

<p align="center">
  <img src=".github/assets/screenshots/en/desktop-dark.webp" width="880" alt="Home on a wide screen, dark mode" /><br />
  <sub>Home on a wide screen (dark mode)</sub>
</p>

Screenshots are from the web app; the Windows and Android apps look almost the same.

## Overview

Radikall is a cross-platform radio client covering all Japanese stations across Radiko's official 47 prefectures, with no region lock or IP lock. Listen from anywhere in the world with a network connection.

Besides live radio, anything aired in the past 7 days can be replayed (radiko's タイムフリー / time-free), starting from any moment or any song. You don't need to follow every word: replays come with Japanese subtitles, and with your own key both live radio and replays get Chinese ones. What each program talked about, who was on and which songs were played is laid out in order. radiko's podcasts are in here too.

Windows and Android have native apps; on iPhone, iPad and Mac, use the web app and add it to the Home Screen or Dock to use it like an app.

This project was made possible in part by the ideas, reverse-engineering path, and inspiration from [jackyzy823/rajiko](https://github.com/jackyzy823/rajiko). Without that repository, this native app route would have been much harder to reach.

## Features

### Listening

- Every station nationwide: all 47 prefectures in one list, one tap to play, no area switching
- Live and replay: anything from the past 7 days can be replayed. On the player, hold the progress bar and drag back; let go to listen from that moment, or drag all the way right to return to live. Blue is live, red is replay
- Back 15 s and forward 30 s; during replay, the lock screen and notification controls can seek too
- Timeline: what was talked about, who was on and which songs were played, in order, each with a ▶ that starts from there
- Timetable: every station of an area on one page, with time running to the right. Go back to replay, go ahead to set a reminder; a single station's whole week is on the player
- Song cards: save a song, or go straight to it on Apple Music, Spotify, YouTube Music, NetEase Cloud Music or QQ Music
- Coverage map: a real outline map of Japan showing the prefectures where the station can be heard

### Subtitles and translation (Beta)

- Japanese subtitles in replay, from radiko's official transcripts; no key needed
- Chinese subtitles: enter your own SiliconFlow key in Settings › Subtitles & translation to get them for live and replay. Show Japanese, Chinese or both. Subtitles are translated into Simplified Chinese only
- While a song plays, the subtitles give way to an animation that follows the music
- Timeline summaries, program descriptions and people's profiles can be translated into your UI language, one at a time or automatically
- The key stays on your device and never goes through Radikall's servers. Your device sends the audio to transcribe and the text to translate straight to SiliconFlow, and your account is billed: about ¥0.3 (CNY) per hour of replay and ¥1.3 per hour of live radio

### Finding programs

- Features: the record shelf on Home holds the features and podcasts radiko is promoting, and changes when radiko changes them
- Today's topics: programs that talked about the same thing, played part by part in a row
- Trending and popular replays: what people in your area have been listening to
- By genre: turn a radio dial to find programs you can replay from the past 7 days, by genre or by kind of host
- Search programs, podcasts, hosts and stations: type Chinese, romaji, Korean or English and it is turned into Japanese before searching
- Program and person pages: a program's description, episodes, next airing and podcasts; the shows a person was on lately

### Podcasts

- radiko's podcasts, with charts and categories, linked to the radio programs they belong to
- Chapters, playback speed and official transcripts; the next episode follows when one ends

### Library

- Saved stations, programs, podcasts, songs and people, with an edit mode and undo
- Listen later: put aside a whole program, one part of it or a podcast episode; the next one starts when the last one ends
- Start-of-broadcast reminders: at the start, or 5 or 15 minutes before, once or weekly
- Listening history, and "continue listening" for replays you didn't finish
- Share this moment: send a link or a card with a QR code, and your friend starts listening from that moment

### More

- Short tour: the first launch explains the basics, and a tip appears the first time you need one. See it again in Settings › About
- Settings: startup area, autoplay on launch, sleep timer, alarm, Wi-Fi-only playback and mobile-data confirmation, light / dark theme, desktop close-button behavior, and driving mode
- Playback controls in the Windows tray and taskbar
- In-app notice when a new version is available
- Five UI languages: 简体中文, 繁體中文, English, 日本語 and 한국어

## Before You Use It

If you just want to use the app instead of building it from source, read this section first.

### Windows

1. Download the latest Windows installer (`Radikall-Setup-<version>.exe`) from the GitHub Releases page.
2. Install **VLC media player** first.
3. Launch Radikall after VLC is installed, because desktop playback depends on `libVLC` through `vlcj`.

Recommended environment:

- Windows 10 or Windows 11
- 64-bit system
- Stable internet connection

### Android

1. Download the latest Android APK from the GitHub Releases page.
2. On the phone, allow installation from unknown sources if Android asks.
3. If an older version is installed, just install over it; your settings are kept.

Recommended environment:

- Android 7.0 or newer
- Stable Wi-Fi or mobile network

### iOS

1. Open [https://radikall-web.baudmusic.workers.dev](https://radikall-web.baudmusic.workers.dev) in Safari.
2. Tap Share › Add to Home Screen, then launch it from the Home Screen.

### macOS

1. Open [https://radikall-web.baudmusic.workers.dev](https://radikall-web.baudmusic.workers.dev) in Safari.
2. Save it to the desktop or the Dock, then launch it from there.

### Build From Source

If you want to build the project yourself, install these first:

- Git
- A full JDK 24 installation
- Node.js LTS and npm
- Android Studio with Android SDK 35
- Platform Tools / `adb`
- VLC media player on Windows for desktop playback testing

Then run:

```powershell
.\gradlew.bat :desktopApp:run
.\gradlew.bat :androidApp:installDebug
```

To judge how smooth the animations are on a phone, use `installPreview`, which is optimized like a release build; `installDebug` stutters noticeably.

To work on the web app locally, copy `.dev.vars.example` in the repository root to `.dev.vars` and fill in a long random string, then use two terminals:

```powershell
# Terminal 1: the Cloudflare Worker (API and audio proxy)
cd webApp
npm install
npm run dev:cloudflare

# Terminal 2: the front end
cd webApp
npm run dev
```

Then open `http://localhost:5173`.

### Web App Source Deployment

```bash
cd webApp
npm install
npm run build:cloudflare
npx wrangler login
npx wrangler secret put RADIKALL_SESSION_SECRET
npm run deploy:cloudflare
```

## Release Build

### Windows

```powershell
# Step 1: Build the distributable
.\gradlew.bat :desktopApp:createReleaseDistributable

# Step 2: Package the installer
& "C:\Program Files (x86)\Inno Setup 6\ISCC.exe" tools\installer\radikall-setup.iss
```

Output:

- `desktopApp/build/compose/binaries/main-release/Radikall-Setup-<version>.exe`

### Android

1. Copy `keystore.properties.example` to `keystore.properties` and fill in the keystore path, passwords and alias. The file is in `.gitignore` and never gets committed.
2. Run:

```powershell
.\gradlew.bat :androidApp:assembleRelease
```

Output:

- `androidApp/build/outputs/apk/release/androidApp-release.apk`, signed with v1, v2 and v3 signatures

Notes:

- Without `keystore.properties` the build still works, but produces an unsigned `*-unsigned.apk`.
- Don't use Android Studio's "Generate Signed APK" wizard for releases: it signs v2 only, and some phones' installers then refuse the APK.
- To install over an older version, the APK must be signed with the same key as that version.
- A command-line release build clears the wizard's `androidApp/release/` folder, so move out any APK you want to keep first.
- This project builds **one universal Android APK**; ABI and density splits are not enabled.

## Technical Route

Radikall is built with a Kotlin Multiplatform architecture, plus a web app:

- `shared/`: shared business logic, Compose UI, theme system, localization, settings, station data, playback state, schedules, replay, the subtitle engine, podcasts, search and the library
- `androidApp/`: Android host app, `Media3 ExoPlayer`, system media controls, reminders and alarms, back navigation, and APK packaging
- `desktopApp/`: Compose Desktop shell, custom title bar, tray integration, Windows packaging, and desktop window behavior
- `webApp/`: the React + TypeScript web app (PWA), and in `webApp/worker/` the Cloudflare Worker that handles radiko auth and sessions. The browser fetches audio straight from radiko; the Worker relays it only when that fails
- `webProxy/`: an optional local Ktor proxy that reuses `shared/` and serves the same API as the Worker
- `iosApp/`: a native iOS shell (not released; use the web app on iPhone)

Core technologies used in the repository:

- Kotlin 2.1.0
- Compose Multiplatform 1.7.3
- Material 3
- Ktor 3
- kotlinx.serialization
- kotlinx.datetime
- Coil 3
- Android `Media3 ExoPlayer` + `MediaSession`
- Desktop `vlcj` + local HLS proxy for playback
- Subtitles: SiliconFlow's `Qwen3-ASR` for transcription and `DeepSeek` for translation (the user's own key), with `YAMNet` on the device to tell speech from music
- React 18 + TypeScript + Vite, `hls.js` (Apple devices use the system's own HLS), `vite-plugin-pwa`
- Cloudflare Workers (`wrangler`)
- JVM Preferences / Android persistent settings
- Local app-side multilingual system for Simplified Chinese, Traditional Chinese, English, Japanese, and Korean

## Design Language

The palette is deliberate, not accidental. The interface is a sheet of gofun-white paper with only ink, red and blue on it:

- `#1C1C1C` is **墨 / sumi**: writing and lines
- `#D0104C` is **韓紅花 / karakurenai**: now, selected, and replay
- `#005CAF` is **瑠璃 / RURI**: live, and switched on
- `#FFFFFB` is **胡粉 / gofun**: the paper underneath

**墨 / sumi** is the color of text and lines. The Nihon Shoki records that in the 18th year of Empress Suiko (610), the monk Damjing (曇徴) crossed the sea from Goguryeo to Japan, bringing the knowledge of making pigments, paper and ink. Temples went on to copy their sutras in it, and to this day Nara makes most of Japan's ink sticks. The **gofun** beneath the ink has a journey in its name as well: 胡 refers to the lands to the west. The first gofun was lead white brought over from the continent; only later was it replaced by a white ground from seashells, used in Japanese painting and on dolls.

**韓紅花 / karakurenai** carries the feeling of a vivid historical red bound to dye, fabric, ceremony, and inherited East Asian color naming traditions. During the Heian period, achieving this intensely saturated deep crimson required an enormous quantity of safflower (紅花) petals, making its cost extraordinary. It became a symbol of wealth and power among the highest nobility, and was once declared a "forbidden color" (禁色) by the Japanese imperial court — absolutely prohibited for commoners. In the Hyakunin Isshu, Ariwara no Narihira's iconic verse *"Chihayaburu / kamiyo mo kikazu / Tatsuta-gawa / karakurenai ni / mizu kukuru to wa"* borrows the luxuriance and intensity of karakurenai to describe the overwhelming sight of autumn leaves carpeting the surface of the Tatsuta River.

**瑠璃 / RURI** is counted among Buddhism's Seven Treasures (七宝). The Eastern Pure Land of Yakushi Nyorai — the Buddha of healing and longevity — is called the *Eastern Pure Lapis Lazuli World* (東方淨瑠璃世界). This color has therefore been bound throughout Japanese history to sanctity, purity, and mysterious religious power. Its raw materials could not be produced in ancient Japan; everything had to travel the arduous Silk Road to reach the islands. The Shōsōin treasury in Nara still preserves a lapis lazuli cup (瑠璃杯) from the era of Emperor Shōmu — in that time, it was not merely a color, but an embodiment of imagination toward the distant Western Regions and the Pure Land.

All three colors represent Japan's exchange with the wider world. I chose them for this app to say one simple thing: radio crosses the ocean more easily than people do.

A few rules for using them:

- **Color is state.** Blue is live, red is replay, ink is a podcast, so you know what you're listening to without reading a word. Red is used sparingly, mostly for "now" and "selected"
- **Dark mode swaps the paper for ink.** Live becomes **瑠璃紺 / rurikon** (`#0B346E`) and replay **蘇芳 / suou** (`#8E354A`), while progress and hover lines use **勿忘草 / wasurenagusa** (`#7DB9DE`). **紺青 / konjyo** (`#113285`), once one of the three main colors, has retired to the shadow of the player bar
- **No gray fills.** Thin lines and white space separate things; gray is only for secondary text
- **One feature, one thing you can picture.** Features are a shelf of records: only the spines show until you pull one out. Finding by genre is the dial of an old radio with a single red needle. The timetable is a sheet of time that runs to the right
- **Blocks move while a song plays.** Five steps from low to high, in the shapes of Radikall's five-block logo. Only here are two softer sets of colors used: `#4072AF` to `#F8F6F8` for live, `#FE9495` to `#FFF4E5` for replay
- **Every press answers at once.** Loaded content fades in, and things appear and leave with a movement instead of a jump

## Project Structure

```text
radiko-app/
|-- androidApp/        Android app
|-- desktopApp/        Windows desktop app
|-- shared/            shared logic and Compose UI
|-- webApp/            web app (PWA) and Cloudflare Worker
|-- webProxy/          optional local Ktor proxy
|-- iosApp/            native iOS shell (not released)
|-- subtitle-lab/      scripts for testing subtitle quality (not part of the app)
|-- tools/             installer script and data generators (map, search lexicon, ...)
|-- docs/              release notes and technical notes
|-- .github/assets/    logo and screenshots
`-- README.md
```

## Acknowledgements

Special thanks to:

- [jackyzy823/rajiko](https://github.com/jackyzy823/rajiko)
- [Natural Earth](https://www.naturalearthdata.com/): data for the coverage map (public domain)
- [Nippon Colors](https://nipponcolors.com/): values of the traditional Japanese colors
- [YAMNet](https://github.com/tensorflow/models/tree/master/research/audioset/yamnet): the model that tells speech from music
- [Noto Sans CJK](https://github.com/notofonts/noto-cjk): the UI typeface (OFL)
- [OpenCC](https://github.com/BYVoid/OpenCC): conversion tables for Chinese and Japanese kanji in search
- Codex
- Claude Code

## Follow

If you like this project, please follow my work and social platforms:

- [baudstudio.com](https://baudstudio.com)

## Disclaimer

Radikall is an unofficial third-party client and is not affiliated with, endorsed by, or connected to Radiko Co., Ltd. or its broadcasting partners in any way.

Radiko® is a registered trademark of Radiko Co., Ltd. All radio content, station logos, program data, and audio streams accessed through this application are the property of Radiko Co., Ltd. and their respective broadcasters. This application does not host, store, or redistribute any such content.

This project is intended solely for personal use and educational / technical research purposes. Commercial use of this software is not permitted.

This software accesses data through publicly observable network interfaces. Users are solely responsible for ensuring their usage complies with the laws, regulations, and terms of service applicable in their jurisdiction.

By using this software, you acknowledge that you do so at your own risk and that the developer(s) of this project assume no liability for any legal, technical, or other consequences arising from its use.
