<h1 align="center">Radikall</h1>

<p align="center">
  <img src=".github/assets/logo3.png" alt="Radikall logo" width="260" />
</p>

<p align="center">
  适用于 Windows、Android 和网页（iPhone / Mac）的日本广播客户端，可在全球任何地区收听全部 Radiko 电台，还能回听过去 7 天的节目、看中文字幕、听播客。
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

### 2026.12.25更新（1.0.3）

圣诞快乐。能回听了以后，剩下的问题就是听不懂。这一版给直播和回听都加上了中文字幕，节目聊了什么、来了谁、放了哪首歌，也都按时间一条条排好了。顺手把全部电台的节目表、今日话题、按类型找节目和播客也一起搬了进来。这下，达郎在 Sunday Songbook 里到底说了些什么，终于不再是秘密了。

### 2026.12.05更新（1.0.2）

这一版终于能回听了。周日下午错过的 Sunday Songbook，一周之内都还追得上，还能直接跳到想听的那首歌。顺手加了搜索、收藏和开播提醒；第一次打开新版时会有一段小导览，告诉你新东西都在哪。

### 2026.11.15更新（1.0.1）

虽然仅仅是1.0.0到1.0.1，但这真的是一次非常大的更新，我们把从UI到底层网络bug几乎都粉刷，哦不，可以说是打碎重装修了一番。入冬了，大家有想好怎么过圣诞和新年了吗？

## 截图

<table>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/home.webp" width="260" alt="首页" /><br /><sub>首页：特集的唱片架，和正在播出的节目</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/table.webp" width="260" alt="节目表" /><br /><sub>节目表：全部电台一张表</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/genre.webp" width="260" alt="按类型找节目" /><br /><sub>按类型找节目：像拨收音机一样</sub></td>
  </tr>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/player.webp" width="260" alt="播放页" /><br /><sub>播放页：蓝色是直播</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/replay.webp" width="260" alt="回听" /><br /><sub>回听：红色，下面是字幕</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/log.webp" width="260" alt="节目时间轴" /><br /><sub>时间轴：从任意一段、任意一首歌开始</sub></td>
  </tr>
  <tr>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/topic.webp" width="260" alt="今日话题" /><br /><sub>今日话题：聊同一件事的节目连着听</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/podcasts.webp" width="260" alt="播客" /><br /><sub>播客：榜单和分类</sub></td>
    <td align="center"><img src=".github/assets/screenshots/zh-CN/library.webp" width="260" alt="我的" /><br /><sub>我的：稍后听、收藏的歌和人</sub></td>
  </tr>
</table>

<p align="center">
  <img src=".github/assets/screenshots/zh-CN/desktop-player.webp" width="880" alt="宽屏播放页" /><br />
  <sub>宽屏播放页：节目、字幕和时间轴</sub>
</p>

<p align="center">
  <img src=".github/assets/screenshots/zh-CN/desktop-dark.webp" width="880" alt="宽屏首页（深色）" /><br />
  <sub>宽屏首页（深色模式）</sub>
</p>

截图来自网页版；Windows 和 Android 版的界面基本一致。

## 概览

Radikall 是一款跨平台广播客户端，涵盖Radiko官方提供的47个都道府县的所有日本电台，且没有位置锁和IP锁，可在世界上任何有网络的地方畅听。

除了直播，过去 7 天播过的节目都能回听（radiko 的タイムフリー），可以从任意时刻、任意一首歌开始。听不懂日语也没关系：回听有日文字幕，填上自己的 key，直播和回听都有中文字幕；每档节目聊了什么、来了谁、放了哪首歌，都按时间排好。radiko 的播客也能听。

Windows 和 Android 有原生 App，iPhone、iPad 和 Mac 用网页版，保存到主屏幕或桌面后和 App 一样使用。

本项目的实现得益于 [jackyzy823/rajiko](https://github.com/jackyzy823/rajiko) 提供的思路、逆向工程路径和灵感。没有那个仓库，这条原生应用路线将难以走通。

## 功能特性

### 收听

- 全国电台总表：47 个都道府县的电台都在，点一下就能听，不用切换地区
- 直播和回听：过去 7 天的节目都能回听。在播放页按住进度条往回拖，松手就从那一刻开始放；拖回最右边就回到直播。蓝色是直播，红色是回听
- 后退 15 秒、前进 30 秒；回听时，锁屏和通知栏的播放控件也能拖动进度
- 时间轴：节目聊了哪几段、来了谁、放了哪首歌，按时间排在一起，点 ▶ 就从那里开始听
- 节目表：一个地区的全部电台排在一张表里，时间往右走。往前的能回听，往后的能设提醒；单个电台一整周的节目表在播放页里
- 歌曲卡片：收藏这首歌，或者直接跳到 Apple Music、Spotify、YouTube Music、网易云音乐和 QQ 音乐
- 收听地区地图：用真实轮廓的日本地图标出电台能在哪些都道府县收听

### 字幕与翻译（Beta）

- 回听的日文字幕：来自 radiko 的官方逐字稿，不用填 key
- 中文字幕：在「设置 › 字幕与翻译」里填上自己的硅基流动 key，直播和回听都能看，可以只看日文、只看中文，或者两种都看。字幕只译成简体中文
- 放歌的时候，字幕会换成跟着音乐走的动画
- 时间轴的摘要、节目简介和人物介绍能译成界面语言，可以点一下翻一段，也可以设成自动翻译
- key 只存在你的设备上，不经过 Radikall 的服务器。要转写的声音和要翻译的文字，由你的设备直接发给硅基流动；费用由你的账户支付，回听约 ¥0.3 / 小时，直播约 ¥1.3 / 小时

### 找节目

- 特集：首页的唱片架是 radiko 正在推的特集和播客，它换了，这里就跟着换
- 今日话题：把聊同一件事的节目凑在一起，可以一段一段连着听
- 飙升榜和大家在回听：所在地区最近听得多的节目
- 按类型找节目：像拨收音机一样，按节目类型或主持人找最近 7 天能回听的节目
- 搜索节目、播客、主持人和电台：输入简体、繁体、罗马字、韩文或英文，都会换成日文写法再找
- 节目主页和人物页：一个节目的简介、每一期、下次播出时间和相关播客；一个人最近上了哪些节目

### 播客

- radiko 的播客都能听，有榜单和分类，也能从对应的广播节目直接点过去
- 章节、倍速和官方逐字稿，播完接着放下一集

### 我的

- 收藏电台、节目、播客、歌和人，可以编辑，删错了能撤销
- 稍后听：整档节目、其中一段或一集播客都能先放着，听完自动放下一个
- 开播提醒：开播时、提前 5 分钟或 15 分钟提醒，也可以每周提醒
- 收听记录，回听到一半的节目可以继续听
- 分享这一刻：发链接，或者一张带二维码的卡片，朋友打开就从那一刻开始听

### 其他

- 新版导览：第一次打开时介绍基本用法，用到时再提示一次；在「设置 › 关于」里可以再看一遍
- 设置：启动地区、启动时自动播放、睡眠定时器、闹钟、仅 Wi-Fi 播放和移动数据确认、浅色 / 深色主题、桌面关闭按钮行为、驾驶模式
- Windows 托盘和任务栏按钮的播放控制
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

手机上看动画顺不顺，要装 `installPreview` 打的包（和正式版一样经过优化）；`installDebug` 的包会明显卡一些。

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

- `shared/`：共享业务逻辑、Compose UI、主题系统、本地化、设置、电台数据、播放状态、节目表、回听、字幕引擎、播客、搜索和收藏
- `androidApp/`：Android 宿主应用、`Media3 ExoPlayer`、系统媒体控件、开播提醒和闹钟、返回导航和 APK 打包
- `desktopApp/`：Compose Desktop 外壳、自定义标题栏、托盘集成、Windows 打包和桌面窗口行为
- `webApp/`：React + TypeScript 网页版（PWA），以及 `webApp/worker/` 里的 Cloudflare Worker：负责 radiko 认证和会话。音频由浏览器直接向 radiko 取，取不到时才经它转发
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
- 字幕：硅基流动的 `Qwen3-ASR` 转写、`DeepSeek` 翻译（用户自己的 key），本机的 `YAMNet` 分辨说话和音乐
- React 18 + TypeScript + Vite，`hls.js`（Apple 设备用系统自带的 HLS），`vite-plugin-pwa`
- Cloudflare Workers（`wrangler`）
- JVM Preferences / Android 持久化设置
- 本地应用侧多语言系统，支持简体中文、繁体中文、英语、日语和韩语

## 设计语言

这套配色是刻意为之，而非偶然。界面是胡粉色的纸，纸上只有墨、朱、蓝：

- `#1C1C1C` 是**墨 / sumi**：写字、画线
- `#D0104C` 是**韓紅花 / karakurenai**：现在、选中，也是回听
- `#005CAF` 是**瑠璃 / RURI**：直播、开着
- `#FFFFFB` 是**胡粉 / gofun**：底下的纸

**墨 / sumi** 是文字和线条的颜色。《日本书纪》里记着，推古天皇十八年（610 年），高句丽的僧人昙征渡海来到日本，他懂得制作颜料，也懂得造纸和制墨。此后寺院用墨抄写佛经，直到今天，奈良仍是日本固形墨最主要的产地。垫在墨下面的**胡粉**，名字里也藏着一段路程：“胡”指的是西域，最早的胡粉是从大陆传来的铅白，后来才换成用贝壳磨成的白，画在日本画和人偶上。

**韓紅花 / karakurenai** 承载着历史性的鲜红色感，与染料、织物、礼仪和东亚传统色名相连。在平安时代，要染出这种极度饱和的深红色，需要消耗极其庞大的红花（Safflower）花瓣，成本极其高昂。因此，它成为了顶级贵族财富与权力的象征，曾一度被日本朝廷列为平民绝对禁止使用的“禁色”。《百人一首》中在原业平的绝命名句“神代未闻今日见，龙田川水染唐红”（千早振る神代もきかず龍田川 からくれなゐに水くくるとは），正是借用“韩红花”的奢华与浓烈，来形容满河红叶铺满水面的极致视觉冲击。

**瑠璃 / RURI** 瑠璃在佛教中被列为“七宝”之一。药师如来（医治疾病、消灾延寿的佛）所在的东方净土就叫做“东方净瑠璃世界”。因此，这种颜色在日本历史上始终与神圣、清净、无垢以及神秘的宗教力量绑定。这种色彩曾经由中国、日本、韩国之间的文化通道传播。古代日本无法出产这种颜色的原料，皆需通过丝绸之路历经艰险传入。奈良正仓院至今仍完好保存着圣武天皇时期的“瑠璃杯”，在当时，这不仅是一种颜色，更是代表着对遥远西域和极乐净土的想象。

这三种颜色都代表着“日本与世界的交流”，我在APP中使用这三种颜色，目的就是传达一件简单的事：广播跨越海洋，比人更容易。

用起来有几条规矩：

- **颜色就是状态。** 蓝色是直播，红色是回听，墨色是播客，不看字也知道自己在听什么。红色用得很省，主要留给「现在」和「选中」
- **深色模式把纸换成墨。** 直播换成**瑠璃紺**（`#0B346E`），回听换成**蘇芳**（`#8E354A`），进度和悬停的细线用**勿忘草**（`#7DB9DE`）。以前的主色之一**紺青**（`#113285`）退到了播放条的影子里
- **不铺灰底。** 内容靠细线和留白分开，灰只留给次要的文字
- **一个功能，一件看得见的东西。** 特集是一架唱片，平时只露出侧脊，抽出来才看到封面；按类型找节目是一台老收音机的刻度盘，一根红针划过去；节目表是一张往右走的时间纸
- **放歌时让方块动起来。** 从低音到高音分五档，方块的形状来自 Radikall 的五方块标志。只有这里用了另外两组更柔和的颜色：直播从 `#4072AF` 到 `#F8F6F8`，回听从 `#FE9495` 到 `#FFF4E5`
- **按下立刻有反应。** 加载出来的内容淡入，出现和消失都有过程，不会突然跳出来

## 项目结构

```text
radiko-app/
|-- androidApp/        Android 应用
|-- desktopApp/        Windows 桌面应用
|-- shared/            共享的逻辑和 Compose 界面
|-- webApp/            网页版（PWA）和 Cloudflare Worker
|-- webProxy/          可选的 Ktor 本地代理
|-- iosApp/            iOS 原生外壳（暂未发布）
|-- subtitle-lab/      字幕效果的测试脚本（不属于 App）
|-- tools/             安装包脚本，地图、搜索词库等数据生成脚本
|-- docs/              发布说明和技术文档
|-- .github/assets/    Logo 和截图
`-- README.md
```

## 致谢

特别感谢：

- [jackyzy823/rajiko](https://github.com/jackyzy823/rajiko)
- [Natural Earth](https://www.naturalearthdata.com/)：收听地区地图的数据来源（公有领域）
- [Nippon Colors](https://nipponcolors.com/)：日本传统色的色值
- [YAMNet](https://github.com/tensorflow/models/tree/master/research/audioset/yamnet)：分辨说话和音乐的模型
- [Noto Sans CJK](https://github.com/notofonts/noto-cjk)：界面字体（OFL）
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
