/**
 * 音乐检测（YAMNet）的静态文件。设置页（查缓存、显示大小）和字幕引擎都用，所以单独放，不进引擎 chunk。
 *
 * MediaPipe 固定用 1.1.1：1.2 起 WASM 从 6.7 MB 涨到 22 MB，去掉了不带 SIMD 的版本，
 * 1.4 的 WASM 还用了 relaxed SIMD 指令，iPhone Safari 编译不了（12-19 实测：
 * 「relaxed simd instructions not supported」）。1.1.1 的 SIMD 版只用普通 SIMD（iOS 16.4 起支持），
 * 更老的浏览器用它自带的无 SIMD 版。
 * 换版本时改这里；scripts/copy-mediapipe.mjs 会核对版本号和文件大小，对不上就停下。
 * 文件放在带版本号的目录里，缓存名也跟着换，免得旧版缓存的 WASM 配上新版加载器。
 */
export const MEDIAPIPE_VERSION = "1.1.1";
const base = `/subtitles/mediapipe/${MEDIAPIPE_VERSION}`;

export const YAMNET_CACHE = "radikall-subtitles-yamnet-v2";
export const YAMNET_CACHE_PREFIX = "radikall-subtitles-yamnet-";

export interface YamnetAsset {
  name: string;
  url: string;
  /** 文件的真实大小（压缩传输时 content-length 不是它），用来算下载进度。 */
  size: number;
}

export type YamnetVariant = "simd" | "nosimd";

export const YAMNET_BUILDS: Record<YamnetVariant, { loader: YamnetAsset; wasm: YamnetAsset }> = {
  simd: {
    loader: { name: "loader", url: `${base}/audio_wasm_module_internal.js`, size: 256_934 },
    wasm: { name: "wasm", url: `${base}/audio_wasm_module_internal.wasm`, size: 6_707_067 },
  },
  nosimd: {
    loader: { name: "loader", url: `${base}/audio_wasm_nosimd_internal.js`, size: 256_700 },
    wasm: { name: "wasm", url: `${base}/audio_wasm_nosimd_internal.wasm`, size: 6_562_150 },
  },
};

export const YAMNET_MODEL: YamnetAsset = { name: "model", url: "/subtitles/yamnet.tflite", size: 4_126_810 };

/** 带 SIMD 的版本（约 11 MB）的总大小；设置页显示用。 */
export const YAMNET_DOWNLOAD_BYTES = YAMNET_BUILDS.simd.loader.size + YAMNET_BUILDS.simd.wasm.size + YAMNET_MODEL.size;

/** 一个只含一条 SIMD 指令的最小 WASM 模块（同 wasm-feature-detect）：能通过校验就支持 SIMD。 */
const SIMD_PROBE = new Uint8Array([0, 97, 115, 109, 1, 0, 0, 0, 1, 5, 1, 96, 0, 1, 123, 3, 2, 1, 0, 10, 10, 1, 8, 0, 65, 0, 253, 15, 253, 98, 11]);

/** 选哪个版本。localStorage 里 radikall.subtitles.yamnetVariant 可以强制指定（真机上排查用）。 */
export function pickYamnetVariant(): YamnetVariant {
  try {
    const forced = localStorage.getItem("radikall.subtitles.yamnetVariant");
    if (forced === "simd" || forced === "nosimd") return forced;
  } catch {
    // 拿不到 localStorage 就按检测结果。
  }
  try {
    return WebAssembly.validate(SIMD_PROBE) ? "simd" : "nosimd";
  } catch {
    return "nosimd";
  }
}
