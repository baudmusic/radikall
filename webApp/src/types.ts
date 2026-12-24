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
  /** 不经 radiko 的台：只有直播，没有回听（特供版的湘南ビーチFM）。 */
  liveOnly?: boolean;
  /** 只在有活动的那天才有节目的频道，平时不列出来（见 eventStation.ts）。 */
  eventOnly?: boolean;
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

/** GET /api/song-links：各家音乐平台上这首歌的编号；null 是没有这首歌，没写的是这次没查成。 */
export interface SongIds {
  netease?: string | null;
  qq?: string | null;
}

export interface OnAirSong {
  title: string;
  artist: string;
  /** 没有封面（radiko 给的是灰图）时为 null。 */
  imageUrl: string | null;
  stampDate: string;
  /** 没有封面的歌在 iTunes 上的编号；radiko 只给一部分歌。 */
  appleId?: string | null;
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

/** POST /api/playback/pass：radiko 的通行证，管一个地区的所有电台，直播和回听都行。 */
export interface PlaybackPassResponse {
  token: string;
  /** radiko 认定的地区，要和通行证一起交给它。 */
  areaId: string;
  validForMillis: number;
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

/**
 * POST /api/playback/timefree-session：回听（タイムフリー）会话。
 * ft / to 是节目的起止时间（东京时间 yyyyMMddHHmmss，取自节目表），seek 是从哪个时刻开始播，省略时从 ft 开始。
 * 只接受节目表里能回听的节目：已经播完、在回听期限内、radiko 没标记不能回听；正在播的节目可以从开头「追着听」。
 */
export interface TimefreeSessionRequest {
  stationId: string;
  preferredAreaId: string;
  ft: string;
  to: string;
  seek?: string | null;
}

export interface TimefreeSessionResponse {
  sessionId: string;
  stationId: string;
  resolvedAreaId: string;
  /** master 播放列表；拖动时在后面加 `?seek=yyyyMMddHHmmss` 重新加载，不用重新认证。 */
  streamUrl: string;
  program: ProgramEntry;
  /** 实际开始的时刻（请求的 seek 夹到节目范围里以后）。 */
  seek: string;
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

/** 正在回听的节目和位置。位置是「播到的那一刻」的时间戳（毫秒），从播放器的 PROGRAM-DATE-TIME 算出来。 */
export interface ReplayState {
  program: ProgramEntry;
  positionMillis: number;
}

export interface PlaybackState {
  currentStation: StationSummary | null;
  currentProgram: ProgramEntry | null;
  /** null 是直播；不为 null 时在回听这一档。颜色就是模式：直播蓝色舞台，回听韓紅花。 */
  replay: ReplayState | null;
  isLoading: boolean;
  isPlaying: boolean;
  resolvedAreaId: string;
  expiresAtEpochMillis: number | null;
  error: string | null;
}
