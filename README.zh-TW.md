<h1 align="center">Radikall</h1>

<p align="center">
  <img src=".github/assets/logo3.png" alt="Radikall logo" width="260" />
</p>

<p align="center">
  適用於 Windows、Android 和網頁（iPhone / Mac）的日本廣播客戶端，可在全球任何地區收聽全部 Radiko 電台，還能回聽過去 7 天的節目。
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

### 2026.12.05 更新（1.0.2）

這一版終於能回聽了。週日下午錯過的 Sunday Songbook，一週之內都還追得上，還能直接跳到想聽的那首歌。順手加了搜尋、收藏和開播提醒；第一次開啟新版時會有一段小導覽，告訴你新東西都在哪。

### 2026.11.15 更新（1.0.1）

雖然只是從 1.0.0 到 1.0.1，但這真的是一次非常大的更新，我們把從 UI 到底層網路 bug 幾乎都粉刷了一遍，喔不，應該說是打掉重新裝修了一番。入冬了，大家想好怎麼過聖誕和新年了嗎？

## 截圖

<table>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/home.webp" width="260" alt="首頁" /><br /><sub>首頁：全國電台和正在播出的節目</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/player.webp" width="260" alt="播放頁" /><br /><sub>播放頁：藍色是直播</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/replay.webp" width="260" alt="回聽" /><br /><sub>回聽：紅色舞台，進度條可以拖</sub></td>
  </tr>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/log.webp" width="260" alt="播出日誌" /><br /><sub>播出日誌：從任意一首歌開始聽</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/schedule.webp" width="260" alt="完整節目表" /><br /><sub>完整節目表</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/search.webp" width="260" alt="搜尋" /><br /><sub>搜尋：「山下达郎」會換成「山下達郎」再找</sub></td>
  </tr>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/detail.webp" width="260" alt="節目詳情" /><br /><sub>節目詳情：回聽、每週提醒、收藏</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/library.webp" width="260" alt="我的" /><br /><sub>我的：收藏、提醒和收聽記錄</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/welcome.webp" width="260" alt="新版導覽" /><br /><sub>新版導覽</sub></td>
  </tr>
</table>

<p align="center">
  <img src=".github/assets/screenshots/zh-CN/desktop-player.webp" width="880" alt="寬螢幕播放頁" /><br />
  <sub>寬螢幕播放頁：節目、播出日誌和收聽地區地圖</sub>
</p>

<p align="center">
  <img src=".github/assets/screenshots/zh-CN/desktop-dark.webp" width="880" alt="寬螢幕首頁（深色）" /><br />
  <sub>寬螢幕首頁（深色模式）</sub>
</p>

截圖來自簡體中文介面的網頁版；Windows 和 Android 版的介面基本一致。

## 概覽

Radikall 是一款跨平台廣播客戶端，涵蓋 Radiko 官方提供的 47 個都道府縣的所有日本電台，且沒有位置鎖和 IP 鎖，可在世界上任何有網路的地方暢聽。

除了直播，過去 7 天播過的節目都能回聽（radiko 的タイムフリー），可以從任意時刻、任意一首歌開始。Windows 和 Android 有原生 App，iPhone、iPad 和 Mac 用網頁版，加入主畫面或桌面後和 App 一樣使用。

本專案的實現得益於 [jackyzy823/rajiko](https://github.com/jackyzy823/rajiko) 提供的思路、逆向工程路徑和靈感。沒有那個倉庫，這條原生應用路線將難以走通。

## 功能特性

### 收聽

- 全國電台總表：47 個都道府縣的電台都在，點一下就能聽，不用切換地區
- 直播和回聽：過去 7 天的節目都能回聽。在播放頁按住進度條往回拖，放手就從那一刻開始播；拖回最右邊就回到直播。藍色是直播，紅色是回聽
- 倒退 15 秒、快轉 30 秒；回聽時，鎖定畫面和通知欄的播放控制也能拖動進度
- 播出日誌：列出每檔節目播過的歌，每首歌旁的 ▶ 直接從那首歌開始聽
- 完整節目表：往前 7 天到之後 6 天，按 radiko 的播出日排列（深夜寫成 24:00、25:00）；手機上一天一頁，寬螢幕是一週視圖
- 收聽地區地圖：用真實輪廓的日本地圖標出電台能在哪些都道府縣收聽

### 找節目

- 搜尋節目、主持人和電台：輸入簡體、繁體、羅馬字、韓文或英文，都會換成日文寫法再找
- 大家在回聽：所在地區過去 7 天的熱門回聽
- 節目詳情：簡介、每週播出時段、下次播出時間和過去一週的播出，一鍵回聽、設提醒或收藏
- 長按電台卡片：看正在播什麼、收聽、收藏

### 我的

- 收藏電台和節目，可以編輯，刪錯了能復原
- 開播提醒：開播時、提前 5 分鐘或 15 分鐘提醒，也可以每週提醒
- 收聽記錄，回聽到一半的節目可以繼續聽

### 其他

- 新版導覽：第一次開啟新版時介紹新功能，用到時再提示一次；在「設定 › 關於」裡可以再看一遍
- 設定：啟動地區、啟動時自動播放、睡眠計時器、鬧鐘、僅 Wi-Fi 播放和行動數據確認、淺色 / 深色主題、桌面關閉按鈕行為、駕駛模式
- Windows 系統匣播放控制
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

- `shared/`：共用業務邏輯、Compose UI、主題系統、在地化、設定、電台資料、播放狀態、節目表、回聽、搜尋和收藏
- `androidApp/`：Android 宿主應用、`Media3 ExoPlayer`、系統媒體控制、開播提醒和鬧鐘、返回導航和 APK 打包
- `desktopApp/`：Compose Desktop 外殼、自訂標題列、系統匣整合、Windows 打包和桌面視窗行為
- `webApp/`：React + TypeScript 網頁版（PWA），以及 `webApp/worker/` 裡負責 radiko 認證、工作階段和 HLS 代理的 Cloudflare Worker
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
- React 18 + TypeScript + Vite，`hls.js`（Apple 裝置用系統內建的 HLS），`vite-plugin-pwa`
- Cloudflare Workers（`wrangler`）
- JVM Preferences / Android 持久化設定
- 本地應用側多語言系統，支援簡體中文、繁體中文、英語、日語和韓語

## 設計語言

這套配色是刻意為之，而非偶然。

- `#D0104C` 是**韓紅花 / karakurenai**
- `#005CAF` 是**瑠璃 / RURI**
- `#113285` 是**紺青 / konjyo**

**韓紅花 / karakurenai** 承載著歷史性的鮮紅色感，與染料、織物、禮儀和東亞傳統色名相連。在平安時代，要染出這種極度飽和的深紅色，需要消耗極其龐大的紅花（Safflower）花瓣，成本極其高昂。因此，它成為了頂級貴族財富與權力的象徵，曾一度被日本朝廷列為平民絕對禁止使用的「禁色」。《百人一首》中在原業平的絕命名句「神代未聞今日見，龍田川水染唐紅」（千早振る神代もきかず龍田川 からくれなゐに水くくるとは），正是借用「韓紅花」的奢華與濃烈，來形容滿河紅葉鋪滿水面的極致視覺衝擊。

**瑠璃 / RURI** 瑠璃在佛教中被列為「七寶」之一。藥師如來（醫治疾病、消災延壽的佛）所在的東方淨土就叫做「東方淨瑠璃世界」。因此，這種顏色在日本歷史上始終與神聖、清淨、無垢以及神秘的宗教力量綁定。這種色彩曾經由中國、日本、韓國之間的文化通道傳播。古代日本無法出產這種顏色的原料，皆需透過絲綢之路歷經艱險傳入。奈良正倉院至今仍完好保存著聖武天皇時期的「瑠璃杯」，在當時，這不僅是一種顏色，更是代表著對遙遠西域和極樂淨土的想像。

**紺青 / konjyo** 帶來織物、顏料、夜晚、大海和遠方的深藍。在早期的日本畫中，紺青是一種傳統的天然礦物顏料，由「藍銅礦」（Azurite）研磨而成。匠人將礦石粉碎後，利用水飛法分離，顆粒最粗、顏色最深沉的那一層即為紺青。它被廣泛用於飛鳥、奈良時代的古墳壁畫（如著名的高松塚古墳）和高級屏風畫中。到了江戶時代後期，歐洲發明的合成顏料「普魯士藍」（Prussian Blue）傳入日本，也被日本人稱為「紺青」或「ベロ藍」（Bero-ai）。這種新型紺青價格親民、發色鮮艷且不易褪色，徹底打破了傳統藍色顏料的限制。葛飾北齋正是大量使用了這種新式「紺青」，創作出了震驚世界的《神奈川沖浪裏》，直接推動了浮世繪風景畫（名所繪）的全面繁榮。

這三種顏色都代表著「日本與世界的交流」，我在 App 中使用這三種顏色，目的就是傳達一件簡單的事：廣播跨越海洋，比人更容易。

## 專案結構

```text
radiko-app/
|-- androidApp/        Android 應用
|-- desktopApp/        Windows 桌面應用
|-- shared/            共用的邏輯和 Compose 介面
|-- webApp/            網頁版（PWA）和 Cloudflare Worker
|-- webProxy/          可選的 Ktor 本地代理
|-- iosApp/            iOS 原生外殼（尚未發布）
|-- tools/             安裝程式腳本，地圖、搜尋詞庫等資料產生腳本
|-- docs/              發布說明和技術文件
|-- .github/assets/    Logo 和截圖
`-- README.md
```

## 致謝

特別感謝：

- [jackyzy823/rajiko](https://github.com/jackyzy823/rajiko)
- [Natural Earth](https://www.naturalearthdata.com/)：收聽地區地圖的資料來源（公有領域）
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
