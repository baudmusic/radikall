import type { LanguageCode } from "./types";

/*
 * 分区导航、节目搜索、「我的」、开播提醒的文案（五种语言）。
 * 和 Kotlin 的 AppLocalization.kt「第五轮」那一段是同一套字，改的时候两边一起改。
 */

type Five = [zhCN: string, zhTW: string, en: string, ja: string, ko: string];
const INDEX: Record<LanguageCode, number> = { "zh-CN": 0, "zh-TW": 1, en: 2, ja: 3, ko: 4 };

export function libraryCopy(language: LanguageCode) {
  const i = INDEX[language] ?? 2;
  const p = (values: Five) => values[i];
  return {
    tabRadio: p(["电台", "電台", "Stations", "放送局", "방송국"]),
    /** 网页版第三步起叫「发现」：搜索框下面多了今日话题和飙升榜。原生端还只有搜索，暂时仍叫「搜索」。 */
    tabSearch: p(["发现", "發現", "Discover", "見つける", "둘러보기"]),
    tabTable: p(["节目表", "節目表", "Timetable", "番組表", "편성표"]),
    tabMine: p(["我的", "我的", "Library", "マイ", "보관함"]),
    mainTabsLabel: p(["分区", "分區", "Sections", "セクション", "섹션"]),
    searchPlaceholder: p(["搜索节目、播客、主持人", "搜尋節目、Podcast、主持人", "Search programs, podcasts, hosts", "番組・ポッドキャスト・出演者を検索", "프로그램, 팟캐스트, 진행자 검색"]),
    clearQuery: p(["清空", "清空", "Clear", "クリア", "지우기"]),
    recentSearches: p(["最近搜索", "最近搜尋", "Recent searches", "最近の検索", "최근 검색"]),
    clearAction: p(["清除", "清除", "Clear", "クリア", "지우기"]),
    removeAction: p(["删除", "刪除", "Remove", "削除", "삭제"]),
    popularTitle: p(["大家在回听", "大家在回聽", "Popular replays", "みんなが聴いている", "많이 듣는 다시 듣기"]),
    popularSubtitle: (area: string) => p([`${area} · 过去 7 天`, `${area} · 過去 7 天`, `${area} · past 7 days`, `${area}・過去7日間`, `${area} · 최근 7일`]),
    searchSectionNow: p(["正在播", "正在播", "On air now", "放送中", "방송 중"]),
    searchSectionUpcoming: p(["将播出", "即將播出", "Coming up", "これから", "방송 예정"]),
    searchSectionPast: p(["可以回听", "可以回聽", "Replay", "タイムフリー", "다시 듣기"]),
    searchSectionStations: p(["电台", "電台", "Stations", "放送局", "방송국"]),
    searchUpcomingHint: p(["点铃铛设开播提醒", "點鈴鐺設開播提醒", "Tap the bell for a reminder", "ベルで放送開始をお知らせ", "종을 눌러 알림 설정"]),
    searchPastHint: p(["点 ▶ 从头听", "點 ▶ 從頭聽", "Tap ▶ to play from the start", "▶ で最初から再生", "▶ 처음부터 듣기"]),
    filterLabel: p(["筛选", "篩選", "Filter", "絞り込み", "필터"]),
    filterAll: p(["全部", "全部", "All", "すべて", "전체"]),
    filterPast: p(["可回听", "可回聽", "Replay", "タイムフリー", "다시 듣기"]),
    filterUpcoming: p(["将播出", "即將播出", "Upcoming", "これから", "예정"]),
    searchCount: (area: string, count: number) => p([`${area} · 共 ${count} 档`, `${area} · 共 ${count} 檔`, `${area} · ${count} programs`, `${area}・${count}件`, `${area} · ${count}개`]),
    searchedAsPrefix: p(["按 ", "按 ", "Showing results for ", "", ""]),
    searchedAsSuffix: p([" 搜索", " 搜尋", "", " で検索", " (으)로 검색"]),
    searchOriginalInstead: (query: string) => p([`仍搜「${query}」`, `仍搜「${query}」`, `Search “${query}” instead`, `「${query}」で検索`, `‘${query}’ 그대로 검색`]),
    bestMatch: p(["最佳匹配", "最佳匹配", "Top match", "ベストマッチ", "최적 결과"]),
    aliasExplanation: (alias: string) => p([`「${alias}」是这档节目的通称`, `「${alias}」是這檔節目的通稱`, `“${alias}” is this program's nickname`, `「${alias}」はこの番組の通称`, `‘${alias}’은(는) 이 프로그램의 약칭`]),
    replayOn: (date: string) => p([`回听 ${date}`, `回聽 ${date}`, `Replay ${date}`, `${date} を聴く`, `${date} 다시 듣기`]),
    remindOn: (date: string) => p([`提醒 ${date}`, `提醒 ${date}`, `Remind ${date}`, `${date} にお知らせ`, `${date} 알림`]),
    favoriteAction: p(["收藏", "收藏", "Save", "お気に入り", "즐겨찾기"]),
    favoritedLabel: p(["已收藏", "已收藏", "Saved", "お気に入り済み", "즐겨찾기됨"]),
    mentionsOnly: (count: number, key: string) => p([
      `另有 ${count} 档节目只在介绍里提到「${key}」`,
      `另有 ${count} 檔節目只在介紹裡提到「${key}」`,
      `${count} more only mention “${key}” in their description`,
      `ほかに紹介文で「${key}」に触れている番組 ${count}件`,
      `설명에만 ‘${key}’이(가) 나오는 프로그램 ${count}개`,
    ]),
    noSearchResults: (query: string) => p([`没有找到「${query}」`, `沒有找到「${query}」`, `No results for “${query}”`, `「${query}」は見つかりませんでした`, `‘${query}’ 검색 결과 없음`]),
    searchFailed: p(["搜索失败，稍后再试", "搜尋失敗，稍後再試", "Search failed. Try again later.", "検索できませんでした。しばらくしてからお試しください", "검색하지 못했습니다. 잠시 후 다시 시도하세요"]),
    alsoOnStations: (total: number) => p([`等 ${total} 台`, `等 ${total} 台`, `+${total - 1} stations`, `ほか${total - 1}局`, `외 ${total - 1}개 방송국`]),
    onAirNowTag: p(["直播中", "直播中", "Live", "放送中", "방송 중"]),
    notReplayable: p(["不能回听", "不能回聽", "Not available", "タイムフリー対象外", "다시 듣기 불가"]),
    today: p(["今天", "今天", "Today", "今日", "오늘"]),
    tonight: p(["今晚", "今晚", "Tonight", "今夜", "오늘 밤"]),
    continueListening: p(["继续收听", "繼續收聽", "Continue listening", "続きから聴く", "이어 듣기"]),
    clearHistory: p(["清除记录", "清除記錄", "Clear history", "履歴を消去", "기록 지우기"]),
    favoriteStationsTitle: p(["收藏的电台", "收藏的電台", "Saved stations", "お気に入りの放送局", "즐겨찾는 방송국"]),
    favoriteStationsHint: p(["点一下就开始听", "點一下就開始聽", "Tap to listen", "タップで再生", "탭하면 재생"]),
    favoriteProgramsTitle: p(["收藏的节目", "收藏的節目", "Saved programs", "お気に入りの番組", "즐겨찾는 프로그램"]),
    favoriteProgramsHint: p(["铃铛：每周开播提醒", "鈴鐺：每週開播提醒", "Bell: remind me weekly", "ベル：毎週お知らせ", "종: 매주 알림"]),
    upcomingRemindersTitle: p(["即将提醒", "即將提醒", "Reminders", "お知らせ予定", "예정된 알림"]),
    liveTag: p(["直播", "直播", "Live", "ライブ", "라이브"]),
    replayTag: p(["回听", "回聽", "Replay", "タイムフリー", "다시 듣기"]),
    addAction: p(["添加", "新增", "Add", "追加", "추가"]),
    listenedFor: (minutes: number) => p([`听了 ${minutes} 分钟`, `聽了 ${minutes} 分鐘`, `Listened ${minutes} min`, `${minutes}分聴取`, `${minutes}분 들음`]),
    remainingShort: (minutes: number) => {
      const h = Math.floor(minutes / 60);
      const m = minutes % 60;
      return h > 0
        ? p([`还剩 ${h} 小时 ${m} 分`, `還剩 ${h} 小時 ${m} 分`, `${h}h ${m}m left`, `残り${h}時間${m}分`, `${h}시간 ${m}분 남음`])
        : p([`还剩 ${m} 分`, `還剩 ${m} 分`, `${m}m left`, `残り${m}分`, `${m}분 남음`]);
    },
    weeklyAt: (day: string, time: string) => p([`每${day} ${time}`, `每${day} ${time}`, `Every ${day} ${time}`, `毎週${day}曜 ${time}`, `매주 ${day}요일 ${time}`]),
    nextOn: (label: string) => p([`下次 ${label}`, `下次 ${label}`, `Next ${label}`, `次回 ${label}`, `다음 ${label}`]),
    noHistoryYet: p(["还没有收听记录", "還沒有收聽記錄", "Nothing here yet", "まだ聴取履歴がありません", "아직 들은 기록이 없습니다"]),
    noFavoriteStationsYet: p(["在播放页顶栏点 ☆ 收藏电台", "在播放頁頂欄點 ☆ 收藏電台", "Tap ☆ on the player to save a station", "再生画面の ☆ で放送局を追加", "재생 화면의 ☆로 방송국 추가"]),
    noFavoriteProgramsYet: p(["在播放页点节目名，在节目主页里收藏", "在播放頁點節目名，在節目主頁裡收藏", "Tap a program’s name on the player, then Save", "再生画面で番組名をタップして追加", "재생 화면에서 프로그램 이름을 눌러 추가"]),
    noRemindersYet: p(["在搜索或节目表里点铃铛设提醒", "在搜尋或節目表裡點鈴鐺設提醒", "Tap a bell in search or the schedule", "検索や番組表のベルで設定", "검색이나 편성표의 종을 눌러 설정"]),
    reminderSheetTitle: p(["开播提醒", "開播提醒", "Reminder", "放送開始のお知らせ", "방송 시작 알림"]),
    reminderAtStart: p(["开播时", "開播時", "When it starts", "開始時", "시작할 때"]),
    reminderMinutesBefore: (minutes: number) => p([`提前 ${minutes} 分钟`, `提前 ${minutes} 分鐘`, `${minutes} min before`, `${minutes}分前`, `${minutes}분 전`]),
    reminderWeekly: p(["每周都提醒", "每週都提醒", "Every week", "毎週お知らせ", "매주 알림"]),
    reminderWeeklyHint: p(["每周这个时候播出时都提醒你，并加入收藏的节目", "每週這個時候播出時都提醒你，並加入收藏的節目", "Remind me each week and save the program", "毎週この時間にお知らせし、お気に入りに追加", "매주 알려 주고 즐겨찾기에 추가"]),
    reminderRemove: p(["取消提醒", "取消提醒", "Remove reminder", "お知らせを解除", "알림 해제"]),
    doneAction: p(["完成", "完成", "Done", "完了", "완료"]),
    reminderOnce: p(["只提醒这一次", "只提醒這一次", "Just this once", "今回だけ", "이번만"]),
    reminderWeeklyShort: p(["每周", "每週", "Weekly", "毎週", "매주"]),
    reminderWebNote: p([
      "网页版只在这个页面开着时提醒（关掉标签页就不会提醒）。",
      "網頁版只在這個頁面開著時提醒（關掉分頁就不會提醒）。",
      "The web app can only remind you while this page is open.",
      "Web版はこのページを開いている間だけお知らせします。",
      "웹 버전은 이 페이지가 열려 있을 때만 알려 줍니다.",
    ]),
    reminderNotificationTitle: (title: string) => p([`「${title}」快开始了`, `「${title}」快開始了`, `“${title}” is about to start`, `「${title}」がまもなく始まります`, `‘${title}’ 곧 시작`]),
    reminderNotificationBody: (station: string, time: string) => p([`${station} · ${time} 开播，点这里收听`, `${station} · ${time} 開播，點這裡收聽`, `${station} · starts at ${time}. Tap to listen.`, `${station}・${time}開始。タップで再生`, `${station} · ${time} 시작. 탭하여 듣기`]),
    favoriteStationAction: p(["收藏这个台", "收藏這個台", "Save station", "放送局をお気に入りに追加", "방송국 즐겨찾기"]),
    unfavoriteStationAction: p(["取消收藏这个台", "取消收藏這個台", "Remove saved station", "お気に入りから外す", "즐겨찾기 해제"]),
    remindAction: p(["提醒", "提醒", "Remind", "お知らせ", "알림"]),
    playAction: p(["播放", "播放", "Play", "再生", "재생"]),
    navSoon: p(["即将推出", "即將推出", "Coming soon", "近日公開", "준비 중"]),
    showAllStations: (count: number) => p([`全部 ${count} 个电台`, `全部 ${count} 個電台`, `All ${count} stations`, `全${count}局`, `전체 ${count}개 방송국`]),
    showFewerStations: p(["收起", "收起", "Show fewer", "閉じる", "접기"]),
    moreAirings: (count: number) => p([`还有 ${count} 次播出`, `還有 ${count} 次播出`, `${count} more airing${count > 1 ? "s" : ""}`, `ほか${count}回の放送`, `다른 방송 ${count}회`]),
    hideAirings: p(["收起", "收起", "Hide", "閉じる", "접기"]),
    recentStationsTitle: p(["最近听过的台", "最近聽過的台", "Recently played", "最近聴いた放送局", "최근 들은 방송국"]),
    recentStationsHint: p(["点一下接着听直播", "點一下接著聽直播", "Tap to listen live", "タップでライブを再生", "탭하면 라이브 재생"]),
    // ───── 第六轮：节目详情、收藏管理 ─────
    closeAction: p(["关闭", "關閉", "Close", "閉じる", "닫기"]),
    listenLive: p(["收听直播", "收聽直播", "Listen live", "ライブで聴く", "라이브 듣기"]),
    upcomingTag: p(["将播出", "即將播出", "Upcoming", "放送予定", "방송 예정"]),
    noAiringsFound: p(["这一周没有找到这档节目的播出", "這一週沒有找到這檔節目的播出", "No airings found this week", "今週の放送は見つかりませんでした", "이번 주 방송을 찾지 못했습니다"]),
    weekdayRange: (from: string, to: string) => p([`${from}至${to}`, `${from}至${to}`, `${from}–${to}`, `${from}〜${to}曜`, `${from}~${to}요일`]),
    weekdayList: (days: string[]) => p([days.join("、"), days.join("、"), days.join(", "), `${days.join("・")}曜`, `${days.join("·")}요일`]),
    editAction: p(["编辑", "編輯", "Edit", "編集", "편집"]),
    removeFromFavorites: p(["移出收藏", "移出收藏", "Remove", "お気に入りから外す", "즐겨찾기에서 삭제"]),
    removedFavorite: (name: string) => p([`已取消收藏 ${name}`, `已取消收藏 ${name}`, `Removed ${name}`, `${name} をお気に入りから外しました`, `${name} 즐겨찾기 해제됨`]),
    undoAction: p(["撤销", "復原", "Undo", "元に戻す", "실행 취소"]),
    unfavoriteAction: p(["取消收藏", "取消收藏", "Remove from saved", "お気に入りから外す", "즐겨찾기 해제"]),
    favoriteStationMenu: p(["收藏这个台", "收藏這個台", "Save station", "お気に入りに追加", "즐겨찾기 추가"]),
    listenAction: p(["开始收听", "開始收聽", "Listen", "聴く", "듣기"]),
    nowOnAirRange: (range: string) => p([`正在播 · ${range}`, `正在播 · ${range}`, `On air · ${range}`, `放送中・${range}`, `방송 중 · ${range}`]),
    favoriteStationsHintTouch: p(["点一下就开始听 · 长按看在播什么", "點一下就開始聽 · 長按看在播什麼", "Tap to listen · hold to see what's on", "タップで再生・長押しで番組を見る", "탭하면 재생 · 길게 눌러 방송 보기"]),
    favoriteStationsHintMouse: p(["点一下就开始听 · 右键看在播什么", "點一下就開始聽 · 右鍵看在播什麼", "Click to listen · right-click to see what's on", "クリックで再生・右クリックで番組を見る", "클릭하면 재생 · 우클릭으로 방송 보기"]),
    favoriteProgramsTapHint: p(["点一行看节目详情", "點一行看節目詳情", "Tap for details", "タップで詳細", "탭하면 상세 정보"]),
    removeHint: p(["点 ✕ 移出", "點 ✕ 移出", "Tap ✕ to remove", "✕ で外す", "✕로 삭제"]),
    continueListeningEmpty: p([
      "回听过的节目会在这里，从上次停下的地方接着听",
      "回聽過的節目會在這裡，從上次停下的地方接著聽",
      "Replays you start show up here, ready to pick up where you left off",
      "タイムフリーで聴いた番組は、ここから続きを再生できます",
      "다시 듣기한 프로그램을 여기서 이어 들을 수 있어요",
    ]),
  };
}

export type LibraryCopy = ReturnType<typeof libraryCopy>;
