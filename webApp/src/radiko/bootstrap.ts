import { api } from "../api/client";
import type { BootstrapResponse } from "../types";
import { finishBootstrap } from "./stations";

/**
 * 启动资料（电台、地区、大区）。放在静态文件 /bootstrap.json 里（scripts/copy-bootstrap.mjs 生成，随网页预缓存），不占 Worker 的次数。
 * 特供版那个地址由 Worker 回，多一个台。文件没有、不对时（比如本地没生成）再问 /api/bootstrap。
 */
export async function loadBootstrapData(): Promise<BootstrapResponse> {
  try {
    const response = await fetch("/bootstrap.json");
    if (response.ok) {
      const data = (await response.json()) as BootstrapResponse;
      if (Array.isArray(data.stations) && data.stations.length > 0) return finishBootstrap(data);
    }
  } catch {
    // 下面还有一条路。
  }
  return api.getBootstrap();
}
