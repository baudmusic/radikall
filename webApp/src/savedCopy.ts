import type { LanguageCode } from "./types";

/*
 * 收藏的歌和人、时间点分享、稍后听的文案（五种语言；canvas「第二步：歌、人、分享、稍后听」）。
 */

type Five = [zhCN: string, zhTW: string, en: string, ja: string, ko: string];
const INDEX: Record<LanguageCode, number> = { "zh-CN": 0, "zh-TW": 1, en: 2, ja: 3, ko: 4 };

export type SavedCopy = ReturnType<typeof savedCopy>;

export function savedCopy(language: LanguageCode) {
  const i = INDEX[language] ?? 2;
  const p = (values: Five) => values[i];
  return {
    back: p(["返回", "返回", "Back", "戻る", "뒤로"]),
    all: (count: number) => p([`全部 ${count}`, `全部 ${count}`, `All ${count}`, `すべて ${count}`, `전체 ${count}`]),
    copied: p(["已复制", "已複製", "Copied", "コピーしました", "복사됨"]),
    copyFailed: p(["浏览器不让复制，请手动复制", "瀏覽器不讓複製，請手動複製", "Your browser blocked copying", "コピーできませんでした", "복사할 수 없습니다"]),

    // ───── 歌 ─────
    saveLabel: p(["收藏", "收藏", "Save", "お気に入り", "즐겨찾기"]),
    savedLabel: p(["已收藏", "已收藏", "Saved", "お気に入り済み", "즐겨찾기됨"]),
    songsTitle: p(["收藏的歌", "收藏的歌", "Saved songs", "お気に入りの曲", "즐겨찾는 노래"]),
    saveSong: (title: string) => p([`收藏 ${title}`, `收藏 ${title}`, `Save ${title}`, `${title} をお気に入りに追加`, `${title} 즐겨찾기`]),
    openSong: (title: string) => p([`${title} 的歌曲卡`, `${title} 的歌曲卡`, `About ${title}`, `${title} の詳細`, `${title} 정보`]),
    copySong: p(["复制歌名", "複製歌名", "Copy title", "曲名をコピー", "곡명 복사"]),
    copyList: p(["复制歌单", "複製歌單", "Copy list", "リストをコピー", "목록 복사"]),
    songCount: (count: number) => p([`${count} 首`, `${count} 首`, `${count} song${count === 1 ? "" : "s"}`, `${count}曲`, `${count}곡`]),
    heardTitle: p(["在广播里听到过", "在廣播裡聽到過", "Heard on the radio", "ラジオで聴いた", "라디오에서 들음"]),
    heardHint: p(["从这首歌开始听", "從這首歌開始聽", "Play from this song", "この曲から再生", "이 곡부터 듣기"]),
    playFromSong: (when: string) => p([`从 ${when} 开始听`, `從 ${when} 開始聽`, `Play from ${when}`, `${when} から再生`, `${when}부터 듣기`]),
    replayEnded: p(["已过回听期", "已過回聽期", "No longer available", "配信終了", "다시 듣기 종료"]),
    fullVersion: p(["去听完整版", "去聽完整版", "Listen in full", "フルで聴く", "전곡 듣기"]),
    fullVersionHint: p(["直接打开这首歌", "直接開啟這首歌", "Opens this song", "この曲を開きます", "이 곡을 엽니다"]),
    serviceSearch: p(["搜索结果", "搜尋結果", "Search results", "検索結果", "검색 결과"]),
    serviceFinding: p(["正在找", "正在找", "Looking", "検索中", "찾는 중"]),
    serviceNone: p(["没找到", "沒找到", "Not found", "見つかりません", "찾지 못함"]),
    findFull: (title: string) => p([`去音乐平台找 ${title}`, `去音樂平台找 ${title}`, `Find ${title} elsewhere`, `${title} を音楽サービスで探す`, `${title} 음악 서비스에서 찾기`]),
    fromThisSong: p(["从这首开始听", "從這首開始聽", "Play from here", "この曲から再生", "이 곡부터 듣기"]),
    songCard: p(["看这首歌", "看這首歌", "About this song", "この曲について", "이 곡 정보"]),

    // ───── 人 ─────
    host: p(["主持", "主持", "Host", "パーソナリティ", "진행"]),
    guest: p(["嘉宾", "來賓", "Guest", "ゲスト", "게스트"]),
    peopleTitle: p(["收藏的人", "收藏的人", "Saved people", "お気に入りの人", "즐겨찾는 사람"]),
    personRow: p(["人物", "人物", "Person", "出演者", "인물"]),
    regularShows: p(["固定节目", "固定節目", "Regular shows", "レギュラー番組", "고정 프로그램"]),
    showCount: (count: number) => p([`${count} 档`, `${count} 檔`, `${count} show${count === 1 ? "" : "s"}`, `${count}番組`, `${count}개`]),
    guestShows: p(["做客", "作客", "Guest spots", "ゲスト出演", "게스트 출연"]),
    twoWeeks: p(["前后一周", "前後一週", "This week and last", "前後1週間", "앞뒤 1주"]),
    chipReplay: p(["点日期回听", "點日期回聽", "Tap a date to replay", "日付をタップで再生", "날짜를 눌러 다시 듣기"]),
    chipRemind: p(["还没播，点了到时提醒", "還沒播，點了到時提醒", "Not aired yet: tap for a reminder", "放送前：タップでお知らせ", "방송 전: 눌러서 알림"]),
    noReplay: p(["不能回听", "不能回聽", "No replay", "タイムフリー対象外", "다시 듣기 불가"]),
    asGuest: p(["作为嘉宾", "作為來賓", "as a guest", "ゲスト出演", "게스트로 출연"]),
    guestAlerts: p(["做客时提醒我", "作客時提醒我", "Alert me to guest spots", "ゲスト出演をお知らせ", "게스트 출연 알림"]),
    noShows: p(["前后一周没有找到出演的节目", "前後一週沒有找到出演的節目", "No shows found this week or last", "前後1週間の出演は見つかりませんでした", "앞뒤 1주간 출연을 찾지 못했습니다"]),
    personFailed: p(["没有取到，稍后再试", "沒有取到，稍後再試", "Could not load. Try again later.", "読み込めませんでした", "불러오지 못했습니다"]),
    less: p(["收起", "收起", "Show less", "閉じる", "접기"]),

    // ───── 分享 ─────
    share: p(["分享", "分享", "Share", "共有", "공유"]),
    shareMoment: p(["分享这一刻", "分享這一刻", "Share this moment", "この瞬間を共有", "이 순간 공유"]),
    sharePart: p(["分享这一段", "分享這一段", "Share this part", "このパートを共有", "이 부분 공유"]),
    shareSong: p(["分享这首歌", "分享這首歌", "Share this song", "この曲を共有", "이 곡 공유"]),
    startFrom: p(["从哪里开始", "從哪裡開始", "Start from", "開始位置", "시작 위치"]),
    startNow: p(["这一刻", "這一刻", "This moment", "この瞬間", "이 순간"]),
    startSong: p(["这首歌开头", "這首歌開頭", "Song start", "曲の頭", "곡 처음"]),
    startPart: p(["这一段开头", "這一段開頭", "Part start", "パートの頭", "이 부분 처음"]),
    startProgram: p(["节目开头", "節目開頭", "Program start", "番組の頭", "프로그램 처음"]),
    shareNote: (time: string, until: string) => p([
      `朋友打开就从 ${time} 开始听，${until}前有效`,
      `朋友開啟就從 ${time} 開始聽，${until}前有效`,
      `Opens at ${time}. Works until ${until}`,
      `${time} から再生されます（${until} まで）`,
      `${time}부터 재생됩니다 (${until}까지)`,
    ]),
    shareLiveNote: p([
      "这档节目不能回听，朋友打开的是直播",
      "這檔節目不能回聽，朋友開啟的是直播",
      "This program has no replay. The link opens the live stream.",
      "この番組はタイムフリー対象外です。リンクはライブを開きます",
      "다시 들을 수 없는 프로그램이라 링크는 라이브로 열립니다",
    ]),
    /** 「12/28 清晨 5 点」 */
    until: (day: string) => p([`${day} 清晨 5 点`, `${day} 清晨 5 點`, `5:00 on ${day}`, `${day} 午前5時`, `${day} 오전 5시`]),
    copyLink: p(["复制链接", "複製連結", "Copy link", "リンクをコピー", "링크 복사"]),
    saveImage: p(["保存图片", "儲存圖片", "Save image", "画像を保存", "이미지 저장"]),
    imageFailed: p(["图片没做出来，链接照样能用", "圖片沒做出來，連結照樣能用", "The image failed. The link still works.", "画像を作れませんでした。リンクは使えます", "이미지를 만들지 못했습니다. 링크는 사용할 수 있습니다"]),
    officialLink: p(["朋友在日本？复制 radiko 官方链接", "朋友在日本？複製 radiko 官方連結", "Friend in Japan? Copy the radiko link", "radiko 公式リンクをコピー", "친구가 일본에 있나요? radiko 공식 링크 복사"]),
    scanToListen: p(["扫码，从这一刻开始听", "掃碼，從這一刻開始聽", "Scan to listen from here", "読み取って、ここから聴く", "스캔하면 여기부터 재생"]),
    sharedTitle: p(["朋友想让你听这里", "朋友想讓你聽這裡", "A friend wants you to hear this", "友だちが聴いてほしいところ", "친구가 들려주고 싶은 순간"]),
    sharedStart: (time: string) => p([`从 ${time} 开始听`, `從 ${time} 開始聽`, `Listen from ${time}`, `${time} から聴く`, `${time}부터 듣기`]),
    sharedLive: p(["收听直播", "收聽直播", "Listen live", "ライブで聴く", "라이브 듣기"]),
    sharedIntro: p([
      "Radikall 能听日本各地的广播，直播和最近一周的节目都有。不用登录。",
      "Radikall 能聽日本各地的廣播，直播和最近一週的節目都有。不用登入。",
      "Radikall plays radio from all over Japan, live and from the past week. No account needed.",
      "Radikall は日本各地のラジオをライブでも過去1週間分でも聴けます。登録不要です。",
      "Radikall로 일본 전역의 라디오를 라이브와 최근 1주일 다시 듣기로 들을 수 있습니다. 로그인은 필요 없습니다.",
    ]),
    expiredLine: (until: string) => p([
      `这一期只能回听到 ${until}，现在听不到了。`,
      `這一期只能回聽到 ${until}，現在聽不到了。`,
      `This episode could be replayed until ${until}. It is no longer available.`,
      `この回は ${until} で配信が終わりました。`,
      `이 방송은 ${until}까지 들을 수 있었습니다. 지금은 들을 수 없습니다.`,
    ]),
    unavailableLine: p(["这一档不能回听。", "這一檔不能回聽。", "This program cannot be replayed.", "この番組はタイムフリー対象外です。", "이 프로그램은 다시 들을 수 없습니다."]),
    stillAvailable: p(["这档节目还能听的", "這檔節目還能聽的", "Still available", "まだ聴ける放送", "아직 들을 수 있는 방송"]),
    linkBroken: p(["这个链接打不开：没有找到这档节目", "這個連結打不開：沒有找到這檔節目", "This link did not work: program not found", "リンクの番組が見つかりませんでした", "링크의 프로그램을 찾지 못했습니다"]),
    goHome: p(["去首页看看", "去首頁看看", "Go to the home page", "ホームへ", "홈으로"]),

    // ───── 稍后听 ─────
    laterTitle: p(["稍后听", "稍後聽", "Listen later", "あとで聴く", "나중에 듣기"]),
    noLaterYet: p(["在节目主页、播客主页里展开一期，点「稍后听」；也可以长按时间轴里的一段", "在節目主頁、Podcast 主頁裡展開一期，點「稍後聽」；也可以長按時間軸裡的一段", "Open an episode on a program or podcast page and tap Later, or hold a part of the timeline", "番組やポッドキャストのページで各回を開いて「あとで聴く」、またはタイムラインを長押し", "프로그램이나 팟캐스트 페이지에서 회차를 펼쳐 「나중에」를 누르거나 타임라인을 길게 누르세요"]),
    goSee: p(["去看", "去看", "View", "見る", "보기"]),
    laterAdd: p(["稍后听", "稍後聽", "Later", "あとで聴く", "나중에"]),
    laterAdded: p(["已加入", "已加入", "Added", "追加済み", "추가됨"]),
    laterAddLabel: (what: string) => p([`${what} 加到稍后听`, `${what} 加到稍後聽`, `Listen to ${what} later`, `${what} をあとで聴く`, `${what} 나중에 듣기`]),
    laterPart: p(["这一段稍后听", "這一段稍後聽", "Listen to this part later", "このパートをあとで聴く", "이 부분 나중에 듣기"]),
    laterProgram: p(["整档稍后听", "整檔稍後聽", "Listen to the program later", "番組をあとで聴く", "프로그램 나중에 듣기"]),
    addedToLater: p(["已加到稍后听", "已加到稍後聽", "Added to Listen later", "あとで聴くに追加しました", "나중에 듣기에 추가됨"]),
    removedFromLater: p(["已移出稍后听", "已移出稍後聽", "Removed from Listen later", "あとで聴くから外しました", "나중에 듣기에서 삭제됨"]),
    laterRemove: p(["移出稍后听", "移出稍後聽", "Remove from Later", "あとで聴くから外す", "나중에 듣기에서 삭제"]),
    laterSummary: (count: number, length: string) => p([`${count} 档 · 共 ${length}`, `${count} 檔 · 共 ${length}`, `${count} · ${length}`, `${count}件・${length}`, `${count}개 · ${length}`]),
    autoNext: p(["听完接着播下一档", "聽完接著播下一檔", "Play the next one after", "続けて次を再生", "이어서 다음 재생"]),
    notAiredYet: p(["还没播", "還沒播", "Not aired yet", "放送前", "방송 전"]),
    readyWhen: (when: string) => p([`${when} 播完就能听`, `${when} 播完就能聽`, `Ready after ${when}`, `${when} の放送後に聴けます`, `${when} 방송 후 재생 가능`]),
    laterFoot: p([
      "方块是还能回听几天，播客不会过期。听完的自动移走，到期的自动消失。",
      "方塊是還能回聽幾天，Podcast 不會過期。聽完的自動移走，到期的自動消失。",
      "Squares show the days left; podcasts have no time limit. Finished and expired items disappear on their own.",
      "四角は残り日数です。ポッドキャストに期限はありません。聴き終えたものと期限切れは自動で消えます。",
      "네모는 남은 날수입니다. 팟캐스트는 기한이 없습니다. 다 들은 것과 만료된 것은 자동으로 사라집니다.",
    ]),
    daysLeft: (days: number) => p([`还有 ${days} 天`, `還有 ${days} 天`, `${days} days left`, `あと${days}日`, `${days}일 남음`]),
    expiresTomorrow: p(["明早 5 点到期", "明早 5 點到期", "Expires tomorrow 5 a.m.", "明朝5時まで", "내일 오전 5시까지"]),
    expiresToday: p(["今早 5 点到期", "今早 5 點到期", "Expires today 5 a.m.", "今朝5時まで", "오늘 오전 5시까지"]),
    partOf: (length: string, program: string) => p([`${length}片段 · ${program}`, `${length}片段 · ${program}`, `${length} part · ${program}`, `${length}のパート・${program}`, `${length} 구간 · ${program}`]),
    hoursMinutes: (minutes: number) => {
      const h = Math.floor(minutes / 60);
      const m = minutes % 60;
      if (h === 0) return p([`${m} 分钟`, `${m} 分鐘`, `${m} min`, `${m}分`, `${m}분`]);
      if (m === 0) return p([`${h} 小时`, `${h} 小時`, `${h} h`, `${h}時間`, `${h}시간`]);
      return p([`${h} 小时 ${m} 分`, `${h} 小時 ${m} 分`, `${h} h ${m} min`, `${h}時間${m}分`, `${h}시간 ${m}분`]);
    },
    upNext: p(["接下来", "接下來", "Up next", "次に再生", "다음 재생"]),
    laterRemaining: (count: number) => p([`稍后听还有 ${count} 档`, `稍後聽還有 ${count} 檔`, `${count} in Listen later`, `あとで聴く 残り${count}件`, `나중에 듣기 ${count}개`]),
    startsIn: (seconds: number) => p([`${seconds} 秒后播放`, `${seconds} 秒後播放`, `Starts in ${seconds} s`, `${seconds}秒後に再生`, `${seconds}초 후 재생`]),
    stayHere: p(["先停在这", "先停在這", "Not now", "ここで止める", "여기서 멈추기"]),
    playNow: p(["现在就播", "現在就播", "Play now", "今すぐ再生", "지금 재생"]),
    finished: p(["听完了，已移出稍后听", "聽完了，已移出稍後聽", "Finished and removed from Later", "聴き終えたので外しました", "다 들어서 목록에서 뺐습니다"]),
    putBack: p(["放回去", "放回去", "Put back", "戻す", "되돌리기"]),
    playFromHere: p(["从这里听", "從這裡聽", "Play from here", "ここから再生", "여기부터 듣기"]),
    playFromStart: p(["从头听", "從頭聽", "Play from the start", "最初から再生", "처음부터 듣기"]),
  };
}
