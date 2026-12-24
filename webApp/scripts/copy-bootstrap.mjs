// 启动资料（电台、地区、大区）做成静态文件 public/bootstrap.json：静态文件不算 Worker 的请求次数。
// 从 worker/generated/worker-data.json 里只拿 bootstrap 这一块，密钥和定位坐标不能带出去。dev / build 前运行，文件不进仓库。
import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const { bootstrap } = JSON.parse(readFileSync(join(root, "worker", "generated", "worker-data.json"), "utf8"));
if (!Array.isArray(bootstrap?.stations) || bootstrap.stations.length === 0) {
  throw new Error("worker/generated/worker-data.json 里没有电台：先运行 npm run generate:worker-data");
}
writeFileSync(join(root, "public", "bootstrap.json"), JSON.stringify(bootstrap), "utf8");
