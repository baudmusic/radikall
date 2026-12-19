/**
 * 音乐检测（YAMNet，MediaPipe Audio Classifier），在 Web Worker 里跑，不卡页面。
 * 只在用户打开字幕时才建这个 Worker；WASM 加载器、WASM、模型第一次从我们自己的域名下载，之后存进 Cache Storage。
 * 每 0.975 s 一个窗口，输出 speech（各种说话类的最大分）、singing（各种唱歌类的最大分）、music。
 */
import { AudioClassifier } from "@mediapipe/tasks-audio";
import { YAMNET_CACHE_PREFIX, type YamnetAsset, type YamnetVariant } from "../yamnetAssets";

export type { YamnetAsset };

const SPEECH = ["Speech", "Child speech, kid speaking", "Conversation", "Narration, monologue", "Shout", "Yell", "Laughter"];
const SING = ["Singing", "Choir", "Male singing", "Female singing", "Child singing", "Synthetic singing", "Rapping", "Humming", "Vocal music", "A capella"];

export interface AssetTiming {
  name: string;
  bytes: number;
  ms: number;
  source: "cache" | "network";
  /** 实际传输的字节（Resource Timing 给得出时；压缩传输时比 bytes 小）。 */
  transferBytes?: number;
  cacheError?: string;
}

export interface YamnetInitInfo {
  /** 用的是带 SIMD 的版本还是不带的（老浏览器）。 */
  variant: YamnetVariant;
  assets: AssetTiming[];
  createMs: number;
  totalMs: number;
  loaderVia: "blob" | "url";
  heapBytes: number | null;
  cacheAvailable: boolean;
}

export interface YamnetWindow {
  /** 窗口开始（秒，相对这次分类的音频开头）。 */
  t: number;
  speech: number;
  singing: number;
  music: number;
}

type InMessage =
  | { type: "init"; cacheName: string; variant: YamnetVariant; loader: YamnetAsset; wasm: YamnetAsset; model: YamnetAsset }
  | { type: "classify"; id: number; pcm: Float32Array; sampleRate: number };

const ctx = self as unknown as {
  postMessage(message: unknown, transfer?: Transferable[]): void;
  onmessage: ((event: MessageEvent<InMessage>) => void) | null;
};

let classifier: AudioClassifier | null = null;

ctx.onmessage = (event) => {
  const message = event.data;
  if (message.type === "init") {
    init(message).then(
      (info) => ctx.postMessage({ type: "ready", info }),
      (error: unknown) => ctx.postMessage({ type: "error", message: describe(error) }),
    );
  } else if (message.type === "classify") {
    try {
      if (classifier == null) throw new Error("YAMNet 还没加载");
      const t0 = performance.now();
      const results = classifier.classify(message.pcm, message.sampleRate);
      const windows: YamnetWindow[] = results.map((result) => {
        const scores = new Map<string, number>();
        for (const category of result.classifications[0]?.categories ?? []) {
          scores.set(category.categoryName, category.score);
        }
        const pick = (names: string[]) => Math.max(0, ...names.map((name) => scores.get(name) ?? 0));
        return {
          t: (result.timestampMs ?? 0) / 1000,
          speech: round(pick(SPEECH)),
          singing: round(pick(SING)),
          music: round(scores.get("Music") ?? 0),
        };
      });
      ctx.postMessage({ type: "result", id: message.id, windows, ms: performance.now() - t0, heapBytes: findHeapBytes(classifier) });
    } catch (error) {
      ctx.postMessage({ type: "result", id: message.id, error: describe(error) });
    }
  }
};

async function init(message: Extract<InMessage, { type: "init" }>): Promise<YamnetInitInfo> {
  const t0 = performance.now();
  let cache: Cache | null = null;
  try {
    cache = await caches.open(message.cacheName);
    // 换了 MediaPipe 版本后旧缓存（v1 是 1.4.0，28 MB）没用了，删掉腾地方。
    for (const name of await caches.keys()) {
      if (name.startsWith(YAMNET_CACHE_PREFIX) && name !== message.cacheName) await caches.delete(name);
    }
  } catch {
    cache = null; // 非安全上下文、或者存储被禁用时没有 Cache Storage，每次都从网络下载。
  }
  const assets: AssetTiming[] = [];
  const loader = await loadAsset(message.loader, cache, assets);
  const wasm = await loadAsset(message.wasm, cache, assets);
  const model = await loadAsset(message.model, cache, assets);

  const wasmUrl = URL.createObjectURL(new Blob([wasm], { type: "application/wasm" }));
  // 无 SIMD 版的加载器是普通脚本（没有 module 版）：补上 module 版末尾那几句，让 import() 之后 MediaPipe 找得到 ModuleFactory，
  // WASM 里调用的 custom_dbg 也有定义。
  const globals = "globalThis.ModuleFactory = ModuleFactory; globalThis.custom_dbg = console.warn.bind(console);";
  const loaderSource = message.variant === "nosimd"
    ? [loader, `\n;${globals}\nexport default ModuleFactory;\n`]
    : [loader];
  const loaderBlobUrl = URL.createObjectURL(new Blob(loaderSource, { type: "text/javascript" }));
  const options = { baseOptions: { modelAssetBuffer: new Uint8Array(model) }, maxResults: -1 };
  const t1 = performance.now();
  let loaderVia: "blob" | "url" = "blob";
  try {
    classifier = await AudioClassifier.createFromOptions({ wasmLoaderPath: loaderBlobUrl, wasmBinaryPath: wasmUrl }, options);
  } catch (error) {
    // WASM 本身编译不了（指令不支持）时换加载器也没用，直接报出去。
    if (/CompileError|WebAssembly/i.test(describe(error))) throw error;
    // 有的浏览器不允许从 blob: 地址 import 模块：加载器改用原地址（走 HTTP 缓存），WASM 仍然用 Cache Storage 里的。
    console.warn("YAMNet: blob 加载器失败，改用原地址", error);
    loaderVia = "url";
    if (message.variant === "nosimd") {
      // 普通脚本 import 进来不会设全局的 ModuleFactory：用间接 eval 在全局作用域里跑，再让 MediaPipe 跳过加载器。
      (0, eval)(`${new TextDecoder().decode(loader)}\n;${globals}`);
      classifier = await AudioClassifier.createFromOptions({ wasmLoaderPath: "", wasmBinaryPath: wasmUrl }, options);
    } else {
      classifier = await AudioClassifier.createFromOptions({ wasmLoaderPath: message.loader.url, wasmBinaryPath: wasmUrl }, options);
    }
  }
  const createMs = performance.now() - t1;
  URL.revokeObjectURL(wasmUrl);
  URL.revokeObjectURL(loaderBlobUrl);
  return { variant: message.variant, assets, createMs, totalMs: performance.now() - t0, loaderVia, heapBytes: findHeapBytes(classifier), cacheAvailable: cache != null };
}

async function loadAsset(asset: YamnetAsset, cache: Cache | null, timings: AssetTiming[]): Promise<ArrayBuffer> {
  const t0 = performance.now();
  if (cache != null) {
    const hit = await cache.match(asset.url);
    if (hit != null) {
      const bytes = await hit.arrayBuffer();
      timings.push({ name: asset.name, bytes: bytes.byteLength, ms: performance.now() - t0, source: "cache" });
      return bytes;
    }
  }
  const response = await fetch(asset.url);
  if (!response.ok || response.body == null) {
    throw new Error(`下载 ${asset.name} 失败：HTTP ${response.status}`);
  }
  const reader = response.body.getReader();
  const parts: Uint8Array[] = [];
  let received = 0;
  let lastReport = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    parts.push(value);
    received += value.length;
    const now = performance.now();
    if (now - lastReport > 150) {
      lastReport = now;
      ctx.postMessage({ type: "progress", name: asset.name, received, total: asset.size });
    }
  }
  ctx.postMessage({ type: "progress", name: asset.name, received, total: asset.size });
  const bytes = new Uint8Array(received);
  let offset = 0;
  for (const part of parts) {
    bytes.set(part, offset);
    offset += part.length;
  }
  const timing: AssetTiming = { name: asset.name, bytes: received, ms: performance.now() - t0, source: "network" };
  const entry = performance.getEntriesByName(new URL(asset.url, location.href).toString()).pop() as PerformanceResourceTiming | undefined;
  if (entry != null) {
    // 0 或者只有几百字节：浏览器 HTTP 缓存（304 重新验证）；诊断里据此区分真下载和缓存。
    timing.transferBytes = entry.transferSize;
  }
  if (cache != null) {
    try {
      await cache.put(asset.url, new Response(bytes, { headers: { "Content-Type": response.headers.get("content-type") ?? "application/octet-stream" } }));
    } catch (error) {
      timing.cacheError = describe(error); // 存储空间不够（iOS 上可能）时照样能用，只是下次还要下载。
    }
  }
  timings.push(timing);
  return bytes.buffer;
}

/** MediaPipe 没有公开 WASM 内存大小；在对象图里找带 HEAPU8 的那个模块（只用来记诊断）。 */
function findHeapBytes(root: unknown): number | null {
  const seen = new Set<unknown>();
  const queue: { value: unknown; depth: number }[] = [{ value: root, depth: 0 }];
  while (queue.length > 0) {
    const { value, depth } = queue.shift()!;
    if (value == null || typeof value !== "object" || seen.has(value)) continue;
    seen.add(value);
    const heap = (value as { HEAPU8?: unknown }).HEAPU8;
    if (heap instanceof Uint8Array) return heap.length;
    if (depth >= 3) continue;
    for (const key of Object.keys(value)) {
      const child = (value as Record<string, unknown>)[key];
      if (child != null && typeof child === "object" && !ArrayBuffer.isView(child)) queue.push({ value: child, depth: depth + 1 });
    }
  }
  return null;
}

const round = (n: number) => Math.round(n * 1000) / 1000;

function describe(error: unknown): string {
  if (error instanceof Error) return `${error.name}: ${error.message}`;
  return String(error);
}
