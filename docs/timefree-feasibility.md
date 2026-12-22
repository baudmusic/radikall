# 回听（タイムフリー）接入可行性评估

> 调研日期：2026-11-22。接口行为都是当天用探测脚本实测的（脚本没有放进仓库），radiko 的规则来自官方帮助页和新闻报道。
> 标“未确认”的地方，是实测没覆盖到、也没找到官方说法的。

## 1. 结论

**可以做，技术上不难。** 回听沿用现在直播的鉴权（auth1/auth2 拿到的 token 直接能用），播放列表也是 HLS，各平台现有的播放链路（ExoPlayer、VLC + 本地代理、AVPlayer、Worker 代理 + hls.js）基本都能直接播。主要的工作量在播放状态管理和界面上，不在协议上。

**建议进度条做成可拖动的控件，但拖动的实现方式是“按新位置重新建会话”，不是靠播放器原生的 seek。** 原因：radiko 的回听播放列表不是点播（VOD）列表，它和直播一样是一个随真实时间往前滑动的窗口，播放器会把它当直播流处理，自己没法任意拖动。服务器提供了 `seek` 参数，可以从节目里任意一个时间点开播，所以“拖到哪里就从哪里新开一个会话”是最省事、最接近官方客户端的做法（见第 2.4 节）。

**主要风险：**

1. **使用条款和收听限制。** 官方规定免费回听只能听过去 7 天的节目，开始播放后 24 小时内最多累计听 3 小时。本客户端每次鉴权都换一个随机的用户 ID，这个 3 小时限制在服务器那边怎么统计、会不会对本客户端生效，**未确认**。如果实际上没被统计，回听功能比直播更容易被看成在“绕开限制”。建议在客户端按官方规则自我限制（见第 3 节），实现前也最好先想清楚要不要承担这个风险。
2. **协议没有公开文档，可能会变。** 旧的 `https://radiko.jp/v2/api/ts/playlist.m3u8` 已经返回 404，现在用的是 `tf-*.smartstream.ne.jp`。
3. **会话很短命。** 播放列表大约 15～20 秒没人拉取，会话就失效（404）。暂停、断网、拖动都要能重新建会话，不能指望一个会话撑到底。
4. **不可回听的节目照样返回 200。** 服务器不会报错，而是给一段替换音频，只能靠节目表里的标记提前判断。
5. **地区限制和直播一样。** token 的地区必须覆盖这个电台，否则 403。现有的 `TokenManager.getSessionForStation` 已经处理了这一点。

## 2. 协议要点

### 2.1 鉴权和 token：和直播完全一样

- 用现在的 Android 鉴权（`RadikoAuth.authenticate`，以及 Worker 里的 `auth.ts`）拿到的 token 可以直接请求回听播放列表，不需要额外的步骤。
- 请求头和直播相同：`X-Radiko-AuthToken`、`X-Radiko-AreaId`。
- **只有第一个请求（master 播放列表）需要 token。** 实测 master 返回的二级列表地址里自带 `session=...`，二级列表和音频分片都不带任何请求头也能拿到（200）。不带 token 请求 master 会返回 401。
- token 有效期跟直播一样（现在 `TokenManager` 按 70 分钟缓存）。会话建好之后 token 过不过期都不影响继续播放，只有重新建会话（拖动、恢复播放）时才需要有效的 token。

### 2.2 播放列表地址

`https://radiko.jp/v3/station/stream/pc_html5/{stationId}.xml` 里 `timefree="1"` 的条目就是回听地址（以 TBS 为例，实测结果）：

| areafree | timefree | playlist_create_url |
|---|---|---|
| 0 | 1 | `https://tf-f-rpaa-radiko.smartstream.ne.jp/tf/playlist.m3u8` |
| 1 | 1 | `https://tf-c-rpaa-radiko.smartstream.ne.jp/tf/playlist.m3u8` |
| 0 / 1 | 1 | `https://dr-wowza.radiko-cf.com/tf/playlist.m3u8` |

- `StreamUrlResolver.getTimefreePlaylistUrl()` 用的正则会取到第一个 `areafree="0" timefree="1"`，也就是 `tf-f-rpaa`，这条实测可用。
- `dr-wowza.radiko-cf.com` 也能用，但它不在 Worker 和 webProxy 的上游白名单（`allowedUpstreamHostSuffixes`，目前只有 `radiko.jp`、`smartstream.ne.jp`）里。只要还是选第一个条目就不受影响，以后如果换成它，要把 `radiko-cf.com` 加进白名单。
- 用 JP13 的 token 请求大阪的 MBS，`tf-f` 和 `tf-c`（areafree 那条）都返回 403；换成 JP27 的 token 就是 200。所以 `tf-c` 也要求地区匹配，免费用户用不了，**未确认**它是不是只认 radiko 会员登录。

请求参数（和 `StreamUrlResolver.resolveTimefreeSegments`、yt-dlp 的做法一致）：

```
{tf playlist url}?station_id=TBS
  &start_at=20261120063000&ft=20261120063000   # 节目开始时间（东京时间 yyyyMMddHHmmss）
  &end_at=20261120083000&to=20261120083000      # 节目结束时间
  &seek=20261120073000                          # 从哪个时间点开始播；省略时从 ft 开始
  &l=15                                         # 窗口长度（秒）
  &lsid={32 位随机十六进制}&type=b
```

- `l` 实测可以是 15 或 300，600、900、1800、3600 都返回 400。所以上限大概是 300，**未确认**有没有别的允许值。
- `ft`/`to` 不一定要对齐节目的开始和结束：随便给 06:45～07:15，或者跨两档节目的 05:00～08:30，都能返回 200。不过客户端还是应该用节目表里的时间，`seek` 放在这个范围里。

### 2.3 返回的播放列表长什么样

master：

```
#EXTM3U
#EXT-X-VERSION:6
#EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=52973,CODECS="mp4a.40.5"
https://tf-f-rpaa-radiko.smartstream.ne.jp/tf/medialist?session=1.xxxx&station_id=TBS
```

二级列表（medialist，l=15）：

```
#EXT-X-TARGETDURATION:5
#EXT-X-MEDIA-SEQUENCE:28378888
#EXT-X-START:TIME-OFFSET=0
#EXT-X-PROGRAM-DATE-TIME:2026-11-20T07:30:00.026+09:00
#EXTINF:5.035,
https://tf-f-rpaa-radiko.smartstream.ne.jp/tf/segments/o/B/TBS/20261120/20261120_073000_14sp9.aac
...（共 3 段）
```

实测要点：

- **分片约 5 秒一段**，AAC（ffprobe 显示 LC，48 kHz 立体声，约 49 kbps），每段 31 KB 左右。每一段都带 `EXT-X-PROGRAM-DATE-TIME`，可以直接换算成节目里的时间点。
- **没有 `#EXT-X-ENDLIST`，窗口随真实时间往前滑**：每隔 6 秒拉一次，MEDIA-SEQUENCE 每次 +1。l=300 时隔 90 秒再拉，窗口往前走了 90 秒（18 段）。所以播放器会把它当成直播。
- **会话失效**：l=15 时，12 秒不拉还在，20 秒不拉就 404。l=300 时隔 90 秒也还在。看起来失效时间和 `l` 有关，确切规则**未确认**。
- **播到节目结尾**：最后几段出现 `#EXT-X-ENDLIST`，窗口里的段越来越少，随后 404。播放器可以据此判断“节目播完了”。
- **分片地址是固定的**：同一个时间点的分片在不同会话里文件名一样（例如 `063000_bx02a.aac` 出现在两次独立请求里）；分片不需要请求头；CORS 会原样回显 `Origin`。
- **直播中的节目也能回听（相当于“追着听”）**：对正在播的节目，从节目开头开始可以正常播放。`seek` 设到“现在减 20 秒”时，实际给出的窗口从大约“现在减 100 秒”开始。也就是说最多只能追到比实时晚 1～2 分钟左右（只测了一次）。
- **7 天边界**：按播出日（05:00 换日）整天算，不是滚动 168 小时。详细测试见第 3 节“7 天边界补测”。
- 从测试机器到上游，一次 master 或 medialist 请求大约 0.9 秒。所以每次重新建会话（拖动、恢复播放），从发起到出声大约要 2～4 秒；如果 token 也要重新拿，还要再多两次请求。

### 2.4 拖动进度和从中间开播

**方案 A（推荐）：拖动就是重新建会话。** 拖到 T，就请求 `seek=T` 的新 master，播放器重新加载。

- 每次拖动只多 2 个请求（master + medialist），和官方的参数设计（`seek`、`EXT-X-START:TIME-OFFSET=0`）一致。
- 播放器把它当直播流，各平台现有代码几乎不用动，只是 URL 不同。
- 当前播放到节目的哪个位置，可以从 `EXT-X-PROGRAM-DATE-TIME` 算出来（ExoPlayer 的 window 开始时间、AVPlayer 的 `currentDate()`、hls.js 的 `playingDate`）；VLC 不支持这个标签，就用“seek 起点 + 播放器已播时长”来算。
- **暂停就当停止处理**：记下当前位置，停掉播放器；继续播放时用这个位置重新建会话。这样不用担心暂停太久会话失效，和现在直播的 `togglePlayback()`（先 stop 再重新 play）是同一个思路。
- 缺点：每次拖动都要重新缓冲 2～4 秒；系统媒体控件（通知栏、锁屏）不会自动出现进度条，要自己接（见第 4 节）。

**方案 B（不推荐作为第一版）：自己拼一个点播列表。** 按 300 秒一个窗口，把整档节目的分片地址全部拉下来（现在没用到的 `resolveTimefreeSegments` 就是这个思路），拼成带 `#EXT-X-PLAYLIST-TYPE:VOD` 和 `#EXT-X-ENDLIST` 的 m3u8 交给播放器。

- 好处：所有播放器都能原生拖动和暂停，系统媒体控件自动出现进度条。
- 坏处：
  - 一档 2 小时的节目，开播前要先发 24 × 2 = 48 个请求。在 radiko 看来，这种短时间内建几十个会话的访问方式很像下载工具，容易被盯上（**未确认** radiko 会不会限流或封禁）。
  - Cloudflare Workers 免费版每次调用最多发 50 个外部子请求（[官方文档](https://developers.cloudflare.com/workers/platform/limits/)），超过 2 小时的节目就超了，Web 端得另想办法（缓存、分批拉）。
  - iOS 的 AVPlayer 不能直接播本地拼出来的 m3u8，要写 `AVAssetResourceLoaderDelegate` 或者本地 HTTP 服务器，在 Kotlin/Native 里比较麻烦。
  - 这样等于把“下载整档节目”做得很方便，使用条款上的风险更大。
- 现有的 `resolveTimefreeSegments` 是串行请求，而且只收集了分片地址、没有保存 `EXTINF` 时长，没法直接拿来拼点播列表。建议在实现方案 A 时删掉它或者重写。

## 3. radiko 自己的限制

| 项目 | 规则 | 来源 / 状态 |
|---|---|---|
| 能回听多久以前的节目 | 免费：过去 7 天。付费的“タイムフリー30”：过去 30 天（2024 年秋推出，月费 480 日元起） | 官方帮助、新闻报道；实测按播出日算：今天 + 往前 7 个播出日（05:00 换日），见下方补测 |
| 收听时长 | 免费：同一档节目从开始播放起 24 小时内，最多累计听 3 小时。タイムフリー30 没有这个限制 | 官方帮助、新闻报道。**服务器怎么统计、会不会对本客户端生效：未确认** |
| 地区 | 免费用户只能回听所在地区的电台；エリアフリー会员登录后可以回听其他地区 | 官方帮助；实测 token 地区不覆盖电台时 403 |
| 不可回听的节目 | 部分节目不能回听（某些艺人出演的节目、体育转播等）；NHK 完全不能回听 | 官方帮助；实测见下 |
| タイムフリー30 支持的客户端 | 只有官方 App 和 PC 网站能用 | 官方帮助。本客户端不涉及（不做会员登录） |

**节目表里的回听标记**（`api.radiko.jp/program/v3/weekly/{station}.xml`，每个 `<prog>` 下面都有）：

- `ts_in_ng`、`ts_out_ng`、`tsplus_in_ng`、`tsplus_out_ng`、`failed_record`。
- 实测取值：0 最多，也有 1 和 2。推测 `in` 指地区内、`out` 指地区外（エリアフリー），`tsplus` 指タイムフリー30。1 和 2 分别代表什么，**未确认**。
- **不可回听的节目服务器照样返回 200。** 例子：LFR 的一档 `ts_in_ng=2` 的节目，分片路径是 `segments/m/LFR/...`（正常节目是 `segments/o/B/...`），平均音量 −26～−34 dB，正常节目是 −18 dB。推测是替换音频，具体内容**未确认**。所以客户端必须先看 `ts_in_ng`，不能靠 HTTP 状态码判断。
- **这个标记要等节目播完才定下来。** NHK（JOAK）过去的节目全是 `ts_in_ng=2`，还没播的节目却是 0。所以只能对已经播完的节目相信这个标记；具体什么时候更新，**未确认**。
- `failed_record` 推测是“录制失败”，实测全是 0，**未确认**。
- weekly XML 本身就包含过去 7 天 + 今天 + 未来 6 天（实测 11/15～11/28）。现在三处代码都有 `filterProgramsFromToday`，把过去的节目扔掉了：`NowPlayingViewModel`、webProxy 的 `Main.kt`、Worker 的 `program.ts`。

**7 天边界补测（2026-11-22 22:16～22:17 JST）**

测试时 radiko 服务器的 `Date` 头是 13:15 GMT，也就是东京时间 22:15。往前整 168 小时是 11/15 22:15。电台为 J-WAVE（FMJ），用 JP13 token，不带 `seek` 从节目开头请求，个别加了 `seek`。节目起止时间取自 weekly XML 和 `radiko.jp/v3/program/station/date/20261114/FMJ.xml`，这几档的 `ts_in_ng` 都是 0。

| 节目（东京时间） | 属于哪个播出日 | 早于 168 小时线多少 | master | 分片 |
|---|---|---|---|---|
| 11/15 01:00–03:00 | 11/14 | 约 7 天 19 小时 | 403 | — |
| 11/15 03:00–05:00（11/14 最后一档） | 11/14 | 约 7 天 17 小时 | 403；`seek=04:50` 也是 403 | — |
| 11/15 05:00–06:00 | 11/15 | 整档早约 16 小时 | 200 | 正常 `segments/o/B/FMJ/...` |
| 11/15 12:00–13:00 | 11/15 | 整档早约 9 小时 | 200 | 正常 |
| 11/15 13:00–14:00 | 11/15 | 整档早约 8 小时 | 200 | 正常 |
| 11/15 15:00–16:00 | 11/15 | 整档早约 6 小时 | 200 | 正常 |
| 11/15 22:00–23:00 | 11/15 | 跨线；`seek=22:10`（线前）和 `seek=22:40`（线后）都测了 | 都是 200 | 正常 |
| 11/15 23:00–24:00 | 11/15 | 在线内 | 200 | 正常 |
| 11/16 03:00–05:00 / 05:00–06:00 | 11/15 / 11/16 | 在线内 | 200 | 正常 |

“正常”的意思是：分片路径是 `segments/o/B/...`，不是替换音频用的 `segments/m/...`；第一个分片能取到，大约 31 KB；第一个 `PROGRAM-DATE-TIME` 等于请求的起点。

结论：

- **按播出日（05:00 换日）整天算，不是滚动 168 小时。** 能回听的范围是今天和往前 7 个播出日。这次测试时最早能听 11/15 05:00 开始的节目，已经比 168 小时早了将近 17 小时。
- **11/15 凌晨 0～5 点的节目属于 11/14 的播出日，已经 403。** 只看日历日期会判断错，节目表里要按播出日判断能不能回听。
- 这次测试时，weekly XML 最早的一天正好是 20261115，和能回听的范围一致。所以“周节目表里还有的过去节目”就是期限内的节目。**未确认**两者是不是在同一时刻换日。
- 窗口具体在什么时刻往前滚，**未确认**：大概率是 05:00，也可能是 00:00 或别的时间，这次没有跨换日点测试。客户端判断“过期”可以写成：节目所属播出日早于“今天的播出日 − 7”。临近 05:00 的时候，不要只靠本地计算，以服务器返回的 403 为准。

**建议的客户端自我限制**：只开放上面这个回听范围里、`ts_in_ng == 0`、已经播完（或正在播）的节目；累计 3 小时的限制可以在本地按“节目 + 首次播放时间”计数提示，是否硬性拦截由产品决定。

## 4. 各平台要改的地方

工作量按一个熟悉代码的人估算，单位是人·天，只算写代码和自测，不含 iOS 真机签名之类的环境问题。

### 4.1 shared（所有原生平台共用）——约 1.5 天

- `station/StationModels.kt` 的 `ProgramEntry`：加一个回听可用标记（例如 `timefreeAvailable: Boolean`）；`program/ProgramRepository.kt` 的 `parsePrograms` 解析 `ts_in_ng`（再加上 `failed_record`）。
- `stream/StreamUrlResolver.kt`：新增 `buildTimefreeStreamUrl(stationId, ft, to, seek, l = 15)`，复用现有的 `getTimefreePlaylistUrl`。删掉或重写 `resolveTimefreeSegments`。
- `player/RadioPlayer.kt` 接口：
  - 加一个“当前播放到的时间点”（例如 `playbackDateTime: StateFlow<Instant?>`，从 PROGRAM-DATE-TIME 算，算不了的平台用 seek 起点加已播时长）；
  - 加一个“节目播完”事件，和现在的 `playbackFailures` 区分开。
- `ui/viewmodel/PlayerViewModel.kt`：这是最大的一块。
  - `PlayerState` 加播放模式：直播，或者回听（哪档节目、seek 起点）。
  - 新增 `playTimefree(program, offset)` 和 `seekTo(offset)`，两者都走“重新建会话”。
  - `togglePlayback()` 在回听模式下改成“记住位置 → stop / 从记住的位置重建”。
  - `recoverFromPlaybackFailure()` 在回听模式下要从最后的位置重建，不能像直播那样从直播点重连。
  - `startProgramRefresh()`（每 30 秒刷新“正在播的节目”）在回听模式下要停掉，`currentProgram` 固定成正在回听的那档。
  - 播完以后的行为（停下，还是接着播下一档）需要产品决定。
- `ui/viewmodel/NowPlayingViewModel.kt`：`filterProgramsFromToday` 改成保留过去 7 天；日期选项默认选今天。

### 4.2 Android——约 1 天，接系统进度条再加约 1 天

- `ExoPlayerRadikoSource.kt`：
  - `play()` 基本不用动（HLS + 请求头）。
  - `handlePlayerError` 遇到 `ERROR_CODE_BEHIND_LIVE_WINDOW` 时，现在会 `seekToDefaultPosition()` 跳回直播点；回听模式下这样会直接跳过一段内容，要改成上报失败、从最后位置重建。
  - `LiveStreamLoadErrorPolicy` 对 404 最多重试 3 次再上报，对“会话失效后 404”正好合适，可以沿用。
  - 加一个位置轮询：每秒用 `Timeline.Window.windowStartTimeMs + currentPosition` 算出 PROGRAM-DATE-TIME。
  - 监听 `STATE_ENDED`，发“节目播完”事件。
  - 通知栏标题显示节目名和日期。
- `AndroidAudioService.kt`：第一版基本不用改。如果要让通知栏和锁屏出现可拖动的进度条，要给 MediaSession 包一层 `ForwardingPlayer`，改写 `getDuration`、`getCurrentPosition`、`isCurrentMediaItemSeekable`、`seekTo`，把拖动转给 ViewModel 重建会话。这部分可以放到第二阶段。

### 4.3 桌面——约 1 天

- `LocalHlsProxy.kt`：通用代理，回听的 master、medialist、分片都能经过它，不需要改。注意它判断“是不是播放列表”只看 URL 里有没有 `.m3u8`，而 medialist 的地址是 `/tf/medialist?session=...`，所以 medialist 会原样转发、不改写里面的分片地址，VLC 会直接去 smartstream 拉分片。因为分片不需要请求头，所以能播。直播的二级列表也是 `/medialist?session=...`（实测确认），现在的直播就是这样在跑的。
- `DesktopPlayer.kt`：
  - VLC 不认 PROGRAM-DATE-TIME，位置只能用“seek 起点 + `status().time()`”算。
  - 现在没有实现 `playbackFailures`（`error` 事件只是把状态设成 false）。回听要靠它在会话失效后重建，顺便也能补上直播的重连。
  - 监听 `finished` 事件，判断节目播完。
  - VLC 播这种直播式 HLS 时从窗口的哪个位置开始，**未确认**。如果从窗口末尾开始，l=300 会直接跳过将近 5 分钟，所以桌面端建议用 l=15，并实测确认开头没有被跳过。

### 4.4 iOS——约 1～1.5 天（需要能在模拟器或真机上验证，见 `docs/ios-vm-workflow.md`）

- `IOSAvRadioPlayer.kt`：
  - 请求头通过 `AVURLAssetHTTPHeaderFieldsKey` 传，只对 master 起作用；后面的请求本来就不需要请求头，所以没问题。
  - 位置用 `AVPlayerItem.currentDate()`（来自 PROGRAM-DATE-TIME），配合 `addPeriodicTimeObserverForInterval` 定时读取。在 Kotlin/Native 里写观察者和通知需要一些互操作代码。
  - 用 `AVPlayerItemDidPlayToEndTimeNotification` 判断节目播完；用 `AVPlayerItemFailedToPlayToEndTimeNotification` 或观察 status 来报告失败。现在这两样都还没实现。
  - 锁屏信息（`MPNowPlayingInfoCenter` 和远程控制）直播也还没做，回听的锁屏进度条可以等它一起做。

### 4.5 Web 端 Worker——约 0.5～1 天

- `webApp/worker/src/stream.ts`：新增 `buildTimefreeStreamUrl(stationId, ft, to, seek)`，从 stream XML 取 `areafree="0" timefree="1"` 的地址，取不到就用 `tf-f-rpaa`。
- `webApp/worker/src/index.ts`：
  - 新增 `POST /api/playback/timefree-session`，参数 `{ stationId, preferredAreaId, ft, to, seek }`。地区处理沿用 `resolveAuthAreaId` + `authenticate`；最好用周节目表校验 `ft`/`to` 确实是 7 天内一档 `ts_in_ng=0` 的节目，避免被滥用。返回的 `streamUrl` 可以复用现在的 `/api/playback/live/{token}/master.m3u8` 和 `/proxy` 路由（`PlaybackTokenPayload` 里的 `upstreamMasterUrl` 换成回听地址就行）。
  - 拖动时为了不每次都重新鉴权，可以让 master 路由接受 `?seek=`，用 payload 里存的 token 重新拼上游地址、换一个新的 `lsid`。token 过期（上游返回 401）时，再让前端重新调用 `timefree-session`。
- `webApp/worker/src/program.ts`：`buildScheduleResponse` 去掉 `filterProgramsFromToday`（保留过去 7 天），`compactScheduleProgram` 把回听标记一起带上。周节目表的响应会变成原来的两倍左右。
- 请求量：回听和直播一样，每 5 秒要走一次 medialist 和一次分片，每听一小时约 1440 次请求。Workers 免费版每天上限 10 万次（[官方文档](https://developers.cloudflare.com/workers/platform/limits/)）。既然分片不需要鉴权、CORS 也放行，可以考虑让浏览器直接去拉分片，只让 master 和 medialist 走 Worker，这样请求量能减半。这一点对回听实测成立，直播的分片没测过。
  - 2026-12-22 做了（Web 端，`webApp/src/audioRoute.ts`）：直播也实测成立，而且媒体列表同样不用认证、跨域放行，所以只剩 master 走 Worker。直连不通时退回 Worker 代理。
- `webApp/worker/src/types.ts` 和 `webApp/src/types.ts`：加上新的请求和响应类型，以及 `ProgramEntry` 的回听标记。

### 4.6 Web 前端——约 1～1.5 天

- `webApp/src/player.ts`：`attachLiveStream` 改成通用的 `attachStream`。回听模式下 hls.js 设置 `startPosition: 0`（从窗口开头播），**未确认** hls.js 默认会不会遵守 `EXT-X-START`。位置用 `hls.playingDate`；Safari 原生 HLS（iOS 上的 PWA）用 `audio.getStartDate()` 加 `currentTime`。监听 `ended` 事件。
- `webApp/src/App.tsx`、`webApp/src/api/client.ts`：
  - 新增 `createTimefreeSession`。
  - 播放状态加上模式和位置；暂停在回听模式下改成“记住位置 → 清理播放器”。
  - `reconnectCurrentStation` 在回听模式下从最后位置重建。
  - 五种语言的文案。
- Media Session API（`navigator.mediaSession.setPositionState` 和 `seekto`）现在完全没用到，可以放到第二阶段。

### 4.7 webProxy——约 0.5 天（优先级最低）

- `webProxy/src/main/kotlin/com/radiko/webproxy/Main.kt`：和 Worker 一样，新增 `/api/playback/timefree-session`，复用 shared 的 `StreamUrlResolver.buildTimefreeStreamUrl`；`/stations/{id}/schedule` 去掉 `filterProgramsFromToday`。代理和改写逻辑（`isPlaylistResponse` 会看 content-type）可以直接用。ffmpeg 转 mp3 的那条备用路径，理论上也能接回听，**未测**。
- `LivePlaybackSessionStore.kt`：可以原样复用，或者加一个字段记录模式。

## 5. 界面上要加什么——约 2～3 天（原生和 Web 各做一遍）

现在这个 worktree 里看到的播放页、迷你播放条和节目表文件是 `NowPlayingSheet.kt`、`NowPlayingProgramInfo.kt`、`PlayerBar.kt`、`WeeklySchedule.kt`，以及 `App.tsx` 里对应的部分。主仓库的播放页正在改版，文件和组件的名字可能已经变了，下面只说要做什么。

- **播放页的节目进度条**
  - 直播模式：只显示进度（现在 `progressAt` 的算法）。
  - 回听模式：换成可拖动的控件（Compose 的 `Slider`，Web 的 `<input type="range">`）。拖动过程中只更新显示的时间，松手才 seek，并显示“加载中”（一次重建要 2～4 秒）。
  - 两边显示“已播 / 总长”，加一个“直播 / 回听”的标记。
  - 可选：加“后退 15 秒 / 前进 30 秒”按钮，本质上也是 seek。
  - 组件建议现在就按“进度 + 可为空的 onSeek”来设计：直播传 null 就是只显示进度，以后接回听不用重写。
- **直播中往回拖（可选，第二阶段）**：既然正在播的节目能从头回听（最多追到比实时晚 1～2 分钟），直播模式下也可以允许往左拖，拖了就切到回听，拖回最右边再切回直播。
- **节目表**
  - 日期选项加上过去 7 天，默认选今天。
  - 已经播完、并且 `ts_in_ng == 0` 的节目可以点，点了从头回听。
  - 不能回听的节目置灰，标“不可回听”；超过 7 天的节目没有数据，自然不会出现。
  - 正在播的节目点一下是听直播，也可以提供“从头听”。
  - 还没播的节目不能点。
  - `WeeklySchedule.kt` 里已经有 `isPast` 的判断（目前只对“当前节目同一天”生效），要改成按真实时间判断。
- **歌曲列表**（`OnAirSongsList.kt`、Web 的歌曲列表）：现在用的是 `noas/{station}/latest`，只有最近的歌。radiko 有没有能按时间段查歌的接口，**未确认**。回听模式下先隐藏，或者提示“回听时不显示”。
- **迷你播放条 / 通知栏 / 锁屏**：显示“回听”标记和节目日期。
- 五种语言的文案（`AppLocalization.kt`、`App.tsx` 里的 i18n）。

## 6. 建议的实现顺序

1. **先定方向（马上就能做）**：这次播放页改版先把进度条做成“只显示进度”，组件接口按“进度 + 可为空的 onSeek”设计，给以后的回听留好位置。同时决定第 1 节的使用条款风险能不能接受，以及要不要做第 3 节的自我限制。
2. **第一阶段：shared 数据层 + Android + 原生界面**（约 4～5 天）
   - `ProgramEntry` 加回听标记，节目表保留过去 7 天；
   - `StreamUrlResolver.buildTimefreeStreamUrl`；
   - `RadioPlayer` 加位置和播完事件；`PlayerViewModel` 加回听模式、`seekTo`，以及“暂停 = 记住位置后停止”；
   - Android 播放器改错误处理和位置上报；
   - 节目表里过去的节目可以点，播放页的进度条可以拖。
   - Android 的 ExoPlayer 对 PROGRAM-DATE-TIME 和直播式 HLS 支持最好，适合先做，用来验证整个交互。
3. **第二阶段：桌面 + Web**（约 2.5～3.5 天）
   - 桌面：VLC 的位置计算和开播位置实测，补上 `playbackFailures`。
   - Web：Worker 的 `timefree-session` 路由和节目表，前端的 `attachStream`、进度条和节目表。
4. **第三阶段：iOS、webProxy、系统媒体控件**（约 3 天）
   - iOS 播放器的位置、结束和失败处理；
   - webProxy 的路由；
   - Android 的 `ForwardingPlayer`、iOS 的 `MPNowPlayingInfoCenter`、Web 的 Media Session，让通知栏和锁屏能拖；
   - 可选的“直播中往回拖”。

合计约 10～12 人·天，第一阶段做完就能在 Android 上完整体验回听。

## 参考

- radiko 帮助：[タイムフリーが聴取できない](https://help.radiko.jp/%E3%82%BF%E3%82%A4%E3%83%A0%E3%83%95%E3%83%AA%E3%83%BC%E3%81%8C%E8%81%B4%E5%8F%96%E3%81%A7%E3%81%8D%E3%81%AA%E3%81%84-67aeb82256dde2ea40fb0417)、[タイムフリー機能は無料ですか？](https://help.radiko.jp/%E3%82%BF%E3%82%A4%E3%83%A0%E3%83%95%E3%83%AA%E3%83%BC%E6%A9%9F%E8%83%BD%E3%81%AF%E7%84%A1%E6%96%99%E3%81%A7%E3%81%99%E3%81%8B%EF%BC%9F-67aeb822b872f9ca816d8519)、[今いるエリアの外にある放送局を聴取するには？](https://faq.radiko.jp/faq/show/30?category_id=5&site_domain=default)
- radiko 官方指南：[聴き逃したラジオ番組を聴ける「タイムフリー」](https://news.radiko.jp/article/edit/1120/)
- タイムフリー30：[INTERNET Watch](https://internet.watch.impress.co.jp/docs/news/1623499.html)、[AV Watch](https://av.watch.impress.co.jp/docs/news/1623363.html)、[PHILE WEB](https://www.phileweb.com/sp/news/d-av/202409/12/61095.html)
- Cloudflare Workers 限制：[Limits](https://developers.cloudflare.com/workers/platform/limits/)
