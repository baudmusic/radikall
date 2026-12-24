import { api } from "../api/client";
import type { AreaNowPlayingResponse } from "../types";
import { directFetch, directFirst } from "./direct";
import { buildAreaNowPlayingResponse, parseAreaNowFeed } from "./programXml";

/** 一个地区所有电台的「当前 + 下一档」节目：浏览器直接取 radiko 的 XML（压缩后约 21 KB），连不上才经 Worker。 */
export function fetchAreaNow(areaId: string): Promise<AreaNowPlayingResponse> {
  return directFirst(
    "api.radiko.jp",
    async (signal) => {
      const feed = parseAreaNowFeed(areaId, await (await directFetch(`https://api.radiko.jp/program/v3/now/${encodeURIComponent(areaId)}.xml`, signal)).text());
      if (feed.programsByStation.size === 0) throw new Error(`No stations in ${areaId}`);
      return buildAreaNowPlayingResponse(feed);
    },
    () => api.getAreaNowPlaying(areaId),
  );
}
