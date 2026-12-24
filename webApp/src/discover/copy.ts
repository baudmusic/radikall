import type { LanguageCode } from "../types";

/** 发现页、今日话题、连着听、飙升榜的文案（五种语言；canvas「第三步：今日话题、飙升榜」）。 */
type Five = [zhCN: string, zhTW: string, en: string, ja: string, ko: string];
const INDEX: Record<LanguageCode, number> = { "zh-CN": 0, "zh-TW": 1, en: 2, ja: 3, ko: 4 };

export type DiscoverCopy = ReturnType<typeof discoverCopy>;

export function discoverCopy(language: LanguageCode) {
  const i = INDEX[language] ?? 2;
  const p = (values: Five) => values[i];
  const minutes = (count: number) => p([`${count} 分钟`, `${count} 分鐘`, `${count} min`, `${count}分`, `${count}분`]);
  const seconds = (count: number) => p([`${count} 秒`, `${count} 秒`, `${count} s`, `${count}秒`, `${count}초`]);
  /** 不到一分钟写秒，否则写整分钟。 */
  const length = (millis: number) => (millis < 60_000 ? seconds(Math.max(1, Math.round(millis / 1000))) : minutes(Math.round(millis / 60_000)));
  const programs = (count: number) => p([`${count} 档节目`, `${count} 檔節目`, `${count} program${count === 1 ? "" : "s"}`, `${count}番組`, `프로그램 ${count}개`]);
  return {
    length,

    // ───── 今日话题 ─────
    topicsTitle: p(["今日话题", "今日話題", "Today's topics", "今日の話題", "오늘의 화제"]),
    topicCount: (count: number) => p([`${count} 个话题`, `${count} 個話題`, `${count} topics`, `${count}の話題`, `화제 ${count}개`]),
    talking: (count: number) => p([`${count} 档节目在聊`, `${count} 檔節目在聊`, `${count} program${count === 1 ? "" : "s"} talking`, `${count}番組で話題`, `프로그램 ${count}개에서 이야기`]),
    inNews: (count: number) => p([`新闻播了 ${count} 次`, `新聞播了 ${count} 次`, `${count} news mention${count === 1 ? "" : "s"}`, `ニュース${count}回`, `뉴스 ${count}회`]),
    /** 一天的谱：早上 5 点、12 点、18 点、24 点、第二天 5 点。 */
    axis: p2(i, [
      ["早上 5 点", "12 点", "18 点", "24 点", "5 点"],
      ["早上 5 點", "12 點", "18 點", "24 點", "5 點"],
      ["5 am", "Noon", "6 pm", "Midnight", "5 am"],
      ["朝5時", "12時", "18時", "24時", "5時"],
      ["오전 5시", "12시", "18시", "24시", "5시"],
    ]),
    playAll: p(["连着听", "連著聽", "Play in a row", "続けて聴く", "이어서 듣기"]),
    playAllOf: (topic: string) => p([`连着听 ${topic}`, `連著聽 ${topic}`, `Play in a row: ${topic}`, `続けて聴く：${topic}`, `이어서 듣기: ${topic}`]),
    playFrom: (program: string) => p([`从 ${program} 开始连着听`, `從 ${program} 開始連著聽`, `Play in a row from ${program}`, `${program} から続けて聴く`, `${program}부터 이어서 듣기`]),
    pause: p(["暂停", "暫停", "Pause", "一時停止", "일시정지"]),
    programsAndLength: (count: number, millis: number) => `${programs(count)} · ${length(millis)}`,
    afterMidnight: (day: string) => p([`过了零点 · ${day}`, `過了零點 · ${day}`, `After midnight · ${day}`, `深夜0時すぎ・${day}`, `자정 이후 · ${day}`]),
    newsFold: (count: number) => p([`新闻里也播了 ${count} 次`, `新聞裡也播了 ${count} 次`, `Also in ${count} news bulletin${count === 1 ? "" : "s"}`, `ニュースでも${count}回`, `뉴스에서도 ${count}회`]),
    newsNote: p(["不算在连着听里", "不算在連著聽裡", "Not included in the queue", "続けて聴くには含みません", "이어서 듣기에는 미포함"]),
    onlyNews: p(["这个话题只在新闻里播到，没有节目在聊", "這個話題只在新聞裡播到，沒有節目在聊", "This topic only came up in news bulletins", "ニュースのみで、番組での話題はありません", "뉴스에서만 다룬 화제입니다"]),

    // ───── 连着听的播放页 ─────
    thisPart: p(["这一段", "這一段", "This part", "このパート", "이 구간"]),
    clock: (millis: number) => {
      const total = Math.max(0, Math.round(millis / 1000));
      return `${Math.floor(total / 60)}:${String(total % 60).padStart(2, "0")}`;
    },
    left: (count: number, millis: number) => p([
      `后面还有 ${count} 档 · ${length(millis)}`,
      `後面還有 ${count} 檔 · ${length(millis)}`,
      `${count} more · ${length(millis)}`,
      `残り${count}番組・${length(millis)}`,
      `${count}개 남음 · ${length(millis)}`,
    ]),
    last: p(["最后一档", "最後一檔", "Last one", "最後の番組", "마지막 프로그램"]),
    stay: p(["留在这一档，接着听整期", "留在這一檔，接著聽整期", "Stay with this program", "この番組をそのまま聴く", "이 프로그램 계속 듣기"]),
    next: p(["接下来", "接下來", "Up next", "このあと", "다음"]),
    nextHint: p(["从早到晚", "從早到晚", "In broadcast order", "放送順", "방송 순서대로"]),
    previousProgram: p(["上一档", "上一檔", "Previous program", "前の番組", "이전 프로그램"]),
    nextProgram: p(["下一档", "下一檔", "Next program", "次の番組", "다음 프로그램"]),
    finished: p(["这个话题听完了", "這個話題聽完了", "That was the last program on this topic", "この話題は以上です", "이 화제를 모두 들었습니다"]),
    skipped: p(["这一档放不了，先听下一档", "這一檔放不了，先聽下一檔", "This program would not play. Skipping to the next one", "再生できないため次の番組へ進みます", "재생할 수 없어 다음 프로그램으로 넘어갑니다"]),

    // ───── 飙升榜 ─────
    trendTitle: p(["飙升榜", "飆升榜", "Trending", "急上昇", "급상승"]),
    chartCount: programs,
    highlightsOf: (program: string) => p([`${program} 的看点`, `${program} 的看點`, `Highlights of ${program}`, `${program} の聴きどころ`, `${program} 하이라이트`]),
  };
}

function p2(index: number, values: readonly (readonly string[])[]): readonly string[] {
  return values[index] ?? values[2];
}
