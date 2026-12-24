import { useEffect, useMemo, useRef, useState } from "react";
import { useNearViewport } from "../hooks";
import { Reveal } from "../Reveal";
import { broadcastDayKeyAt } from "../broadcastDay";
import type { Chapter } from "../chapters/radikoContent";
import { chapterTitle } from "../nowPlaying/LogPart";
import { playerCopy } from "../nowPlaying/copy";
import { programLinks } from "../nowPlaying/programLinks";
import { programParagraphs } from "../nowPlaying/programText";
import { useMoments } from "../moments";
import { RoundButton } from "../search/SearchView";
import { libraryCopy } from "../libraryCopy";
import { BellIcon, ChevronRightIcon, ShareIcon, SmallPlayIcon, StarIcon } from "../sections/icons";
import { SectionHead } from "../sections/MainTabs";
import { useArrived } from "../sections/sheetMotion";
import { haptic } from "../touchMotion";
import { translateCopy } from "../translate/copy";
import { Excerpt } from "../translate/Excerpt";
import { TranslateButton } from "../translate/TranslateButton";
import { useTranslate, useWantTexts } from "../translate/useTranslate";
import type { LanguageCode } from "../types";
import type { Episode } from "./api";
import { AUTO_LIMIT, useArchive, type Archive } from "./archive";
import { podcastCopy } from "./copy";
import { creditGroups, PeopleRow, ProgramLink, useChannelCredits, useEpisodeGuests } from "./Credits";
import { elapsed, episodeName, shortDay, titleSource, wholeMinutes } from "./format";
import { useChannel, useChapterTexts, useEpisodeChapters, useEpisodeLines, useEpisodes, useHeadlines } from "./hooks";
import { heardFraction, usePodcastMemory } from "./memory";
import { LaterToggle, useEpisodeMenu, usePodcastKeep } from "./menus";
import { Cover, LengthLine } from "./Parts";
import { PauseIcon } from "../nowPlaying/icons";
import { podcastPlayer, usePodcast } from "./player";

const NO_EPISODES: readonly Episode[] = [];
const NEW_MS = 7 * 86_400_000;
/** 一次画这么多集，滑到底再接着画。 */
const ROWS = 30;
/** 全部取来以后，集数多、又跨了几年的才给一排年份。 */
const YEARS_FROM = 40;

/** 从播放页点过来时已经知道的，先画上。 */
export interface ChannelHint {
  title: string;
  stationName: string;
  imageUrl: string | null;
}

/**
 * 一个播客的主页（canvas「③ 一个播客的主页」）：方图、名字、介绍；每一集一行，线的长短是这一集的长短。
 * 点一集展开三段看点（这时才去取它的章节）；▶ 从上次听到的地方接着放。
 * 打开时只有最新的 10 集，更早的滑到底、或者点一下再取（archive.ts）。
 */
export function PodcastHome({ language, channelId, hint, now, onPlay, onShare }: {
  language: LanguageCode;
  channelId: string;
  hint: ChannelHint | null;
  now: number;
  onPlay: (episode: Episode, list: readonly Episode[], at?: number) => void;
  onShare: () => void;
}) {
  const copy = podcastCopy(language);
  const moments = useMoments();
  const translate = useTranslate(language);
  const channel = useChannel(channelId);
  const [attempt, setAttempt] = useState(0);
  const credits = useChannelCredits(channel);
  return (
    <PodcastHomeBody
      key={attempt}
      credits={credits}
      language={language}
      channelId={channelId}
      title={channel?.title ?? hint?.title ?? ""}
      stationName={channel?.stationName ?? hint?.stationName ?? ""}
      imageUrl={channel?.imageUrl ?? hint?.imageUrl ?? null}
      total={channel?.episodeCount ?? 0}
      description={channel?.description ?? ""}
      failed={channel === null && hint == null}
      copy={copy}
      moments={moments}
      translate={translate}
      now={now}
      onPlay={onPlay}
      onShare={onShare}
      onRetry={() => setAttempt((value) => value + 1)}
    />
  );
}

function PodcastHomeBody({ credits, language, channelId, title, stationName, imageUrl, total, description, failed, copy, moments, translate, now, onPlay, onShare, onRetry }: {
  credits: ReturnType<typeof useChannelCredits>;
  language: LanguageCode;
  channelId: string;
  title: string;
  stationName: string;
  imageUrl: string | null;
  total: number;
  description: string;
  failed: boolean;
  copy: ReturnType<typeof podcastCopy>;
  moments: ReturnType<typeof useMoments>;
  translate: ReturnType<typeof useTranslate>;
  now: number;
  onPlay: (episode: Episode, list: readonly Episode[], at?: number) => void;
  onShare: () => void;
  onRetry: () => void;
}) {
  const tcopy = translateCopy(language);
  const episodes = useEpisodes(channelId);
  const arrived = useArrived(episodes !== undefined);
  const [oldest, setOldest] = useState(false);
  const [open, setOpen] = useState<string | null>(null);
  const archive = useArchive({ id: channelId, title, episodeCount: total });
  const [year, setYear] = useState<string | null>(null);
  const [limit, setLimit] = useState(ROWS);
  const { heard, saved: savedPodcasts } = usePodcastMemory();
  const saved = savedPodcasts.find((podcast) => podcast.id === channelId);
  const keep = usePodcastKeep();
  const lcopy = libraryCopy(language);
  const playingId = usePodcast((playback) => playback.episode?.id ?? null);
  const isPlaying = usePodcast((playback) => playback.playing || playback.loading);
  const lines = useMemo(() => programParagraphs({ description, info: null }), [description]);
  const list = episodes ?? NO_EPISODES;
  /** 更早的还没取。 */
  const more = list.length > 0 && total > list.length && archive.state !== "done";
  const years = useMemo(() => (archive.state === "done" && list.length > YEARS_FROM ? [...new Set(list.map((episode) => episode.day.slice(0, 4)))] : []), [archive.state, list]);
  const picked = year == null ? list : list.filter((episode) => episode.day.startsWith(year));
  const ordered = oldest ? [...picked].reverse() : picked;
  // 全都在手上了也一段一段画，标题也只翻画出来的。
  const shown = ordered.slice(0, limit);
  // 从旧到新要全部取来才排得对。
  const { load, state: archiveState } = archive;
  useEffect(() => {
    if (oldest && more && archiveState === "idle") load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [oldest, more, archiveState]);
  const allGuests = list.length > 0 && list.every((episode) => episode.title.guest != null);
  const headlineRef = useHeadlines(list);
  const auto = translate.auto("episode");
  useWantTexts(translate, auto, "text", title, shown.map(titleSource).filter((source): source is string => source != null));
  const today = broadcastDayKeyAt(now);
  const people = creditGroups(language, credits?.hosts, []);

  return (
    <div className="detail-body show-home pod-home">
      <div className="show-home-top">
        <Cover url={imageUrl} size={112} />
        <div className="show-home-x">
          <h2>{title}</h2>
          <p className="show-home-meta tnum">{[stationName, total > 0 ? copy.episodes(total) : ""].filter(Boolean).join(" · ")}</p>
        </div>
      </div>

      <Reveal show={lines.length > 0}>
        <div className="show-home-intro">
          <Excerpt translate={translate} kind="about" context={title} lines={lines} />
          <span className="show-home-intro-tools"><TranslateButton translate={translate} kind="about" /></span>
          {moments != null && lines.join("").length > 60 ? (
            <button
              type="button"
              className="text-link"
              onClick={() => moments.openReader({ kind: "about", title, meta: stationName, lines, links: programLinks({ description, info: null, url: null }, { website: tcopy.officialSite, contact: tcopy.contact }) })}
            >
              {tcopy.readFull}
            </button>
          ) : null}
        </div>
      </Reveal>

      <div className="detail-actions">
        {keep != null && title !== "" ? (
          <>
            <button type="button" className={`pill fav ${saved != null ? "on" : ""}`.trim()} data-press="pill" aria-pressed={saved != null} onClick={() => keep.toggleSaved({ id: channelId, title, stationName, imageUrl })}>
              <StarIcon on={saved != null} size={16} />
              {saved != null ? lcopy.favoritedLabel : lcopy.favoriteAction}
            </button>
            <button type="button" className={`pill bell ${saved?.alerts ? "on" : ""}`.trim()} data-press="pill" aria-pressed={saved?.alerts === true} onClick={() => keep.setAlerts({ id: channelId, title, stationName, imageUrl }, saved?.alerts !== true)}>
              <BellIcon on={saved?.alerts === true} size={15} />
              {copy.alerts}
            </button>
          </>
        ) : null}
        <button type="button" className="pill" data-press="pill" onClick={onShare}>
          <ShareIcon size={15} />
          {copy.share}
        </button>
      </div>

      {/* 主持和节目一起问完再出来，只动一次。 */}
      <Reveal show={people.length > 0 || credits?.program != null}>
        {people.length > 0 ? <PeopleRow groups={people} className={credits?.program != null ? "joined" : ""} /> : null}
        {credits?.program != null ? <ProgramLink language={language} program={credits.program} /> : null}
      </Reveal>

      <section className="detail-section">
        <SectionHead title={copy.everyEpisode}>
          {list.length > 1 ? (
            <button type="button" className="section-sub pod-sort" onClick={() => { haptic(); setLimit(ROWS); setOldest((value) => !value); }}>
              <SortIcon />
              {oldest ? copy.oldestFirst : copy.newestFirst}
            </button>
          ) : null}
          <TranslateButton translate={translate} kind="episode" />
        </SectionHead>
        {!arrived ? <p className="empty-line pod-wait">{copy.loading}</p> : list.length === 0 || failed ? (
          <p className="empty-line appear">
            {copy.loadFailed}
            <button type="button" className="text-link pod-retry" onClick={onRetry}>{copy.retry}</button>
          </p>
        ) : (
          <div className="pod-list-box appear">
          {years.length > 1 ? (
            <div className="pod-cats pod-years" role="group" aria-label={copy.everyEpisode}>
              {[null, ...years].map((value) => (
                <button key={value ?? "all"} type="button" className="pill tnum" data-press="pill" aria-pressed={value === year} onClick={() => { haptic(); setLimit(ROWS); setYear(value); }}>
                  {value ?? copy.allYears}
                </button>
              ))}
            </div>
          ) : null}
          {oldest && more ? null : <ol key={`${year}|${oldest}`} className="pod-list">
            {shown.map((episode) => (
              <EpisodeRow
                key={episode.id}
                language={language}
                translate={translate}
                episode={episode}
                plain={allGuests}
                date={episode.day === today ? playerCopy(language).today : shortDay(episode.day, now)}
                fresh={heard[episode.id] == null && episode === list[0] && now - episode.publishedAt < NEW_MS}
                heard={heardFraction(heard[episode.id])}
                playing={episode.id === playingId && isPlaying}
                current={episode.id === playingId}
                open={open === episode.id}
                rowRef={headlineRef(episode)}
                onToggle={() => setOpen((value) => (value === episode.id ? null : episode.id))}
                onPlay={(at) => onPlay(episode, list, at)}
              />
            ))}
          </ol>}
          {shown.length < ordered.length && !(oldest && more) ? <NearEnd key={`${year}|${limit}`} reach={600} onNear={() => setLimit((value) => value + ROWS)} />
            : more ? <Older language={language} archive={archive} total={total} left={total - list.length} />
              : archive.missing > 0 && year == null ? <p className="pod-older">{copy.notFound(total, archive.missing)}</p> : null}
          </div>
        )}
      </section>
    </div>
  );
}

/** 列表快到底了就叫一声。[reach]：离底边还有这么远就算。 */
function NearEnd({ reach, onNear }: { reach: number; onNear: () => void }) {
  const ref = useRef<HTMLSpanElement>(null);
  const near = useNearViewport(ref, "0px");
  const call = useRef(onNear);
  call.current = onNear;
  useEffect(() => {
    if (near) call.current();
  }, [near]);
  return <span ref={ref} className="pod-near-end" style={{ height: reach }} aria-hidden="true" />;
}

/** 更早的单集：不多的滑到底自动取，很多的点一下才取；取的途中写着取到了多少。 */
function Older({ language, archive, total, left }: { language: LanguageCode; archive: Archive; total: number; left: number }) {
  const copy = podcastCopy(language);
  if (archive.state === "failed") {
    return (
      <p className="empty-line appear">
        {copy.olderFailed}
        <button type="button" className="text-link pod-retry" onClick={archive.load}>{copy.retry}</button>
      </p>
    );
  }
  if (archive.state === "running") {
    return (
      <div className="pod-older-wait" role="status">
        <span className="search-line run" aria-hidden="true"><i /></span>
        <span className="tnum">{copy.loadingOlder(archive.got, total)}</span>
      </div>
    );
  }
  if (total <= AUTO_LIMIT) return <NearEnd reach={160} onNear={archive.load} />;
  return (
    <button type="button" className="see-all" data-press="row" onClick={() => { haptic(); archive.load(); }}>
      {copy.older(left)}
      <ChevronRightIcon size={14} />
    </button>
  );
}

function EpisodeRow({ language, translate, episode, plain, date, fresh, heard, playing, current, open, rowRef, onToggle, onPlay }: {
  language: LanguageCode;
  translate: ReturnType<typeof useTranslate>;
  episode: Episode;
  plain: boolean;
  date: string;
  fresh: boolean;
  heard: number;
  playing: boolean;
  current: boolean;
  open: boolean;
  rowRef: ((element: HTMLElement | null) => void) | undefined;
  onToggle: () => void;
  onPlay: (at?: number) => void;
}) {
  const copy = podcastCopy(language);
  const name = episodeName(copy, language, episode, translate, plain);
  // 点开了才取这一集的章节；取过的（正在听的那一集）收着的时候也能按章节断开。
  const chapters = useEpisodeChapters(open ? episode : null);
  const total = episode.durationSec;
  const status = heard >= 1 ? copy.finished : heard > 0 ? copy.left(wholeMinutes(total * (1 - heard))) : copy.minutes(wholeMinutes(total));
  const press = useEpisodeMenu(language, episode, name.text, false);
  return (
    <li ref={rowRef} data-episode={episode.id} className={`pod-row ${current ? "current" : ""}`.trim()} {...press}>
      <div className="pod-row-main">
        <button type="button" className="pod-row-open" aria-expanded={open} onClick={onToggle}>
          <Cover url={episode.thumbUrl} size={64} />
          <span className="pod-row-x">
            <strong key={name.japanese ? "ja" : "to"} className={`clamp2 ${name.japanese ? "" : "swap"}`.trim()} lang={name.japanese ? "ja" : undefined}>{name.text}</strong>
            <span className="pod-row-meta tnum">
              {fresh ? <em>{NEW_LABEL[language]}</em> : null}
              {date} · {status}
            </span>
            <LengthLine duration={total} heard={heard} chapters={open ? chapters : null} />
          </span>
        </button>
        <RoundButton label={playing ? copy.pause : copy.play(name.text)} onClick={() => (current ? podcastPlayer.toggle() : onPlay())}>
          {playing ? <PauseIcon size={16} /> : <SmallPlayIcon />}
        </RoundButton>
      </div>
      <Reveal show={open && chapters !== undefined}>
        <EpisodeParts language={language} translate={translate} episode={episode} chapters={chapters ?? []} onPlay={onPlay} />
      </Reveal>
    </li>
  );
}

const NEW_LABEL: Record<LanguageCode, string> = { "zh-CN": "新", "zh-TW": "新", en: "New", ja: "新着", ko: "새 글" };
const SHOWN_PARTS = 3;

/** 展开的一集：radiko 挑的三段看点，点了从那里听；「全部 15 段」列出整集。没有章节时写这一集的介绍。 */
export function EpisodeParts({ language, translate, episode, chapters, onPlay }: {
  language: LanguageCode;
  translate: ReturnType<typeof useTranslate>;
  episode: Episode;
  chapters: readonly Chapter[];
  onPlay: (at: number) => void;
}) {
  const copy = podcastCopy(language);
  const pcopy = playerCopy(language);
  const [all, setAll] = useState(false);
  const picked = chapters.filter((chapter) => chapter.highlight).slice(0, SHOWN_PARTS);
  const shown = all ? chapters : picked.length > 0 ? picked : chapters.slice(0, SHOWN_PARTS);
  const { texts } = useChapterTexts(translate, episode.channelTitle, shown);
  const lines = useEpisodeLines(episode, chapters.length === 0);
  const guests = creditGroups(language, undefined, useEpisodeGuests(episode, chapters) ?? []);
  const who = <Reveal show={guests.length > 0}><PeopleRow groups={guests} className="in-episode" /></Reveal>;
  if (chapters.length === 0) {
    return (
      <div className="pod-parts">
        {who}
        {lines.length === 0 ? null : <Excerpt translate={translate} kind="episode" context={episode.channelTitle} lines={lines} />}
        <LaterToggle language={language} episode={episode} />
      </div>
    );
  }
  return (
    <div className="pod-parts">
      {who}
      {shown.map((chapter) => {
        const text = texts.get(chapter.id);
        const time = elapsed(chapter.start / 1000);
        return (
          <button key={chapter.id} type="button" className="pod-part" aria-label={copy.playFrom(time)} onClick={() => { haptic(); onPlay(chapter.start / 1000); }}>
            <span className="tnum">{time}</span>
            <span key={text == null ? "ja" : "to"} className={text == null ? "clamp2" : "clamp2 swap"} lang={text == null ? "ja" : undefined}>{chapterTitle(pcopy, chapter, text)}</span>
          </button>
        );
      })}
      <div className="pod-parts-foot">
        {chapters.length > shown.length || all ? (
          <button type="button" className="see-all" onClick={() => setAll((value) => !value)}>
            {all ? copy.fewerParts : copy.allParts(chapters.length)}
            {all ? null : <ChevronRightIcon size={14} />}
          </button>
        ) : null}
        <LaterToggle language={language} episode={episode} />
      </div>
    </div>
  );
}

function SortIcon() {
  return (
    <svg width="14" height="14" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" strokeWidth="1.9" strokeLinecap="round" strokeLinejoin="round">
      <path d="M8 5v14M4.500 15.500L8 19l3.500-3.500M16 19V5M12.500 8.500L16 5l3.500 3.500" />
    </svg>
  );
}
