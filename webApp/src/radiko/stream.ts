/**
 * 音频从哪里来。每次播放先要一份 master 播放列表（要带 radiko 的通行证），里面指向媒体列表，再往下的分片谁都能直接拿。
 *
 * 只有「领通行证」必须经过 Worker（radiko 的认证接口不许别的网站调用）。一张通行证管一个地区的所有台、直播和回听都行，
 * 能用将近一小时，存在浏览器里：换台、拖动、重开网页都不用再领。之前每次播放、每次拖动都要 Worker 认证或者转一次。
 *
 * 三条路依次试（radiko 对别的网站放行这两个请求头，12-25 实测）：
 * - radiko：master 直接向 radiko 要；
 * - worker：master 由 Worker 代要，媒体列表和分片照旧直连；
 * - proxy：全部经 Worker。连不上 smartstream.ne.jp 的网络才走到这里。
 */
import { api } from "../api/client";
import { DirectRouteError, directRouteBlocked, withDirectRoute } from "../audioRoute";
import { parseTokyoCompactTimestamp, tokyoCompactTimestamp } from "../broadcastDay";
import type { LiveSessionResponse, ProgramEntry, StationSummary, TimefreeSessionResponse } from "../types";

export type StreamRoute = "radiko" | "worker" | "proxy";

/** 通行证按哪个地区领。没有的是 Worker 建的会话，只能走 Worker。 */
interface WithPass {
  passAreaId?: string;
}
export type LiveSession = LiveSessionResponse & WithPass;
export type TimefreeSession = TimefreeSessionResponse & WithPass;
export type StreamSession = LiveSession | TimefreeSession;

type StationArea = Pick<StationSummary, "id" | "areaIds" | "liveOnly">;

export interface StreamParams {
  /** 回听从哪一刻开始（东京时间 yyyyMMddHHmmss）。 */
  seek?: string;
  /** 媒体列表一次给多少秒，不写是 15。 */
  seconds?: number;
  /** 从列表结尾往回这么多秒开始播（开直播字幕时）。只有 hls.js 认。 */
  startBack?: number;
}

export class HttpStatusError extends Error {
  constructor(readonly status: number, message: string) {
    super(message);
  }
}

const LIVE_MASTER = "https://si-f-radiko.smartstream.ne.jp/so/playlist.m3u8";
const TIMEFREE_MASTER = "https://tf-f-rpaa-radiko.smartstream.ne.jp/tf/playlist.m3u8";
const MASTER_TIMEOUT_MS = 6_000;

// ───────────── 通行证 ─────────────

interface Pass {
  token: string;
  areaId: string;
  issuedAt: number;
  expiresAt: number;
}

const STORAGE_KEY = "radikall.passes";
/** 快到期的不用，免得要到一半失效。 */
const SPARE_MS = 60_000;
/** 刚领的还被拒绝，不是通行证的问题：不再重领。 */
const FRESH_MS = 2 * 60_000;

const asked = new Map<string, Promise<Pass>>();
let passes = readPasses();

function readPasses(): Record<string, Pass> {
  try {
    const saved = JSON.parse(window.localStorage.getItem(STORAGE_KEY) ?? "{}") as Record<string, Pass>;
    return saved != null && typeof saved === "object" ? saved : {};
  } catch {
    return {};
  }
}

/** 改过系统时间之类的怪值不认。 */
const usable = (pass: Pass | undefined): pass is Pass =>
  pass != null && typeof pass.token === "string" && Date.now() < pass.expiresAt - SPARE_MS && pass.issuedAt <= Date.now() + SPARE_MS;

function getPass(areaId: string, renew = false): Promise<Pass> {
  if (!renew) {
    // 别的标签页可能刚领过。
    if (!usable(passes[areaId])) passes = { ...passes, ...readPasses() };
    const known = passes[areaId];
    if (usable(known)) return Promise.resolve(known);
  }
  const running = asked.get(areaId);
  if (running != null) return running;
  const request = api.getPass(areaId).then((answer) => {
    const pass: Pass = { token: answer.token, areaId: answer.areaId, issuedAt: Date.now(), expiresAt: Date.now() + answer.validForMillis };
    passes = Object.fromEntries(Object.entries({ ...passes, [areaId]: pass }).filter(([, item]) => usable(item)));
    try {
      window.localStorage.setItem(STORAGE_KEY, JSON.stringify(passes));
    } catch {
      // 存不下就只在这次打开的页面里用。
    }
    return pass;
  }).finally(() => asked.delete(areaId));
  asked.set(areaId, request);
  return request;
}

// ───────────── 会话 ─────────────

/** 直接向 radiko 要的会话没有期限：通行证到期了自己换。 */
const NO_EXPIRY = 8_640_000_000_000_000;
/** 浏览器自己要不到 master、Worker 却能要到（radiko 改了规矩之类）：这么久以内先由 Worker 代要。 */
const MASTER_BLOCKED_MS = 10 * 60_000;
let masterBlockedUntil = 0;

/** radiko 只给认证地区内的电台放流：想要的地区不覆盖这个台时，用它自己的第一个收听地区。 */
const areaFor = (station: StationArea, preferredAreaId: string): string | undefined =>
  station.areaIds.includes(preferredAreaId) ? preferredAreaId : station.areaIds[0];

const canAskRadiko = (): boolean => !directRouteBlocked() && Date.now() >= masterBlockedUntil;

/** 直播。通行证领不到（Worker 出错之类）时退回老办法。 */
export async function openLive(station: StationArea, preferredAreaId: string): Promise<LiveSession> {
  const areaId = areaFor(station, preferredAreaId);
  if (!station.liveOnly && areaId != null && canAskRadiko()) {
    try {
      const pass = await getPass(areaId);
      return { sessionId: "", stationId: station.id, resolvedAreaId: pass.areaId, passAreaId: areaId, streamUrl: "", fallbackStreamUrl: null, currentProgram: null, expiresAtEpochMillis: NO_EXPIRY };
    } catch (error) {
      console.warn("领不到通行证，改由 Worker 建会话：", error);
    }
  }
  return api.createLiveSession({ stationId: station.id, preferredAreaId });
}

/** 回听一档。radiko 标了不能回听的交给 Worker：它会按节目表拒绝。 */
export async function openTimefree(station: StationArea, program: ProgramEntry, preferredAreaId: string, seek: string): Promise<TimefreeSession> {
  const areaId = areaFor(station, preferredAreaId);
  if (program.timefreeAvailable !== false && areaId != null && canAskRadiko()) {
    try {
      const pass = await getPass(areaId);
      return { sessionId: "", stationId: station.id, resolvedAreaId: pass.areaId, passAreaId: areaId, streamUrl: "", program, seek, expiresAtEpochMillis: NO_EXPIRY };
    } catch (error) {
      console.warn("领不到通行证，改由 Worker 建会话：", error);
    }
  }
  return api.createTimefreeSession({ stationId: station.id, preferredAreaId, ft: program.startAt, to: program.endAt, seek });
}

/** 走 Worker 的路才需要它建的会话：真要用的时候再建，过期前反复用。 */
const viaWorker = new WeakMap<StreamSession, Promise<StreamSession>>();
async function workerSession(session: StreamSession): Promise<StreamSession> {
  if (session.passAreaId == null) return session;
  const known = await viaWorker.get(session)?.catch(() => null);
  if (known != null && Date.now() < known.expiresAtEpochMillis - SPARE_MS) return known;
  const request: Promise<StreamSession> = "program" in session
    ? api.createTimefreeSession({ stationId: session.stationId, preferredAreaId: session.passAreaId, ft: session.program.startAt, to: session.program.endAt, seek: session.seek })
    : api.createLiveSession({ stationId: session.stationId, preferredAreaId: session.passAreaId });
  viaWorker.set(session, request);
  return request;
}

/** 这个会话现在能走哪几条路，先试前面的。 */
export function routesOf(session: StreamSession): StreamRoute[] {
  if (directRouteBlocked()) return ["proxy"];
  return session.passAreaId != null && Date.now() >= masterBlockedUntil ? ["radiko", "worker", "proxy"] : ["worker", "proxy"];
}

// ───────────── master ─────────────

const randomId = (): string => [...crypto.getRandomValues(new Uint8Array(16))].map((byte) => byte.toString(16).padStart(2, "0")).join("");

/** 夹到节目范围里，也不能晚于现在（正在播的节目只能追到比实时晚一点的地方）；留 10 秒，最后一刻也还有一段可放。 */
function clampSeek(value: string | undefined, program: ProgramEntry): string {
  const requested = value == null ? null : parseTokyoCompactTimestamp(value);
  const start = parseTokyoCompactTimestamp(program.startAt);
  const end = parseTokyoCompactTimestamp(program.endAt);
  if (requested == null || start == null || end == null) return program.startAt;
  return tokyoCompactTimestamp(new Date(Math.max(start, Math.min(requested, end - 10_000, Date.now() - 30_000))));
}

/** radiko 的 master 地址；lsid 每次都换，radiko 按它区分各取各的。和 Worker 的 stream.ts、App 的 StreamUrlResolver 是同一套参数。 */
function radikoMaster(session: StreamSession, params: StreamParams): string {
  const timefree = "program" in session ? session.program : null;
  const query = new URLSearchParams({ station_id: session.stationId, lsid: randomId(), type: "b", l: String(params.seconds ?? 15) });
  if (timefree != null) {
    for (const [key, value] of [["start_at", timefree.startAt], ["ft", timefree.startAt], ["end_at", timefree.endAt], ["to", timefree.endAt]]) query.set(key, value);
    query.set("seek", clampSeek(params.seek ?? ("seek" in session ? session.seek : undefined), timefree));
  }
  return `${timefree == null ? LIVE_MASTER : TIMEFREE_MASTER}?${query}`;
}

/** 取一份播放列表。timeoutMs：超时当失败（直连不通时好换路）。 */
export async function fetchPlaylistText(url: string, signal?: AbortSignal, timeoutMs?: number, init: RequestInit = {}): Promise<string> {
  // AbortSignal.any 要 Safari 17.4，自己接两个来源。
  const abort = new AbortController();
  const onAbort = () => abort.abort();
  if (signal?.aborted) onAbort();
  signal?.addEventListener("abort", onAbort);
  let timedOut = false;
  const timer = timeoutMs == null ? undefined : window.setTimeout(() => {
    timedOut = true;
    abort.abort();
  }, timeoutMs);
  try {
    const response = await fetch(url, { ...init, signal: abort.signal, cache: "no-store" });
    if (!response.ok) throw new HttpStatusError(response.status, `${response.status} ${url.split("?")[0]}`);
    return await response.text();
  } catch (error) {
    throw timedOut ? new DirectRouteError(`等了 ${timeoutMs} ms 没有回应`, true) : error;
  } finally {
    window.clearTimeout(timer);
    signal?.removeEventListener("abort", onAbort);
  }
}

const withFullUrls = (playlist: string, base: string): string =>
  playlist.split("\n").map((line) => (line.trim() === "" || line.startsWith("#") ? line : new URL(line.trim(), base).toString())).join("\n");

async function askRadiko(session: StreamSession, params: StreamParams, signal?: AbortSignal): Promise<string> {
  const url = radikoMaster(session, params);
  const ask = (pass: Pass) => fetchPlaylistText(url, signal, MASTER_TIMEOUT_MS, { headers: { "X-Radiko-AuthToken": pass.token, "X-Radiko-AreaId": pass.areaId } });
  const pass = await getPass(session.passAreaId!);
  let text: string;
  try {
    text = await ask(pass);
  } catch (error) {
    // 通行证提前失效了：换一张再试一次。
    if (!(error instanceof HttpStatusError) || ![401, 403].includes(error.status) || Date.now() - pass.issuedAt < FRESH_MS) throw error;
    text = await ask(await getPass(session.passAreaId!, true));
  }
  const absolute = withFullUrls(text, url);
  return params.startBack == null ? absolute : absolute.replace(/^#EXTM3U.*$/mu, (line) => `${line}\n#EXT-X-START:TIME-OFFSET=-${params.startBack}`);
}

/** Worker 的 master 地址，播放器可以直接拿去用。 */
export async function workerMaster(session: StreamSession, params: StreamParams, route: "worker" | "proxy"): Promise<string> {
  const { streamUrl } = await workerSession(session);
  const query = new URLSearchParams();
  if (params.seek != null) query.set("seek", params.seek);
  if (params.seconds != null) query.set("l", String(params.seconds));
  if (params.startBack != null) query.set("start", String(params.startBack));
  const text = query.toString();
  const url = text === "" ? streamUrl : `${streamUrl}?${text}`;
  return route === "worker" ? withDirectRoute(url) : url;
}

/** master 的内容，里面的地址都写全了。 */
export async function fetchMaster(session: StreamSession, params: StreamParams, route: StreamRoute, signal?: AbortSignal): Promise<string> {
  if (route === "radiko") return askRadiko(session, params, signal);
  const url = await workerMaster(session, params, route);
  const text = await fetchPlaylistText(url, signal);
  return withFullUrls(text, window.location.href);
}

/** 浏览器自己要不到、Worker 要到了：这一阵先由 Worker 代要。 */
export function markMasterBlocked(): void {
  masterBlockedUntil = Date.now() + MASTER_BLOCKED_MS;
}

/** master 里第一个地址：媒体列表。 */
export function mediaListOf(master: string): string {
  const url = master.split("\n").map((line) => line.trim()).find((line) => line !== "" && !line.startsWith("#"));
  if (url == null) throw new Error("master 播放列表里没有媒体列表");
  return url;
}

/** 媒体列表的地址，字幕引擎用。[direct] 为 false 时全部经 Worker。 */
export async function openMediaList(session: StreamSession, params: StreamParams, direct: boolean, signal: AbortSignal): Promise<string> {
  const route: StreamRoute = direct ? routesOf(session)[0] : "proxy";
  try {
    return mediaListOf(await fetchMaster(session, params, route, signal));
  } catch (error) {
    if (route !== "radiko" || signal.aborted) throw error;
    const url = mediaListOf(await fetchMaster(session, params, "worker", signal));
    markMasterBlocked();
    return url;
  }
}
