import type { LanguageCode } from "../types";

export interface PodcastCopy {
  podcast: string;
  /** 12 集 */
  episodes: (count: number) => string;
  everyEpisode: string;
  newestFirst: string;
  oldestFirst: string;
  minutes: (count: number) => string;
  left: (count: number) => string;
  finished: string;
  guest: (name: string) => string;
  /** 标题里除了日期什么都没写的一集。 */
  untitled: (day: string) => string;
  share: string;
  linkCopied: string;
  copyFailed: string;
  loadFailed: string;
  retry: string;
  loading: string;
  allParts: (count: number) => string;
  fewerParts: string;
  /** 更早的 27 集 */
  older: (count: number) => string;
  loadingOlder: (got: number, total: number) => string;
  olderFailed: string;
  /** 取完了还差几集。 */
  notFound: (total: number, missing: number) => string;
  allYears: string;
  play: (title: string) => string;
  pause: string;
  resume: string;
  back15: string;
  forward30: string;
  next: string;
  speed: string;
  progress: string;
  timeline: string;
  parts: (count: number) => string;
  playFrom: (time: string) => string;
  upNext: string;
  autoNext: string;
  stopAfter: string;
  about: string;
  networkError: string;
  goneError: string;
  linkBroken: string;
  collapse: string;
  alerts: string;
  alertsNote: string;
  updates: string;
  savedTitle: string;
  hasNew: string;
  neverExpires: string;
  dismissNew: string;
  dismissed: string;
  forget: string;
  forgotten: string;
  latestEpisode: string;
  podcastHome: string;
  laterEpisode: string;
  fewer: string;
  on: string;
  unsave: string;
  /** 3 集没听 */
  unheard: (count: number) => string;
  newEpisode: (title: string) => string;
  radio: string;
  today: string;
  yesterday: string;
  charts: string;
  channelChart: string;
  episodeChart: string;
  chartHint: string;
  newestUpdated: string;
  categories: string;
  chartFailed: string;
  earlier: string;
  asPodcast: string;
  guestLabel: string;
  radioShow: string;
  /** 一个人做客的播客。 */
  guestSpots: string;
  /** 3 个（播客） */
  shows: (count: number) => string;
  noExpiry: string;
  segments: string;
  segment: string;
  /** 昨天更新 */
  updated: (day: string) => string;
  all: (count: number) => string;
  moreShows: string;
  playLatest: (title: string) => string;
  /** 整期 2 小时 30 分 */
  wholeShow: (length: string) => string;
  /** 和 api.ts 的 CATEGORIES 一一对应。 */
  categoryNames: readonly string[];
}

const copies: Record<LanguageCode, PodcastCopy> = {
  "zh-CN": {
    podcast: "播客",
    episodes: (count) => `${count} 集`,
    everyEpisode: "每一集",
    newestFirst: "从新到旧",
    oldestFirst: "从旧到新",
    minutes: (count) => `${count} 分`,
    left: (count) => `还剩 ${count} 分`,
    finished: "听完了",
    guest: (name) => `嘉宾 ${name}`,
    untitled: (day) => `${day} 那一集`,
    share: "分享",
    linkCopied: "链接已复制",
    copyFailed: "没能复制",
    loadFailed: "没能取到这个播客",
    retry: "重试",
    loading: "加载中",
    allParts: (count) => `全部 ${count} 段`,
    fewerParts: "收起",
    older: (count) => `更早的 ${count} 集`,
    loadingOlder: (got, total) => `正在取更早的 · ${got} / ${total}`,
    olderFailed: "更早的没能取到",
    notFound: (total, missing) => `一共 ${total} 集，有 ${missing} 集没找到，可能已经下架。`,
    allYears: "全部",
    play: (title) => `播放 ${title}`,
    pause: "暂停",
    resume: "播放",
    back15: "后退 15 秒",
    forward30: "前进 30 秒",
    next: "下一集",
    speed: "播放速度",
    progress: "播放进度",
    timeline: "这一集的时间轴",
    parts: (count) => `${count} 段`,
    playFrom: (time) => `从 ${time} 开始听`,
    upNext: "听完接着放",
    autoNext: "自动接着放",
    stopAfter: "放完就停",
    about: "关于这一集",
    networkError: "网络断了，点播放再试一次",
    goneError: "这一集已经下架了",
    linkBroken: "这个链接打不开，那一集可能已经下架",
    collapse: "收起",
    on: "开着",
    unsave: "移出收藏",
    alerts: "新的一集提醒",
    alertsNote: "有新的一集时告诉你。网页开着的时候才会查",
    updates: "播客更新",
    savedTitle: "收藏的播客",
    hasNew: "有新的一集",
    neverExpires: "不会过期",
    dismissNew: "不听这一集",
    dismissed: "已从更新里拿掉",
    forget: "从继续收听里拿掉",
    forgotten: "已从继续收听里拿掉",
    latestEpisode: "播放最新一集",
    podcastHome: "播客主页",
    laterEpisode: "这一集稍后听",
    fewer: "收起",
    unheard: (count) => `${count} 集没听`,
    newEpisode: (title) => `有新的一集：${title}`,
    radio: "广播",
    today: "今天",
    yesterday: "昨天",
    charts: "榜单",
    channelChart: "频道榜",
    episodeChart: "单集榜",
    chartHint: "radiko 上听得最多的",
    newestUpdated: "刚更新的在前面",
    categories: "分类",
    chartFailed: "没能取到，检查一下网络",
    earlier: "再早的，听播客",
    asPodcast: "也有播客",
    guestLabel: "嘉宾",
    radioShow: "广播节目",
    guestSpots: "做客的播客",
    shows: (count) => `${count} 个`,
    noExpiry: "不会过期，歌一般会剪掉",
    segments: "按环节剪开，不会过期",
    segment: "不会过期",
    updated: (day) => (/\d$/u.test(day) ? `${day} 更新` : `${day}更新`),
    all: (count) => `全部 ${count}`,
    moreShows: "再看 20 个",
    playLatest: (title) => `播放 ${title} 的最新一集`,
    wholeShow: (length) => `整期 ${length}`,
    categoryNames: ["喜剧", "社会文化", "艺术", "新闻", "音乐", "健康", "休闲", "商业", "教育", "小说", "影视", "体育", "真实案件", "亲子", "宗教", "历史", "科技", "科学", "行政"],
  },
  "zh-TW": {
    podcast: "Podcast",
    episodes: (count) => `${count} 集`,
    everyEpisode: "每一集",
    newestFirst: "從新到舊",
    oldestFirst: "從舊到新",
    minutes: (count) => `${count} 分`,
    left: (count) => `還剩 ${count} 分`,
    finished: "聽完了",
    guest: (name) => `來賓 ${name}`,
    untitled: (day) => `${day} 那一集`,
    share: "分享",
    linkCopied: "已複製連結",
    copyFailed: "無法複製",
    loadFailed: "無法取得這個 Podcast",
    retry: "重試",
    loading: "載入中",
    allParts: (count) => `全部 ${count} 段`,
    fewerParts: "收起",
    older: (count) => `更早的 ${count} 集`,
    loadingOlder: (got, total) => `正在取更早的 · ${got} / ${total}`,
    olderFailed: "更早的無法取得",
    notFound: (total, missing) => `一共 ${total} 集，有 ${missing} 集沒找到，可能已經下架。`,
    allYears: "全部",
    play: (title) => `播放 ${title}`,
    pause: "暫停",
    resume: "播放",
    back15: "倒退 15 秒",
    forward30: "快轉 30 秒",
    next: "下一集",
    speed: "播放速度",
    progress: "播放進度",
    timeline: "這一集的時間軸",
    parts: (count) => `${count} 段`,
    playFrom: (time) => `從 ${time} 開始聽`,
    upNext: "聽完接著播",
    autoNext: "自動接著播",
    stopAfter: "播完就停",
    about: "關於這一集",
    networkError: "網路斷了，按播放再試一次",
    goneError: "這一集已經下架了",
    linkBroken: "這個連結打不開，那一集可能已經下架",
    collapse: "收起",
    on: "開著",
    unsave: "移出收藏",
    alerts: "新一集提醒",
    alertsNote: "有新的一集時告訴你。網頁開著的時候才會查",
    updates: "Podcast 更新",
    savedTitle: "收藏的 Podcast",
    hasNew: "有新的一集",
    neverExpires: "不會過期",
    dismissNew: "不聽這一集",
    dismissed: "已從更新裡拿掉",
    forget: "從繼續收聽裡拿掉",
    forgotten: "已從繼續收聽裡拿掉",
    latestEpisode: "播放最新一集",
    podcastHome: "Podcast 主頁",
    laterEpisode: "這一集稍後聽",
    fewer: "收起",
    unheard: (count) => `${count} 集沒聽`,
    newEpisode: (title) => `有新的一集：${title}`,
    radio: "廣播",
    today: "今天",
    yesterday: "昨天",
    charts: "排行榜",
    channelChart: "頻道榜",
    episodeChart: "單集榜",
    chartHint: "radiko 上最多人聽的",
    newestUpdated: "剛更新的在前面",
    categories: "分類",
    chartFailed: "無法取得，請檢查網路",
    earlier: "更早的，聽 Podcast",
    asPodcast: "也有 Podcast",
    guestLabel: "來賓",
    radioShow: "廣播節目",
    guestSpots: "作客的 Podcast",
    shows: (count) => `${count} 個`,
    noExpiry: "不會過期，歌一般會剪掉",
    segments: "按單元剪開，不會過期",
    segment: "不會過期",
    updated: (day) => (/\d$/u.test(day) ? `${day} 更新` : `${day}更新`),
    all: (count) => `全部 ${count}`,
    moreShows: "再看 20 個",
    playLatest: (title) => `播放 ${title} 的最新一集`,
    wholeShow: (length) => `整集 ${length}`,
    categoryNames: ["喜劇", "社會文化", "藝術", "新聞", "音樂", "健康", "休閒", "商業", "教育", "小說", "影視", "體育", "真實案件", "親子", "宗教", "歷史", "科技", "科學", "行政"],
  },
  en: {
    podcast: "Podcast",
    episodes: (count) => (count === 1 ? "1 episode" : `${count} episodes`),
    everyEpisode: "Episodes",
    newestFirst: "Newest first",
    oldestFirst: "Oldest first",
    minutes: (count) => `${count} min`,
    left: (count) => `${count} min left`,
    finished: "Played",
    guest: (name) => `Guest: ${name}`,
    untitled: (day) => `Episode of ${day}`,
    share: "Share",
    linkCopied: "Link copied",
    copyFailed: "Couldn’t copy",
    loadFailed: "Couldn’t load this podcast",
    retry: "Try again",
    loading: "Loading",
    allParts: (count) => `All ${count} parts`,
    fewerParts: "Show less",
    older: (count) => `${count} older episodes`,
    loadingOlder: (got, total) => `Loading older episodes · ${got} / ${total}`,
    olderFailed: "Couldn’t load older episodes",
    notFound: (total, missing) => `${missing} of ${total} episodes weren’t found. They may be gone.`,
    allYears: "All",
    play: (title) => `Play ${title}`,
    pause: "Pause",
    resume: "Play",
    back15: "Back 15 seconds",
    forward30: "Forward 30 seconds",
    next: "Next episode",
    speed: "Playback speed",
    progress: "Playback position",
    timeline: "In this episode",
    parts: (count) => (count === 1 ? "1 part" : `${count} parts`),
    playFrom: (time) => `Play from ${time}`,
    upNext: "Up next",
    autoNext: "Plays automatically",
    stopAfter: "Stops after this one",
    about: "About this episode",
    networkError: "Connection lost. Press play to try again",
    goneError: "This episode is no longer available",
    linkBroken: "This link doesn’t work. The episode may be gone",
    collapse: "Close",
    on: "On",
    unsave: "Remove from favorites",
    alerts: "New episode alerts",
    alertsNote: "You’ll be told about new episodes while this page is open",
    updates: "New podcast episodes",
    savedTitle: "Favorite podcasts",
    hasNew: "New episode",
    neverExpires: "No time limit",
    dismissNew: "Skip this episode",
    dismissed: "Removed from new episodes",
    forget: "Remove from Continue listening",
    forgotten: "Removed from Continue listening",
    latestEpisode: "Play the latest episode",
    podcastHome: "Podcast page",
    laterEpisode: "Listen to this episode later",
    fewer: "Show less",
    unheard: (count) => `${count} unplayed`,
    newEpisode: (title) => `New episode: ${title}`,
    radio: "Radio",
    today: "today",
    yesterday: "yesterday",
    charts: "Charts",
    channelChart: "Shows",
    episodeChart: "Episodes",
    chartHint: "Most played on radiko",
    newestUpdated: "Recently updated first",
    categories: "Categories",
    chartFailed: "Couldn’t load. Check your connection",
    earlier: "Earlier shows, as a podcast",
    asPodcast: "Also a podcast",
    guestLabel: "Guests",
    radioShow: "Radio show",
    guestSpots: "Guest episodes",
    shows: (count) => `${count} ${count === 1 ? "show" : "shows"}`,
    noExpiry: "No time limit; songs are usually cut",
    segments: "Split by segment, no time limit",
    segment: "No time limit",
    updated: (day) => day,
    all: (count) => `All ${count}`,
    moreShows: "Show 20 more",
    playLatest: (title) => `Play the latest episode of ${title}`,
    wholeShow: (length) => `${length} each`,
    categoryNames: ["Comedy", "Society", "Arts", "News", "Music", "Health", "Leisure", "Business", "Education", "Fiction", "TV & film", "Sports", "True crime", "Family", "Religion", "History", "Technology", "Science", "Government"],
  },
  ja: {
    podcast: "ポッドキャスト",
    episodes: (count) => `${count}本`,
    everyEpisode: "エピソード",
    newestFirst: "新しい順",
    oldestFirst: "古い順",
    minutes: (count) => `${count}分`,
    left: (count) => `残り${count}分`,
    finished: "再生済み",
    guest: (name) => `ゲスト ${name}`,
    untitled: (day) => `${day}の回`,
    share: "共有",
    linkCopied: "リンクをコピーしました",
    copyFailed: "コピーできませんでした",
    loadFailed: "このポッドキャストを読み込めませんでした",
    retry: "再試行",
    loading: "読み込み中",
    allParts: (count) => `全${count}パート`,
    fewerParts: "閉じる",
    older: (count) => `以前の${count}本`,
    loadingOlder: (got, total) => `以前の回を読み込み中 · ${got} / ${total}`,
    olderFailed: "以前の回を読み込めませんでした",
    notFound: (total, missing) => `全${total}本のうち${missing}本は見つかりませんでした。配信が終了した可能性があります。`,
    allYears: "すべて",
    play: (title) => `${title}を再生`,
    pause: "一時停止",
    resume: "再生",
    back15: "15秒戻る",
    forward30: "30秒進む",
    next: "次のエピソード",
    speed: "再生速度",
    progress: "再生位置",
    timeline: "この回のタイムライン",
    parts: (count) => `${count}パート`,
    playFrom: (time) => `${time}から聴く`,
    upNext: "次に再生",
    autoNext: "続けて再生",
    stopAfter: "この回で停止",
    about: "この回について",
    networkError: "通信が切れました。再生を押すともう一度試します",
    goneError: "この回は配信が終了しています",
    linkBroken: "このリンクは開けません。配信が終了した可能性があります",
    collapse: "閉じる",
    on: "オン",
    unsave: "お気に入りから外す",
    alerts: "新しい回を通知",
    alertsNote: "新しい回をお知らせします（ページを開いている間のみ）",
    updates: "ポッドキャストの新着",
    savedTitle: "お気に入りのポッドキャスト",
    hasNew: "新しい回あり",
    neverExpires: "期限なし",
    dismissNew: "この回は聴かない",
    dismissed: "新着から外しました",
    forget: "「続きから聴く」から外す",
    forgotten: "「続きから聴く」から外しました",
    latestEpisode: "最新回を再生",
    podcastHome: "ポッドキャストのページ",
    laterEpisode: "この回をあとで聴く",
    fewer: "閉じる",
    unheard: (count) => `未再生${count}本`,
    newEpisode: (title) => `新しい回：${title}`,
    radio: "ラジオ",
    today: "今日",
    yesterday: "昨日",
    charts: "ランキング",
    channelChart: "番組",
    episodeChart: "エピソード",
    chartHint: "radikoの人気順",
    newestUpdated: "更新が新しい順",
    categories: "カテゴリー",
    chartFailed: "読み込めませんでした。通信状況をご確認ください",
    earlier: "それより前はポッドキャストで",
    asPodcast: "ポッドキャストでも",
    guestLabel: "ゲスト",
    radioShow: "ラジオ番組",
    guestSpots: "ゲスト出演の回",
    shows: (count) => `${count}番組`,
    noExpiry: "期限なし。曲は省かれることがほとんど",
    segments: "コーナーごと、期限なし",
    segment: "期限なし",
    updated: (day) => `${day}更新`,
    all: (count) => `すべて（${count}）`,
    moreShows: "さらに20件",
    playLatest: (title) => `${title}の最新回を再生`,
    wholeShow: (length) => `1回 ${length}`,
    categoryNames: ["お笑い", "社会・文化", "アート", "ニュース", "音楽", "健康", "レジャー", "ビジネス", "教育", "小説", "テレビ・映画", "スポーツ", "事件・犯罪", "キッズ・家族", "宗教", "歴史", "テクノロジー", "科学", "行政"],
  },
  ko: {
    podcast: "팟캐스트",
    episodes: (count) => `${count}개`,
    everyEpisode: "에피소드",
    newestFirst: "최신순",
    oldestFirst: "오래된순",
    minutes: (count) => `${count}분`,
    left: (count) => `${count}분 남음`,
    finished: "다 들음",
    guest: (name) => `게스트 ${name}`,
    untitled: (day) => `${day} 방송분`,
    share: "공유",
    linkCopied: "링크를 복사했습니다",
    copyFailed: "복사하지 못했습니다",
    loadFailed: "이 팟캐스트를 불러오지 못했습니다",
    retry: "다시 시도",
    loading: "불러오는 중",
    allParts: (count) => `전체 ${count}개 구간`,
    fewerParts: "접기",
    older: (count) => `이전 에피소드 ${count}개`,
    loadingOlder: (got, total) => `이전 에피소드 불러오는 중 · ${got} / ${total}`,
    olderFailed: "이전 에피소드를 불러오지 못했습니다",
    notFound: (total, missing) => `전체 ${total}개 중 ${missing}개를 찾지 못했습니다. 내려갔을 수 있습니다.`,
    allYears: "전체",
    play: (title) => `${title} 재생`,
    pause: "일시정지",
    resume: "재생",
    back15: "15초 뒤로",
    forward30: "30초 앞으로",
    next: "다음 에피소드",
    speed: "재생 속도",
    progress: "재생 위치",
    timeline: "이 에피소드의 타임라인",
    parts: (count) => `${count}개 구간`,
    playFrom: (time) => `${time}부터 듣기`,
    upNext: "이어서 재생",
    autoNext: "자동으로 이어서 재생",
    stopAfter: "이 에피소드 후 정지",
    about: "이 에피소드 소개",
    networkError: "연결이 끊겼습니다. 재생을 눌러 다시 시도하세요",
    goneError: "이 에피소드는 더 이상 제공되지 않습니다",
    linkBroken: "이 링크를 열 수 없습니다. 에피소드가 내려갔을 수 있습니다",
    collapse: "접기",
    on: "켜짐",
    unsave: "즐겨찾기에서 삭제",
    alerts: "새 에피소드 알림",
    alertsNote: "새 에피소드를 알려 드립니다. 페이지가 열려 있을 때만 확인합니다",
    updates: "팟캐스트 새 소식",
    savedTitle: "즐겨찾는 팟캐스트",
    hasNew: "새 에피소드 있음",
    neverExpires: "기한 없음",
    dismissNew: "이 에피소드 건너뛰기",
    dismissed: "새 소식에서 뺐습니다",
    forget: "이어 듣기에서 삭제",
    forgotten: "이어 듣기에서 삭제했습니다",
    latestEpisode: "최신 에피소드 재생",
    podcastHome: "팟캐스트 페이지",
    laterEpisode: "이 에피소드 나중에 듣기",
    fewer: "접기",
    unheard: (count) => `안 들은 에피소드 ${count}개`,
    newEpisode: (title) => `새 에피소드: ${title}`,
    radio: "라디오",
    today: "오늘",
    yesterday: "어제",
    charts: "차트",
    channelChart: "채널",
    episodeChart: "에피소드",
    chartHint: "radiko 인기순",
    newestUpdated: "최근 업데이트순",
    categories: "카테고리",
    chartFailed: "불러오지 못했습니다. 연결을 확인하세요",
    earlier: "그 이전은 팟캐스트로",
    asPodcast: "팟캐스트로도",
    guestLabel: "게스트",
    radioShow: "라디오 프로그램",
    guestSpots: "게스트로 나온 에피소드",
    shows: (count) => `${count}개`,
    noExpiry: "기한 없음, 노래는 대개 빠짐",
    segments: "코너별, 기한 없음",
    segment: "기한 없음",
    updated: (day) => `${day} 업데이트`,
    all: (count) => `전체 ${count}`,
    moreShows: "20개 더 보기",
    playLatest: (title) => `${title} 최신 에피소드 재생`,
    wholeShow: (length) => `1회 ${length}`,
    categoryNames: ["코미디", "사회·문화", "예술", "뉴스", "음악", "건강", "여가", "비즈니스", "교육", "소설", "TV·영화", "스포츠", "실화·범죄", "가족", "종교", "역사", "기술", "과학", "행정"],
  },
};

export const podcastCopy = (language: LanguageCode): PodcastCopy => copies[language] ?? copies.en;
