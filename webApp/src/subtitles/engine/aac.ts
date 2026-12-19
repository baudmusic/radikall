/**
 * radiko 的 HLS 分片：开头是 ID3（时间戳），后面是 ADTS 封装的 HE-AAC（头里写的是 AAC-LC 24 kHz 立体声，SBR 隐式）。
 * 这里只拆帧、换容器（ADTS → m4a），不解码：上传给 ASR 的是原始 AAC 帧，一小时约 22 MB；转成 WAV 要 115 MB。
 * 浏览器里没找到合适的现成 muxer（mp4-muxer 已停更、要配 WebCodecs；Mediabunny 太大），单轨 AAC 的 m4a 结构很简单，自己写。
 */

export interface AacConfig {
  /** MPEG-4 audio object type（ADTS 的 profile + 1，radiko 是 2 = AAC-LC）。 */
  objectType: number;
  samplingIndex: number;
  sampleRate: number;
  channels: number;
}

export interface AacFrame {
  /** 这一帧开始的真实时间（毫秒，来自分片的 EXT-X-PROGRAM-DATE-TIME）。 */
  t: number;
  /** 去掉 ADTS 头的原始 AAC 数据。 */
  data: Uint8Array;
}

const SAMPLE_RATES = [96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350];

/** 每帧 1024 个采样，按 ADTS 头里的采样率算（radiko：1024 / 24000 = 42.67 ms）。 */
export function frameMillis(config: AacConfig): number {
  return (1024 / config.sampleRate) * 1000;
}

function skipId3(buf: Uint8Array): number {
  let offset = 0;
  while (buf.length - offset > 10 && buf[offset] === 0x49 && buf[offset + 1] === 0x44 && buf[offset + 2] === 0x33) {
    const size = ((buf[offset + 6] & 0x7f) << 21) | ((buf[offset + 7] & 0x7f) << 14) | ((buf[offset + 8] & 0x7f) << 7) | (buf[offset + 9] & 0x7f);
    const footer = (buf[offset + 5] & 0x10) !== 0 ? 10 : 0;
    offset += 10 + size + footer;
  }
  return offset;
}

/** 拆出一个分片里的所有 ADTS 帧。 */
export function parseAdts(buf: Uint8Array): { config: AacConfig | null; payloads: Uint8Array[] } {
  let offset = skipId3(buf);
  const payloads: Uint8Array[] = [];
  let config: AacConfig | null = null;
  while (offset + 7 <= buf.length) {
    // 同步字 0xFFF，layer 必须是 00。对不上就往后找下一个同步字。
    if (buf[offset] !== 0xff || (buf[offset + 1] & 0xf6) !== 0xf0) {
      offset += 1;
      continue;
    }
    const protectionAbsent = buf[offset + 1] & 1;
    const profile = (buf[offset + 2] >> 6) & 3;
    const samplingIndex = (buf[offset + 2] >> 2) & 15;
    const channels = ((buf[offset + 2] & 1) << 2) | (buf[offset + 3] >> 6);
    const length = ((buf[offset + 3] & 3) << 11) | (buf[offset + 4] << 3) | (buf[offset + 5] >> 5);
    const header = protectionAbsent ? 7 : 9;
    if (length < header || offset + length > buf.length) {
      break;
    }
    config ??= { objectType: profile + 1, samplingIndex, sampleRate: SAMPLE_RATES[samplingIndex] ?? 24000, channels };
    payloads.push(buf.subarray(offset + header, offset + length));
    offset += length;
  }
  return { config, payloads };
}

// ───────────── m4a（ISO BMFF）─────────────

type Bytes = Uint8Array | number[];

function concat(parts: Bytes[]): Uint8Array {
  let length = 0;
  for (const part of parts) length += part.length;
  const out = new Uint8Array(length);
  let offset = 0;
  for (const part of parts) {
    out.set(part, offset);
    offset += part.length;
  }
  return out;
}

const u32 = (n: number): number[] => [(n >>> 24) & 255, (n >>> 16) & 255, (n >>> 8) & 255, n & 255];
const u16 = (n: number): number[] => [(n >>> 8) & 255, n & 255];
const ascii = (s: string): number[] => Array.from(s, (c) => c.charCodeAt(0));

function box(type: string, ...parts: Bytes[]): Uint8Array {
  const body = concat(parts);
  return concat([u32(body.length + 8), ascii(type), body]);
}

function fullBox(type: string, version: number, flags: number, ...parts: Bytes[]): Uint8Array {
  return box(type, [version, (flags >>> 16) & 255, (flags >>> 8) & 255, flags & 255], ...parts);
}

/** MPEG-4 描述符，长度按 ffmpeg 的写法用 4 字节扩展形式。 */
function descriptor(tag: number, body: Bytes): number[] {
  const n = body.length;
  return [tag, 0x80 | ((n >>> 21) & 0x7f), 0x80 | ((n >>> 14) & 0x7f), 0x80 | ((n >>> 7) & 0x7f), n & 0x7f, ...body];
}

const MATRIX = [0x00010000, 0, 0, 0, 0x00010000, 0, 0, 0, 0x40000000].flatMap(u32);

/** 把一串 AAC 帧封装成 m4a（ftyp + moov + mdat，单轨、不分片）。 */
export function muxM4a(config: AacConfig, frames: readonly AacFrame[]): Uint8Array {
  const count = frames.length;
  const timescale = config.sampleRate;
  const duration = count * 1024;
  // AudioSpecificConfig：object type（5 位）+ 采样率序号（4 位）+ 声道（4 位）+ GASpecificConfig 三个 0。
  const asc = [
    (config.objectType << 3) | (config.samplingIndex >> 1),
    ((config.samplingIndex & 1) << 7) | (config.channels << 3),
  ];
  let bytes = 0;
  for (const frame of frames) bytes += frame.data.length;
  const seconds = Math.max(duration / timescale, 0.001);
  const avgBitrate = Math.round((bytes * 8) / seconds);

  const esds = fullBox(
    "esds", 0, 0,
    descriptor(0x03, [
      ...u16(1), 0x00,
      ...descriptor(0x04, [0x40, 0x15, 0x00, 0x18, 0x00, ...u32(avgBitrate * 2), ...u32(avgBitrate), ...descriptor(0x05, asc)]),
      ...descriptor(0x06, [0x02]),
    ]),
  );
  const mp4a = box(
    "mp4a",
    [0, 0, 0, 0, 0, 0], u16(1),
    u32(0), u32(0),
    u16(config.channels), u16(16), u16(0), u16(0),
    u32(config.sampleRate * 65536),
    esds,
  );
  const sizes: number[] = [];
  for (const frame of frames) sizes.push(...u32(frame.data.length));

  const ftyp = box("ftyp", ascii("M4A "), u32(0x200), ascii("M4A "), ascii("isom"), ascii("iso2"), ascii("mp42"));
  const buildMoov = (chunkOffset: number) => box(
    "moov",
    fullBox("mvhd", 0, 0, u32(0), u32(0), u32(timescale), u32(duration), u32(0x00010000), u16(0x0100), u16(0), u32(0), u32(0), MATRIX, new Array(24).fill(0), u32(2)),
    box(
      "trak",
      fullBox("tkhd", 0, 3, u32(0), u32(0), u32(1), u32(0), u32(duration), u32(0), u32(0), u16(0), u16(0), u16(0x0100), u16(0), MATRIX, u32(0), u32(0)),
      box(
        "mdia",
        fullBox("mdhd", 0, 0, u32(0), u32(0), u32(timescale), u32(duration), u16(0x55c4), u16(0)),
        fullBox("hdlr", 0, 0, u32(0), ascii("soun"), u32(0), u32(0), u32(0), ascii("SoundHandler"), [0]),
        box(
          "minf",
          fullBox("smhd", 0, 0, u16(0), u16(0)),
          box("dinf", fullBox("dref", 0, 0, u32(1), fullBox("url ", 0, 1))),
          box(
            "stbl",
            fullBox("stsd", 0, 0, u32(1), mp4a),
            fullBox("stts", 0, 0, u32(1), u32(count), u32(1024)),
            fullBox("stsc", 0, 0, u32(1), u32(1), u32(count), u32(1)),
            fullBox("stsz", 0, 0, u32(0), u32(count), sizes),
            fullBox("stco", 0, 0, u32(1), u32(chunkOffset)),
          ),
        ),
      ),
    ),
  );
  // moov 的长度和 chunkOffset 的值无关，先算一遍长度再填真实偏移。
  const moovLength = buildMoov(0).length;
  const moov = buildMoov(ftyp.length + moovLength + 8);
  const mdatHeader = concat([u32(bytes + 8), ascii("mdat")]);
  return concat([ftyp, moov, mdatHeader, ...frames.map((frame) => frame.data)]);
}

/** 重新加上 ADTS 头（诊断用：m4a 解不开时试试裸 ADTS 能不能解）。 */
export function muxAdts(config: AacConfig, frames: readonly AacFrame[]): Uint8Array {
  const parts: Uint8Array[] = [];
  for (const frame of frames) {
    const length = frame.data.length + 7;
    const header = new Uint8Array([
      0xff,
      0xf1,
      ((config.objectType - 1) << 6) | (config.samplingIndex << 2) | ((config.channels >> 2) & 1),
      ((config.channels & 3) << 6) | ((length >> 11) & 3),
      (length >> 3) & 0xff,
      ((length & 7) << 5) | 0x1f,
      0xfc,
    ]);
    parts.push(header, frame.data);
  }
  return concat(parts);
}
