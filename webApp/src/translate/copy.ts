import type { TranslateKind } from "../subtitles/settings";
import type { LanguageCode } from "../types";
import type { TranslateProblem } from "./store";

/** 就地翻译、读全文、节目主页的文案（五种语言；canvas ⑥ 译文不占地方、⑦ 节目主页和搜人）。 */
type Five = [zhCN: string, zhTW: string, en: string, ja: string, ko: string];
const INDEX: Record<LanguageCode, number> = { "zh-CN": 0, "zh-TW": 1, en: 2, ja: 3, ko: 4 };

export type TranslateCopy = ReturnType<typeof translateCopy>;

export function translateCopy(language: LanguageCode) {
  const i = INDEX[language] ?? 2;
  const p = (values: Five) => values[i];
  const kinds: Record<TranslateKind, string> = {
    timeline: p(["时间轴摘要", "時間軸摘要", "Timeline", "タイムライン", "타임라인"]),
    about: p(["节目详情", "節目詳情", "Program details", "番組情報", "프로그램 정보"]),
    bio: p(["人物简介", "人物簡介", "Bios", "プロフィール", "인물 소개"]),
    episode: p(["每一期的介绍", "每一期的介紹", "Episodes", "各回の紹介", "회차 소개"]),
  };
  const problems: Record<TranslateProblem, string> = {
    key: p(["key 无效，请在设置里检查", "key 無效，請在設定裡檢查", "the key does not work. Check it in Settings", "キーが無効です", "키가 유효하지 않습니다"]),
    balance: p(["账户余额不足", "帳戶餘額不足", "your account is out of credit", "残高不足です", "계정 잔액이 부족합니다"]),
    limit: p(["请求太频繁，过一会再试", "請求太頻繁，過一會再試", "too many requests. Try again shortly", "リクエストが多すぎます", "요청이 너무 많습니다"]),
    rejected: p(["服务不接受请求，请检查设置里的模型", "服務不接受請求，請檢查設定裡的模型", "the service rejected the request. Check the model in Settings", "リクエストが拒否されました", "요청이 거부되었습니다"]),
    network: p(["网络连不上", "網路連不上", "could not connect", "接続できません", "연결할 수 없습니다"]),
    other: p(["服务出错了，过一会再试", "服務出錯了，過一會再試", "the service had an error. Try again shortly", "サービスエラーです", "서비스 오류입니다"]),
  };
  return {
    kinds,
    /** 圆按钮里的字。 */
    badge: p(["译", "譯", "EN", "訳", "역"]),
    autoLabel: (kind: TranslateKind) => p([`自动翻译${kinds[kind]}`, `自動翻譯${kinds[kind]}`, `Translate automatically: ${kinds[kind]}`, `${kinds[kind]}を自動翻訳`, `${kinds[kind]} 자동 번역`]),
    autoOn: (kind: TranslateKind) => p([`${kinds[kind]}：以后自动翻译`, `${kinds[kind]}：以後自動翻譯`, `${kinds[kind]}: now translated automatically`, `${kinds[kind]}：自動翻訳オン`, `${kinds[kind]}: 자동 번역 켜짐`]),
    autoOff: (kind: TranslateKind) => p([`${kinds[kind]}：以后显示日文`, `${kinds[kind]}：以後顯示日文`, `${kinds[kind]}: now shown in Japanese`, `${kinds[kind]}：自動翻訳オフ`, `${kinds[kind]}: 일본어로 표시`]),
    needKey: p(["填好 key 就能翻译", "填好 key 就能翻譯", "Add a key to translate", "キーを入力すると翻訳できます", "키를 입력하면 번역할 수 있습니다"]),
    failed: (problem: TranslateProblem) => p([`没翻成：${problems[problem]}`, `沒翻成：${problems[problem]}`, `Not translated: ${problems[problem]}`, `翻訳できませんでした：${problems[problem]}`, `번역하지 못했습니다: ${problems[problem]}`]),
    translate: p(["翻译", "翻譯", "Translate", "翻訳", "번역"]),
    translating: p(["翻译中…", "翻譯中…", "Translating…", "翻訳中…", "번역 중…"]),
    original: p(["原文", "原文", "Original", "原文", "원문"]),
    translated: p(["译文", "譯文", "Translation", "訳文", "번역문"]),
    readFull: p(["读全文", "讀全文", "Read in full", "全文を読む", "전체 읽기"]),
    textLanguage: p(["译文还是原文", "譯文還是原文", "Translation or original", "訳文と原文", "번역문 또는 원문"]),

    // ───── 设置 ─────
    autoTitle: p(["自动翻译", "自動翻譯", "Translate automatically", "自動翻訳", "자동 번역"]),
    autoHint: p([
      "和页面上的「译」是同一个开关。只翻要点，全文点开才翻",
      "和頁面上的「譯」是同一個開關。只翻要點，全文點開才翻",
      "Same switches as the round EN buttons. Only the gist; full texts are translated when you open them",
      "",
      "화면의 ‘역’ 버튼과 같은 스위치입니다. 요점만 번역하고 전문은 열 때 번역합니다",
    ]),

    // ───── 节目主页 ─────
    programHome: p(["节目主页", "節目主頁", "Program page", "番組ページ", "프로그램 페이지"]),
    officialSite: p(["官网", "官網", "Website", "公式サイト", "공식 사이트"]),
    contact: p(["投稿", "投稿", "Contact", "投稿フォーム", "사연 보내기"]),
    remindEvery: p(["每期提醒", "每期提醒", "Remind me", "毎回お知らせ", "매회 알림"]),
    episodes: p(["每一期", "每一期", "Episodes", "放送回", "회차"]),
    episodesHint: p(["过去 7 天的能回听", "過去 7 天的能回聽", "Past 7 days can be replayed", "過去7日間はタイムフリーで", "최근 7일은 다시 듣기 가능"]),
    notYet: p(["还没播", "還沒播", "Coming up", "放送予定", "방송 예정"]),
    remindAt: (when: string) => p([`${when} 播出时提醒我`, `${when} 播出時提醒我`, `Remind me on ${when}`, `${when} の放送をお知らせ`, `${when} 방송 알림`]),
    recentSongs: p(["最近放过的歌", "最近放過的歌", "Recently played songs", "最近かかった曲", "최근 나온 노래"]),
    playFrom: (time: string, what: string) => p([`从 ${time} 开始听 ${what}`, `從 ${time} 開始聽 ${what}`, `Play from ${time}: ${what}`, `${time} から再生：${what}`, `${time}부터 듣기: ${what}`]),

    // ───── 搜人 ─────
    peopleTitle: p(["人物", "人物", "People", "出演者", "인물"]),
  };
}
