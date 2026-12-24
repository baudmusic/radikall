import { authenticate, currentEpochMillis } from "./auth";
import { encryptPlaybackToken, decryptPlaybackToken } from "./crypto";
import { allowedUpstreamHostSuffixes, bootstrapData, gpsCoordinates, prefectureIds, stationById } from "./data";
import { buildAreaNowPlayingResponse } from "../../src/radiko/programXml";
import {
  buildNowPlayingResponse,
  buildScheduleResponse,
  fetchProgramDetail,
  buildSongsResponse,
  findCurrentProgramForStation,
  findScheduledProgram,
  getAreaNowFeed,
} from "./program";
import { parseTokyoCompactTimestamp, programStatusAt, tokyoCompactTimestamp } from "../../src/broadcastDay";
import { SHONAN_COVER_PATH, SHONAN_ID, SHONAN_IMAGE_PATH, shonanCover, shonanImage, shonanLiveUrl, shonanStation } from "./shonan";
import { findSongIds } from "./songLinks";
import { buildLiveStreamUrl, buildTimefreeStreamUrl, withLiveWindow, withTimefreeSeek } from "./stream";
import type {
  Env,
  LiveSessionRequest,
  LiveSessionResponse,
  PlaybackPassResponse,
  PlaybackTokenPayload,
  StationSummary,
  TimefreeSessionRequest,
  TimefreeSessionResponse,
} from "./types";

const SESSION_TTL_MS = 55 * 60 * 1000;

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    try {
      return await routeRequest(request, env);
    } catch (error) {
      if (error instanceof HttpError) {
        return jsonResponse({ message: error.message }, error.status);
      }
      return jsonResponse(
        {
          message: error instanceof Error ? error.message : "Unexpected worker error",
        },
        500,
      );
    }
  },
};

async function routeRequest(request: Request, env: Env): Promise<Response> {
  const url = new URL(request.url);
  const path = url.pathname;

  if (path === "/health") {
    return jsonResponse({ status: "ok" });
  }

  const special = env.SPECIAL_EDITION === "1";
  const stations = special ? [...bootstrapData.stations, shonanStation] : bootstrapData.stations;
  const assertKnownStation = (stationId: string): StationSummary => {
    const station = special && stationId === SHONAN_ID ? shonanStation : stationById.get(stationId);
    if (station == null) {
      throw new HttpError(404, `Unknown station: ${stationId}`);
    }
    return station;
  };

  if (path === "/api/bootstrap" && request.method === "GET") {
    return jsonResponse({ ...bootstrapData, stations });
  }

  // 普通的站这是静态文件，不经过这里；特供版（run_worker_first）多一个台，由这里回。
  if (special && path === "/bootstrap.json" && request.method === "GET") {
    return jsonResponse({ ...bootstrapData, stations });
  }

  if (special && path.startsWith(SHONAN_IMAGE_PATH) && request.method === "GET") {
    return shonanImage(path);
  }
  if (special && path === SHONAN_COVER_PATH && request.method === "GET") {
    return shonanCover(url.searchParams);
  }

  // 做分享图用的节目图、人物照：radiko 的图片服务器不允许别的网站画进图片里，由这里转一次。只在打开分享面板时用。
  if (path === "/api/image" && request.method === "GET") {
    return proxyRadikoImage(url.searchParams.get("u") ?? "");
  }

  // 歌曲卡「去听完整版」：各家音乐平台上确切的这首歌。
  if (path === "/api/song-links" && request.method === "GET") {
    const title = (url.searchParams.get("title") ?? "").trim().slice(0, 200);
    if (title === "") throw new HttpError(400, "title is required");
    return jsonResponse(await findSongIds(title, (url.searchParams.get("artist") ?? "").trim().slice(0, 200)), 200, "public, max-age=86400");
  }

  // 节目搜索：原样转给 radiko 官方的搜索接口。平时浏览器直接问（src/radiko/programSearch.ts），连不上 radiko 时才走这里。
  if (path === "/api/search" && request.method === "GET") {
    const key = url.searchParams.get("key")?.trim() ?? "";
    if (!key) {
      return jsonResponse({ data: [] });
    }
    const areaId = url.searchParams.get("area")?.trim() ?? "";
    // radiko 一页最多 40 条（再大就报错）。全国搜索时联播的台把一页占满，所以可以一次取前几页（最多 3 页）拼起来。
    const pages = Math.min(Math.max(Number(url.searchParams.get("pages") ?? "1") || 1, 1), 3);
    const uid = crypto.randomUUID().replaceAll("-", "");
    const fetchPage = async (page: number): Promise<unknown[]> => {
      const params = new URLSearchParams({
        key,
        filter: "",
        start_day: "",
        end_day: "",
        area_id: areaId,
        region_id: "",
        cur_area_id: areaId,
        uid,
        row_limit: "40",
        page_idx: String(page),
        app_id: "pc",
        action_id: "0",
      });
      const upstream = await fetch(`https://api-next.annex-cf.radiko.jp/v1/programs/legacy/perl/program/search?${params}`, {
        headers: { Origin: "https://radiko.jp", Referer: "https://radiko.jp/", "User-Agent": "Mozilla/5.0" },
      });
      if (!upstream.ok) {
        return [];
      }
      const body = (await upstream.json()) as { data?: unknown[] };
      return Array.isArray(body.data) ? body.data : [];
    };
    const data = (await Promise.all(Array.from({ length: pages }, (_, page) => fetchPage(page)))).flat();
    return jsonResponse({ data }, 200, "public, max-age=120");
  }

  // 回听人气排行（「大家在回听」）。
  const popularMatch = path.match(/^\/api\/popular\/([A-Z0-9]+)$/u);
  if (popularMatch && request.method === "GET") {
    const upstream = await fetch(`https://radiko.jp/v3/popular_program/timefree/${popularMatch[1]}.json`, {
      headers: { "User-Agent": "Mozilla/5.0" },
    });
    if (!upstream.ok) {
      return jsonResponse({ popular_program_card: [], popular_program_list_inside: [] });
    }
    return jsonResponse(await upstream.json(), 200, "public, max-age=600");
  }

  if (path === "/api/stations" && request.method === "GET") {
    const areaId = url.searchParams.get("areaId")?.trim() || null;
    const query = url.searchParams.get("query")?.trim().toLowerCase() ?? "";
    return jsonResponse(filterStations(stations, areaId, query));
  }

  const nowPlayingMatch = path.match(/^\/api\/stations\/([^/]+)\/now-playing$/u);
  if (nowPlayingMatch && request.method === "GET") {
    const stationId = decodeURIComponent(nowPlayingMatch[1]);
    assertKnownStation(stationId);
    return jsonResponse(await buildNowPlayingResponse(stationId));
  }

  const areaNowMatch = path.match(/^\/api\/areas\/([^/]+)\/now-playing$/u);
  if (areaNowMatch && request.method === "GET") {
    const areaId = decodeURIComponent(areaNowMatch[1]);
    if (!prefectureIds.has(areaId)) {
      throw new HttpError(404, `Unknown area: ${areaId}`);
    }
    // 平时浏览器直接取（src/radiko/areaNow.ts），连不上时、特供版多一个台的地区才走这里。允许浏览器缓存 60 秒。
    return jsonResponse(buildAreaNowPlayingResponse(await getAreaNowFeed(areaId, special)), 200, "public, max-age=60");
  }

  const scheduleMatch = path.match(/^\/api\/stations\/([^/]+)\/schedule$/u);
  if (scheduleMatch && request.method === "GET") {
    const stationId = decodeURIComponent(scheduleMatch[1]);
    assertKnownStation(stationId);
    // 节目表一天里很少变：让浏览器存半小时，来回看几档节目不重复取。
    return jsonResponse(await buildScheduleResponse(stationId), 200, "public, max-age=1800");
  }

  // 某一档的完整信息（回听页的「关于本节目」）：节目表里只有一小段简介。
  const programMatch = path.match(/^\/api\/stations\/([^/]+)\/programs\/(\d{14})$/u);
  if (programMatch && request.method === "GET") {
    const stationId = decodeURIComponent(programMatch[1]);
    assertKnownStation(stationId);
    const program = await fetchProgramDetail(stationId, programMatch[2]);
    return program == null ? jsonResponse({ error: "not found" }, 404) : jsonResponse(program, 200, "public, max-age=600");
  }

  // 某段时间里播过的歌（回听时用）。from / to 是东京时间 yyyyMMddHHmmss，最多查 24 小时。
  const songsMatch = path.match(/^\/api\/stations\/([^/]+)\/songs$/u);
  if (songsMatch && request.method === "GET") {
    const stationId = decodeURIComponent(songsMatch[1]);
    assertKnownStation(stationId);
    const from = url.searchParams.get("from") ?? "";
    const to = url.searchParams.get("to") ?? "";
    const fromMillis = parseTokyoCompactTimestamp(from);
    const toMillis = parseTokyoCompactTimestamp(to);
    if (fromMillis == null || toMillis == null || toMillis <= fromMillis || toMillis - fromMillis > 24 * 60 * 60 * 1000) {
      throw new HttpError(400, "from / to must be yyyyMMddHHmmss (Tokyo), to > from, at most 24 hours apart");
    }
    // 过去的歌不会再变，允许浏览器缓存 5 分钟。
    return jsonResponse(await buildSongsResponse(stationId, from, to), 200, "public, max-age=300");
  }

  // 通行证：浏览器拿着它自己向 radiko 要 master，换台、拖动都不再经过这里（见 webApp/src/radiko/stream.ts）。
  // 下面的会话、master、proxy 留给旧版客户端，和浏览器连不上 radiko 时的退路。
  if (path === "/api/playback/pass" && request.method === "POST") {
    const { areaId } = (await request.json()) as { areaId?: unknown };
    if (typeof areaId !== "string" || !Object.hasOwn(gpsCoordinates, areaId)) {
      throw new HttpError(400, "Unknown areaId");
    }
    const authSession = await authenticate(areaId);
    const response: PlaybackPassResponse = { token: authSession.token, areaId: authSession.areaId, validForMillis: SESSION_TTL_MS };
    return jsonResponse(response);
  }

  if (path === "/api/playback/live-session" && request.method === "POST") {
    const body = (await request.json()) as LiveSessionRequest;
    const station = assertKnownStation(body.stationId);
    if (station.id === SHONAN_ID) {
      // 一条公开的 MP3 流，浏览器直接连：不用 radiko 的认证，也不经 Worker。
      const response: LiveSessionResponse = {
        sessionId: "",
        stationId: station.id,
        resolvedAreaId: station.areaIds[0],
        streamUrl: shonanLiveUrl,
        fallbackStreamUrl: null,
        currentProgram: await findCurrentProgramForStation(station.id).catch(() => null),
        expiresAtEpochMillis: currentEpochMillis() + SESSION_TTL_MS,
      };
      return jsonResponse(response);
    }
    const authSession = await authenticate(resolveAuthAreaId(station, body.preferredAreaId));
    const upstreamMasterUrl = await buildLiveStreamUrl(station.id);
    const currentProgram = await findCurrentProgramForStation(station.id, authSession.areaId);
    const issuedAtEpochMillis = currentEpochMillis();
    const expiresAtEpochMillis = issuedAtEpochMillis + SESSION_TTL_MS;
    const sessionId = await encryptPlaybackToken(env.RADIKALL_SESSION_SECRET, {
      stationId: station.id,
      resolvedAreaId: authSession.areaId,
      authToken: authSession.token,
      userAgent: authSession.userAgent,
      upstreamMasterUrl,
      issuedAtEpochMillis,
      expiresAtEpochMillis,
    });

    const response: LiveSessionResponse = {
      sessionId,
      stationId: station.id,
      resolvedAreaId: authSession.areaId,
      streamUrl: `/api/playback/live/${sessionId}/master.m3u8`,
      fallbackStreamUrl: null,
      currentProgram,
      expiresAtEpochMillis,
    };
    return jsonResponse(response);
  }

  // 回听会话：认证和直播一样，只是上游地址换成回听的 master。之后的 master / proxy 路由和直播共用。
  if (path === "/api/playback/timefree-session" && request.method === "POST") {
    const body = (await request.json()) as TimefreeSessionRequest;
    const station = assertKnownStation(body.stationId);
    const ftMillis = parseTokyoCompactTimestamp(String(body.ft ?? ""));
    const toMillis = parseTokyoCompactTimestamp(String(body.to ?? ""));
    if (ftMillis == null || toMillis == null || toMillis <= ftMillis) {
      throw new HttpError(400, "ft / to must be yyyyMMddHHmmss (Tokyo) with to > ft");
    }
    // 只放行节目表里真实存在、现在能回听的节目，不当成任意时段的下载接口。
    const program = await findScheduledProgram(station.id, body.ft, body.to);
    const status = program == null ? null : programStatusAt(program, currentEpochMillis());
    const allowed = status === "replayable" || (status === "on-air" && program?.timefreeAvailable !== false);
    if (program == null || !allowed) {
      throw new HttpError(403, "This program is not available for time-free playback");
    }
    const seek = clampTimefreeSeek(body.seek, program.startAt, program.endAt);
    const authSession = await authenticate(resolveAuthAreaId(station, body.preferredAreaId));
    const upstreamMasterUrl = await buildTimefreeStreamUrl(station.id, program.startAt, program.endAt, seek);
    const issuedAtEpochMillis = currentEpochMillis();
    const expiresAtEpochMillis = issuedAtEpochMillis + SESSION_TTL_MS;
    const sessionId = await encryptPlaybackToken(env.RADIKALL_SESSION_SECRET, {
      stationId: station.id,
      resolvedAreaId: authSession.areaId,
      authToken: authSession.token,
      userAgent: authSession.userAgent,
      upstreamMasterUrl,
      timefree: { ft: program.startAt, to: program.endAt },
      issuedAtEpochMillis,
      expiresAtEpochMillis,
    });

    const response: TimefreeSessionResponse = {
      sessionId,
      stationId: station.id,
      resolvedAreaId: authSession.areaId,
      streamUrl: `/api/playback/live/${sessionId}/master.m3u8`,
      program,
      seek,
      expiresAtEpochMillis,
    };
    return jsonResponse(response);
  }

  const masterMatch = path.match(/^\/api\/playback\/live\/([^/]+)\/master\.m3u8$/u);
  if (masterMatch && request.method === "GET") {
    const sessionId = decodeURIComponent(masterMatch[1]);
    const session = await resolvePlaybackToken(env, sessionId);
    // direct=1：媒体列表和分片写成 radiko 自己的地址，浏览器直接去拿，不再经过这里（见 webApp/src/audioRoute.ts）。
    const direct = url.searchParams.get("direct") === "1";
    // 回听时拖动：同一个会话换一个起点，沿用会话里的 token，不重新认证。token 过期时上游会 401，前端再建新会话。
    const seekParam = url.searchParams.get("seek");
    // l：字幕提前拉分片时一次要 60–90 秒（播放器不带，照旧 15 秒）。只放行 15–300 的整数。
    const windowSeconds = integerParam(url, "l", 15, 300);
    if (session.timefree == null && windowSeconds != null) {
      // start：从列表结尾往回这么多秒开始播（开直播字幕时），写成 EXT-X-START。只有 hls.js 认；iPhone 认的是媒体列表里自带的那个，不带 start。
      const startBack = integerParam(url, "start", 10, windowSeconds);
      return proxyUpstream(request, sessionId, session, withLiveWindow(session.upstreamMasterUrl, windowSeconds), direct, startBack);
    }
    if (seekParam != null && session.timefree != null) {
      const seek = clampTimefreeSeek(seekParam, session.timefree.ft, session.timefree.to);
      return proxyUpstream(request, sessionId, session, withTimefreeSeek(session.upstreamMasterUrl, seek, windowSeconds), direct);
    }
    return proxyUpstream(request, sessionId, session, session.upstreamMasterUrl, direct);
  }

  const proxyMatch = path.match(/^\/api\/playback\/live\/([^/]+)\/proxy$/u);
  if (proxyMatch && request.method === "GET") {
    const sessionId = decodeURIComponent(proxyMatch[1]);
    const session = await resolvePlaybackToken(env, sessionId);
    const targetUrl = url.searchParams.get("target");
    if (targetUrl == null || !isAllowedUpstreamUrl(targetUrl)) {
      return jsonResponse({ message: "Unsupported upstream host" }, 400);
    }
    return proxyUpstream(request, sessionId, session, targetUrl);
  }

  return env.ASSETS.fetch(request);
}

const IMAGE_HOSTS = new Set(["program-static.cf.radiko.jp", "ac-static.cf.radiko.jp", "radiko.jp"]);

/** 只转发 radiko 图片服务器上的图片，不当成任意地址的代理。 */
async function proxyRadikoImage(address: string): Promise<Response> {
  const target = URL.canParse(address) ? new URL(address) : null;
  if (target == null || target.protocol !== "https:" || !IMAGE_HOSTS.has(target.hostname) || !/\.(?:png|jpe?g|gif|webp)$/iu.test(target.pathname)) {
    return new Response(null, { status: 404 });
  }
  const upstream = await fetch(`https://${target.hostname}${target.pathname}`, { redirect: "manual" });
  const contentType = upstream.headers.get("content-type") ?? "";
  if (!upstream.ok || !contentType.startsWith("image/")) {
    return new Response(null, { status: 502 });
  }
  return new Response(upstream.body, { headers: { "Content-Type": contentType, "Cache-Control": "public, max-age=604800" } });
}

function filterStations(stations: StationSummary[], areaId: string | null, query: string): StationSummary[] {
  return stations.filter((station) => {
    const matchesArea = areaId == null || station.areaIds.includes(areaId);
    if (!matchesArea) {
      return false;
    }
    if (query === "") {
      return true;
    }
    const haystack = `${station.id} ${station.name}`.toLowerCase();
    return haystack.includes(query);
  });
}

// radiko 只给认证地区内的电台放流，地区不覆盖该电台时串流会 403。
// 前端给的地区覆盖该电台就照用，否则退回电台的第一个收听地区。
function resolveAuthAreaId(station: StationSummary, preferredAreaId: unknown): string {
  if (typeof preferredAreaId === "string" && station.areaIds.includes(preferredAreaId)) {
    return preferredAreaId;
  }
  const fallbackAreaId = station.areaIds[0];
  if (fallbackAreaId == null) {
    throw new HttpError(500, `Station has no service area: ${station.id}`);
  }
  return fallbackAreaId;
}

/**
 * 回听的起点夹到节目范围里，也不能晚于现在（正在播的节目只能追到比实时晚一点的地方）。
 * 格式不对或者没给时从节目开头播。
 */
function clampTimefreeSeek(value: unknown, ft: string, to: string): string {
  const requested = typeof value === "string" ? parseTokyoCompactTimestamp(value) : null;
  const start = parseTokyoCompactTimestamp(ft);
  const end = parseTokyoCompactTimestamp(to);
  if (requested == null || start == null || end == null) {
    return ft;
  }
  // 留 10 秒，夹到最后一刻时 radiko 还能给出至少一段。
  const latest = Math.min(end - 10_000, currentEpochMillis() - 30_000);
  return tokyoCompactTimestamp(new Date(Math.max(start, Math.min(requested, latest))));
}

/** 查询参数里 min–max 之间的整数；没给或不合规矩时为 undefined。 */
function integerParam(url: URL, name: string, min: number, max: number): number | undefined {
  const value = Number(url.searchParams.get(name));
  return Number.isInteger(value) && value >= min && value <= max ? value : undefined;
}

async function resolvePlaybackToken(env: Env, token: string): Promise<PlaybackTokenPayload> {
  const payload = await decryptPlaybackToken(env.RADIKALL_SESSION_SECRET, token);
  if (payload == null || currentEpochMillis() >= payload.expiresAtEpochMillis) {
    throw new HttpError(410, "Playback session expired");
  }
  return payload;
}

async function proxyUpstream(
  request: Request,
  sessionId: string,
  session: PlaybackTokenPayload,
  targetUrl: string,
  direct = false,
  startBackSeconds?: number,
): Promise<Response> {
  const upstreamRequest = new Request(targetUrl, {
    headers: buildUpstreamHeaders(request, session),
    method: "GET",
  });
  const upstreamResponse = await fetch(upstreamRequest);

  const contentType = upstreamResponse.headers.get("content-type") ?? "";
  const headers = new Headers();
  headers.set("Cache-Control", "no-store, no-cache, max-age=0");
  const contentRange = upstreamResponse.headers.get("content-range");
  const acceptRanges = upstreamResponse.headers.get("accept-ranges");
  if (contentRange != null) {
    headers.set("Content-Range", contentRange);
  }
  if (acceptRanges != null) {
    headers.set("Accept-Ranges", acceptRanges);
  }

  if (isPlaylistResponse(targetUrl, contentType)) {
    headers.set("Content-Type", contentType || "application/vnd.apple.mpegurl");
    const playlist = await upstreamResponse.text();
    const rewritten = rewritePlaylist(sessionId, targetUrl, playlist, direct);
    const body = startBackSeconds == null ? rewritten : rewritten.replace(/^#EXTM3U.*$/mu, (line) => `${line}\n#EXT-X-START:TIME-OFFSET=-${startBackSeconds}`);
    return new Response(body, {
      status: upstreamResponse.status,
      headers,
    });
  }

  if (contentType !== "") {
    headers.set("Content-Type", contentType);
  }

  return new Response(upstreamResponse.body, {
    status: upstreamResponse.status,
    headers,
  });
}

function buildUpstreamHeaders(request: Request, session: PlaybackTokenPayload): Headers {
  const headers = new Headers({
    "X-Radiko-AuthToken": session.authToken,
    "X-Radiko-AreaId": session.resolvedAreaId,
    "User-Agent": session.userAgent,
  });
  const requestedRange = request.headers.get("range");
  if (requestedRange != null) {
    headers.set("Range", requestedRange);
  }
  return headers;
}

function rewritePlaylist(
  sessionId: string,
  currentTargetUrl: string,
  playlist: string,
  direct: boolean,
): string {
  const currentUrl = new URL(currentTargetUrl);
  return playlist
    .split("\n")
    .map((line) => {
      const trimmed = line.trim();
      if (trimmed === "" || trimmed.startsWith("#")) {
        return line;
      }

      const resolved = new URL(trimmed, currentUrl).toString();
      if (direct && isAllowedUpstreamUrl(resolved)) {
        return resolved;
      }
      const target = encodeURIComponent(resolved);
      return `/api/playback/live/${encodeURIComponent(sessionId)}/proxy?target=${target}`;
    })
    .join("\n");
}

function isAllowedUpstreamUrl(value: string): boolean {
  try {
    const url = new URL(value);
    return url.protocol === "https:" && allowedUpstreamHostSuffixes.some((suffix) =>
      url.hostname === suffix || url.hostname.endsWith(`.${suffix}`),
    );
  } catch {
    return false;
  }
}

function isPlaylistResponse(targetUrl: string, contentType: string): boolean {
  const normalizedType = contentType.toLowerCase();
  return targetUrl.split("?")[0]?.endsWith(".m3u8") ||
    normalizedType.includes("mpegurl") ||
    normalizedType.includes("vnd.apple.mpegurl");
}

function jsonResponse(body: unknown, status = 200, cacheControl = "no-store"): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": cacheControl,
    },
  });
}

class HttpError extends Error {
  constructor(
    public readonly status: number,
    message: string,
  ) {
    super(message);
  }
}
