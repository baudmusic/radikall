// 复用 Worker 里现成的 radiko 认证和回听地址逻辑，打包给本地 Node 脚本用（见 fetch-clip.mjs）。
export { authenticate } from "../webApp/worker/src/auth";
export { buildTimefreeStreamUrl } from "../webApp/worker/src/stream";
