import workerData from "../generated/worker-data.json";
import { narrowAlphanumerics } from "./text";
import type { BootstrapResponse, StationSummary, WorkerData } from "./types";

const typedWorkerData = workerData as WorkerData;

/** radiko 自己的活动直播频道：全国都能听，平时没有节目。各地区的「现在在播」里本来就带着它，不用另外取。 */
const EVENT_STATION_ID = "OC1";
const eventStation: StationSummary = {
  id: EVENT_STATION_ID,
  name: "radikoオリジナルチャンネル",
  areaIds: typedWorkerData.bootstrap.prefectures.map((prefecture) => prefecture.id),
  logoUrl: `https://radiko.jp/v2/static/station/logo/${EVENT_STATION_ID}/224x100.png`,
  eventOnly: true,
};

// 台名照抄 radiko 官方（含「ＨＢＣラジオ」这类全角英数），发给前端前统一转半角。
export const bootstrapData: BootstrapResponse = {
  ...typedWorkerData.bootstrap,
  stations: [
    ...typedWorkerData.bootstrap.stations.map((station) => ({
      ...station,
      name: narrowAlphanumerics(station.name),
    })),
    eventStation,
  ],
};
export const gpsCoordinates = typedWorkerData.gpsCoordinates;
export const fullKeyBase64 = typedWorkerData.fullKeyBase64;

export const stationById = new Map(bootstrapData.stations.map((station) => [station.id, station]));

export const prefectureIds = new Set(bootstrapData.prefectures.map((prefecture) => prefecture.id));

export const allowedUpstreamHostSuffixes = ["radiko.jp", "smartstream.ne.jp"];

export const supportedLanguages = bootstrapData.supportedLanguages;
