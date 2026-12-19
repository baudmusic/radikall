// 本地预览 out/ 目录：支持 Range 请求，音频才能拖动。用法：node serve.mjs [端口]
import { createReadStream, existsSync, mkdirSync, readFileSync, statSync, writeFileSync } from "node:fs";
import { spawn } from "node:child_process";
import { createServer } from "node:http";
import { extname, join, normalize } from "node:path";
import { LAB, loadKeys, OUT, RESULTS_DIR } from "./lib.mjs";

const port = Number(process.argv[2] ?? 8765);
// --dev-key：让本地的 Web 开发页（localhost:5173）取一次硅基流动国内站的 key 存进它自己的 localStorage，
// 这样测试字幕时 key 不用手抄、也不会出现在聊天记录里。只在加了这个参数时有效、只回应这一个来源、只监听本机。
const devKey = process.argv.includes("--dev-key");
const DEV_ORIGIN = "http://localhost:5173";
const LABELS_DIR = join(LAB, "music-labels");
const types = { ".html": "text/html; charset=utf-8", ".m4a": "audio/mp4", ".json": "application/json", ".js": "text/javascript" };

const server = createServer((req, res) => {
  const url = new URL(req.url, "http://x");
  if (url.pathname === "/dev-key") {
    if (!devKey || req.headers.origin !== DEV_ORIGIN) {
      res.writeHead(403).end("forbidden");
      return;
    }
    // which=intl：国际站的 key（测「国际站 key 要提示改用国内站」那条分支）。
    const keys = loadKeys();
    const key = (url.searchParams.get("which") === "intl" ? keys.SILICONFLOW_API_KEY : keys.SILICONFLOW_CN_API_KEY) ?? "";
    res.writeHead(key ? 200 : 404, { "Access-Control-Allow-Origin": DEV_ORIGIN, "Content-Type": "text/plain", "Cache-Control": "no-store" }).end(key);
    return;
  }
  // yamnet.html 把浏览器里算出的分类结果 POST 回来存盘（只收字母数字和连字符的文件名）。
  if (req.method === "POST" && url.pathname === "/save") {
    const name = url.searchParams.get("name") ?? "";
    if (!/^[A-Za-z0-9-]+$/.test(name)) {
      res.writeHead(400).end("bad name");
      return;
    }
    let body = "";
    req.on("data", (d) => (body += d));
    req.on("end", () => {
      mkdirSync(join(RESULTS_DIR, "music"), { recursive: true });
      writeFileSync(join(RESULTS_DIR, "music", `${name}.json`), body);
      res.writeHead(200).end("ok");
    });
    return;
  }
  // 音乐标注页（label.html）：片段列表 + 已有标注；每按一下就 POST 回来存到 music-labels/。
  if (url.pathname === "/label-list") {
    const clips = JSON.parse(readFileSync(join(LAB, "label-clips.json"), "utf8"))
      .map((clip) => {
        const metaPath = join(OUT, "label", `${clip.name}.json`);
        const labelPath = join(LABELS_DIR, `${clip.name}.json`);
        return {
          ...clip,
          ...(existsSync(metaPath) ? JSON.parse(readFileSync(metaPath, "utf8")) : {}),
          label: existsSync(labelPath) ? JSON.parse(readFileSync(labelPath, "utf8")) : null,
        };
      })
      .filter((clip) => existsSync(join(OUT, "label", `${clip.name}.m4a`)));
    res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" }).end(JSON.stringify(clips));
    return;
  }
  if (req.method === "POST" && url.pathname === "/save-label") {
    const name = url.searchParams.get("name") ?? "";
    if (!/^[A-Za-z0-9-]+$/.test(name)) {
      res.writeHead(400).end("bad name");
      return;
    }
    let body = "";
    req.on("data", (d) => (body += d));
    req.on("end", () => {
      try {
        JSON.parse(body); // 不是 JSON 就不覆盖原文件
      } catch {
        res.writeHead(400).end("bad json");
        return;
      }
      mkdirSync(LABELS_DIR, { recursive: true });
      writeFileSync(join(LABELS_DIR, `${name}.json`), body);
      res.writeHead(200).end("ok");
    });
    return;
  }
  const path = normalize(decodeURIComponent(url.pathname)).replace(/^([/\\])+/, "");
  if (path === "yamnet.html" || path === "label.html") {
    res.writeHead(200, { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store" });
    createReadStream(join(LAB, path)).pipe(res);
    return;
  }
  const file = join(OUT, path === "" || path === "." ? "report.html" : path);
  if (!file.startsWith(OUT) || !existsSync(file) || statSync(file).isDirectory()) {
    res.writeHead(404).end("not found");
    return;
  }
  const size = statSync(file).size;
  const headers = { "Content-Type": types[extname(file)] ?? "application/octet-stream", "Accept-Ranges": "bytes", "Cache-Control": "no-store" };
  const m = req.headers.range?.match(/bytes=(\d*)-(\d*)/);
  if (m) {
    const start = m[1] ? Number(m[1]) : size - Number(m[2]);
    const end = m[1] && m[2] ? Number(m[2]) : size - 1;
    res.writeHead(206, { ...headers, "Content-Range": `bytes ${start}-${end}/${size}`, "Content-Length": end - start + 1 });
    createReadStream(file, { start, end }).pipe(res);
  } else {
    res.writeHead(200, { ...headers, "Content-Length": size });
    createReadStream(file).pipe(res);
  }
});

// --open（label.cmd 用）：端口开好以后再用默认浏览器打开标注页；端口已经有标注服务器在跑时直接打开它。
const openLabelPage = () => {
  if (process.argv.includes("--open")) spawn("explorer.exe", [`http://localhost:${port}/label.html`], { detached: true, stdio: "ignore" }).unref();
};
server.on("error", (error) => {
  if (error.code === "EADDRINUSE" && process.argv.includes("--open")) {
    console.log(`端口 ${port} 上已经有标注服务器在运行，直接打开标注页。`);
    openLabelPage();
    setTimeout(() => process.exit(0), 500);
    return;
  }
  throw error;
});
server.listen(port, "127.0.0.1", () => {
  console.log(`http://localhost:${port}/`);
  if (process.argv.includes("--open")) {
    console.log(`音乐标注页：http://localhost:${port}/label.html`);
    console.log("标注时别关这个窗口；标完了关掉它就行。");
  }
  openLabelPage();
});
