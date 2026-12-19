// 从タイムフリー拉一段音频：认证 → 回听 master（l=300）→ medialist → 下载 ADTS 分片 → 去掉 ID3 → 拼接 → ffmpeg 只换容器成 m4a。
// 用法：node fetch-clip.mjs <name> <station> <ft> <to> <start yyyyMMddHHmmss> <seconds>
import { execFileSync } from "node:child_process";
import { mkdirSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { authenticate, buildTimefreeStreamUrl } from "./out/radiko-lib.mjs";

const [name, station, ft, to, start, secondsArg] = process.argv.slice(2);
const wanted = Number(secondsArg);
const area = process.env.AREA ?? "JP13";
const outDir = join(import.meta.dirname, "out", "clips");
mkdirSync(outDir, { recursive: true });

const auth = await authenticate(area);
const headers = { "X-Radiko-AuthToken": auth.token, "X-Radiko-AreaId": auth.areaId, "User-Agent": auth.userAgent };
const master = new URL(await buildTimefreeStreamUrl(station, ft, to, start));
master.searchParams.set("l", "300");

const get = async (url) => {
  const res = await fetch(url, { headers });
  if (!res.ok) throw new Error(`${res.status} ${url}`);
  return res;
};

const masterText = await (await get(master)).text();
const mediaUrl = new URL(masterText.split("\n").find((l) => l.trim() && !l.startsWith("#")).trim(), master);
const media = await (await get(mediaUrl)).text();

const segments = [];
let duration = 0;
let pdt = null;
for (const line of media.split("\n").map((l) => l.trim())) {
  if (line.startsWith("#EXTINF:")) duration = Number.parseFloat(line.slice(8));
  else if (line.startsWith("#EXT-X-PROGRAM-DATE-TIME:")) pdt = line.slice(25);
  else if (line && !line.startsWith("#")) {
    segments.push({ url: new URL(line, mediaUrl).toString(), duration, pdt });
    pdt = null;
  }
}

const picked = [];
let total = 0;
for (const seg of segments) {
  if (total >= wanted) break;
  picked.push(seg);
  total += seg.duration;
}
if (picked.length === 0) throw new Error(`medialist 里没有分片：\n${media.slice(0, 500)}`);

// 每个分片开头是 ID3（时间戳），后面是 ADTS 帧。去掉 ID3 再拼。
function stripId3(buf) {
  let offset = 0;
  while (buf.length - offset > 10 && buf.toString("latin1", offset, offset + 3) === "ID3") {
    const size = (buf[offset + 6] << 21) | (buf[offset + 7] << 14) | (buf[offset + 8] << 7) | buf[offset + 9];
    offset += 10 + size;
  }
  return buf.subarray(offset);
}

const parts = [];
for (const seg of picked) {
  parts.push(stripId3(Buffer.from(await (await get(seg.url)).arrayBuffer())));
}
const aacPath = join(outDir, `${name}.aac`);
const m4aPath = join(outDir, `${name}.m4a`);
writeFileSync(aacPath, Buffer.concat(parts));
execFileSync("ffmpeg", ["-y", "-loglevel", "error", "-i", aacPath, "-c", "copy", m4aPath]);

const info = {
  name, station, ft, to, requestedStart: start,
  firstSegmentDate: picked[0].pdt, segments: picked.length, seconds: total,
  segmentSeconds: picked[0].duration, bytes: parts.reduce((n, p) => n + p.length, 0),
};
writeFileSync(join(outDir, `${name}.json`), JSON.stringify(info, null, 2));
console.log(JSON.stringify(info));
