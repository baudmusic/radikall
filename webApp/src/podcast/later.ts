/** 稍后听里广播和播客排在一起：每一项要么是一档回听（或者其中一段），要么是一集播客。 */
import { programStatusAt } from "../broadcastDay";
import { laterKey, laterQueue, type LaterItem, type LibraryState } from "../library";
import type { Episode } from "./api";
import type { PodcastMemory } from "./memory";

export type LaterEntry = { kind: "radio"; item: LaterItem } | { kind: "podcast"; episode: Episode };

export const entryKey = (entry: LaterEntry): string => (entry.kind === "radio" ? laterKey(entry.item) : `P|${entry.episode.id}`);

/** 播客随时能听；回听要播完了、还没过期。 */
export const isReady = (entry: LaterEntry, now: number): boolean => entry.kind === "podcast" || programStatusAt(entry.item, now) === "replayable";

/** 会到期的回听在前（快到期的最前），再是不会过期的播客，还没播的在最后。 */
export function laterEntries(library: Pick<LibraryState, "later">, podcasts: Pick<PodcastMemory, "later">, now: number): LaterEntry[] {
  const radio = laterQueue(library, now).map((item): LaterEntry => ({ kind: "radio", item }));
  return [
    ...radio.filter((entry) => isReady(entry, now)),
    ...podcasts.later.map((episode): LaterEntry => ({ kind: "podcast", episode })),
    ...radio.filter((entry) => !isReady(entry, now)),
  ];
}
