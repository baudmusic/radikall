<h1 align="center">Radikall</h1>

<p align="center">
  <img src=".github/assets/logo3.png" alt="Radikall logo" width="260" />
</p>

<p align="center">
  适用于 Windows、Android 和网页（iPhone / Mac）的日本广播客户端，可在全球任何地区收听全部 Radiko 电台，还能回听过去 7 天的节目。
</p>

<p align="center">
  <a href="https://baudstudio.com">baudstudio.com</a>
</p>

<p align="center">
  <a href="README.md">English</a> | <a href="README.zh-CN.md">简体中文</a> | <a href="README.zh-TW.md">繁體中文</a> | <a href="README.ja.md">日本語</a> | <a href="README.ko.md">한국어</a>
</p>

## 写在前面

为了更加方便地畅听“山下達郎の楽天カード サンデー・ソングブック”（山下达郎的乐天Card Sunday Songbook）节目。我开发了这个软件。夏天要到了，该听《Big Wave》专辑了。

顺便吐槽一下，Claude真抠门，额度转瞬即逝。

### 2026.12.05更新（1.0.2）

这一版终于能回听了。周日下午错过的 Sunday Songbook，一周之内都还追得上，还能直接跳到想听的那首歌。顺手加了搜索、收藏和开播提醒；第一次打开新版时会有一段小导览，告诉你新东西都在哪。

### 2026.11.15更新（1.0.1）

虽然仅仅是1.0.0到1.0.1，但这真的是一次非常大的更新，我们把从UI到底层网络bug几乎都粉刷，哦不，可以说是打碎重装修了一番。入冬了，大家有想好怎么过圣诞和新年了吗？

## 截图

<table>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/home.webp" width="260" alt="首页" /><br /><sub>首页：全国电台和正在播出的节目</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/player.webp" width="260" alt="播放页" /><br /><sub>播放页：蓝色是直播</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/replay.webp" width="260" alt="回听" /><br /><sub>回听：红色舞台，进度条可以拖</sub></td>
  </tr>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/log.webp" width="260" alt="播出日志" /><br /><sub>播出日志：从任意一首歌开始听</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/schedule.webp" width="260" alt="完整节目表" /><br /><sub>完整节目表</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/search.webp" width="260" alt="搜索" /><br /><sub>搜索：「山下达郎」按「山下達郎」找</sub></td>
  </tr>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/detail.webp" width="260" alt="节目详情" /><br /><sub>节目详情：回听、每周提醒、收藏</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/library.webp" width="260" alt="我的" /><br /><sub>我的：收藏、提醒和收听记录</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/welcome.webp" width="260" alt="新版导览" /><br /><sub>新版导览</sub></td>
  </tr>
</table>

<p align="center">
  <img src=".github/assets/screenshots/zh-CN/desktop-player.webp" width="880" alt="宽屏播放页" /><br />
  <sub>宽屏播放页：节目、播出日志和收听地区地图</sub>
</p>

<p align="center">
  <img src=".github/assets/screenshots/zh-CN/desktop-dark.webp" width="880" alt="宽屏首页（深色）" /><br />
  <sub>宽屏首页（深色模式）</sub>
</p>

截图来自网页版；Windows 和 Android 版的界面基本一致。

## 概览

Radikall 是一款跨平台广播客户端，涵盖Radiko官方提供的47个都道府县的所有日本电台，且没有位置锁和IP锁，可在世界上任何有网络的地方畅听。

除了直播，过去 7 天播过的节目都能回听（radiko 的タイムフリー），可以从任意时刻、任意一首歌开始。Windows 和 Android 有原生 App，iPhone、iPad 和 Mac 用网页版，保存到主屏幕或桌面后和 App 一样使用。

本项目的实现得益于 [jackyzy823/rajiko](https://github.com/jackyzy823/rajiko) 提供的思路、逆向工程路径和灵感。没有那个仓库，这条原生应用路线将难以走通。

## 功能特性

### 收听

- 全国电台总表：47 个都道府县的电台都在，点一下就能听，不用切换地区
- 直播和回听：过去 7 天的节目都能回听。在播放页按住进度条往回拖，松手就从那一刻开始放；拖回最右边就回到直播。蓝色是直播，红色是回听
- 后退 15 秒、前进 30 秒；回听时，锁屏和通知栏的播放控件也能拖动进度
- 播出日志：列出每档节目播过的歌，每首歌旁的 ▶ 直接从那首歌开始听
- 完整节目表：往前 7 天到之后 6 天，按 radiko 的播出日排（深夜写成 24:00、25:00）；手机上一天一页，宽屏是一周视图
- 收听地区地图：用真实轮廓的日本地图标出电台能在哪些都道府县收听

### 找节目

- 搜索节目、主持人和电台：输入简体、繁体、罗马字、韩文或英文，都会换成日文写法再找
- 大家在回听：所在地区过去 7 天的热门回听
- 节目详情：简介、每周播出时段、下次播出时间和过去一周的播出，一键回听、设提醒或收藏
- 长按电台卡片：看正在播什么、收听、收藏

### 我的

- 收藏电台和节目，可以编辑，删错了能撤销
- 开播提醒：开播时、提前 5 分钟或 15 分钟提醒，也可以每周提醒
- 收听记录，回听到一半的节目可以继续听

### 其他

- 新版导览：第一次打开新版时介绍新功能，用到时再提示一次；在「设置 › 关于」里可以再看一遍
- 设置：启动地区、启动时自动播放、睡眠定时器、闹钟、仅 Wi-Fi 播放和移动数据确认、浅色 / 深色主题、桌面关闭按钮行为、驾驶模式
- Windows 托盘播放控制
- 有新版本时 App 内会提示下载
- 界面语言：简体中文、繁体中文、English、日本語、한국어

## 使用前须知

如果你只是想使用 App 而非从源码构建，请先阅读本节。

### Windows

1. 从 GitHub Releases 页面下载最新的 Windows 安装包（`Radikall-Setup-<版本号>.exe`）。
2. 先安装 **VLC 媒体播放器**。
3. 安装 VLC 后再启动 Radikall，因为桌面端播放依赖通过 `vlcj` 调用的 `libVLC`。

推荐环境：

- Windows 10 或 Windows 11
- 64 位系统
- 稳定的网络连接

### Android

1. 从 GitHub Releases 页面下载最新的 Android APK。
2. 如果 Android 提示，需要允许安装来自未知来源的应用。
3. 已经装了旧版本的话，直接覆盖安装即可，设置会保留。

推荐环境：

- Android 7.0 或更高版本
- 稳定的 Wi-Fi 或移动网络

### iOS

1. 用 Safari 打开 [https://radikall-web.baudmusic.workers.dev](https://radikall-web.baudmusic.workers.dev)。
2. 点「分享 › 添加到主屏幕」，之后从主屏幕打开即可使用。

### macOS

1. 用 Safari 打开 [https://radikall-web.baudmusic.workers.dev](https://radikall-web.baudmusic.workers.dev)。
2. 保存到桌面或程序坞后即可使用。

### 从源码构建

如果你想自行构建项目，请先安装以下工具：

- Git
- 完整的 JDK 24 安装
- Node.js LTS 与 npm
- 带有 Android SDK 35 的 Android Studio
- Platform Tools / `adb`
- Windows 上用于桌面播放测试的 VLC 媒体播放器

然后运行：

```powershell
.\gradlew.bat :desktopApp:run
.\gradlew.bat :androidApp:installDebug
```

网页版本地开发：先把仓库根目录的 `.dev.vars.example` 复制成 `.dev.vars`，填一串足够长的随机字符，然后开两个终端：

```powershell
# 终端 1：Cloudflare Worker（接口和音频代理）
cd webApp
npm install
npm run dev:cloudflare

# 终端 2：前端
cd webApp
npm run dev
```

然后打开 `http://localhost:5173`。

### Web App 源码部署

```bash
cd webApp
npm install
npm run build:cloudflare
npx wrangler login
npx wrangler secret put RADIKALL_SESSION_SECRET
npm run deploy:cloudflare
```

## 发布构建

### Windows

```powershell
# Step 1: Build the distributable
.\gradlew.bat :desktopApp:createReleaseDistributable

# Step 2: Package the installer
& "C:\Program Files (x86)\Inno Setup 6\ISCC.exe" tools\installer\radikall-setup.iss
```

输出：

- `desktopApp/build/compose/binaries/main-release/Radikall-Setup-<版本号>.exe`

### Android

1. 把 `keystore.properties.example` 复制成 `keystore.properties`，填上密钥库路径、密码和别名。这个文件在 `.gitignore` 里，不会进仓库。
2. 运行：

```powershell
.\gradlew.bat :androidApp:assembleRelease
```

输出：

- `androidApp/build/outputs/apk/release/androidApp-release.apk`，同时带 v1、v2、v3 签名

注意：

- 没有 `keystore.properties` 时也能打包，但出来的是未签名的 `*-unsigned.apk`。
- 不要用 Android Studio 的「Generate Signed APK」向导打正式版：它只签 v2，有些手机的安装器会装不上。
- 要覆盖安装旧版本，必须用和旧版本同一个密钥签名。
- 命令行打包会清掉向导输出的 `androidApp/release/` 文件夹，里面有要留的 APK 请先移走。
- 本项目目前构建**一个通用 Android APK**，未启用 ABI 拆分或分辨率拆分。

## 技术路线

Radikall 采用 Kotlin Multiplatform 架构，另有一个网页版：

- `shared/`：共享业务逻辑、Compose UI、主题系统、本地化、设置、电台数据、播放状态、节目表、回听、搜索和收藏
- `androidApp/`：Android 宿主应用、`Media3 ExoPlayer`、系统媒体控件、开播提醒和闹钟、返回导航和 APK 打包
- `desktopApp/`：Compose Desktop 外壳、自定义标题栏、托盘集成、Windows 打包和桌面窗口行为
- `webApp/`：React + TypeScript 网页版（PWA），以及 `webApp/worker/` 里负责 radiko 认证、会话和 HLS 代理的 Cloudflare Worker
- `webProxy/`：可选的 Ktor 本地代理，复用 `shared/` 的逻辑，和 Worker 提供同一套接口
- `iosApp/`：iOS 原生外壳（暂未发布，iPhone 请用网页版）

仓库使用的核心技术：

- Kotlin 2.1.0
- Compose Multiplatform 1.7.3
- Material 3
- Ktor 3
- kotlinx.serialization
- kotlinx.datetime
- Coil 3
- Android `Media3 ExoPlayer` + `MediaSession`
- 桌面端 `vlcj` + 本地 HLS 代理用于播放
- React 18 + TypeScript + Vite，`hls.js`（Apple 设备用系统自带的 HLS），`vite-plugin-pwa`
- Cloudflare Workers（`wrangler`）
- JVM Preferences / Android 持久化设置
- 本地应用侧多语言系统，支持简体中文、繁体中文、英语、日语和韩语

## 设计语言

这套配色是刻意为之，而非偶然。

- `#D0104C` 是**韓紅花 / karakurenai**
- `#005CAF` 是**瑠璃 / RURI**
- `#113285` 是**紺青 / konjyo**

**韓紅花 / karakurenai** 承载着历史性的鲜红色感，与染料、织物、礼仪和东亚传统色名相连。在平安时代，要染出这种极度饱和的深红色，需要消耗极其庞大的红花（Safflower）花瓣，成本极其高昂。因此，它成为了顶级贵族财富与权力的象征，曾一度被日本朝廷列为平民绝对禁止使用的“禁色”。《百人一首》中在原业平的绝命名句“神代未闻今日见，龙田川水染唐红”（千早振る神代もきかず龍田川 からくれなゐに水くくるとは），正是借用“韩红花”的奢华与浓烈，来形容满河红叶铺满水面的极致视觉冲击。

**瑠璃 / RURI** 瑠璃在佛教中被列为“七宝”之一。药师如来（医治疾病、消灾延寿的佛）所在的东方净土就叫做“东方净瑠璃世界”。因此，这种颜色在日本历史上始终与神圣、清净、无垢以及神秘的宗教力量绑定。这种色彩曾经由中国、日本、韩国之间的文化通道传播。古代日本无法出产这种颜色的原料，皆需通过丝绸之路历经艰险传入。奈良正仓院至今仍完好保存着圣武天皇时期的“瑠璃杯”，在当时，这不仅是一种颜色，更是代表着对遥远西域和极乐净土的想象。

**紺青 / konjyo** 带来织物、颜料、夜晚、大海和远方的深蓝。在早期的日本画中，紺青是一种传统的天然矿物颜料，由“蓝铜矿”（Azurite）研磨而成。匠人将矿石粉碎后，利用水飞法分离，颗粒最粗、颜色最深沉的那一层即为紺青。它被广泛用于飞鸟、奈良时代的古坟壁画（如著名的高松塚古坟）和高级屏风画中。到了江户时代后期，欧洲发明的合成颜料“普鲁士蓝”（Prussian Blue）传入日本，也被日本人称为“紺青”或“维罗林蓝”（Bero-ai）。这种新型紺青价格亲民、发色鲜艳且不易褪色，彻底打破了传统蓝色颜料的限制。葛饰北斋正是大量使用了这种新式“紺青”，创作出了震惊世界的《神奈川冲浪里》，直接推动了浮世绘风景画（名所绘）的全面繁荣。

这三种颜色都代表着“日本与世界的交流”，我在APP中使用这三种颜色，目的就是传达一件简单的事：广播跨越海洋，比人更容易。

## 项目结构

```text
radiko-app/
|-- androidApp/        Android 应用
|-- desktopApp/        Windows 桌面应用
|-- shared/            共享的逻辑和 Compose 界面
|-- webApp/            网页版（PWA）和 Cloudflare Worker
|-- webProxy/          可选的 Ktor 本地代理
|-- iosApp/            iOS 原生外壳（暂未发布）
|-- tools/             安装包脚本，地图、搜索词库等数据生成脚本
|-- docs/              发布说明和技术文档
|-- .github/assets/    Logo 和截图
`-- README.md
```

## 致谢

特别感谢：

- [jackyzy823/rajiko](https://github.com/jackyzy823/rajiko)
- [Natural Earth](https://www.naturalearthdata.com/)：收听地区地图的数据来源（公有领域）
- [OpenCC](https://github.com/BYVoid/OpenCC)：搜索时的简繁、日文汉字转换表
- Codex
- Claude Code

## 关注

如果你喜欢这个项目，欢迎关注我的作品和社交平台：

- [baudstudio.com](https://baudstudio.com)

## 免责声明

Radikall 是一款非官方第三方客户端应用，与 Radiko Co., Ltd. 及其广播合作伙伴没有任何隶属、认可或关联关系。

Radiko® 是 Radiko Co., Ltd. 的注册商标。通过本应用访问的所有广播内容、电台标志、节目数据及音频流均归 Radiko Co., Ltd. 及各广播权利人所有。本应用不托管、缓存、存储或再分发任何上述内容。

本项目仅供个人使用及技术学习研究目的。不得将本软件用于任何商业目的。

本软件通过公开可观察的网络接口获取数据。用户须自行确认其使用行为符合所在地区适用的法律法规及服务条款。

使用本软件即表示您已阅读并理解本声明，并同意自行承担相关风险。开发者不对因使用或滥用本软件而产生的任何法律、技术或其他后果承担任何责任。
