import { useEffect, useMemo, useState } from "react";
import { Reveal } from "../Reveal";
import { broadcastClock, broadcastDayKey, broadcastDayKeyAt, parseTokyoCompactTimestamp, programStatusAt, replayExpiresAt, tokyoCompactTimestamp } from "../broadcastDay";
import { fetchRecord, fetchSeason, peekRecord, peekSeason, type ProgramRecord, type Season } from "../chapters/radikoContent";
import { DayBlocks, daysLeft, laterMinutes } from "../later/LaterList";
import { podcastCopy } from "../podcast/copy";
import { useSeasonChannels } from "../podcast/hooks";
import { isSameShow } from "../podcast/match";
import { EarlierAsPodcast, SegmentPodcasts } from "../podcast/ProgramPodcasts";
import type { PodcastActions } from "../podcast/Rows";
import { Highlights } from "./Highlights";
import { laterKey, nextWeek, reminderId, type LaterItem, type Reminder } from "../library";
import type { LibraryCopy } from "../libraryCopy";
import { heardIn, useMoments } from "../moments";
import { playerCopy } from "../nowPlaying/copy";
import { ExternalIcon } from "../nowPlaying/icons";
import { programLinks } from "../nowPlaying/programLinks";
import { programParagraphs } from "../nowPlaying/programText";
import { SongArt } from "../nowPlaying/RecentSongStrip";
import { clockOf, dayLabel, monthDay, songStamp, weekdayOf } from "../nowPlaying/time";
import { useSongsBetween } from "../nowPlaying/useSongsBetween";
import { Face } from "../people/Face";
import { fetchCast, guestPart, hostPart, peekCast, showTitle, type CastMember } from "../people/people";
import type { SavedCopy } from "../savedCopy";
import { RoundButton } from "../search/SearchView";
import { seriesKey } from "../search/understand";
import { BellIcon, LaterIcon, ShareIcon, SmallPlayIcon, StarIcon } from "../sections/icons";
import { SectionHead } from "../sections/MainTabs";
import { useLongPress } from "../sections/StationMenu";
import { useArrived } from "../sections/sheetMotion";
import { haptic } from "../touchMotion";
import { translateCopy } from "../translate/copy";
import { Excerpt, EXCERPT_CHARS, firstLines, translatedLines } from "../translate/Excerpt";
import { TranslateButton } from "../translate/TranslateButton";
import { useSmoothHeight } from "../translate/useSmoothHeight";
import { useTranslate, useWantTexts, type Translate } from "../translate/useTranslate";
import type { LanguageCode, ProgramEntry } from "../types";
import { useReady } from "../useReady";
import { SHOWN_EPISODES, sortAirings, stationWeek, useStationWeek, weeklySlot, type DetailTarget } from "./week";

export interface ProgramHomeActions {
  onPlayLive: (stationId: string) => void;
  onReplay: (program: ProgramEntry, positionMillis?: number) => void;
  onRemind: (program: { stationId: string; title: string; performer: string; startAt: string; endAt: string }) => void;
  /** 每期提醒：打开时是每个播出日各一条每周的提醒，关掉时是要删的那几条。 */
  onRemindEvery: (reminders: Reminder[], on: boolean) => void;
  onToggleFavorite: (program: DetailTarget) => void;
  onToggleLater: (item: LaterItem) => void;
  podcasts: PodcastActions;
}

/**
 * 整档都按环节拆成了播客（还在更新的有这么多个），「每一期」才收成一排日子。
 * 只有一两个小环节做成播客的，每一期的看点别处看不到，照旧列着。
 */
const MIN_SEGMENTS = 3;
const ACTIVE_MS = 30 * 86_400_000;
const MIN_REPLAY_CHIPS = 3;
const SHOWN_SONGS = 8;
const MIN_SONGS = 4;
/** 收起的一期只看得到一行，这么多字的日文就够了。 */
const LINE_CHARS = 40;
const DAY_MS = 86_400_000;
/** 节目表到了以后，各期的资料最多再等这么久，到时有什么先显示什么。 */
const READY_MS = 1_500;
/** 节目表这么久还没到，写一句「加载中」。 */
const SLOW_MS = 1_200;

/** 日文原文按行。 */
const linesOf = (record: ProgramRecord | null | undefined): string[] =>
  record == null ? [] : programParagraphs({ description: record.summary, info: record.description });

/** 投稿方式、电话、账号、「本日のゲスト」：不是节目的介绍，也不说这一期聊什么。 */
const NOTICE = /(?:メール|mail|FAX|ファックス|ハッシュタグ|アカウント|フォーム|ホームページ|Webサイト|番組HP|公式|twitter|旧Twitter|LINE|電話|受付|番号|〒|宛|募集|プレゼント|応募|詳しくは|こちら|@|＠|#|＃)/iu;
const TODAY = /(?:本日|今日|今週|今回|今夜|今月|ゲスト|第\d+回|\d+月\d+日)/u;

/**
 * 节目主页（canvas ⑦）：图、时段、官网和 X；一段介绍；收藏、每期提醒、分享；主持；
 * 「每一期」写嘉宾和一句话，最近一期展开，列 radiko 挑的三段看点，点了从那里听；还没播的是一排铃铛；音乐节目再列最近放过的歌。
 * 同名的播客接在「每一期」下面（7 天以内是回听，再早的是播客）；一档拆成好几个播客的，回听收成一排日子，下面列播客。
 * 播出列表来自这个台的节目表（过去 7 天 + 之后几天），介绍、看点直接问 radiko，不占 Worker 的额度。
 *
 * 打开时图、名字、按钮、主持、「每一期」的标题马上就在，之后不再挪；节目表和各期的资料到了，下面那一块一次淡入。
 */
export function ProgramHome({
  language,
  copy,
  savedCopy: scopy,
  target,
  stationName,
  favorite,
  laterKeys,
  reminderIds,
  reminders,
  now,
  actions,
}: {
  language: LanguageCode;
  copy: LibraryCopy;
  savedCopy: SavedCopy;
  target: DetailTarget;
  stationName: string;
  favorite: boolean;
  laterKeys: Set<string>;
  reminderIds: Set<string>;
  reminders: Reminder[];
  now: number;
  actions: ProgramHomeActions;
}) {
  const translate = useTranslate(language);
  const moments = useMoments();
  const tcopy = translateCopy(language);
  const week = useStationWeek(target.stationId);
  const key = seriesKey(target.title);
  const statusOf = (program: { startAt: string; endAt: string; timefreeAvailable?: boolean }) => programStatusAt(program, now);
  const { airings, onAir, upcoming, past, latest, ref, episodes } = useMemo(() => sortAirings(week.programs ?? [], target.title, now), [week.programs, target.title, now]);
  // 一天分几段播的，铃铛只留第一段。
  const soon = upcoming.filter((program, index) => index === 0 || broadcastDayKey(upcoming[index - 1].startAt) !== broadcastDayKey(program.startAt));
  const settled = week.programs != null || week.failed;
  const about = settled ? ref ?? target : null;

  // 点进来的这一次的资料不用等节目表：介绍、官网、主持先从它来。
  const own = useRecords([target]).get(target.startAt);
  // 它没有登记节目编号时，用列表里别的一期的。
  const [otherSeason, setOtherSeason] = useState<string | null>(null);
  const seasonId = own?.seasonId ?? otherSeason;
  const title = showTitle(target.title);
  const channels = useSeasonChannels(seasonId);
  const samePodcast = channels?.length === 1 && isSameShow(channels[0].title, title) ? channels[0] : null;
  const segments = samePodcast == null ? channels ?? [] : [];
  const replays = episodes.filter((program) => statusOf(program) === "replayable");
  const split = segments.filter((channel) => now - (channel.updatedAt ?? 0) < ACTIVE_MS).length >= MIN_SEGMENTS && replays.length >= MIN_REPLAY_CHIPS;
  // 一天里分两段播的（第一部、第二部），按天排，一天一行。
  const replayDays = [...new Set(replays.map((program) => broadcastDayKey(program.startAt)))].map((day) => [day, replays.filter((program) => broadcastDayKey(program.startAt) === day).reverse()] as const);
  const inParts = replayDays.some(([, parts]) => parts.length > 1);
  // 下面接着播客的，过了期、只能看不能听的那几期就不列了。
  const listed = samePodcast == null ? episodes : episodes.filter((program) => statusOf(program) !== "not-replayable" || (replayExpiresAt(program.startAt) ?? 0) > now);

  const [more, setMore] = useState(false);
  const shown = split ? [] : more ? listed : listed.slice(0, SHOWN_EPISODES);
  const wantedRecords = settled ? [...(about != null ? [about] : []), ...shown] : [];
  const records = useRecords(wantedRecords);
  const loaded = settled && wantedRecords.every((program) => records.has(program.startAt)) && (seasonId == null || channels !== undefined);
  const ready = useArrived(useReady(loaded, READY_MS, settled));
  const slow = useReady(false, SLOW_MS);
  const refRecord = records.get(about?.startAt ?? "") ?? own ?? records.get(latest?.startAt ?? "") ?? null;
  if (seasonId == null && refRecord?.seasonId != null) setOtherSeason(refRecord.seasonId);
  const season = useSeason(seasonId);
  // 好几期都写着的话是在介绍节目：放到上面去，每一期只留自己的那几句。
  const samples = [...new Set([...(ref != null ? [ref] : []), ...shown])].map((program) => new Set(linesOf(records.get(program.startAt)))).filter((lines) => lines.size > 0);
  const repeated = (line: string) => samples.length > 1 && samples.filter((lines) => lines.has(line)).length >= Math.max(2, Math.ceil(samples.length / 2));
  const ownLines = (program: ProgramEntry): readonly string[] =>
    linesOf(records.get(program.startAt)).filter((line) => !repeated(line) && !NOTICE.test(line));
  const introLines = season != null && season.summary !== ""
    ? season.summary.split("\n").map((line) => line.trim()).filter(Boolean)
    : ready && samples.length > 1 ? [...samples[0]].filter((line) => repeated(line) && line.length >= 12 && !NOTICE.test(line) && !TODAY.test(line)) : [];
  const seasonReady = seasonId != null ? season !== undefined : own !== undefined && ready;
  const intro = seasonReady ? introLines.join("\n") : "";

  const imageUrl = target.imageUrl ?? ref?.imageUrl ?? null;
  const performer = ref?.performer ?? target.performer;
  const slot = ref != null ? weeklySlot(copy, language, airings, ref)?.replace(/–\d+:\d+$/u, "") : null;
  const refDay = broadcastDayKey((ref ?? target).startAt);
  const website = season?.website ?? refRecord?.url ?? ref?.url ?? null;
  const auto = translate.auto("episode");
  // 收起的只看得到一行，先翻开头；点开的多翻几行。等这几期的介绍都到了一起翻，不一期发一个请求。

  const every = reminders.filter((it) => it.weekly && it.stationId === target.stationId && seriesKey(it.title) === key);
  const everyOn = every.length > 0;
  const toggleEvery = () => {
    haptic();
    if (everyOn) {
      actions.onRemindEvery(every, false);
      return;
    }
    // 节目表还没到就点了：等它到了再设；取不到时只设点进来的这一次。
    if (week.programs != null) remindAll(week.programs);
    else void stationWeek(target.stationId).then(remindAll, () => remindAll([]));
  };
  /** 一周播几天，就每天各设一条每周的提醒：从还没播的开始找，没有的按上一次推一周。 */
  const remindAll = (programs: readonly ProgramEntry[]) => {
    const found = sortAirings(programs, target.title, now);
    const wanted = new Map<string, Reminder>();
    for (const program of found.airings.length === 0 ? [target] : [...found.upcoming, ...(found.onAir ? [found.onAir] : []), ...found.past]) {
      const slotKey = `${weekdayIndex(program.startAt)}|${broadcastClock(program.startAt)}`;
      if (wanted.has(slotKey)) continue;
      wanted.set(slotKey, nextWeek({ stationId: program.stationId, title: program.title, startAt: program.startAt, endAt: program.endAt, leadMinutes: 0, weekly: true, performer: program.performer ?? "" }, now));
    }
    actions.onRemindEvery([...wanted.values()], true);
  };

  const laterItem = (program: ProgramEntry): LaterItem => ({
    stationId: program.stationId,
    title: program.title,
    performer: program.performer ?? "",
    imageUrl: program.imageUrl ?? imageUrl,
    startAt: program.startAt,
    endAt: program.endAt,
    part: null,
  });
  const [open, setOpen] = useState<string | null | undefined>(undefined);
  const opened = open === undefined ? latest?.startAt ?? null : open;
  const linesShown = (program: ProgramEntry) => firstLines(ownLines(program), opened === program.startAt ? EXCERPT_CHARS : LINE_CHARS);
  useWantTexts(translate, auto, "text", title, loaded ? shown.flatMap(linesShown) : []);
  const pcopy = playerCopy(language);
  // 点进来的这一次没有登记主持（收藏了很久的节目，那一期的资料可能没了）：用最近的一次。
  const ownHosts = useHosts(target, target.performer);
  const other = ownHosts?.length === 0 && ref != null && ref.startAt !== target.startAt ? ref : null;
  const otherHosts = useHosts(other, other?.performer ?? "");
  const hosts = ownHosts?.length === 0 && !settled ? undefined : other != null ? otherHosts : ownHosts;
  // 节目表还没到时，先按点进来的这一次决定有哪些按钮。
  const live = onAir ?? (!settled && statusOf(target) === "on-air" ? target : null);
  const shareable = latest ?? (!settled && statusOf(target) === "replayable" ? { ...target, description: "", info: null, url: null } : null);
  const readerLinks = (record: ProgramRecord | null | undefined) =>
    programLinks({ description: record?.summary ?? "", info: record?.description ?? null, url: website }, { website: tcopy.officialSite, contact: tcopy.contact });

  return (
    <div className="detail-body show-home">
      <div className="show-home-top">
        {imageUrl != null ? <span className="show-home-art"><img src={imageUrl} alt="" referrerPolicy="no-referrer" /></span> : null}
        <div className="show-home-x">
          <h2>{title}</h2>
          <p className="show-home-meta tnum">{[stationName, slot ?? `${dayLabel(refDay, language)} ${broadcastClock((ref ?? target).startAt, refDay)}`].join(" · ")}</p>
          {/* 还不知道有没有官网时先占着这一行。 */}
          {website != null || season?.xAccount != null || !seasonReady ? (
            <p className="show-home-links">
              {website != null ? <a href={website} target="_blank" rel="noreferrer">{tcopy.officialSite}<ExternalIcon size={14} /></a> : null}
              {season?.xAccount != null ? <a href={`https://x.com/${season.xAccount}`} target="_blank" rel="noreferrer"><XLogo />@{season.xAccount}</a> : null}
            </p>
          ) : null}
        </div>
      </div>

      <Reveal show={intro !== ""}>
        <div className="show-home-intro">
          <Excerpt key={intro} translate={translate} kind="about" context={title} lines={introLines} />
          <span className="show-home-intro-tools">
            <TranslateButton translate={translate} kind="about" />
          </span>
          {moments != null && intro.length > 60 ? (
            <button type="button" className="text-link" onClick={() => moments.openReader({ kind: "about", title, meta: [stationName, slot].filter(Boolean).join(" · "), lines: introLines, links: readerLinks(refRecord) })}>
              {tcopy.readFull}
            </button>
          ) : null}
        </div>
      </Reveal>

      <div className="detail-actions">
        {live != null ? (
          <button type="button" className="pill live" data-press="pill" onClick={() => actions.onPlayLive(live.stationId)}>{copy.listenLive}</button>
        ) : null}
        <button
          type="button"
          className={`pill fav ${favorite ? "on" : ""}`}
          data-press="pill"
          aria-pressed={favorite}
          onClick={() => {
            haptic();
            actions.onToggleFavorite({ ...target, performer: performer ?? "", imageUrl, ...(ref != null ? { startAt: ref.startAt, endAt: ref.endAt } : {}) });
          }}
        >
          <StarIcon on={favorite} size={16} />
          {favorite ? copy.favoritedLabel : copy.favoriteAction}
        </button>
        {week.programs == null || airings.length > 0 ? (
          <button type="button" className={`pill bell ${everyOn ? "on" : ""}`} data-press="pill" aria-pressed={everyOn} onClick={toggleEvery}>
            <BellIcon on={everyOn} size={15} />
            {tcopy.remindEvery}
          </button>
        ) : null}
        {moments != null && shareable != null ? (
          <button type="button" className="pill" data-press="pill" onClick={() => moments.share({ program: shareable, at: parseTokyoCompactTimestamp(shareable.startAt) ?? now, about: null })}>
            <ShareIcon size={15} />
            {scopy.share}
          </button>
        ) : null}
      </div>

      <Hosts copy={scopy} hosts={hosts} written={hostPart(target.performer || performer || "")} />

      <section className="detail-section">
        <SectionHead title={split ? pcopy.replay : tcopy.episodes}>
          <span className="section-sub">{split ? podcastCopy(language).wholeShow(scopy.hoursMinutes(Math.max(...replayDays.map(([, parts]) => parts.reduce((sum, program) => sum + laterMinutes(laterItem(program)), 0))))) : tcopy.episodesHint}</span>
          {split ? null : !ready || shown.some((program) => ownLines(program).length > 0 || records.get(program.startAt)?.hasChapter) ? <TranslateButton translate={translate} kind="episode" /> : null}
        </SectionHead>
        {!ready ? (slow ? <p className="empty-line appear">{pcopy.loading}</p> : null) : <div className="appear">
        {week.programs != null && airings.length === 0 ? <p className="empty-line">{copy.noAiringsFound}</p> : null}
        {upcoming.length > 0 ? (
          <div className="episode-soon">
            <span>{tcopy.notYet}</span>
            {soon.slice(0, 6).map((program) => {
              const day = broadcastDayKey(program.startAt);
              const date = day === broadcastDayKeyAt(now) ? copy.today : monthDay(day);
              const guest = guestPart(program.performer ?? "");
              const on = reminderIds.has(reminderId(program));
              return (
                <button
                  key={program.startAt}
                  type="button"
                  className={`chip upcoming tnum ${on ? "on" : ""}`}
                  data-press="pill"
                  aria-pressed={on}
                  aria-label={tcopy.remindAt([date, broadcastClock(program.startAt, day), guest].filter(Boolean).join(" "))}
                  onClick={() => {
                    haptic();
                    actions.onRemind({ ...program, performer: program.performer ?? "" });
                  }}
                >
                  <BellIcon on={on} size={14} />
                  {date}
                  <span className="chip-guest clip1">{guest !== "" ? guest : broadcastClock(program.startAt, day)}</span>
                </button>
              );
            })}
          </div>
        ) : null}
        {split ? (
          <div className="replay-chips">
            {replayDays.map(([day, parts]) => {
              const date = day === broadcastDayKeyAt(now) ? copy.today : dayLabel(day, language);
              const chips = parts.map((program) => {
                const item = laterItem(program);
                const clock = broadcastClock(program.startAt, day);
                return (
                  <ReplayChip
                    key={program.startAt}
                    label={inParts ? clock : date}
                    hint={inParts ? `${copy.replayOn(monthDay(day))} ${clock}` : copy.replayOn(monthDay(day))}
                    later={laterKeys.has(laterKey(item))}
                    onPlay={() => actions.onReplay(program)}
                    onToggleLater={() => actions.onToggleLater(item)}
                  />
                );
              });
              return inParts ? <div key={day} className="replay-day tnum"><span>{date}</span><span>{chips}</span></div> : chips;
            })}
          </div>
        ) : null}
        {shown.map((program) => {
          const day = broadcastDayKey(program.startAt);
          const sameDay = airings.some((other) => other !== program && broadcastDayKey(other.startAt) === day);
          const status = statusOf(program);
          const lines = linesOf(records.get(program.startAt));
          const item = laterItem(program);
          const later = laterKeys.has(laterKey(item));
          return (
            <Episode
              key={program.startAt}
              language={language}
              translate={translate}
              copy={copy}
              scopy={scopy}
              title={title}
              program={program}
              status={status}
              date={day === broadcastDayKeyAt(now) ? copy.today : monthDay(day)}
              under={sameDay ? broadcastClock(program.startAt, day) : weekdayOf(day, language)}
              lines={linesShown(program)}
              open={opened === program.startAt}
              hasHighlights={status === "replayable" && records.get(program.startAt)?.hasChapter === true}
              later={later}
              now={now}
              onToggle={() => setOpen(opened === program.startAt ? null : program.startAt)}
              onPlay={status === "on-air" ? () => actions.onPlayLive(program.stationId) : status === "replayable" ? () => actions.onReplay(program) : null}
              onPlayAt={(at) => actions.onReplay(program, at)}
              onRead={moments == null || lines.length === 0 ? null : () => moments.openReader({
                kind: "episode",
                title,
                meta: `${dayLabel(day, language)} ${broadcastClock(program.startAt, day)}–${broadcastClock(program.endAt, day)}`,
                lines,
                links: readerLinks(records.get(program.startAt)),
              })}
              onToggleLater={status !== "replayable" ? null : () => actions.onToggleLater(item)}
            />
          );
        })}
        {!split && listed.length > SHOWN_EPISODES ? (
          <button type="button" className="text-link episode-more" onClick={() => setMore((value) => !value)}>
            {more ? copy.hideAirings : copy.moreAirings(listed.length - SHOWN_EPISODES)}
          </button>
        ) : null}
        </div>}
        <Reveal show={ready && samePodcast != null}>
          {samePodcast == null ? null : (
            <EarlierAsPodcast
              language={language}
              translate={translate}
              channel={samePodcast}
              before={replays.length === 0 ? null : replays.map((program) => broadcastDayKey(program.startAt)).sort()[0]}
              now={now}
              actions={actions.podcasts}
            />
          )}
        </Reveal>
      </section>

      <Reveal show={ready && segments.length > 0}>
        <SegmentPodcasts language={language} translate={translate} title={title} channels={segments} now={now} actions={actions.podcasts} />
      </Reveal>

      <RecentSongs label={tcopy.recentSongs} all={scopy.all} less={pcopy.showLess} program={ready && refRecord?.music ? latest : null} />
    </div>
  );
}

/** 星期几（0–6）：每期提醒按它分。 */
function weekdayIndex(startAt: string): number {
  return Math.floor(((parseTokyoCompactTimestamp(startAt) ?? 0) + 9 * 3_600_000) / DAY_MS) % 7;
}

/** 一次次播出登记的资料；还没取到的键不在里面，没有登记、取不到的是 null。已经取过的第一次渲染就有。 */
function useRecords(programs: readonly { stationId: string; startAt: string }[]): ReadonlyMap<string, ProgramRecord | null> {
  const [fetched, setFetched] = useState<ReadonlyMap<string, ProgramRecord | null>>(() => new Map());
  const wanted = [...new Set(programs.map((program) => `${program.stationId}@${program.startAt}`))].join("|");
  useEffect(() => {
    let cancelled = false;
    const missing = (wanted === "" ? [] : wanted.split("|")).map((id) => id.split("@")).filter(([stationId, startAt]) => peekRecord(stationId, startAt) === undefined);
    // 一起取、一起显示。
    void Promise.all(missing.map(async ([stationId, startAt]) => [startAt, await fetchRecord(stationId, startAt).catch(() => null)] as const)).then((entries) => {
      if (!cancelled && entries.length > 0) setFetched((previous) => new Map([...previous, ...entries]));
    });
    return () => {
      cancelled = true;
    };
  }, [wanted]);
  return useMemo(() => {
    const records = new Map<string, ProgramRecord | null>();
    for (const id of wanted === "" ? [] : wanted.split("|")) {
      const [stationId, startAt] = id.split("@");
      const record = peekRecord(stationId, startAt) ?? fetched.get(startAt);
      if (record !== undefined) records.set(startAt, record);
    }
    return records;
  }, [fetched, wanted]);
}

/** 还在取的时候是 undefined。 */
function useSeason(id: string | null): Season | null | undefined {
  const [state, setState] = useState<{ id: string | null; season: Season | null }>({ id: null, season: null });
  useEffect(() => {
    if (id == null || peekSeason(id) !== undefined) return;
    let cancelled = false;
    fetchSeason(id).catch(() => null).then((season) => {
      if (!cancelled) setState({ id, season });
    });
    return () => {
      cancelled = true;
    };
  }, [id]);
  if (id == null) return undefined;
  return peekSeason(id) ?? (state.id === id ? state.season : undefined);
}

/** 主持（不含嘉宾）；还在取的时候是 undefined。 */
function useHosts(program: { stationId: string; startAt: string } | null, performer: string): CastMember[] | undefined {
  const key = program == null ? "" : `${program.stationId}@${program.startAt}`;
  const [cast, setCast] = useState<{ key: string; members: CastMember[] } | null>(null);
  useEffect(() => {
    if (program == null || peekCast(program.stationId, program.startAt) !== undefined) return;
    let cancelled = false;
    fetchCast(program.stationId, program.startAt, performer).catch(() => []).then((members: CastMember[]) => {
      if (!cancelled) setCast({ key, members });
    });
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key, performer]);
  if (program == null) return undefined;
  const members = peekCast(program.stationId, program.startAt) ?? (cast?.key === key ? cast.members : undefined);
  return members?.filter((person) => !person.guest);
}

/** 主持：有人物资料的点了看这个人；没有登记的写节目表上的名字。还在取的时候（undefined）这一行先空着，不先写一遍再换成带照片的。 */
function Hosts({ copy, hosts, written }: { copy: SavedCopy; hosts: readonly CastMember[] | undefined; written: string }) {
  const moments = useMoments();
  const known = useArrived(useReady(hosts !== undefined, READY_MS));
  if (written === "" && (hosts == null || hosts.length === 0)) return null;
  return (
    <div className="show-hosts">
      <span className="show-hosts-label">{copy.host}</span>
      {!known ? null : hosts == null || hosts.length === 0 ? <span className="show-hosts-text appear">{written}</span> : hosts.map((person) => (
        <button key={person.id ?? person.name} type="button" className="show-host appear" data-press="pill" onClick={() => moments?.openPerson({ id: person.id, name: person.name, imageUrl: person.imageUrl })}>
          {person.imageUrl != null ? <Face name={person.name} imageUrl={person.imageUrl} /> : null}
          {person.name}
        </button>
      ))}
    </div>
  );
}

function Episode({
  language,
  translate,
  copy,
  scopy,
  title,
  program,
  status,
  date,
  under,
  lines,
  open,
  hasHighlights,
  later,
  now,
  onToggle,
  onPlay,
  onPlayAt,
  onRead,
  onToggleLater,
}: {
  language: LanguageCode;
  translate: Translate;
  copy: LibraryCopy;
  scopy: SavedCopy;
  /** 节目名（去掉每期不同的部分）。 */
  title: string;
  program: ProgramEntry;
  status: ReturnType<typeof programStatusAt>;
  date: string;
  /** 日期下面：星期，一天播几次时是几点。 */
  under: string;
  /** 这一期自己的介绍的开头（日文）；和别的期一样、没有时为空。 */
  lines: readonly string[];
  open: boolean;
  /** 有章节的才有看点。 */
  hasHighlights: boolean;
  later: boolean;
  now: number;
  onToggle: () => void;
  onPlay: (() => void) | null;
  onPlayAt: (atMillis: number) => void;
  onRead: (() => void) | null;
  onToggleLater: (() => void) | null;
}) {
  const tcopy = translateCopy(language);
  const auto = translate.auto("episode");
  const guest = guestPart(program.performer ?? "");
  // 有的节目把这一期的题目写在节目名后面。
  const own = program.title.normalize("NFKC").startsWith(title) ? program.title.normalize("NFKC").slice(title.length).replace(/^\s*[-–~〜:：]?\s*/u, "").replace(/^\((?:\d+|\d+時台)\)$/u, "") : "";
  const translated = translatedLines(translate, auto, lines);
  const line = (translated ?? lines).join(open ? "\n" : " ");
  const name = guest !== "" ? `${scopy.guest} ${guest}` : own;
  const expires = status === "replayable" ? replayExpiresAt(program.startAt) : null;
  const last = expires != null && expires - now < DAY_MS;
  const clock = `${broadcastClock(program.startAt)}–${broadcastClock(program.endAt)}`;
  const ref = useSmoothHeight<HTMLDivElement>(translated == null ? "ja" : "to");
  return (
    <div className="episode" data-open={open || undefined}>
      <div className="episode-day tnum">
        {date}
        <span>{under}</span>
      </div>
      <div ref={ref} className="episode-x">
        <button type="button" className="episode-open" aria-expanded={open} onClick={onToggle}>
          {status === "on-air" ? <span className="live-tag">{copy.onAirNowTag}</span> : null}
          {name !== "" ? <span className={`episode-name ${open ? "" : "clip1"}`}>{name}</span> : null}
          {line !== "" ? (
            <span key={translated == null ? "ja" : "to"} className={`episode-line ${name === "" ? "main" : ""} ${open ? "clamp3" : "clip1"} ${translated == null ? "" : "swap"}`} lang={translated == null ? "ja" : undefined}>{line}</span>
          ) : name === "" ? <span className="episode-line main tnum">{clock}</span> : null}
        </button>
        {last ? <span className="episode-last">{hourInTokyo(now) < 5 ? scopy.expiresToday : scopy.expiresTomorrow}</span> : null}
        {open && status === "replayable" && !last ? <span className="episode-left tnum"><DayBlocks days={daysLeft(program, now)} />{scopy.daysLeft(daysLeft(program, now))}</span> : null}
        {open && hasHighlights ? <Highlights translate={translate} auto={auto} title={title} program={program} onPlayAt={onPlayAt} /> : null}
        {open && (onRead != null || onToggleLater != null) ? (
          <div className="episode-tools">
            {onRead != null ? <button type="button" className="text-link" onClick={onRead}>{tcopy.readFull}</button> : null}
            {onToggleLater != null ? (
              <button type="button" className={`text-link episode-later ${later ? "on" : ""}`} aria-pressed={later} onClick={onToggleLater}>
                <LaterIcon on={later} size={15} />
                {later ? scopy.laterAdded : scopy.laterAdd}
              </button>
            ) : null}
          </div>
        ) : null}
      </div>
      {onPlay != null ? (
        <RoundButton className={status === "on-air" ? "red" : undefined} label={status === "on-air" ? copy.listenLive : copy.replayOn(date)} onClick={onPlay}>
          <SmallPlayIcon />
        </RoundButton>
      ) : <span className="row-note">{copy.notReplayable}</span>}
    </div>
  );
}

/** 「▶ 12/23 周三」：点了听那一整期，长按能加到稍后听。 */
function ReplayChip({ label, hint, later, onPlay, onToggleLater }: { label: string; hint: string; later: boolean; onPlay: () => void; onToggleLater: () => void }) {
  const moments = useMoments();
  const press = useLongPress((element) => {
    moments?.openMenu(element, label, [
      { icon: <SmallPlayIcon size={15} />, label: moments.copy.playFromStart, run: onPlay },
      { icon: <LaterIcon on={later} />, label: later ? moments.copy.laterRemove : moments.copy.laterProgram, run: onToggleLater },
    ]);
  });
  return (
    <button type="button" className="pill replay-chip tnum" data-press="pill" aria-label={hint} onClick={() => { haptic(); onPlay(); }} {...press}>
      <SmallPlayIcon size={11} />
      {label}
      {later ? <LaterIcon on size={13} /> : null}
    </button>
  );
}

const hourInTokyo = (now: number): number => new Date(now + 9 * 3_600_000).getUTCHours();

/** 音乐节目最近一期放过的歌：点了打开歌曲卡。 */
function RecentSongs({ label, all, less, program }: { label: string; all: (count: number) => string; less: string; program: ProgramEntry | null }) {
  const moments = useMoments();
  const [open, setOpen] = useState(false);
  const songs = useSongsBetween(program?.stationId ?? null, program?.startAt ?? null, program?.endAt ?? null) ?? [];
  const arrived = useArrived(songs.length >= MIN_SONGS);
  if (program == null || moments == null || !arrived) return null;
  return (
    <section className="detail-section appear">
      <SectionHead title={label}>
        {songs.length > SHOWN_SONGS ? <button type="button" className="text-button" onClick={() => setOpen((value) => !value)}>{open ? less : all(songs.length)}</button> : null}
      </SectionHead>
      <div className="show-songs">
        {(open ? songs : songs.slice(0, SHOWN_SONGS)).map((song) => (
          <button key={`${song.stampDate}-${song.title}`} type="button" data-press="card" aria-label={moments.copy.openSong(song.title)} onClick={() => moments.openSong(song, heardIn(program, songStamp(song)))}>
            <SongArt song={song} className="show-song-art" />
            <span className="clip1">{song.title}</span>
          </button>
        ))}
      </div>
    </section>
  );
}

function XLogo() {
  return (
    <svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" aria-hidden="true">
      <path d="M5 5l14 14M19 5L5 19" />
    </svg>
  );
}
