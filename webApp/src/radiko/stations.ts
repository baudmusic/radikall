import type { BootstrapResponse, StationSummary } from "../types";
import { narrowAlphanumerics } from "./text";

/** radiko 自己的活动直播频道：全国都能听，平时没有节目。各地区的「现在在播」里本来就带着它，不用另外取。 */
const EVENT_STATION_ID = "OC1";

/**
 * 生成的资料照抄 radiko 官方，用之前补完：台名里的全角英数（「ＨＢＣラジオ」）转半角，再加上活动频道。
 * 网页读静态文件、Worker 用打包进去的那份，都过这一步；过两遍也一样。
 */
export function finishBootstrap(raw: BootstrapResponse): BootstrapResponse {
  const eventStation: StationSummary = {
    id: EVENT_STATION_ID,
    name: "radikoオリジナルチャンネル",
    areaIds: raw.prefectures.map((prefecture) => prefecture.id),
    logoUrl: `https://radiko.jp/v2/static/station/logo/${EVENT_STATION_ID}/224x100.png`,
    eventOnly: true,
  };
  const stations = raw.stations.map((station) => ({ ...station, name: narrowAlphanumerics(station.name) }));
  return { ...raw, stations: stations.some((station) => station.id === EVENT_STATION_ID) ? stations : [...stations, eventStation] };
}
