// 字幕的音乐检测（YAMNet）要用 MediaPipe 的 WASM。文件不进仓库：每次 dev / build 前从 node_modules 拷到
// public/subtitles/mediapipe/<版本>/（已在 .gitignore），由我们自己的域名提供（storage.googleapis.com、jsdelivr 在大陆不稳）。
// 只在用户打开字幕时才会下载，PWA 不预缓存它们（vite.config.ts 的 globIgnores）。
// 版本号和文件大小要和 src/subtitles/yamnetAssets.ts 一致，不一致就报错停下（为什么固定 1.1.1 见那个文件）。
import { copyFileSync, existsSync, mkdirSync, readdirSync, readFileSync, rmSync, statSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const pkgDir = join(root, "node_modules", "@mediapipe", "tasks-audio");
if (!existsSync(join(pkgDir, "package.json"))) {
  throw new Error(`缺少 ${pkgDir}：先在 webApp 里 npm install`);
}
const version = JSON.parse(readFileSync(join(pkgDir, "package.json"), "utf8")).version;
const assetsTs = readFileSync(join(root, "src", "subtitles", "yamnetAssets.ts"), "utf8");
if (!assetsTs.includes(`MEDIAPIPE_VERSION = "${version}"`)) {
  throw new Error(`装的 @mediapipe/tasks-audio 是 ${version}，和 src/subtitles/yamnetAssets.ts 的 MEDIAPIPE_VERSION 不一致`);
}
const expected = new Map([...assetsTs.matchAll(/(audio_wasm_[a-z_]+\.(?:js|wasm))`, size: ([\d_]+)/g)].map((m) => [m[1], Number(m[2].replaceAll("_", ""))]));

const from = join(pkgDir, "wasm");
const parent = join(root, "public", "subtitles", "mediapipe");
const to = join(parent, version);
mkdirSync(to, { recursive: true });

// 删掉旧版本留下的文件（这个目录只放这个脚本拷来的东西），免得一起部署出去。
for (const entry of readdirSync(parent)) {
  if (entry !== version) {
    rmSync(join(parent, entry), { recursive: true, force: true });
    console.log(`removed old public/subtitles/mediapipe/${entry}`);
  }
}

for (const [name, size] of expected) {
  const src = join(from, name);
  const dst = join(to, name);
  if (!existsSync(src)) throw new Error(`缺少 ${src}`);
  if (statSync(src).size !== size) {
    throw new Error(`${name} 实际 ${statSync(src).size} 字节，yamnetAssets.ts 里写的是 ${size}：更新那里的 size`);
  }
  if (existsSync(dst) && statSync(dst).size === size && statSync(dst).mtimeMs >= statSync(src).mtimeMs) continue;
  copyFileSync(src, dst);
  console.log(`copied ${version}/${name} (${(size / 1e6).toFixed(1)} MB)`);
}
if (expected.size !== 4) throw new Error(`yamnetAssets.ts 里应该有 4 个 WASM 文件，只找到 ${expected.size} 个`);
