export type LanguageCode = "zh-CN" | "zh-TW" | "en" | "ja" | "ko";
export type ThemeMode = "system" | "light" | "dark";
export type StartupAreaMode = "remember-last" | "fixed";
export type AppView = "home" | "now-playing" | "settings";

export interface LocalizedText {
  "zh-CN": string;
  "zh-TW": string;
  en: string;
  ja: string;
  ko: string;
}

export interface FeatureFlags {
  autoPlayOnLaunch: boolean;
  backgroundPlaybackBestEffort: boolean;
  alarms: boolean;
  pushReminder: boolean;
  sleepTimer: boolean;
  wifiOnlyPlayback: boolean;
  confirmMobileDataPlayback: boolean;
}

export interface RegionSummary {
  id: string;
  names: LocalizedText;
}

export interface PrefectureSummary {
  id: string;
  regionId: string;
  areaCode: string;
  names: LocalizedText;
}

export interface StationSummary {
  id: string;
  name: string;
  areaIds: string[];
  logoUrl: string;
}

export interface ProgramEntry {
  stationId: string;
  title: string;
  description: string;
  performer: string | null;
  startAt: string;
  endAt: string;
  info: string | null;
  imageUrl: string | null;
  url: string | null;
  /**
   * radiko 节目表里 ts_in_ng ≠ 0 时为 false（radiko 标记不能回听）；缺省（webProxy 省略默认值时）当作可以。
   * 回听期限另算，见 broadcastDay.ts。
   */
  timefreeAvailable?: boolean;
}

export interface OnAirSong {
  title: string;
  artist: string;
  imageUrl: string | null;
  stampDate: string;
}

export interface BootstrapResponse {
  defaultAreaId: string;
  supportedLanguages: LanguageCode[];
  featureFlags: FeatureFlags;
  regions: RegionSummary[];
  prefectures: PrefectureSummary[];
  stations: StationSummary[];
}

export interface NowPlayingResponse {
  stationId: string;
  currentProgram: ProgramEntry | null;
  currentSong: OnAirSong | null;
  currentProgramSongs: OnAirSong[];
  recentSongs: OnAirSong[];
}

/** 首页卡片用的精简节目信息。时间是东京时间的 yyyyMMddHHmmss。 */
export interface StationProgramSlot {
  title: string;
  performer: string | null;
  imageUrl: string | null;
  startAt: string;
  endAt: string;
}

/** GET /api/areas/:areaId/now-playing：该地区每个电台的「当前 + 下一档」节目。 */
export interface AreaNowPlayingResponse {
  areaId: string;
  /** 建议的刷新间隔（秒），来自 radiko 的 <ttl>。 */
  ttlSeconds: number;
  /** 键是台号；每个电台的节目按开始时间排好，通常是 2 档。 */
  stations: Record<string, StationProgramSlot[]>;
}

/**
 * GET /api/stations/:id/schedule：radiko 周节目表的全部节目，往前 7 个播出日到之后几天。
 * 每档只带一小段纯文本简介（description），不带 info；完整简介在 now-playing 里。
 */
export interface ScheduleResponse {
  stationId: string;
  /** 今天这个播出日（05:00 换日）的节目。 */
  todayPrograms: ProgramEntry[];
  weeklyPrograms: ProgramEntry[];
}

/** GET /api/stations/:id/songs?from=&to=：某段时间里播过的歌（from / to 是东京时间 yyyyMMddHHmmss）。 */
export interface SongsResponse {
  stationId: string;
  /** 按播出时间从新到旧。 */
  songs: OnAirSong[];
}

export interface LiveSessionRequest {
  stationId: string;
  preferredAreaId: string;
}

export interface LiveSessionResponse {
  sessionId: string;
  stationId: string;
  resolvedAreaId: string;
  streamUrl: string;
  fallbackStreamUrl: string | null;
  currentProgram: ProgramEntry | null;
  expiresAtEpochMillis: number;
}

export interface WebSettings {
  language: LanguageCode;
  themeMode: ThemeMode;
  startupAreaMode: StartupAreaMode;
  fixedAreaId: string;
  lastAreaId: string;
  lastStationId: string | null;
  drivingModeEnabled: boolean;
}

export interface PlaybackState {
  currentStation: StationSummary | null;
  currentProgram: ProgramEntry | null;
  isLoading: boolean;
  isPlaying: boolean;
  resolvedAreaId: string;
  expiresAtEpochMillis: number | null;
  error: string | null;
}
