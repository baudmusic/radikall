import type { LanguageCode } from "../types";

/** 播放页和节目表的文案。带参数的写成函数，各语言自己决定语序。 */
export interface PlayerCopy {
  collapse: string;
  live: string;
  replay: string;
  returnToLive: string;
  /** 「还剩 22 分钟」 */
  remaining: (duration: string) => string;
  /** 「22 分钟后开始」 */
  startsIn: (duration: string) => string;
  /** 时长：1 小时 22 分钟 / 22 分钟 */
  duration: (minutes: number) => string;
  progressLabel: string;
  back15: string;
  forward30: string;
  play: string;
  stop: string;
  pause: string;
  loading: string;
  /** 拖动气泡里的「比直播晚 22 分钟」 */
  behindLive: (duration: string) => string;
  /** 「14:34 播出」 */
  airedAt: (time: string) => string;
  /** 「14:14 起」 */
  from: (time: string) => string;
  aboutTitle: string;
  showFull: string;
  showLess: string;
  website: string;
  noDescription: string;
  logTitle: string;
  /** 有官方章节时，播出日志升级成「节目时间轴」。 */
  timelineTitle: string;
  timelineFilter: string;
  filterAll: string;
  filterTalk: string;
  filterSongs: string;
  partKind: Record<"talk" | "guest" | "feature" | "news" | "traffic" | "other", string>;
  playFromPart: (time: string) => string;
  chaptersSoon: string;
  /** 桌面右栏的「时间轴 / 字幕」切换。 */
  timelineTab: string;
  subtitlesTab: string;
  today: string;
  songCount: (count: number) => string;
  talkCount: (count: number) => string;
  /** 展开别的节目，那一档没有谈话章节。 */
  noTalk: string;
  playFromSong: (time: string) => string;
  /** 日志里已经播完、可以回听的节目右边的 ▶。 */
  playProgram: (title: string) => string;
  /** 首页桌面宽屏「东京」后面的「15 个电台」。 */
  stationCount: (count: number) => string;
  replaying: string;
  /** 0：节目表还没到，不写有几个。 */
  fullSchedule: (count: number) => string;
  areasTitle: string;
  areaCount: string;
  nationwideCount: string;
  legendCurrent: string;
  legendOn: string;
  legendOff: string;
  mapNote: string;
  nationwideHint: string;
  mapLabel: (names: string) => string;
  okinawa: string;
  scheduleTitle: string;
  backToPlayer: string;
  jumpToNow: string;
  dates: string;
  /** 节目表顶上「早上 / 白天 / 晚上 / 深夜」那一组按钮的名字（读屏用）。 */
  dayParts: string;
  morning: string;
  daytime: string;
  evening: string;
  lateNight: string;
  lateNightNote: string;
  offAir: string;
  replayable: string;
  notReplayable: string;
  notReplayableLegend: string;
  onAir: string;
  upcoming: string;
  ended: string;
  oldestDayHint: string;
  /** 「最早的 11/15 明天 05:00 后过期」 */
  expiryNote: (day: string) => string;
  pastWeek: string;
  earlier: string;
  later: string;
  detailTitle: string;
  closeDetail: string;
  noSchedule: string;
  noPrograms: string;
}

const zhCn: PlayerCopy = {
  collapse: "收起播放页",
  live: "直播",
  replay: "回听",
  returnToLive: "回到直播",
  remaining: (d) => `还剩 ${d}`,
  startsIn: (d) => `${d}后开始`,
  duration: (m) => (m >= 60 ? `${Math.floor(m / 60)} 小时${m % 60 > 0 ? ` ${m % 60} 分钟` : ""}` : `${m} 分钟`),
  progressLabel: "节目进度",
  back15: "后退 15 秒",
  forward30: "前进 30 秒",
  play: "播放",
  stop: "停止",
  pause: "暂停",
  loading: "加载中",
  behindLive: (d) => `比直播晚 ${d}`,
  airedAt: (t) => `${t} 播出`,
  from: (t) => `${t} 起`,
  aboutTitle: "关于本节目",
  showFull: "展开全文",
  showLess: "收起",
  website: "节目网站",
  noDescription: "这档节目没有简介。",
  logTitle: "播出日志",
  timelineTitle: "节目时间轴",
  timelineFilter: "只看",
  filterAll: "全部",
  filterTalk: "谈话",
  filterSongs: "歌曲",
  partKind: { talk: "谈话", guest: "嘉宾", feature: "栏目", news: "新闻和天气", traffic: "路况", other: "其他" },
  playFromPart: (t) => `从 ${t} 这段开始听`,
  chaptersSoon: "谈话章节通常在播完几小时后出现",
  timelineTab: "时间轴",
  subtitlesTab: "字幕",
  today: "今天",
  songCount: (n) => `${n} 首歌`,
  talkCount: (n) => `${n} 段谈话`,
  noTalk: "这一档没有谈话章节",
  playFromSong: (t) => `从 ${t} 这首开始听`,
  playProgram: (title) => `从头回听「${title}」`,
  stationCount: (n) => `${n} 个电台`,
  replaying: "回听中",
  fullSchedule: (n) => (n === 0 ? "完整节目表" : `完整节目表 · 今天共 ${n} 个节目`),
  areasTitle: "可收听地区",
  areaCount: "个地区可收听",
  nationwideCount: "个都道府县，全国可收听",
  legendCurrent: "当前",
  legendOn: "可收听",
  legendOff: "收不到",
  mapNote: "地图只用来看覆盖范围；点按钮切换到那个地区浏览电台。",
  nationwideHint: "全国都能收听，点「全国」打开全国电台总表",
  mapLabel: (names) => `可收听地区地图：${names}`,
  okinawa: "冲绳",
  scheduleTitle: "节目表",
  backToPlayer: "返回播放页",
  jumpToNow: "回到现在",
  dates: "日期",
  dayParts: "跳到时段",
  morning: "早上",
  daytime: "白天",
  evening: "晚上",
  lateNight: "深夜",
  lateNightNote: "即次日凌晨 0–5 点",
  offAir: "停播",
  replayable: "可回听",
  notReplayable: "不可回听",
  notReplayableLegend: "不可回听（radiko 标记）",
  onAir: "正在播",
  upcoming: "未播出",
  ended: "已播完",
  oldestDayHint: "这是还能回听的最早一天，明天 05:00 以后就过期了",
  expiryNote: (day) => `最早的 ${day} 明天 05:00 后过期`,
  pastWeek: "过去 7 天和今天",
  earlier: "更早",
  later: "之后几天",
  detailTitle: "节目详情",
  closeDetail: "关闭详情",
  noSchedule: "暂无节目表。",
  noPrograms: "这一天没有节目。",
};

const zhTw: PlayerCopy = {
  collapse: "收起播放頁",
  live: "直播",
  replay: "回聽",
  returnToLive: "回到直播",
  remaining: (d) => `還剩 ${d}`,
  startsIn: (d) => `${d}後開始`,
  duration: (m) => (m >= 60 ? `${Math.floor(m / 60)} 小時${m % 60 > 0 ? ` ${m % 60} 分鐘` : ""}` : `${m} 分鐘`),
  progressLabel: "節目進度",
  back15: "後退 15 秒",
  forward30: "前進 30 秒",
  play: "播放",
  stop: "停止",
  pause: "暫停",
  loading: "載入中",
  behindLive: (d) => `比直播晚 ${d}`,
  airedAt: (t) => `${t} 播出`,
  from: (t) => `${t} 起`,
  aboutTitle: "關於本節目",
  showFull: "展開全文",
  showLess: "收起",
  website: "節目網站",
  noDescription: "這個節目沒有簡介。",
  logTitle: "播出日誌",
  timelineTitle: "節目時間軸",
  timelineFilter: "只看",
  filterAll: "全部",
  filterTalk: "談話",
  filterSongs: "歌曲",
  partKind: { talk: "談話", guest: "來賓", feature: "單元", news: "新聞和天氣", traffic: "路況", other: "其他" },
  playFromPart: (t) => `從 ${t} 這段開始聽`,
  chaptersSoon: "談話章節通常在播完幾小時後出現",
  timelineTab: "時間軸",
  subtitlesTab: "字幕",
  today: "今天",
  songCount: (n) => `${n} 首歌`,
  talkCount: (n) => `${n} 段談話`,
  noTalk: "這一檔沒有談話章節",
  playFromSong: (t) => `從 ${t} 這首開始聽`,
  playProgram: (title) => `從頭回聽「${title}」`,
  stationCount: (n) => `${n} 個電台`,
  replaying: "回聽中",
  fullSchedule: (n) => (n === 0 ? "完整節目表" : `完整節目表 · 今天共 ${n} 個節目`),
  areasTitle: "可收聽地區",
  areaCount: "個地區可收聽",
  nationwideCount: "個都道府縣，全國可收聽",
  legendCurrent: "目前",
  legendOn: "可收聽",
  legendOff: "收不到",
  mapNote: "地圖只用來看涵蓋範圍；點按鈕切換到該地區瀏覽電台。",
  nationwideHint: "全國都能收聽，點「全國」打開全國電台總表",
  mapLabel: (names) => `可收聽地區地圖：${names}`,
  okinawa: "沖繩",
  scheduleTitle: "節目表",
  backToPlayer: "返回播放頁",
  jumpToNow: "回到現在",
  dates: "日期",
  dayParts: "跳到時段",
  morning: "早上",
  daytime: "白天",
  evening: "晚上",
  lateNight: "深夜",
  lateNightNote: "即隔天凌晨 0–5 點",
  offAir: "停播",
  replayable: "可回聽",
  notReplayable: "不可回聽",
  notReplayableLegend: "不可回聽（radiko 標記）",
  onAir: "正在播",
  upcoming: "未播出",
  ended: "已播完",
  oldestDayHint: "這是還能回聽的最早一天，明天 05:00 以後就過期了",
  expiryNote: (day) => `最早的 ${day} 明天 05:00 後過期`,
  pastWeek: "過去 7 天和今天",
  earlier: "更早",
  later: "之後幾天",
  detailTitle: "節目詳情",
  closeDetail: "關閉詳情",
  noSchedule: "暫無節目表。",
  noPrograms: "這一天沒有節目。",
};

const en: PlayerCopy = {
  collapse: "Close player",
  live: "Live",
  replay: "Replay",
  returnToLive: "Back to live",
  remaining: (d) => `${d} left`,
  startsIn: (d) => `Starts in ${d}`,
  duration: (m) => (m >= 60 ? `${Math.floor(m / 60)} h${m % 60 > 0 ? ` ${m % 60} min` : ""}` : `${m} min`),
  progressLabel: "Program progress",
  back15: "Back 15 seconds",
  forward30: "Forward 30 seconds",
  play: "Play",
  stop: "Stop",
  pause: "Pause",
  loading: "Loading",
  behindLive: (d) => `${d} behind live`,
  airedAt: (t) => `aired ${t}`,
  from: (t) => `from ${t}`,
  aboutTitle: "About this program",
  showFull: "Show more",
  showLess: "Show less",
  website: "Program website",
  noDescription: "No description for this program.",
  logTitle: "On-air log",
  timelineTitle: "Timeline",
  timelineFilter: "Show only",
  filterAll: "All",
  filterTalk: "Talk",
  filterSongs: "Songs",
  partKind: { talk: "Talk", guest: "Guest", feature: "Feature", news: "News and weather", traffic: "Traffic", other: "Other" },
  playFromPart: (t) => `Listen from the part at ${t}`,
  chaptersSoon: "Talk chapters usually appear a few hours after the programme ends",
  timelineTab: "Timeline",
  subtitlesTab: "Subtitles",
  today: "Today",
  songCount: (n) => (n === 1 ? "1 song" : `${n} songs`),
  talkCount: (n) => (n === 1 ? "1 talk" : `${n} talks`),
  noTalk: "No talk chapters for this program",
  playFromSong: (t) => `Listen from the song at ${t}`,
  playProgram: (title) => `Replay “${title}” from the start`,
  stationCount: (n) => (n === 1 ? "1 station" : `${n} stations`),
  replaying: "Replaying",
  fullSchedule: (n) => (n === 0 ? "Full schedule" : `Full schedule · ${n} programs today`),
  areasTitle: "Available in",
  areaCount: "prefectures",
  nationwideCount: "prefectures, all of Japan",
  legendCurrent: "Current",
  legendOn: "Available",
  legendOff: "Not available",
  mapNote: "The map only shows coverage. Tap a button to browse stations in that area.",
  nationwideHint: "Available everywhere. Tap “All Japan” for the nationwide station list.",
  mapLabel: (names) => `Coverage map: ${names}`,
  okinawa: "Okinawa",
  scheduleTitle: "Schedule",
  backToPlayer: "Back to player",
  jumpToNow: "Now",
  dates: "Dates",
  dayParts: "Jump to time of day",
  morning: "Morning",
  daytime: "Daytime",
  evening: "Evening",
  lateNight: "Late night",
  lateNightNote: "0–5 a.m. the next day",
  offAir: "Off air",
  replayable: "Replay available",
  notReplayable: "No replay",
  notReplayableLegend: "No replay (marked by radiko)",
  onAir: "On air",
  upcoming: "Upcoming",
  ended: "Ended",
  oldestDayHint: "This is the oldest day you can still replay. It expires tomorrow at 05:00.",
  expiryNote: (day) => `${day} expires tomorrow at 05:00`,
  pastWeek: "Past 7 days and today",
  earlier: "Earlier",
  later: "Later",
  detailTitle: "Program details",
  closeDetail: "Close details",
  noSchedule: "No schedule is available.",
  noPrograms: "No programs on this day.",
};

const ja: PlayerCopy = {
  collapse: "プレーヤーを閉じる",
  live: "ライブ",
  replay: "タイムフリー",
  returnToLive: "ライブに戻る",
  remaining: (d) => `残り ${d}`,
  startsIn: (d) => `${d}後に開始`,
  duration: (m) => (m >= 60 ? `${Math.floor(m / 60)}時間${m % 60 > 0 ? `${m % 60}分` : ""}` : `${m}分`),
  progressLabel: "番組の進行",
  back15: "15 秒戻る",
  forward30: "30 秒進む",
  play: "再生",
  stop: "停止",
  pause: "一時停止",
  loading: "読み込み中",
  behindLive: (d) => `ライブより${d}遅れ`,
  airedAt: (t) => `${t} オンエア`,
  from: (t) => `${t}〜`,
  aboutTitle: "番組について",
  showFull: "すべて表示",
  showLess: "閉じる",
  website: "番組サイト",
  noDescription: "この番組の紹介文はありません。",
  logTitle: "オンエアログ",
  timelineTitle: "番組タイムライン",
  timelineFilter: "絞り込み",
  filterAll: "すべて",
  filterTalk: "トーク",
  filterSongs: "曲",
  partKind: { talk: "トーク", guest: "ゲスト", feature: "コーナー", news: "ニュース・天気", traffic: "交通情報", other: "その他" },
  playFromPart: (t) => `${t} から聴く`,
  chaptersSoon: "トークのチャプターは放送終了の数時間後に表示されます",
  timelineTab: "タイムライン",
  subtitlesTab: "字幕",
  today: "今日",
  songCount: (n) => `${n} 曲`,
  talkCount: (n) => `トーク ${n}`,
  noTalk: "この番組にトークのチャプターはありません",
  playFromSong: (t) => `${t} の曲から聴く`,
  playProgram: (title) => `「${title}」を最初から聴く`,
  stationCount: (n) => `${n} 局`,
  replaying: "再生中",
  fullSchedule: (n) => (n === 0 ? "番組表" : `番組表 · 今日は ${n} 番組`),
  areasTitle: "聴取可能エリア",
  areaCount: "エリアで聴取可能",
  nationwideCount: "都道府県、全国で聴取可能",
  legendCurrent: "現在地",
  legendOn: "聴取可能",
  legendOff: "対象外",
  mapNote: "地図は範囲の目安です。ボタンを押すとそのエリアの局を表示します。",
  nationwideHint: "全国で聴けます。「全国」で全国の局一覧を表示します",
  mapLabel: (names) => `聴取可能エリアの地図：${names}`,
  okinawa: "沖縄",
  scheduleTitle: "番組表",
  backToPlayer: "プレーヤーに戻る",
  jumpToNow: "現在へ",
  dates: "日付",
  dayParts: "時間帯へ移動",
  morning: "朝",
  daytime: "昼",
  evening: "夜",
  lateNight: "深夜",
  lateNightNote: "翌日の午前 0〜5 時",
  offAir: "放送休止",
  replayable: "タイムフリー可",
  notReplayable: "タイムフリー不可",
  notReplayableLegend: "タイムフリー不可（radiko による指定）",
  onAir: "放送中",
  upcoming: "これから",
  ended: "放送終了",
  oldestDayHint: "タイムフリーで聴ける最も古い日です。明日 05:00 に期限が切れます。",
  expiryNote: (day) => `${day} は明日 05:00 に期限切れ`,
  pastWeek: "過去 7 日間と今日",
  earlier: "前へ",
  later: "次へ",
  detailTitle: "番組詳細",
  closeDetail: "詳細を閉じる",
  noSchedule: "番組表はまだありません。",
  noPrograms: "この日の番組はありません。",
};

const ko: PlayerCopy = {
  collapse: "플레이어 닫기",
  live: "라이브",
  replay: "다시 듣기",
  returnToLive: "라이브로",
  remaining: (d) => `${d} 남음`,
  startsIn: (d) => `${d} 후 시작`,
  duration: (m) => (m >= 60 ? `${Math.floor(m / 60)}시간${m % 60 > 0 ? ` ${m % 60}분` : ""}` : `${m}분`),
  progressLabel: "프로그램 진행",
  back15: "15초 뒤로",
  forward30: "30초 앞으로",
  play: "재생",
  stop: "정지",
  pause: "일시정지",
  loading: "불러오는 중",
  behindLive: (d) => `라이브보다 ${d} 늦음`,
  airedAt: (t) => `${t} 방송`,
  from: (t) => `${t}부터`,
  aboutTitle: "프로그램 소개",
  showFull: "전체 보기",
  showLess: "접기",
  website: "프로그램 사이트",
  noDescription: "이 프로그램은 소개가 없습니다.",
  logTitle: "방송 로그",
  timelineTitle: "방송 타임라인",
  timelineFilter: "보기",
  filterAll: "전체",
  filterTalk: "토크",
  filterSongs: "노래",
  partKind: { talk: "토크", guest: "게스트", feature: "코너", news: "뉴스와 날씨", traffic: "교통 정보", other: "기타" },
  playFromPart: (t) => `${t}부터 듣기`,
  chaptersSoon: "토크 챕터는 보통 방송이 끝나고 몇 시간 뒤에 나타납니다",
  timelineTab: "타임라인",
  subtitlesTab: "자막",
  today: "오늘",
  songCount: (n) => `${n}곡`,
  talkCount: (n) => `토크 ${n}`,
  noTalk: "이 프로그램에는 토크 챕터가 없습니다",
  playFromSong: (t) => `${t} 곡부터 듣기`,
  playProgram: (title) => `「${title}」 처음부터 다시 듣기`,
  stationCount: (n) => `방송국 ${n}곳`,
  replaying: "다시 듣는 중",
  fullSchedule: (n) => (n === 0 ? "전체 편성표" : `전체 편성표 · 오늘 ${n}개 프로그램`),
  areasTitle: "청취 가능 지역",
  areaCount: "개 지역에서 청취 가능",
  nationwideCount: "개 도도부현, 전국 청취 가능",
  legendCurrent: "현재",
  legendOn: "청취 가능",
  legendOff: "청취 불가",
  mapNote: "지도는 범위만 보여 줍니다. 버튼을 누르면 그 지역의 방송국을 봅니다.",
  nationwideHint: "전국에서 들을 수 있습니다. ‘전국’을 누르면 전국 방송국 목록을 엽니다",
  mapLabel: (names) => `청취 가능 지역 지도: ${names}`,
  okinawa: "오키나와",
  scheduleTitle: "편성표",
  backToPlayer: "플레이어로",
  jumpToNow: "지금으로",
  dates: "날짜",
  dayParts: "시간대로 이동",
  morning: "아침",
  daytime: "낮",
  evening: "저녁",
  lateNight: "심야",
  lateNightNote: "다음 날 새벽 0–5시",
  offAir: "방송 휴지",
  replayable: "다시 듣기 가능",
  notReplayable: "다시 듣기 불가",
  notReplayableLegend: "다시 듣기 불가(radiko 지정)",
  onAir: "방송 중",
  upcoming: "방송 예정",
  ended: "방송 종료",
  oldestDayHint: "다시 들을 수 있는 가장 오래된 날입니다. 내일 05:00에 만료됩니다.",
  expiryNote: (day) => `${day}은(는) 내일 05:00에 만료`,
  pastWeek: "지난 7일과 오늘",
  earlier: "이전",
  later: "다음",
  detailTitle: "프로그램 상세",
  closeDetail: "상세 닫기",
  noSchedule: "표시할 편성표가 없습니다.",
  noPrograms: "이날은 프로그램이 없습니다.",
};

const TABLE: Record<LanguageCode, PlayerCopy> = { "zh-CN": zhCn, "zh-TW": zhTw, en, ja, ko };

export function playerCopy(language: LanguageCode): PlayerCopy {
  return TABLE[language];
}
