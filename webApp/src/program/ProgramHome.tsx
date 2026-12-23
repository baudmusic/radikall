import { useEffect, useMemo, useState } from "react";
import { broadcastClock, broadcastDayKey, broadcastDayKeyAt, parseTokyoCompactTimestamp, programStatusAt, replayExpiresAt, tokyoCompactTimestamp } from "../broadcastDay";
import { fetchHighlights, fetchRecord, fetchSeason, type Chapter, type ProgramRecord, type Season } from "../chapters/radikoContent";
import { chapterSource, chapterText, needsTranslation } from "../chapters/useChapters";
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
import { fetchCast, guestPart, hostPart, showTitle, type CastMember } from "../people/people";
import type { SavedCopy } from "../savedCopy";
import { RoundButton } from "../search/SearchView";
import { seriesKey } from "../search/understand";
import { BellIcon, LaterIcon, ShareIcon, SmallPlayIcon, StarIcon } from "../sections/icons";
import { SectionHead } from "../sections/MainTabs";
import { haptic } from "../touchMotion";
import { translateCopy } from "../translate/copy";
import { GistText } from "../translate/GistText";
import { TranslateButton } from "../translate/TranslateButton";
import { useSmoothHeight } from "../translate/useSmoothHeight";
import { useTranslate, useWantTexts, type Translate } from "../translate/useTranslate";
import type { LanguageCode, ProgramEntry } from "../types";
import { useStationWeek, weeklySlot, type DetailTarget } from "./week";

export interface ProgramHomeActions {
  onPlayLive: (stationId: string) => void;
  onReplay: (program: ProgramEntry, positionMillis?: number) => void;
  onRemind: (program: { stationId: string; title: string; performer: string; startAt: string; endAt: string }) => void;
  /** 每期提醒：打开时是每个播出日各一条每周的提醒，关掉时是要删的那几条。 */
  onRemindEvery: (reminders: Reminder[], on: boolean) => void;
  onToggleFavorite: (program: DetailTarget) => void;
  onToggleLater: (item: LaterItem) => void;
}

const SHOWN_EPISODES = 7;
const SHOWN_SONGS = 8;
const MIN_SONGS = 4;
const DAY_MS = 86_400_000;

/** 日文原文按行。 */
const linesOf = (record: ProgramRecord | null | undefined): string[] =>
  record == null ? [] : programParagraphs({ description: record.summary, info: record.description });

/** 投稿方式、电话、账号、「本日のゲスト」：不是节目的介绍，也不说这一期聊什么。 */
const NOTICE = /(?:メール|mail|FAX|ファックス|ハッシュタグ|アカウント|フォーム|ホームページ|Webサイト|番組HP|公式|twitter|旧Twitter|LINE|電話|受付|番号|〒|宛|募集|プレゼント|応募|詳しくは|こちら|@|＠|#|＃)/iu;
const TODAY = /(?:本日|今日|今週|今回|今夜|今月|ゲスト|第\d+回|\d+月\d+日)/u;

/**
 * 节目主页（canvas ⑦）：图、时段、官网和 X；一段介绍；收藏、每期提醒、分享；主持；
 * 「每一期」写嘉宾和一句话，最近一期展开，列 radiko 挑的三段看点，点了从那里听；还没播的是一排铃铛；音乐节目再列最近放过的歌。
 * 播出列表来自这个台的节目表（过去 7 天 + 之后几天），介绍、看点直接问 radiko，不占 Worker 的额度。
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
  const airings = useMemo(
    () => (week.programs ?? []).filter((program) => seriesKey(program.title) === key).sort((a, b) => b.startAt.localeCompare(a.startAt)),
    [week.programs, key],
  );
  const statusOf = (program: ProgramEntry) => programStatusAt(program, now);
  const onAir = airings.find((program) => statusOf(program) === "on-air") ?? null;
  const upcoming = airings.filter((program) => statusOf(program) === "upcoming").reverse();
  // 一天分几段播的，铃铛只留第一段。
  const soon = upcoming.filter((program, index) => index === 0 || broadcastDayKey(upcoming[index - 1].startAt) !== broadcastDayKey(program.startAt));
  const past = airings.filter((program) => statusOf(program) === "replayable" || statusOf(program) === "not-replayable");
  const latest = past.find((program) => statusOf(program) === "replayable") ?? null;
  const ref = upcoming[0] ?? onAir ?? latest ?? past[0] ?? null;
  const settled = week.programs != null || week.failed;
  const about = settled ? ref ?? target : null;

  const [more, setMore] = useState(false);
  const episodes = [...(onAir ? [onAir] : []), ...past];
  const shown = more ? episodes : episodes.slice(0, SHOWN_EPISODES);
  const records = useRecords(settled ? [...(ref != null ? [ref] : []), ...shown] : []);
  const refRecord = about == null ? undefined : records.get(about.startAt) ?? records.get(latest?.startAt ?? "");
  const season = useSeason(refRecord?.seasonId ?? null);
  // 好几期都写着的话是在介绍节目：放到上面去，每一期只留自己的那几句。
  const samples = [...new Set([...(ref != null ? [ref] : []), ...shown])].map((program) => new Set(linesOf(records.get(program.startAt)))).filter((lines) => lines.size > 0);
  const repeated = (line: string) => samples.length > 1 && samples.filter((lines) => lines.has(line)).length >= Math.max(2, Math.ceil(samples.length / 2));
  const ownText = (program: ProgramEntry): string =>
    linesOf(records.get(program.startAt)).filter((line) => !repeated(line) && !NOTICE.test(line)).join("\n");
  const introLines = season != null && season.summary !== ""
    ? season.summary.split("\n").map((line) => line.trim()).filter(Boolean)
    : samples.length > 1 ? [...samples[0]].filter((line) => repeated(line) && line.length >= 12 && !NOTICE.test(line) && !TODAY.test(line)) : [];
  const seasonReady = refRecord === undefined ? !settled : refRecord?.seasonId == null || season !== undefined;
  const intro = seasonReady ? introLines.join("\n") : "";

  const title = showTitle(target.title);
  const imageUrl = target.imageUrl ?? ref?.imageUrl ?? null;
  const performer = ref?.performer ?? target.performer;
  const slot = ref != null ? weeklySlot(copy, language, airings, ref)?.replace(/–\d+:\d+$/u, "") : null;
  const refDay = broadcastDayKey((ref ?? target).startAt);
  const website = season?.website ?? refRecord?.url ?? ref?.url ?? null;
  const auto = translate.auto("episode");
  // 等这几期的介绍都到了再一起翻，不一期发一个请求。
  const loaded = settled && shown.every((program) => records.has(program.startAt));
  useWantTexts(translate, auto, "line", title, loaded ? shown.map(ownText).filter((text) => text !== "") : []);

  const every = reminders.filter((it) => it.weekly && it.stationId === target.stationId && seriesKey(it.title) === key);
  const everyOn = every.length > 0;
  const toggleEvery = () => {
    haptic();
    if (everyOn) {
      actions.onRemindEvery(every, false);
      return;
    }
    // 一周播几天，就每天各设一条每周的提醒：从还没播的开始找，没有的按上一次推一周。
    const wanted = new Map<string, Reminder>();
    for (const program of [...upcoming, ...(onAir ? [onAir] : []), ...past]) {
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
  const pcopy = playerCopy(language);
  const readerLinks = (record: ProgramRecord | null | undefined) =>
    programLinks({ description: record?.summary ?? "", info: record?.description ?? null, url: website }, { website: tcopy.officialSite, contact: tcopy.contact });

  return (
    <div className="detail-body show-home">
      <div className="show-home-top">
        {imageUrl != null ? <img className="show-home-art" src={imageUrl} alt="" referrerPolicy="no-referrer" /> : null}
        <div className="show-home-x">
          <h2>{title}</h2>
          <p className="show-home-meta tnum">{[stationName, slot ?? `${dayLabel(refDay, language)} ${broadcastClock((ref ?? target).startAt, refDay)}`].join(" · ")}</p>
          {website != null || season?.xAccount != null ? (
            <p className="show-home-links appear">
              {website != null ? <a href={website} target="_blank" rel="noreferrer">{tcopy.officialSite}<ExternalIcon size={14} /></a> : null}
              {season?.xAccount != null ? <a href={`https://x.com/${season.xAccount}`} target="_blank" rel="noreferrer"><XLogo />@{season.xAccount}</a> : null}
            </p>
          ) : null}
        </div>
      </div>

      {intro !== "" ? (
        <div className="show-home-intro appear">
          <GistText key={intro} translate={translate} kind="about" format="about" context={title} source={intro} />
          <span className="show-home-intro-tools">
            <TranslateButton translate={translate} kind="about" />
          </span>
          {moments != null && intro.length > 60 ? (
            <button type="button" className="text-link" onClick={() => moments.openReader({ kind: "about", title, meta: [stationName, slot].filter(Boolean).join(" · "), lines: introLines, links: readerLinks(refRecord) })}>
              {tcopy.readFull}
            </button>
          ) : null}
        </div>
      ) : null}

      <div className="detail-actions">
        {onAir ? (
          <button type="button" className="pill live" data-press="pill" onClick={() => actions.onPlayLive(onAir.stationId)}>{copy.listenLive}</button>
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
        {airings.length > 0 ? (
          <button type="button" className={`pill bell ${everyOn ? "on" : ""}`} data-press="pill" aria-pressed={everyOn} onClick={toggleEvery}>
            <BellIcon on={everyOn} size={15} />
            {tcopy.remindEvery}
          </button>
        ) : null}
        {moments != null && latest != null ? (
          <button type="button" className="pill" data-press="pill" onClick={() => moments.share({ program: latest, at: parseTokyoCompactTimestamp(latest.startAt) ?? now, about: null })}>
            <ShareIcon size={15} />
            {scopy.share}
          </button>
        ) : null}
      </div>

      <Hosts copy={scopy} program={about} performer={performer ?? ""} />

      <section className="detail-section">
        <SectionHead title={tcopy.episodes}>
          <span className="section-sub">{tcopy.episodesHint}</span>
          {shown.some((program) => ownText(program) !== "" || records.get(program.startAt)?.hasChapter) ? <TranslateButton translate={translate} kind="episode" /> : null}
        </SectionHead>
        {week.programs != null && airings.length === 0 ? <p className="empty-line appear">{copy.noAiringsFound}</p> : null}
        {upcoming.length > 0 ? (
          <div className="episode-soon appear">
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
              text={ownText(program)}
              open={opened === program.startAt}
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
              onToggleLater={status !== "replayable" ? null : () => {
                haptic();
                actions.onToggleLater(item);
              }}
            />
          );
        })}
        {episodes.length > SHOWN_EPISODES ? (
          <button type="button" className="text-link episode-more" onClick={() => setMore((value) => !value)}>
            {more ? copy.hideAirings : copy.moreAirings(episodes.length - SHOWN_EPISODES)}
          </button>
        ) : null}
      </section>

      <RecentSongs label={tcopy.recentSongs} all={scopy.all} less={pcopy.showLess} program={refRecord?.music ? latest : null} />
    </div>
  );
}

/** 星期几（0–6）：每期提醒按它分。 */
function weekdayIndex(startAt: string): number {
  return Math.floor(((parseTokyoCompactTimestamp(startAt) ?? 0) + 9 * 3_600_000) / DAY_MS) % 7;
}

/** 一次次播出登记的资料；还没取到的键不在里面，没有登记的是 null。 */
function useRecords(programs: readonly { stationId: string; startAt: string }[]): ReadonlyMap<string, ProgramRecord | null> {
  const [records, setRecords] = useState<ReadonlyMap<string, ProgramRecord | null>>(() => new Map());
  const wanted = [...new Set(programs.map((program) => `${program.stationId}@${program.startAt}`))].join("|");
  useEffect(() => {
    let cancelled = false;
    for (const id of wanted === "" ? [] : wanted.split("|")) {
      const [stationId, startAt] = id.split("@");
      fetchRecord(stationId, startAt).catch(() => null).then((record) => {
        if (!cancelled) setRecords((previous) => (previous.get(startAt) === record && previous.has(startAt) ? previous : new Map(previous).set(startAt, record)));
      });
    }
    return () => {
      cancelled = true;
    };
  }, [wanted]);
  return records;
}

/** 还在取的时候是 undefined。 */
function useSeason(id: string | null): Season | null | undefined {
  const [state, setState] = useState<{ id: string | null; season: Season | null }>({ id: null, season: null });
  useEffect(() => {
    if (id == null) return;
    let cancelled = false;
    fetchSeason(id).catch(() => null).then((season) => {
      if (!cancelled) setState({ id, season });
    });
    return () => {
      cancelled = true;
    };
  }, [id]);
  return id != null && state.id === id ? state.season : undefined;
}

/** 主持：先写节目表上的名字，人物资料到了换成照片，点了看这个人。 */
function Hosts({ copy, program, performer }: { copy: SavedCopy; program: { stationId: string; startAt: string } | null; performer: string }) {
  const moments = useMoments();
  const [cast, setCast] = useState<{ key: string; hosts: CastMember[] }>({ key: "", hosts: [] });
  const key = program == null ? "" : `${program.stationId}@${program.startAt}`;
  useEffect(() => {
    if (program == null) return;
    let cancelled = false;
    fetchCast(program.stationId, program.startAt, performer).catch(() => []).then((members: CastMember[]) => {
      if (!cancelled) setCast({ key, hosts: members.filter((person) => !person.guest) });
    });
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key, performer]);
  const written = hostPart(performer);
  const hosts = cast.key === key ? cast.hosts : [];
  if (hosts.length === 0 && written === "") return null;
  return (
    <div className="show-hosts">
      <span className="show-hosts-label">{copy.host}</span>
      {hosts.length === 0 ? <span className="show-hosts-text">{written}</span> : hosts.map((person) => (
        <button key={person.id ?? person.name} type="button" className="show-host appear" data-press="pill" onClick={() => moments?.openPerson({ id: person.id, name: person.name })}>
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
  text,
  open,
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
  /** 这一期自己的介绍（日文）；和别的期一样、没有时为空。 */
  text: string;
  open: boolean;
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
  const gist = auto && text !== "" ? translate.text("line", text) : undefined;
  // 译成「-」的：介绍里看不出这一期讲什么。
  const line = text === "" || gist === "" ? "" : gist ?? text.replace(/\n+/gu, " ");
  const name = guest !== "" ? `${scopy.guest} ${guest}` : own;
  const expires = status === "replayable" ? replayExpiresAt(program.startAt) : null;
  const last = expires != null && expires - now < DAY_MS;
  const clock = `${broadcastClock(program.startAt)}–${broadcastClock(program.endAt)}`;
  const ref = useSmoothHeight<HTMLDivElement>(gist == null ? "ja" : "gist");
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
            <span key={gist == null ? "ja" : "gist"} className={`episode-line ${name === "" ? "main" : ""} ${open ? "clamp3" : "clip1"} ${gist == null ? "" : "appear"}`} lang={gist == null ? "ja" : undefined}>{line}</span>
          ) : name === "" ? <span className="episode-line main tnum">{clock}</span> : null}
        </button>
        {last ? <span className="episode-last">{hourInTokyo(now) < 5 ? scopy.expiresToday : scopy.expiresTomorrow}</span> : null}
        {open && status === "replayable" ? <Highlights translate={translate} auto={auto} title={title} program={program} onPlayAt={onPlayAt} /> : null}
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

const hourInTokyo = (now: number): number => new Date(now + 9 * 3_600_000).getUTCHours();

/** 这一期的三段看点：时刻和标题，点了从那里听。译文和播放页的时间轴共用。 */
function Highlights({ translate, auto, title, program, onPlayAt }: { translate: Translate; auto: boolean; title: string; program: ProgramEntry; onPlayAt: (atMillis: number) => void }) {
  const [parts, setParts] = useState<Chapter[]>([]);
  const tcopy = translateCopy(translate.language);
  useEffect(() => {
    let cancelled = false;
    fetchHighlights(program.stationId, program.startAt).catch(() => []).then((found: Chapter[]) => {
      if (!cancelled) setParts(found.slice(0, 3));
    });
    return () => {
      cancelled = true;
    };
  }, [program.stationId, program.startAt]);
  useWantTexts(translate, auto, "part", title, parts.filter(needsTranslation).map(chapterSource));
  const labels = playerCopy(translate.language).partKind;
  if (parts.length === 0) return null;
  return (
    <div className="episode-highlights appear">
      {parts.map((part) => {
        const translated = auto && needsTranslation(part) ? chapterText(translate.text("part", chapterSource(part))) : null;
        const label = part.song != null
          ? `♪ ${part.song.title}`
          : part.kind === "news" || part.kind === "traffic" ? labels[part.kind] : translated?.title ?? part.title;
        const time = clockOf(tokyoCompactTimestamp(new Date(part.start)));
        return (
          <button key={part.id} type="button" aria-label={tcopy.playFrom(time, label)} onClick={() => { haptic(); onPlayAt(part.start); }}>
            <span className="tnum">{time}</span>
            <span key={translated == null ? "ja" : "to"} className={`clip1 ${translated == null ? "" : "appear"}`} lang={translated == null ? "ja" : undefined}>{label}</span>
          </button>
        );
      })}
    </div>
  );
}

/** 音乐节目最近一期放过的歌：点了打开歌曲卡。 */
function RecentSongs({ label, all, less, program }: { label: string; all: (count: number) => string; less: string; program: ProgramEntry | null }) {
  const moments = useMoments();
  const [open, setOpen] = useState(false);
  const songs = useSongsBetween(program?.stationId ?? null, program?.startAt ?? null, program?.endAt ?? null) ?? [];
  if (program == null || moments == null || songs.length < MIN_SONGS) return null;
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
