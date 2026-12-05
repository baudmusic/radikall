import type { LanguageCode } from "../types";

/*
 * 新版导览的文案（五种语言）。设计见 canvas「第七轮 · 新版导览」。
 * 和 Kotlin 的 TourCopy.kt 是同一套字，改的时候两边一起改。
 */

type Five = [zhCN: string, zhTW: string, en: string, ja: string, ko: string];
const INDEX: Record<LanguageCode, number> = { "zh-CN": 0, "zh-TW": 1, en: 2, ja: 3, ko: 4 };

export function tourCopy(language: LanguageCode) {
  const i = INDEX[language] ?? 2;
  const p = (values: Five) => values[i];
  return {
    welcomeTitle: p(["新版的秘密", "新版的秘密", "What’s new", "新しくなったところ", "새로워진 점"]),
    welcomeSubtitle: p(["四件事，看完就会用。", "四件事，看完就會用。", "Four things, and you’re set.", "この4つで、もう使いこなせます。", "이 네 가지만 알면 돼요."]),
    welcomeLiveTitle: p(["蓝色是直播，红色是回听", "藍色是直播，紅色是回聽", "Blue is live, red is replay", "青はライブ、赤はタイムフリー", "파란색은 생방송, 빨간색은 다시 듣기"]),
    welcomeLiveBody: p([
      "在播放页按住进度条往回拖，松手就从那一刻开始听。过去 7 天的节目都能回听。",
      "在播放頁按住進度條往回拖，放手就從那一刻開始聽。過去 7 天的節目都能回聽。",
      "On the player, hold the progress bar and drag back; let go to listen from that moment. The past 7 days are all there.",
      "再生画面でシークバーを押さえたまま左へ。指を離すと、その時点から聴けます。過去7日間の番組が聴けます。",
      "재생 화면에서 진행 바를 누른 채 뒤로 끌고, 손을 떼면 그 순간부터 들어요. 지난 7일 방송을 모두 들을 수 있어요.",
    ]),
    welcomeSongTitle: p(["从这首歌开始听", "從這首歌開始聽", "Start from a song", "曲の頭から聴く", "이 곡부터 듣기"]),
    welcomeSongBody: p([
      "播出日志里每首歌右边都有 ▶，点一下直接跳过去。",
      "播出日誌裡每首歌右邊都有 ▶，點一下直接跳過去。",
      "Every song in the log has a ▶. Tap it to jump right there.",
      "放送ログの曲の右にある ▶ で、その曲から再生します。",
      "방송 기록의 곡마다 오른쪽에 ▶가 있어요. 누르면 바로 그 곡으로 가요.",
    ]),
    welcomeSearchTitle: p(["用中文也能搜", "用中文也能搜", "Search in your own words", "日本語以外でも検索", "한국어로도 검색"]),
    welcomeSearchBody: p([
      "简体、繁体、罗马字、韩文都行，会换成日文写法再找。",
      "簡體、繁體、羅馬字、韓文都行，會換成日文寫法再找。",
      "Chinese, romaji, Korean or English: we turn it into Japanese before searching.",
      "中国語・ローマ字・韓国語でも、日本語の表記に直して探します。",
      "중국어, 로마자, 한국어 모두 일본어 표기로 바꿔서 찾아요.",
    ]),
    welcomeLibraryTitle: p(["收藏和开播提醒", "收藏和開播提醒", "Saves and reminders", "お気に入りと放送通知", "즐겨찾기와 방송 알림"]),
    welcomeLibraryBody: p([
      "☆ 收藏电台和节目，铃铛在开播前提醒你，都在「我的」里。",
      "☆ 收藏電台和節目，鈴鐺在開播前提醒你，都在「我的」裡。",
      "☆ saves stations and programs, and the bell reminds you before they start. Both live in Library.",
      "☆ で放送局や番組を保存、ベルで放送開始をお知らせ。どちらも「マイ」にあります。",
      "☆로 방송국과 프로그램을 저장하고, 종으로 방송 시작 전에 알려 드려요. 모두 ‘보관함’에 있어요.",
    ]),
    welcomeStart: p(["开始收听", "開始收聽", "Start listening", "聴きはじめる", "듣기 시작"]),
    welcomeAgain: p([
      "以后在「设置 › 关于」里还能再看一遍",
      "以後在「設定 › 關於」裡還能再看一遍",
      "You can see this again in Settings › About",
      "「設定 › 情報」からもう一度見られます",
      "‘설정 › 정보’에서 다시 볼 수 있어요",
    ]),
    // 示意动画里的小字
    demoLive: p(["直播", "直播", "Live", "ライブ", "생방송"]),
    demoReplay: p(["回听", "回聽", "Replay", "タイムフリー", "다시 듣기"]),
    demoTabs: [
      p(["电台", "電台", "Stations", "放送局", "방송국"]),
      p(["搜索", "搜尋", "Search", "検索", "검색"]),
      p(["我的", "我的", "Library", "マイ", "보관함"]),
    ] as const,

    gotIt: p(["知道了", "知道了", "Got it", "OK", "알겠어요"]),
    scrubTitle: p(["按住进度条，往回拖", "按住進度條，往回拖", "Hold the bar and drag back", "シークバーを押さえて左へ", "진행 바를 누른 채 뒤로"]),
    scrubBodyTouch: p([
      "手指可以离开进度条，在整个屏幕上左右滑。气泡会告诉你那一刻在放什么，松手就从那里开始回听。",
      "手指可以離開進度條，在整個螢幕上左右滑。氣泡會告訴你那一刻在放什麼，放手就從那裡開始回聽。",
      "Your finger can leave the bar and slide anywhere on the screen. The bubble shows what was playing; let go to replay from there.",
      "指はシークバーから外れても、画面のどこでも左右に動かせます。吹き出しにその時の曲が出て、離すとそこから再生します。",
      "손가락이 진행 바를 벗어나도 화면 어디서든 좌우로 움직일 수 있어요. 말풍선에 그때 나온 곡이 보이고, 손을 떼면 거기서부터 들어요.",
    ]),
    scrubBodyMouse: p([
      "拖的时候鼠标可以离开进度条。气泡会告诉你那一刻在放什么，松开就从那里开始回听。",
      "拖的時候滑鼠可以離開進度條。氣泡會告訴你那一刻在放什麼，放開就從那裡開始回聽。",
      "While dragging, the pointer can leave the bar. The bubble shows what was playing; release to replay from there.",
      "ドラッグ中はポインタがシークバーから外れても大丈夫。吹き出しにその時の曲が出て、離すとそこから再生します。",
      "끄는 동안 포인터가 진행 바를 벗어나도 괜찮아요. 말풍선에 그때 나온 곡이 보이고, 놓으면 거기서부터 들어요.",
    ]),
    replayTitle: p(["红色就是回听", "紅色就是回聽", "Red means replay", "赤はタイムフリー", "빨간색은 다시 듣기"]),
    replayBody: p([
      "现在听的是已经播过的内容。点「回到直播」随时回来，把圆点拖回最右边也一样。",
      "現在聽的是已經播過的內容。點「回到直播」隨時回來，把圓點拖回最右邊也一樣。",
      "You’re listening to something that already aired. Tap “Back to live” any time, or drag the dot all the way right.",
      "いま聴いているのは放送済みの部分です。「ライブに戻る」か、つまみを右端まで動かすとライブに戻ります。",
      "지금은 이미 방송된 부분을 듣고 있어요. ‘라이브로’를 누르거나 점을 맨 오른쪽까지 끌면 돌아가요.",
    ]),
    logTitle: p(["从这首歌开始听", "從這首歌開始聽", "Start from this song", "この曲から聴く", "이 곡부터 듣기"]),
    logBody: p([
      "点歌名右边的 ▶，直接跳到这首歌开始的地方回听，马上就播。",
      "點歌名右邊的 ▶，直接跳到這首歌開始的地方回聽，馬上就播。",
      "Tap ▶ next to a song to jump to where it starts and play right away.",
      "曲名の右の ▶ で、その曲の始まりからすぐに再生します。",
      "곡 이름 오른쪽 ▶를 누르면 그 곡이 시작하는 곳부터 바로 재생해요.",
    ]),
    logProgramTitle: p(["从这一档开头听", "從這一檔開頭聽", "Replay from the start", "番組の頭から聴く", "프로그램 처음부터 듣기"]),
    logProgramBody: p([
      "点节目右边的 ▶，从这一档的开头回听，马上就播。放过的歌旁边也有 ▶，能从那首歌开始听。",
      "點節目右邊的 ▶，從這一檔的開頭回聽，馬上就播。播過的歌旁邊也有 ▶，能從那首歌開始聽。",
      "Tap ▶ next to a program to replay it from the start, right away. Songs that have aired have a ▶ too, to start from that song.",
      "番組の右の ▶ で、その番組の最初からすぐに再生します。流れた曲の横の ▶ なら、その曲から聴けます。",
      "프로그램 오른쪽 ▶를 누르면 그 프로그램을 처음부터 바로 다시 들어요. 방송된 곡 옆의 ▶로는 그 곡부터 들을 수 있어요.",
    ]),
    holdTitleTouch: p(["长按台标格子", "長按台標格子", "Press and hold a station", "放送局を長押し", "방송국을 길게 누르기"]),
    holdTitleMouse: p(["右键台标格子", "右鍵台標格子", "Right-click a station", "放送局を右クリック", "방송국을 우클릭"]),
    holdBody: p([
      "看现在在播什么、开始收听，或者取消收藏。搜索结果里的电台格子也一样。",
      "看現在在播什麼、開始收聽，或者取消收藏。搜尋結果裡的電台格子也一樣。",
      "See what’s on, start listening, or remove it from saved. Station tiles in search work the same way.",
      "いま放送中の番組を見たり、再生したり、お気に入りから外したりできます。検索結果の放送局も同じです。",
      "지금 방송 중인 프로그램을 보거나, 듣거나, 즐겨찾기에서 뺄 수 있어요. 검색 결과의 방송국도 같아요.",
    ]),
    searchHintTitle: p(["用中文也能搜", "用中文也能搜", "Search in your own words", "日本語以外でも検索できます", "한국어로도 검색할 수 있어요"]),
    searchHintBody: p([
      "简体、繁体、罗马字、韩文都行，会换成日文写法再找。点一个试试：",
      "簡體、繁體、羅馬字、韓文都行，會換成日文寫法再找。點一個試試：",
      "Chinese, romaji, Korean or English all work; we turn them into Japanese first. Try one:",
      "中国語・ローマ字・韓国語でも、日本語の表記に直して探します。試してみる：",
      "중국어, 로마자, 한국어 모두 일본어 표기로 바꿔서 찾아요. 눌러 보세요:",
    ]),
    searchHintExamples: ["山下达郎", "sunday songbook", "安住绅一郎"] as const,
    closeHint: p(["关闭提示", "關閉提示", "Close tip", "ヒントを閉じる", "도움말 닫기"]),
    showTourAgain: p(["再看一遍新版导览", "再看一遍新版導覽", "Show the tour again", "使い方をもう一度見る", "둘러보기 다시 보기"]),
  };
}

export type TourCopy = ReturnType<typeof tourCopy>;
