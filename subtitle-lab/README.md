# 字幕样张（subtitle-lab）

日语转写 + 中文翻译的效果测试，对应 `E:\YLY\radikall-subtitles-spec.md`。不属于 App，只在本机跑。

- `keys.env`：Groq 和硅基流动的 key（已加进 .gitignore）
- `out/`：下载的广播音频、转写和翻译结果、对照页（已加进 .gitignore，不要提交：里面是电台节目的录音）

## 步骤

在 `subtitle-lab/` 目录下运行：

1. `../webApp/node_modules/.bin/esbuild radiko-entry.ts --bundle --format=esm --platform=node --outfile=out/radiko-lib.mjs`：把 Worker 的 radiko 认证打包给脚本用
2. `node find-programs.mjs 关键词…`：列出 7 天内能回听的节目
3. `node fetch-clip.mjs <名字> <台> <ft> <to> <起点> <秒数>`：拉一段タイムフリー音频（只换容器成 m4a，不解码）
4. 改 `clips.json`（从哪个原始窗口截多长），然后 `node prepare.mjs`：截片段，从番組表生成 prompt 和术语表
5. `node probe.mjs`：摸清各家接口的实际行为（硅基流动的 key 属于国内站还是国际站、Qwen3-ASR 有没有时间戳、翻译模型能不能关思考），结果写进 `out/results/probe.json`，后面的脚本按它来调
6. `node transcribe.mjs [--clips …] [--asr …]`：转写
   - `--tag prescreen`：粗转原始窗口，结果另存，不覆盖正式结果
   - `--reflag`：不重新请求，用保存的原始返回重新切句、过滤、标接缝重复（改了过滤规则后用）
7. `node translate.mjs [--clips …] [--asr …] [--tr …] [--skip-done]`：翻译。`--skip-done` 跳过已经全部成功的组合，省免费额度
8. `node build-page.mjs`：生成 `out/report.html`。`node serve.mjs` 后打开 http://localhost:8765/ （支持拖动进度）
9. `node stats.mjs`：打印各模型的耗时和覆盖率汇总

第二轮（停顿短段、新 prompt、音乐检测）：

- `providers.mjs` 里 `segmentation: "pause"` 的几个（`groq-turbo-s`、`groq-v3-s-ctx`、`sf-qwen3asr-s`、`sf-qwen3asr-s-ctx`）走统一停顿短段；`promptMode: "ctx"` 是新 prompt（自然句人名 + 上一段结尾），这种必须顺序跑
- `clips.json` 里带 `onlyAsr` 的片段（E-songs）只给列出的模型跑，省 Groq 额度；`musicOnly` 的不翻译
- `labels.json`：音乐检测的人工标注
- 浏览器打开 http://localhost:8765/yamnet.html ：在浏览器里跑 YAMNet，结果存到 `out/results/music/`
- `node eval-music.mjs`：三层音乐检测的漏检 / 误杀；`node eval-seg.mjs`：长段 vs 短段的近似字错率和接缝

没有 key（或者 key 用不了某个模型）的 provider 会自动跳过。填了国内站 key（`SILICONFLOW_CN_API_KEY`）或给国际站充值后，重跑 `probe.mjs`，转写用 `--asr sf-qwen3asr,sf-sensevoice` 只跑新的，翻译加 `--skip-done` 补跑，最后 `build-page.mjs`。

`notes.html` 是写进对照页「汇总与发现」里的结论。

## 音乐标注（重新定 YAMNet 阈值）

**怎么标**：双击 `label.cmd`。它会开一个黑色的服务器窗口，等服务器开好再用默认浏览器打开 http://localhost:8765/label.html 。标注时别关这个窗口，标完再关。不要直接双击 `label.html`：那样取不到片段，也存不了标注。页面一打开就是第一段还没标完的片段：

- 点播放（或按空格）。听到歌开始、结束各按一下 `S`；歌里 DJ 开口说话（压前奏、间奏、尾奏）开始、结束各按一下 `D`
- `N` 跳到下一首（ON AIR 曲表）前 20 秒；`←` `→` 后退 / 前进 5 秒（Shift 是 30 秒）；`1` `2` `3` 是 1× / 1.5× / 2× 速度；`Z` 撤销
- 每按一下都自动保存；一段标完点「这段标完了」。全部标完关掉那个服务器窗口
- jingle、几秒的片头曲、平时垫着背景音乐说话都不用标

**片段**：`label-clips.json` 里列的 3 段，各 30 分钟，`node fetch-label-clips.mjs` 下载到 `out/label/`（m4a + ON AIR 曲表）：

| 片段 | 节目 | ON AIR |
|---|---|---|
| L1-802-tacty | FM802「on-air with TACTY IN THE MORNING」12/16 8:00–8:30 | 10 首 |
| L2-fmj-hot100 | J-WAVE「SAISON CARD TOKIO HOT 100」PART4 12/13 16:00–16:30 | 7 首 |
| L3-fmt-momoclo | TOKYO FM「ももいろクローバーZのハッピー・クローバー！TOP10」12/13 16:00–16:30 | 7 首（日语歌多，Qwen3 非日语兜底抓不到） |

**格式**（`music-labels/<片段>.json`，时间是从片段开头算的秒数，已自动减掉 0.3 s 反应时间）：

```json
{
  "clip": "L1-802-tacty",
  "station": "802", "start": "20261216080000", "firstSegmentDate": "2026-12-15T23:00:00.034Z", "duration": 1800,
  "songs": [[61.2, 302.5], [720.4, 958.1]],
  "talkover": [[61.2, 70.8], [290.3, 302.5]],
  "openSong": null, "openTalk": null,
  "done": true, "lastPosition": 1800, "reactionCompensationSec": 0.3,
  "updatedAt": "2026-12-18T…"
}
```

- `songs`：歌的起止（含 DJ 压着说话的部分）；`talkover`：歌里 DJ 说话的部分。评估时「歌」= songs 减掉 talkover（该丢），talkover 和没标的时间都算说话（该留）
- `openSong` / `openTalk`：按了开始还没按结束的（下次打开接着标）

**算阈值**：先在浏览器里跑一次 YAMNet（已经跑过：`out/results/music/yamnet-L*.json`；换片段时打开 http://localhost:8765/yamnet.html?dir=label&clips=片段名 ），然后 `node tune-yamnet.mjs`：按 App 里同样的方式切段，比较「平均」「峰值」「逐窗」几类规则各丢了多少 DJ 说话、白送了多少秒歌去转写，写进 `out/results/music/tune.json`。「其他」一列里大半是没标的 jingle、节目片头，别只看秒数：`--detail 0.1,0.5 --asr` 逐段列出被丢 / 被送的段并转写核对，`--trim-detail 5,0.05 --asr` 看两头修剪剪掉了什么（转写结果缓存在 `out/results/music/tune-asr-cache.json`，不重复花钱）。12-18 的结论写在 spec 第 4 节。

## v1 Web 原型的本地调试

- `serve.mjs --dev-key`（`.claude/launch.json` 里的 `subtitle-lab-devkey`，端口 8766）：让 http://localhost:5173 的开发页自己取一次 `keys.env` 里的国内站 key（`?which=intl` 取国际站的，测提示），key 不用手抄。只在加了这个参数时有效、只回应这一个来源、只监听本机
- 开发时 `window.__subtitles` 是字幕引擎（看 `chunks`、`cues`、`report()`）
