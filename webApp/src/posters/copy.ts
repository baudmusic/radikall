import type { LanguageCode } from "../types";

/** 首页的唱片架和特集页的文案，五种语言。 */
type Five = [zhCN: string, zhTW: string, en: string, ja: string, ko: string];
const INDEX: Record<LanguageCode, number> = { "zh-CN": 0, "zh-TW": 1, en: 2, ja: 3, ko: 4 };

export type PostersCopy = ReturnType<typeof postersCopy>;

export function postersCopy(language: LanguageCode) {
  const i = INDEX[language] ?? 2;
  const p = (values: Five) => values[i];
  return {
    shelf: p(["特集", "特集", "Features", "特集", "특집"]),
    pull: (name: string) => p([`抽出 ${name}`, `抽出 ${name}`, `Pull out ${name}`, `${name} を引き出す`, `${name} 꺼내기`]),
    open: (name: string) => p([`打开 ${name}`, `打開 ${name}`, `Open ${name}`, `${name} を開く`, `${name} 열기`]),
    putBack: p(["插回去", "插回去", "Put back", "棚に戻す", "다시 꽂기"]),
    missing: p(["这个特集已经撤下了", "這個特集已經撤下了", "This feature is no longer available", "この特集は公開を終了しました", "이 특집은 종료되었습니다"]),
    failed: p(["没拿到这个特集", "沒拿到這個特集", "Couldn’t load this feature", "特集を取得できませんでした", "특집을 불러오지 못했습니다"]),
    retry: p(["再试一次", "再試一次", "Try again", "もう一度", "다시 시도"]),
    resting: p(["最近没有播出", "最近沒有播出", "Not on air lately", "最近の放送はありません", "최근 방송 없음"]),
  };
}
