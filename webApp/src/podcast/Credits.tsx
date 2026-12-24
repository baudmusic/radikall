import { useEffect, useMemo, useRef, useState } from "react";
import type { Chapter } from "../chapters/radikoContent";
import { libraryCopy } from "../libraryCopy";
import { useMoments } from "../moments";
import { PeopleRow, type PeopleGroup } from "../people/PeopleRow";
import { showTitle, type Person } from "../people/people";
import { weeklySlot } from "../program/week";
import { savedCopy } from "../savedCopy";
import { ChevronRightIcon } from "../sections/icons";
import { slideDone } from "../slide";
import type { LanguageCode } from "../types";
import type { Channel, Episode } from "./api";
import { podcastCopy } from "./copy";
import { fetchGuests, fetchHosts, fetchProgramOf, guestNames, peekGuests, peekHosts, peekProgramOf, type Credits, type LinkedProgram } from "./people";

/** 播客的主持人和对应的节目；还在问的时候是 undefined。问过的打开就有。 */
export function useChannelCredits(channel: Channel | null | undefined): { hosts: Credits; program: LinkedProgram | null } | undefined {
  const moments = useMoments();
  const areaOf = moments?.areaOf;
  const [, redraw] = useState(0);
  const id = channel?.id ?? null;
  const known = id == null ? undefined : peekHosts(id);
  useEffect(() => {
    if (channel == null || areaOf == null || peekHosts(channel.id) !== undefined) return;
    let cancelled = false;
    void (async () => {
      const program = await fetchProgramOf(channel, areaOf).catch(() => null);
      await fetchHosts(channel, program).catch(() => null);
      await slideDone();
      if (!cancelled) redraw((count) => count + 1);
    })();
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);
  return known == null || id == null ? undefined : { hosts: known, program: peekProgramOf(id) ?? null };
}

const NOBODY: readonly Person[] = [];

/** 这一集的嘉宾：标题、章节里写着谁，再去要照片。[chapters] 还在取时是 undefined，这里也先是 undefined。 */
export function useEpisodeGuests(episode: Episode | null, chapters: readonly Chapter[] | null | undefined): readonly Person[] | undefined {
  const names = useMemo(() => (episode == null || chapters === undefined ? null : guestNames(episode, chapters ?? [])), [chapters, episode]);
  const key = names?.join("|") ?? "";
  const [, redraw] = useState(0);
  const latest = useRef(names);
  latest.current = names;
  useEffect(() => {
    if (key === "" || peekGuests(key) !== undefined) return;
    let cancelled = false;
    fetchGuests(latest.current ?? []).catch(() => null).then(async () => {
      await slideDone();
      if (!cancelled) redraw((count) => count + 1);
    });
    return () => {
      cancelled = true;
    };
  }, [key]);
  return names == null ? undefined : key === "" ? NOBODY : peekGuests(key);
}

const isHost = (person: Person, hosts: Credits | undefined) => hosts?.people.some((host) => host.name === person.name) === true;

/** 「主持」「嘉宾」两栏；常驻的评论员章节里也写成嘉宾，已经在主持里的不再写一遍。 */
export function creditGroups(language: LanguageCode, hosts: Credits | undefined, guests: readonly Person[]): PeopleGroup[] {
  return [
    { label: savedCopy(language).host, people: hosts?.people ?? [], written: hosts?.written ?? "" },
    { label: podcastCopy(language).guestLabel, people: guests.filter((person) => !isHost(person, hosts)), written: "" },
  ].filter((group) => group.people.length > 0 || group.written !== "");
}

/** 这个播客是哪档广播节目的：横图是广播，方图是播客。点了去节目主页。 */
export function ProgramLink({ language, program }: { language: LanguageCode; program: LinkedProgram }) {
  const moments = useMoments();
  if (moments == null) return null;
  const { ref, airings } = program;
  const slot = weeklySlot(libraryCopy(language), language, airings, ref)?.replace(/–\d+:\d+$/u, "");
  return (
    <button type="button" className="pod-program" data-press="row" onClick={() => moments.openProgram(ref)}>
      {ref.imageUrl != null ? <img src={ref.imageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" /> : null}
      <span className="show-x">
        <span className="show-t clip1" lang="ja">{showTitle(ref.title)}</span>
        <span className="show-m clip1 tnum">{[podcastCopy(language).radioShow, moments.stationName(ref.stationId), slot].filter(Boolean).join(" · ")}</span>
      </span>
      <ChevronRightIcon size={16} />
    </button>
  );
}

export { PeopleRow };
