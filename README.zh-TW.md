<h1 align="center">Radikall</h1>

<p align="center">
  <img src=".github/assets/logo3.png" alt="Radikall logo" width="260" />
</p>

<p align="center">
  適用於 Windows、Android 和網頁（iPhone / Mac）的日本廣播客戶端，可在全球任何地區收聽全部 Radiko 電台，還能回聽過去 7 天的節目、看中文字幕、聽 Podcast。
</p>

<p align="center">
  <a href="https://baudstudio.com">baudstudio.com</a>
</p>

<p align="center">
  <a href="README.md">English</a> | <a href="README.zh-CN.md">简体中文</a> | <a href="README.zh-TW.md">繁體中文</a> | <a href="README.ja.md">日本語</a> | <a href="README.ko.md">한국어</a>
</p>

## 寫在前面

為了更加方便地暢聽「山下達郎の楽天カード サンデー・ソングブック」（山下達郎的樂天 Card Sunday Songbook）節目，我開發了這個軟體。夏天快到了，該聽《Big Wave》專輯了。

順帶抱怨一下，Claude 真小氣，額度轉瞬即逝。

### 2026.12.25 更新（1.0.3）

聖誕快樂。能回聽了以後，剩下的問題就是聽不懂。這一版幫直播和回聽都加上了中文字幕，節目聊了什麼、來了誰、放了哪首歌，也都按時間一條條排好了。順手把全部電台的節目表、今日話題、按類型找節目和 Podcast 也一起搬了進來。這下，達郎在 Sunday Songbook 裡到底說了些什麼，終於不再是秘密了。

### 2026.12.05 更新（1.0.2）

這一版終於能回聽了。週日下午錯過的 Sunday Songbook，一週之內都還追得上，還能直接跳到想聽的那首歌。順手加了搜尋、收藏和開播提醒；第一次開啟新版時會有一段小導覽，告訴你新東西都在哪。

### 2026.11.15 更新（1.0.1）

雖然只是從 1.0.0 到 1.0.1，但這真的是一次非常大的更新，我們把從 UI 到底層網路 bug 幾乎都粉刷了一遍，喔不，應該說是打掉重新裝修了一番。入冬了，大家想好怎麼過聖誕和新年了嗎？

## 截圖

<table>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/home.webp" width="260" alt="首頁" /><br /><sub>首頁：特集的唱片架，和正在播出的節目</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/table.webp" width="260" alt="節目表" /><br /><sub>節目表：全部電台一張表</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/genre.webp" width="260" alt="按類型找節目" /><br /><sub>按類型找節目：像轉收音機一樣</sub></td>
  </tr>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/player.webp" width="260" alt="播放頁" /><br /><sub>播放頁：藍色是直播</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/replay.webp" width="260" alt="回聽" /><br /><sub>回聽：紅色，下面是字幕</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/log.webp" width="260" alt="節目時間軸" /><br /><sub>時間軸：從任意一段、任意一首歌開始</sub></td>
  </tr>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/topic.webp" width="260" alt="今日話題" /><br /><sub>今日話題：聊同一件事的節目連著聽</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/podcasts.webp" width="260" alt="Podcast" /><br /><sub>Podcast：榜單和分類</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/library.webp" width="260" alt="我的" /><br /><sub>我的：稍後聽、收藏的歌和人</sub></td>
  </tr>
</table>

<p align="center">
  <img src=".github/assets/screenshots/zh-CN/desktop-player.webp" width="880" alt="寬螢幕播放頁" /><br />
  <sub>寬螢幕播放頁：節目、字幕和時間軸</sub>
</p>

<p align="center">
  <img src=".github/assets/screenshots/zh-CN/desktop-dark.webp" width="880" alt="寬螢幕首頁（深色）" /><br />
  <sub>寬螢幕首頁（深色模式）</sub>
</p>

截圖來自簡體中文介面的網頁版；Windows 和 Android 版的介面基本一致。

## 概覽

Radikall 是一款跨平台廣播客戶端，涵蓋 Radiko 官方提供的 47 個都道府縣的所有日本電台，且沒有位置鎖和 IP 鎖，可在世界上任何有網路的地方暢聽。

除了直播，過去 7 天播過的節目都能回聽（radiko 的タイムフリー），可以從任意時刻、任意一首歌開始。聽不懂日語也沒關係：回聽有日文字幕，填上自己的 key，直播和回聽都有中文字幕；每檔節目聊了什麼、來了誰、放了哪首歌，都按時間排好。radiko 的 Podcast 也能聽。

Windows 和 Android 有原生 App，iPhone、iPad 和 Mac 用網頁版，加入主畫面或桌面後和 App 一樣使用。

本專案的實現得益於 [jackyzy823/rajiko](https://github.com/jackyzy823/rajiko) 提供的思路、逆向工程路徑和靈感。沒有那個倉庫，這條原生應用路線將難以走通。

## 功能特性

### 收聽

- 全國電台總表：47 個都道府縣的電台都在，點一下就能聽，不用切換地區
- 直播和回聽：過去 7 天的節目都能回聽。在播放頁按住進度條往回拖，放手就從那一刻開始播；拖回最右邊就回到直播。藍色是直播，紅色是回聽
- 倒退 15 秒、快轉 30 秒；回聽時，鎖定畫面和通知欄的播放控制也能拖動進度
- 時間軸：節目聊了哪幾段、來了誰、放了哪首歌，按時間排在一起，點 ▶ 就從那裡開始聽
- 節目表：一個地區的全部電台排在一張表裡，時間往右走。往前的能回聽，往後的能設提醒；單一電台一整週的節目表在播放頁裡
- 歌曲卡片：收藏這首歌，或者直接跳到 Apple Music、Spotify、YouTube Music、網易雲音樂和 QQ 音樂
- 收聽地區地圖：用真實輪廓的日本地圖標出電台能在哪些都道府縣收聽

### 字幕與翻譯（Beta）

- 回聽的日文字幕：來自 radiko 的官方逐字稿，不用填 key
- 中文字幕：在「設定 › 字幕與翻譯」裡填上自己的硅基流動 key，直播和回聽都能看，可以只看日文、只看中文，或者兩種都看。字幕只譯成簡體中文
- 放歌的時候，字幕會換成跟著音樂走的動畫
- 時間軸的摘要、節目簡介和人物介紹能譯成介面語言，可以點一下翻一段，也可以設成自動翻譯
- key 只存在你的裝置上，不經過 Radikall 的伺服器。要轉寫的聲音和要翻譯的文字，由你的裝置直接傳給硅基流動；費用由你的帳戶支付，回聽約 ¥0.3（人民幣）/ 小時，直播約 ¥1.3 / 小時

### 找節目

- 特集：首頁的唱片架是 radiko 正在推的特集和 Podcast，它換了，這裡就跟著換
- 今日話題：把聊同一件事的節目湊在一起，可以一段一段連著聽
- 飆升榜和大家在回聽：所在地區最近聽得多的節目
- 按類型找節目：像轉收音機一樣，按節目類型或主持人找最近 7 天能回聽的節目
- 搜尋節目、Podcast、主持人和電台：輸入簡體、繁體、羅馬字、韓文或英文，都會換成日文寫法再找
- 節目主頁和人物頁：一個節目的簡介、每一期、下次播出時間和相關 Podcast；一個人最近上了哪些節目

### Podcast

- radiko 的 Podcast 都能聽，有榜單和分類，也能從對應的廣播節目直接點過去
- 章節、倍速和官方逐字稿，播完接著放下一集

### 我的

- 收藏電台、節目、Podcast、歌和人，可以編輯，刪錯了能復原
- 稍後聽：整檔節目、其中一段或一集 Podcast 都能先放著，聽完自動放下一個
- 開播提醒：開播時、提前 5 分鐘或 15 分鐘提醒，也可以每週提醒
- 收聽記錄，回聽到一半的節目可以繼續聽
- 分享這一刻：傳連結，或者一張帶 QR Code 的卡片，朋友開啟就從那一刻開始聽

### 其他

- 新版導覽：第一次開啟時介紹基本用法，用到時再提示一次；在「設定 › 關於」裡可以再看一遍
- 設定：啟動地區、啟動時自動播放、睡眠計時器、鬧鐘、僅 Wi-Fi 播放和行動數據確認、淺色 / 深色主題、桌面關閉按鈕行為、駕駛模式
- Windows 系統匣和工作列按鈕的播放控制
- 有新版本時 App 內會提示下載
- 介面語言：简体中文、繁體中文、English、日本語、한국어

## 使用前須知

如果你只是想使用 App 而非從原始碼建置，請先閱讀本節。

### Windows

1. 從 GitHub Releases 頁面下載最新的 Windows 安裝程式（`Radikall-Setup-<版本號>.exe`）。
2. 先安裝 **VLC 媒體播放器**。
3. 安裝 VLC 後再啟動 Radikall，因為桌面端播放依賴透過 `vlcj` 呼叫的 `libVLC`。

推薦環境：

- Windows 10 或 Windows 11
- 64 位元系統
- 穩定的網路連線

### Android

1. 從 GitHub Releases 頁面下載最新的 Android APK。
2. 若 Android 提示，需要允許安裝來自未知來源的應用程式。
3. 已經裝了舊版本的話，直接覆蓋安裝即可，設定會保留。

推薦環境：

- Android 7.0 或更高版本
- 穩定的 Wi-Fi 或行動網路

### iOS

1. 用 Safari 開啟 [https://radikall-web.baudmusic.workers.dev](https://radikall-web.baudmusic.workers.dev)。
2. 點「分享 › 加入主畫面」，之後從主畫面開啟即可使用。

### macOS

1. 用 Safari 開啟 [https://radikall-web.baudmusic.workers.dev](https://radikall-web.baudmusic.workers.dev)。
2. 儲存到桌面或 Dock 後即可使用。

### 從原始碼建置

如果你想自行建置專案，請先安裝以下工具：

- Git
- 完整的 JDK 24 安裝
- Node.js LTS 與 npm
- 附有 Android SDK 35 的 Android Studio
- Platform Tools / `adb`
- Windows 上用於桌面播放測試的 VLC 媒體播放器

然後執行：

```powershell
.\gradlew.bat :desktopApp:run
.\gradlew.bat :androidApp:installDebug
```

手機上看動畫順不順，要裝 `installPreview` 打的包（和正式版一樣經過最佳化）；`installDebug` 的包會明顯卡一些。

網頁版本地開發：先把倉庫根目錄的 `.dev.vars.example` 複製成 `.dev.vars`，填一串夠長的隨機字元，然後開兩個終端機：

```powershell
# 終端機 1：Cloudflare Worker（介面和音訊代理）
cd webApp
npm install
npm run dev:cloudflare

# 終端機 2：前端
cd webApp
npm run dev
```

然後開啟 `http://localhost:5173`。

### Web App 原始碼部署

```bash
cd webApp
npm install
npm run build:cloudflare
npx wrangler login
npx wrangler secret put RADIKALL_SESSION_SECRET
npm run deploy:cloudflare
```

## 發布建置

### Windows

```powershell
# Step 1: Build the distributable
.\gradlew.bat :desktopApp:createReleaseDistributable

# Step 2: Package the installer
& "C:\Program Files (x86)\Inno Setup 6\ISCC.exe" tools\installer\radikall-setup.iss
```

輸出：

- `desktopApp/build/compose/binaries/main-release/Radikall-Setup-<版本號>.exe`

### Android

1. 把 `keystore.properties.example` 複製成 `keystore.properties`，填上金鑰庫路徑、密碼和別名。這個檔案在 `.gitignore` 裡，不會進倉庫。
2. 執行：

```powershell
.\gradlew.bat :androidApp:assembleRelease
```

輸出：

- `androidApp/build/outputs/apk/release/androidApp-release.apk`，同時帶 v1、v2、v3 簽章

注意：

- 沒有 `keystore.properties` 時也能建置，但產出的是未簽署的 `*-unsigned.apk`。
- 不要用 Android Studio 的「Generate Signed APK」精靈建置正式版：它只簽 v2，有些手機的安裝程式會裝不上。
- 要覆蓋安裝舊版本，必須用和舊版本同一把金鑰簽署。
- 命令列建置會清掉精靈輸出的 `androidApp/release/` 資料夾，裡面有要留的 APK 請先移走。
- 本專案目前建置**一個通用 Android APK**，未啟用 ABI 拆分或解析度拆分。

## 技術路線

Radikall 採用 Kotlin Multiplatform 架構，另有一個網頁版：

- `shared/`：共用業務邏輯、Compose UI、主題系統、在地化、設定、電台資料、播放狀態、節目表、回聽、字幕引擎、Podcast、搜尋和收藏
- `androidApp/`：Android 宿主應用、`Media3 ExoPlayer`、系統媒體控制、開播提醒和鬧鐘、返回導航和 APK 打包
- `desktopApp/`：Compose Desktop 外殼、自訂標題列、系統匣整合、Windows 打包和桌面視窗行為
- `webApp/`：React + TypeScript 網頁版（PWA），以及 `webApp/worker/` 裡的 Cloudflare Worker：負責 radiko 認證和工作階段。音訊由瀏覽器直接向 radiko 取，取不到時才經它轉發
- `webProxy/`：可選的 Ktor 本地代理，重用 `shared/` 的邏輯，和 Worker 提供同一套介面
- `iosApp/`：iOS 原生外殼（尚未發布，iPhone 請用網頁版）

倉庫使用的核心技術：

- Kotlin 2.1.0
- Compose Multiplatform 1.7.3
- Material 3
- Ktor 3
- kotlinx.serialization
- kotlinx.datetime
- Coil 3
- Android `Media3 ExoPlayer` + `MediaSession`
- 桌面端 `vlcj` + 本地 HLS 代理用於播放
- 字幕：硅基流動的 `Qwen3-ASR` 轉寫、`DeepSeek` 翻譯（使用者自己的 key），本機的 `YAMNet` 分辨說話和音樂
- React 18 + TypeScript + Vite，`hls.js`（Apple 裝置用系統內建的 HLS），`vite-plugin-pwa`
- Cloudflare Workers（`wrangler`）
- JVM Preferences / Android 持久化設定
- 本地應用側多語言系統，支援簡體中文、繁體中文、英語、日語和韓語

## 設計語言

這套配色是刻意為之，而非偶然。介面是胡粉色的紙，紙上只有墨、朱、藍：

- `#1C1C1C` 是**墨 / sumi**：寫字、畫線
- `#D0104C` 是**韓紅花 / karakurenai**：現在、選中，也是回聽
- `#005CAF` 是**瑠璃 / RURI**：直播、開著
- `#FFFFFB` 是**胡粉 / gofun**：底下的紙

**墨 / sumi** 是文字和線條的顏色。《日本書紀》裡記著，推古天皇十八年（610 年），高句麗的僧人曇徵渡海來到日本，他懂得製作顏料，也懂得造紙和製墨。此後寺院用墨抄寫佛經，直到今天，奈良仍是日本固形墨最主要的產地。墊在墨下面的**胡粉**，名字裡也藏著一段路程：「胡」指的是西域，最早的胡粉是從大陸傳來的鉛白，後來才換成用貝殼磨成的白，畫在日本畫和人偶上。

**韓紅花 / karakurenai** 承載著歷史性的鮮紅色感，與染料、織物、禮儀和東亞傳統色名相連。在平安時代，要染出這種極度飽和的深紅色，需要消耗極其龐大的紅花（Safflower）花瓣，成本極其高昂。因此，它成為了頂級貴族財富與權力的象徵，曾一度被日本朝廷列為平民絕對禁止使用的「禁色」。《百人一首》中在原業平的絕命名句「神代未聞今日見，龍田川水染唐紅」（千早振る神代もきかず龍田川 からくれなゐに水くくるとは），正是借用「韓紅花」的奢華與濃烈，來形容滿河紅葉鋪滿水面的極致視覺衝擊。

**瑠璃 / RURI** 瑠璃在佛教中被列為「七寶」之一。藥師如來（醫治疾病、消災延壽的佛）所在的東方淨土就叫做「東方淨瑠璃世界」。因此，這種顏色在日本歷史上始終與神聖、清淨、無垢以及神秘的宗教力量綁定。這種色彩曾經由中國、日本、韓國之間的文化通道傳播。古代日本無法出產這種顏色的原料，皆需透過絲綢之路歷經艱險傳入。奈良正倉院至今仍完好保存著聖武天皇時期的「瑠璃杯」，在當時，這不僅是一種顏色，更是代表著對遙遠西域和極樂淨土的想像。

這三種顏色都代表著「日本與世界的交流」，我在 App 中使用這三種顏色，目的就是傳達一件簡單的事：廣播跨越海洋，比人更容易。

用起來有幾條規矩：

- **顏色就是狀態。** 藍色是直播，紅色是回聽，墨色是 Podcast，不看字也知道自己在聽什麼。紅色用得很省，主要留給「現在」和「選中」
- **深色模式把紙換成墨。** 直播換成**瑠璃紺**（`#0B346E`），回聽換成**蘇芳**（`#8E354A`），進度和懸停的細線用**勿忘草**（`#7DB9DE`）。以前的主色之一**紺青**（`#113285`）退到了播放條的影子裡
- **不鋪灰底。** 內容靠細線和留白分開，灰只留給次要的文字
- **一個功能，一件看得見的東西。** 特集是一架唱片，平時只露出側脊，抽出來才看到封面；按類型找節目是一台老收音機的刻度盤，一根紅針劃過去；節目表是一張往右走的時間紙
- **放歌時讓方塊動起來。** 從低音到高音分五檔，方塊的形狀來自 Radikall 的五方塊標誌。只有這裡用了另外兩組更柔和的顏色：直播從 `#4072AF` 到 `#F8F6F8`，回聽從 `#FE9495` 到 `#FFF4E5`
- **按下立刻有反應。** 載入的內容淡入，出現和消失都有過程，不會突然跳出來

## 專案結構

```text
radiko-app/
|-- androidApp/        Android 應用
|-- desktopApp/        Windows 桌面應用
|-- shared/            共用的邏輯和 Compose 介面
|-- webApp/            網頁版（PWA）和 Cloudflare Worker
|-- webProxy/          可選的 Ktor 本地代理
|-- iosApp/            iOS 原生外殼（尚未發布）
|-- subtitle-lab/      字幕效果的測試腳本（不屬於 App）
|-- tools/             安裝程式腳本，地圖、搜尋詞庫等資料產生腳本
|-- docs/              發布說明和技術文件
|-- .github/assets/    Logo 和截圖
`-- README.md
```

## 致謝

特別感謝：

- [jackyzy823/rajiko](https://github.com/jackyzy823/rajiko)
- [Natural Earth](https://www.naturalearthdata.com/)：收聽地區地圖的資料來源（公有領域）
- [Nippon Colors](https://nipponcolors.com/)：日本傳統色的色值
- [YAMNet](https://github.com/tensorflow/models/tree/master/research/audioset/yamnet)：分辨說話和音樂的模型
- [Noto Sans CJK](https://github.com/notofonts/noto-cjk)：介面字型（OFL）
- [OpenCC](https://github.com/BYVoid/OpenCC)：搜尋時的簡繁、日文漢字轉換表
- Codex
- Claude Code

## 關注

如果你喜歡這個專案，歡迎關注我的作品和社交平台：

- [baudstudio.com](https://baudstudio.com)

## 免責聲明

Radikall 是一款非官方第三方客戶端應用程式，與 Radiko Co., Ltd. 及其廣播合作夥伴沒有任何隸屬、認可或關聯關係。

Radiko® 是 Radiko Co., Ltd. 的注冊商標。透過本應用程式存取的所有廣播內容、電台標誌、節目資料及音訊串流均歸 Radiko Co., Ltd. 及各廣播權利人所有。本應用程式不託管、快取、儲存或再散布任何上述內容。

本專案僅供個人使用及技術學習研究目的。不得將本軟體用於任何商業目的。

本軟體透過公開可觀察的網路介面獲取資料。使用者須自行確認其使用行為符合所在地區適用的法律法規及服務條款。

使用本軟體即表示您已閱讀並理解本聲明，並同意自行承擔相關風險。開發者不對因使用或濫用本軟體而產生的任何法律、技術或其他後果承擔任何責任。
