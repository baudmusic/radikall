import type {
  AreaNowPlayingResponse,
  BootstrapResponse,
  LiveSessionRequest,
  LiveSessionResponse,
  PlaybackPassResponse,
  NowPlayingResponse,
  ProgramEntry,
  ScheduleResponse,
  SongIds,
  SongsResponse,
  StationSummary,
  TimefreeSessionRequest,
  TimefreeSessionResponse,
} from "../types";

async function request<T>(input: RequestInfo | URL, init?: RequestInit): Promise<T> {
  const response = await fetch(input, {
    ...init,
    headers: {
      Accept: "application/json",
      ...(init?.body ? { "Content-Type": "application/json" } : {}),
      ...(init?.headers ?? {}),
    },
  });

  if (!response.ok) {
    const message = await extractErrorMessage(response);
    throw new Error(message);
  }

  return response.json() as Promise<T>;
}

async function extractErrorMessage(response: Response): Promise<string> {
  const contentType = response.headers.get("content-type") ?? "";
  if (contentType.includes("application/json")) {
    const payload = (await response.json()) as { message?: string };
    return payload.message ?? `${response.status} ${response.statusText}`;
  }
  const text = await response.text();
  return text || `${response.status} ${response.statusText}`;
}

export const api = {
  getBootstrap(): Promise<BootstrapResponse> {
    return request("/api/bootstrap");
  },
  getStations(areaId: string, query: string): Promise<StationSummary[]> {
    const params = new URLSearchParams();
    params.set("areaId", areaId);
    if (query.trim()) {
      params.set("query", query.trim());
    }
    return request(`/api/stations?${params.toString()}`);
  },
  getNowPlaying(stationId: string): Promise<NowPlayingResponse> {
    return request(`/api/stations/${encodeURIComponent(stationId)}/now-playing`);
  },
  getAreaNowPlaying(areaId: string): Promise<AreaNowPlayingResponse> {
    return request(`/api/areas/${encodeURIComponent(areaId)}/now-playing`);
  },
  getSchedule(stationId: string): Promise<ScheduleResponse> {
    return request(`/api/stations/${encodeURIComponent(stationId)}/schedule`);
  },
  /** 某段时间里播过的歌；from / to 是东京时间 yyyyMMddHHmmss（例如节目的 startAt / endAt），最多 24 小时。 */
  getSongs(stationId: string, from: string, to: string): Promise<SongsResponse> {
    const params = new URLSearchParams({ from, to });
    return request(`/api/stations/${encodeURIComponent(stationId)}/songs?${params.toString()}`);
  },
  /** radiko 节目搜索（data 是 radiko 的原样，解析在 search/understand.ts）。area 为空时不限地区；pages 是取前几页（每页 40 条）。 */
  searchPrograms(key: string, area: string, pages = 1): Promise<unknown> {
    const params = new URLSearchParams({ key, area, pages: String(pages) });
    return request(`/api/search?${params.toString()}`);
  },
  /** 某一档的完整信息（回听页的「关于本节目」）。 */
  getProgramDetail(stationId: string, startAt: string): Promise<ProgramEntry> {
    return request(`/api/stations/${encodeURIComponent(stationId)}/programs/${startAt}`);
  },
  /** 回听人气排行（radiko 的 JSON）。 */
  /** 各家音乐平台上确切的这首歌（歌曲卡「去听完整版」）。 */
  getSongIds(title: string, artist: string): Promise<SongIds> {
    return request(`/api/song-links?${new URLSearchParams({ title, artist, v: "2" })}`);
  },
  getPopular(areaId: string): Promise<unknown> {
    return request(`/api/popular/${encodeURIComponent(areaId)}`);
  },
  /** 播放用的通行证。平时由 radiko/stream.ts 管着，存下来反复用。 */
  getPass(areaId: string): Promise<PlaybackPassResponse> {
    return request("/api/playback/pass", {
      method: "POST",
      body: JSON.stringify({ areaId }),
    });
  },
  createLiveSession(payload: LiveSessionRequest): Promise<LiveSessionResponse> {
    return request("/api/playback/live-session", {
      method: "POST",
      body: JSON.stringify(payload),
    });
  },
  /** 回听会话。只接受节目表里能回听的节目，否则 403。 */
  createTimefreeSession(payload: TimefreeSessionRequest): Promise<TimefreeSessionResponse> {
    return request("/api/playback/timefree-session", {
      method: "POST",
      body: JSON.stringify(payload),
    });
  },
};
