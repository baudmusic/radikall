import type { LanguageCode } from "../types";

/** 全部电台的节目表（canvas「Radikall 节目表」）的文案，五种语言。「还剩」「后开始」这些和播放页共用 nowPlaying/copy.ts。 */
type Five = [zhCN: string, zhTW: string, en: string, ja: string, ko: string];
const INDEX: Record<LanguageCode, number> = { "zh-CN": 0, "zh-TW": 1, en: 2, ja: 3, ko: 4 };

export type TimetableCopy = ReturnType<typeof timetableCopy>;

export function timetableCopy(language: LanguageCode) {
  const i = INDEX[language] ?? 2;
  const p = (values: Five) => values[i];
  return {
    gridLabel: p(["全部电台的节目表", "全部電台的節目表", "Timetable of all stations", "全放送局の番組表", "전체 방송국 편성표"]),
    dayline: p(["跳到一天里的哪个时间", "跳到一天裡的哪個時間", "Jump to a time of day", "一日の中の時刻へ移動", "하루 중 시각으로 이동"]),
    onlyFavorites: p(["只看收藏的电台", "只看收藏的電台", "Saved stations only", "お気に入りの放送局だけ", "즐겨찾는 방송국만"]),
    noFavorites: p(["还没有收藏的电台。在播放页右上角点星星就能收藏。", "還沒有收藏的電台。在播放頁右上角點星星就能收藏。", "No saved stations yet. Tap the star on the player page to save one.", "お気に入りの放送局がまだありません。再生画面右上の星で追加できます。", "즐겨찾는 방송국이 없습니다. 재생 화면 오른쪽 위의 별을 눌러 추가하세요."]),
    showAll: p(["看全部电台", "看全部電台", "Show all stations", "すべての放送局を表示", "전체 방송국 보기"]),
    failed: p(["没拿到这一天的节目表", "沒拿到這一天的節目表", "Couldn’t load this day", "この日の番組表を取得できませんでした", "이 날의 편성표를 불러오지 못했습니다"]),
    retry: p(["再试一次", "再試一次", "Try again", "もう一度", "다시 시도"]),
    listenLive: p(["听直播", "聽直播", "Listen live", "ライブで聴く", "생방송 듣기"]),
    listeningLive: p(["正在听", "正在聽", "Listening", "再生中", "듣는 중"]),
    fromStart: p(["从头听", "從頭聽", "From the start", "最初から", "처음부터"]),
    replay: p(["回听", "回聽", "Replay", "タイムフリー", "다시 듣기"]),
    remind: p(["提醒我", "提醒我", "Remind me", "お知らせ", "알림 받기"]),
    reminded: p(["已设提醒", "已設提醒", "Reminder set", "お知らせ設定済み", "알림 설정됨"]),
    detail: p(["详情", "詳情", "Details", "詳細", "상세"]),
    close: p(["收起", "收起", "Close", "閉じる", "닫기"]),
    noReplay: p(["radiko 不提供这一档的回听", "radiko 不提供這一檔的回聽", "Not available for replay", "タイムフリー対象外", "다시 듣기 미제공"]),
    expired: p(["已过回听期限", "已過回聽期限", "Replay has expired", "聴取期限が過ぎました", "다시 듣기 기간 만료"]),
    until: (day: string) => p([`能回听到 ${day} 早上 5 点`, `能回聽到 ${day} 早上 5 點`, `Replay until ${day}, 5 am`, `${day} 朝5時まで聴けます`, `${day} 오전 5시까지`]),
    previous: p(["这个台的上一档", "這個台的上一檔", "Previous on this station", "この局の前の番組", "이 방송국의 이전 프로그램"]),
    next: p(["这个台的下一档", "這個台的下一檔", "Next on this station", "この局の次の番組", "이 방송국의 다음 프로그램"]),
  };
}
