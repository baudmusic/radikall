// 下载标注用的长片段（每段 30 分钟，音乐多、DJ 常压着前奏说话），连同 ON AIR 曲表（标注页「跳到下一首」用）。
// 回听一次最多给 300 s（l=300），这里按 300 s 一窗循环拼起来；ADTS 只换容器成 m4a，不解码。
// 用法：node fetch-label-clips.mjs            （下载 label-clips.json 里还没下载的）
import { execFileSync } from "node:child_process";
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { authenticate, buildTimefreeStreamUrl } from "./out/radiko-lib.mjs";

const LAB = import.meta.dirname;
const outDir = join(LAB, "out", "label");
mkdirSync(outDir, { recursive: true });
const clips = JSON.parse(readFileSync(join(LAB, "label-clips.json"), "utf8"));

const toMs = (s) => Date.parse(`${s.slice(0, 4)}-${s.slice(4, 6)}-${s.slice(6, 8)}T${s.slice(8, 10)}:${s.slice(10, 12)}:${s.slice(12, 14) || "00"}+09:00`);
const stamp = (ms) => new Date(ms + 9 * 3600e3).toISOString().replace(/[-:T]/g, "").slice(0, 14);
const iso = (ms) => new Date(ms + 9 * 3600e3).toISOString().slice(0, 19) + "+09:00";

function stripId3(buf) {
  let offset = 0;
  while (buf.length - offset > 10 && buf.toString("latin1", offset, offset + 3) === "ID3") {
    const size = (buf[offset + 6] << 21) | (buf[offset + 7] << 14) | (buf[offset + 8] << 7) | buf[offset + 9];
    offset += 10 + size;
  }
  return buf.subarray(offset);
}

for (const clip of clips) {
  const m4aPath = join(outDir, `${clip.name}.m4a`);
  if (existsSync(m4aPath)) {
    console.log(`${clip.name}: 已有，跳过`);
    continue;
  }
  const auth = await authenticate(clip.area ?? "JP13");
  const headers = { "X-Radiko-AuthToken": auth.token, "X-Radiko-AreaId": auth.areaId, "User-Agent": auth.userAgent };
  const get = async (url) => {
    const res = await fetch(url, { headers });
    if (!res.ok) throw new Error(`${res.status} ${url}`);
    return res;
  };
  const startMs = toMs(clip.start);
  const endMs = startMs + clip.seconds * 1000;
  const parts = [];
  let firstPdt = null;
  for (let seek = startMs; seek < endMs; seek += 300_000) {
    const master = new URL(await buildTimefreeStreamUrl(clip.station, clip.ft, clip.to, stamp(seek)));
    master.searchParams.set("l", "300");
    const masterText = await (await get(master)).text();
    const mediaUrl = new URL(masterText.split("\n").find((l) => l.trim() && !l.startsWith("#")).trim(), master);
    const media = await (await get(mediaUrl)).text();
    let pdt = null;
    const segments = [];
    for (const line of media.split("\n").map((l) => l.trim())) {
      if (line.startsWith("#EXT-X-PROGRAM-DATE-TIME:")) pdt = Date.parse(line.slice(25));
      else if (line && !line.startsWith("#")) {
        segments.push({ url: new URL(line, mediaUrl).toString(), pdt });
        pdt = null;
      }
    }
    // 只要这一窗自己的 300 s（下一窗从 seek + 300 s 开始）。
    const mine = segments.filter((s) => s.pdt == null || (s.pdt >= seek - 500 && s.pdt < Math.min(seek + 300_000, endMs) - 500));
    for (const seg of mine) {
      firstPdt ??= seg.pdt;
      parts.push(stripId3(Buffer.from(await (await get(seg.url)).arrayBuffer())));
    }
    process.stdout.write(`${clip.name}: ${Math.round((seek + 300_000 - startMs) / 1000)} s\r`);
  }
  const aacPath = join(outDir, `${clip.name}.aac`);
  writeFileSync(aacPath, Buffer.concat(parts));
  execFileSync("ffmpeg", ["-y", "-loglevel", "error", "-i", aacPath, "-c", "copy", m4aPath]);
  const duration = Number(execFileSync("ffprobe", ["-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", m4aPath]).toString().trim());

  // ON AIR 曲（只有开始时间、精确到分钟）：标注页用来「跳到下一首前面」。
  const u = new URL(`https://api.radiko.jp/music/api/v1/noas/${clip.station}`);
  u.searchParams.set("start_time_gte", iso(startMs - 5 * 60_000));
  u.searchParams.set("end_time_lt", iso(endMs + 60_000));
  const data = (await (await fetch(u)).json()).data ?? [];
  const songs = data
    .map((d) => ({ t: (Date.parse(d.displayed_start_time) - (firstPdt ?? startMs)) / 1000, title: d.title, artist: d.artist_name }))
    .filter((s) => s.t > -300 && s.t < duration)
    .sort((a, b) => a.t - b.t);

  const meta = { ...clip, firstSegmentDate: firstPdt != null ? new Date(firstPdt).toISOString() : null, duration, songs };
  writeFileSync(join(outDir, `${clip.name}.json`), JSON.stringify(meta, null, 2));
  console.log(`${clip.name}: ${duration.toFixed(0)} s，ON AIR ${songs.length} 首`);
}
