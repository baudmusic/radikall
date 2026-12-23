import { fetchHighlights, fetchRecord, fetchSeason } from "../chapters/radikoContent";
import { fetchCast } from "../people/people";
import { peekWeek, SHOWN_EPISODES, sortAirings } from "./week";

/**
 * 节目主页第一眼要的资料先取好（都直接问 radiko，每个一两 KB，不占 Worker 的额度），点开就是齐的，不会先空着再冒出来。
 * 取不到没关系，打开时会再取。
 */
export async function prefetchHome(program: { stationId: string; title: string; startAt: string; performer: string | null }): Promise<void> {
  const { stationId, startAt } = program;
  const { ref, episodes, latest } = sortAirings(peekWeek(stationId) ?? [], program.title, Date.now());
  const others = new Set([...(ref != null ? [ref] : []), ...episodes.slice(0, SHOWN_EPISODES)].map((airing) => airing.startAt));
  others.delete(startAt);
  await Promise.allSettled([
    fetchRecord(stationId, startAt).then((record) => (record?.seasonId == null ? null : fetchSeason(record.seasonId))),
    fetchCast(stationId, startAt, program.performer ?? ""),
    ...[...others].map((at) => fetchRecord(stationId, at)),
    latest == null ? null : fetchRecord(stationId, latest.startAt).then((record) => (record?.hasChapter ? fetchHighlights(stationId, latest.startAt) : null)),
  ]);
}
