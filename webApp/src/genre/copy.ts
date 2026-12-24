import type { LanguageCode } from "../types";

/** 「按类型找节目」的文案（五种语言）。 */
type Five = [zhCN: string, zhTW: string, en: string, ja: string, ko: string];
const INDEX: Record<LanguageCode, number> = { "zh-CN": 0, "zh-TW": 1, en: 2, ja: 3, ko: 4 };

export type GenreCopy = ReturnType<typeof genreCopy>;

export function genreCopy(language: LanguageCode) {
  const p = (values: Five) => values[INDEX[language] ?? 2];
  return {
    byType: p(["按类型", "按類型", "By genre", "ジャンル", "장르별"]),
    byHost: p(["按主持人", "按主持人", "By host", "出演者", "진행자별"]),
    week: p(["最近 7 天", "最近 7 天", "Past 7 days", "過去7日間", "최근 7일"]),
    all: p(["全部", "全部", "All", "すべて", "전체"]),
    close: p(["收起", "收起", "Close", "閉じる", "접기"]),
    at: (index: number, count: number) => p([`第 ${index} 档，共 ${count} 档`, `第 ${index} 檔，共 ${count} 檔`, `${index} of ${count}`, `${count}番組中 ${index}番目`, `${count}개 중 ${index}번째`]),
    airings: (count: number) => p([`共 ${count} 期`, `共 ${count} 期`, `${count} episodes`, `全${count}回`, `총 ${count}회`]),
    none: p(["这个地区最近 7 天没有这一类能回听的节目", "這個地區最近 7 天沒有這一類能回聽的節目", "Nothing of this kind to replay in this area from the past 7 days", "この地域では過去7日間に聴ける番組がありません", "이 지역에는 최근 7일간 다시 들을 수 있는 프로그램이 없습니다"]),
    failed: p(["没连上 radiko，节目没取到", "沒連上 radiko，節目沒取到", "Could not reach radiko", "radiko に接続できませんでした", "radiko에 연결하지 못했습니다"]),
    retry: p(["再试一次", "再試一次", "Try again", "再試行", "다시 시도"]),
  };
}
