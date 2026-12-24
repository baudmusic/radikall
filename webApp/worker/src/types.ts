import type {
  BootstrapResponse,
  LiveSessionRequest,
  LiveSessionResponse,
  PlaybackPassResponse,
  NowPlayingResponse,
  ScheduleResponse,
  StationSummary,
  TimefreeSessionRequest,
  TimefreeSessionResponse,
} from "../../src/types";

export type {
  BootstrapResponse,
  LiveSessionRequest,
  LiveSessionResponse,
  PlaybackPassResponse,
  NowPlayingResponse,
  ScheduleResponse,
  StationSummary,
  TimefreeSessionRequest,
  TimefreeSessionResponse,
};

export interface WorkerData {
  generatedAt: string;
  bootstrap: BootstrapResponse;
  gpsCoordinates: Record<string, { latitude: number; longitude: number }>;
  fullKeyBase64: string;
}

export interface AssetBinding {
  fetch(input: RequestInfo | URL, init?: RequestInit): Promise<Response>;
}

export interface Env {
  ASSETS: AssetBinding;
  RADIKALL_SESSION_SECRET: string;
  /** "1" 时是特供版站点：多一个湘南ビーチFM（见 shonan.ts、wrangler.special.jsonc）。正式站不设。 */
  SPECIAL_EDITION?: string;
}

export interface PlaybackTokenPayload {
  stationId: string;
  resolvedAreaId: string;
  authToken: string;
  userAgent: string;
  upstreamMasterUrl: string;
  /** 回听会话才有：节目的起止时间。master 路由带 `?seek=` 时按它重新拼上游地址。 */
  timefree?: { ft: string; to: string };
  issuedAtEpochMillis: number;
  expiresAtEpochMillis: number;
}

export interface AuthSession {
  token: string;
  areaId: string;
  userAgent: string;
}

export interface WorkerContext {
  request: Request;
  env: Env;
}
