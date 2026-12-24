/**
 * radiko 的活动直播频道（OC1）：平时整天都是一条「※配信期間外です」，有活动的那天才有真节目。
 * 那天才把它列出来，排在最前面；活动结束就收起来。首页取「现在在播」时顺带有它的「当前 + 下一档」，不用多发请求。
 */
import { broadcastDayKey, broadcastDayKeyAt, parseTokyoCompactTimestamp } from "./broadcastDay";
import type { StationSection } from "./stationCatalog";
import type { StationProgramSlot, StationSummary } from "./types";

const NO_EVENT = /配信期間外|放送休止/u;

/** 今天（播出日）还有没播完的真节目。 */
export function hasEventToday(slots: readonly StationProgramSlot[] | undefined, now: number): boolean {
  const today = broadcastDayKeyAt(now);
  return (slots ?? []).some((slot) => !NO_EVENT.test(slot.title) && broadcastDayKey(slot.startAt) === today && (parseTokyoCompactTimestamp(slot.endAt) ?? 0) > now);
}

/** 去掉今天没有活动的频道；有活动的排到最前面。 */
export function withEvents(stations: StationSummary[], isOn: (station: StationSummary) => boolean): StationSummary[] {
  if (!stations.some((station) => station.eventOnly)) return stations;
  return [...stations.filter((station) => station.eventOnly && isOn(station)), ...stations.filter((station) => !station.eventOnly)];
}

export function sectionsWithEvents(sections: StationSection[], isOn: (station: StationSummary) => boolean): StationSection[] {
  return sections.map((section) => ({ ...section, stations: withEvents(section.stations, isOn) })).filter((section) => section.stations.length > 0);
}
