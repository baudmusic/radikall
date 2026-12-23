import { CONTENT_BASE, getJson } from "../chapters/radikoContent";
import { tokyoCompactTimestamp } from "../broadcastDay";
import { stationWeek } from "../program/week";
import type { ProgramEntry } from "../types";
import type { SharedLink } from "./link";

/** 分享链接说的是哪一档：先看这个台的节目表（前后一周），更早的问 radiko 的节目接口（几周前的也还查得到）。没有时为 null。 */
export async function findSharedProgram(link: SharedLink): Promise<ProgramEntry | null> {
  const listed = (await stationWeek(link.stationId)).find((program) => link.at >= program.startAt && link.at < program.endAt);
  if (listed != null) return listed;
  const body = await getJson<{ program?: { title?: string; performer?: string; startAt?: string; endAt?: string; imageUrl?: string } }>(
    `${CONTENT_BASE}/programs/stations/${encodeURIComponent(link.stationId)}/at/${link.at}`,
  );
  const found = body?.program;
  if (!found?.title || !found.startAt || !found.endAt) return null;
  const startAt = tokyoCompactTimestamp(new Date(found.startAt));
  const endAt = tokyoCompactTimestamp(new Date(found.endAt));
  if (link.at < startAt || link.at >= endAt) return null;
  return {
    stationId: link.stationId, title: found.title, description: "", performer: found.performer ?? null, startAt, endAt, info: null, imageUrl: found.imageUrl ?? null, url: null,
  };
}
