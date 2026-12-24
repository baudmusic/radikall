import { useMemo, useState, type ReactNode } from "react";
import { createPortal } from "react-dom";
import { Reveal } from "../Reveal";
import type { Chapter } from "../chapters/radikoContent";
import { useMediaQuery, usePresence } from "../hooks";
import { useMoments } from "../moments";
import { playerCopy } from "../nowPlaying/copy";
import { ChevronIcon, PauseIcon, PlayIcon, SkipIcon, StepIcon } from "../nowPlaying/icons";
import { chapterTitle, chapterWho } from "../nowPlaying/LogPart";
import { HeroSwap } from "../nowPlaying/HeroSwap";
import { ProgressScrubber } from "../nowPlaying/ProgressScrubber";
import { programLinks } from "../nowPlaying/programLinks";
import { dayLabel } from "../nowPlaying/time";
import { RoundButton } from "../search/SearchView";
import { savedCopy } from "../savedCopy";
import { ChevronRightIcon, LaterIcon, ShareIcon, SmallPlayIcon } from "../sections/icons";
import { SectionHead } from "../sections/MainTabs";
import { subtitleCopy } from "../subtitles/copy";
import { SubtitlePage, SubtitlePanel, SubtitleWide, type SubtitleTopic } from "../subtitles/SubtitlePanel";
import type { SubtitleSource } from "../subtitles/SubtitleBoard";
import { haptic } from "../touchMotion";
import { translateCopy } from "../translate/copy";
import { Excerpt } from "../translate/Excerpt";
import { TranslateButton } from "../translate/TranslateButton";
import { useSmoothHeight } from "../translate/useSmoothHeight";
import { useTranslate } from "../translate/useTranslate";
import type { LanguageCode } from "../types";
import type { Episode } from "./api";
import { podcastCopy } from "./copy";
import { creditGroups, PeopleRow, useChannelCredits, useEpisodeGuests } from "./Credits";
import type { LinkedProgram } from "./people";
import { elapsed, episodeName, wholeMinutes } from "./format";
import { useChannel, useChapterTexts, useEpisodeChapters, useEpisodeLines, type PodcastSubtitles } from "./hooks";
import { heardFraction, podcastMemory, usePodcastMemory } from "./memory";
import { usePodcastKeep } from "./menus";
import { Cover, LengthLine } from "./Parts";
import { podcastPlayer, usePodcastPlayback } from "./player";

/** 和播放页的桌面布局、整页字幕一样。 */
const DESKTOP_LAYOUT = "(min-width: 980px)";
/** 够放三栏：舞台、大字幕、时间轴。 */
const THREE_COLUMN_LAYOUT = "(min-width: 1200px)";
const SUBTITLE_PAGE_MS = 280;
/** 时间轴平时只列正在听的前后几段。 */
const PARTS_BEFORE = 1;
const PARTS_SHOWN = 5;

/**
 * 播客的播放页（canvas「听播客」）：墨色的舞台，方图放左边，省下的高度留给字幕；进度条按章节断开，写的是第几分钟。
 * 中间是后退 15 秒、前进 30 秒，两头是速度和下一集。下面是字幕、这一集的时间轴、听完接着放什么。
 */
export function PodcastPage({ language, episode, subtitles, subtitlesOn, subtitlePageOpen, setSubtitlePageOpen, onOpenSettings, onCloseSubtitles, onOpenChannel, onShare, onClose, upNext = null }: {
  language: LanguageCode;
  episode: Episode;
  subtitles: PodcastSubtitles;
  subtitlesOn: boolean;
  subtitlePageOpen: boolean;
  setSubtitlePageOpen: (open: boolean) => void;
  onOpenSettings: () => void;
  onCloseSubtitles: () => void;
  onOpenChannel: () => void;
  onShare: (seconds: number) => void;
  onClose: () => void;
  /** 听完了稍后听里的这一集：下面接着放什么（占字幕的位置）。 */
  upNext?: ReactNode;
}) {
  const copy = podcastCopy(language);
  const pcopy = playerCopy(language);
  const translate = useTranslate(language);
  const playback = usePodcastPlayback();
  const { speed, later } = usePodcastMemory();
  const keep = usePodcastKeep();
  const scopy = savedCopy(language);
  const inLater = later.some((item) => item.id === episode.id);
  const { position, duration, playing, loading, error, queue } = playback;
  const desktop = useMediaQuery(DESKTOP_LAYOUT);
  const threeColumns = useMediaQuery(THREE_COLUMN_LAYOUT);
  const name = episodeName(copy, language, episode, translate, true);
  const chapters = useEpisodeChapters(episode);
  const parts = useChapterTexts(translate, episode.channelTitle, chapters, position * 1000);
  // 主持从播客来，嘉宾从这一集来：都知道了再出来，只动一次。
  const credits = useChannelCredits(useChannel(episode.channelId));
  const guests = useEpisodeGuests(episode, chapters);
  const people = credits === undefined || guests === undefined ? [] : creditGroups(language, credits.hosts, guests);
  const at = position * 1000;
  const current = chapters?.find((chapter) => at >= chapter.start && at < chapter.end) ?? null;
  const next = useMemo(() => {
    const index = queue.findIndex((item) => item.id === episode.id);
    return index < 0 ? null : queue[index + 1] ?? null;
  }, [episode.id, queue]);
  const breaks = useMemo(
    () => (chapters ?? []).map((chapter) => chapter.start / 1000 / Math.max(1, duration)).filter((value) => value > 0.004 && value < 0.996),
    [chapters, duration],
  );
  const left = Math.max(0, duration - position);
  const describe = (fraction: number): ReactNode => {
    const seconds = fraction * duration;
    const chapter = chapters?.find((item) => seconds * 1000 >= item.start && seconds * 1000 < item.end);
    return (
      <>
        <strong className="tnum">{elapsed(seconds)}</strong>
        {chapter != null ? <span className="clip1">{chapterTitle(pcopy, chapter, parts.texts.get(chapter.id))}</span> : null}
      </>
    );
  };
  const scrubber = (
    <ProgressScrubber
      position={duration > 0 ? position / duration : 0}
      available={1}
      ticks={[]}
      breaks={breaks}
      leftLabel={elapsed(position)}
      rightLabel={left < 1 ? copy.finished : copy.left(wholeMinutes(left))}
      label={copy.progress}
      valueText={elapsed(position)}
      onSeek={(fraction) => podcastPlayer.seek(fraction * duration)}
      describe={describe}
      program={episode.id}
    />
  );
  const playButton = (
    <button
      type="button"
      className={`transport-play ${loading ? "loading" : ""}`.trim()}
      data-press="round"
      aria-label={loading ? copy.loading : playing ? copy.pause : copy.resume}
      aria-busy={loading}
      onClick={() => {
        haptic();
        podcastPlayer.toggle();
      }}
    >
      {loading ? <span className="transport-spinner" aria-hidden="true" /> : (
        <span className="glyph-swap" key={playing ? "pause" : "play"}>{playing ? <PauseIcon /> : <PlayIcon />}</span>
      )}
    </button>
  );

  const source: SubtitleSource | null = !subtitlesOn || subtitles.none ? null : {
    language,
    state: subtitles.state,
    getPosition: () => podcastPlayer.position() * 1000,
    isPlaying: playing,
    isLoading: loading,
    live: false,
    program: null,
    songFor: () => null,
    songs: "none",
    onSeek: (to) => podcastPlayer.seek(to / 1000),
    onClose: onCloseSubtitles,
    onOpenSettings,
    clockOf: (to) => elapsed(to / 1000),
  };
  const topic: SubtitleTopic | null = current == null ? null : { who: chapterWho(pcopy, current), title: chapterTitle(pcopy, current, parts.texts.get(current.id)), imageUrl: null };
  const page = usePresence(source != null && subtitlePageOpen && !desktop, SUBTITLE_PAGE_MS);
  const subtitlePage = page.mounted && source != null
    ? createPortal(
        <div className="player-page subtitle-layer" data-mode="podcast" data-closing={page.closing || undefined}>
          <SubtitlePage
            source={source}
            topic={topic}
            stage={
              <div className="subtitle-stage">
                <div className="subtitle-stage-row">
                  <button type="button" className="player-topbar-close" aria-label={subtitleCopy(language).collapse} onClick={() => setSubtitlePageOpen(false)}>
                    <ChevronIcon direction="down" />
                  </button>
                  {episode.thumbUrl != null ? <img src={episode.thumbUrl} alt="" referrerPolicy="no-referrer" /> : null}
                  <div className="subtitle-stage-copy">
                    <strong className="clip1" lang={name.japanese ? "ja" : undefined}>{name.text}</strong>
                    <span className="clip1" lang="ja">{episode.channelTitle}</span>
                  </div>
                  {playButton}
                </div>
                {scrubber}
              </div>
            }
          />
        </div>,
        document.body,
      )
    : null;

  const about = <About language={language} episode={episode} title={name.text} translate={translate} program={credits?.program ?? null} />;

  return (
    <div className="player-page pod-page" data-mode="podcast">
      {subtitlePage}
      <header className="player-topbar">
        <button type="button" className="player-topbar-close" aria-label={copy.collapse} onClick={onClose}>
          <ChevronIcon direction="down" />
        </button>
        <div className="player-topbar-title clip1"><strong>{copy.podcast}</strong></div>
        {keep != null ? (
          <button type="button" className="player-star" data-press="round" aria-pressed={inLater} aria-label={inLater ? scopy.laterRemove : copy.laterEpisode} title={inLater ? scopy.laterRemove : copy.laterEpisode} onClick={() => keep.toggleLater(episode)}>
            <LaterIcon on={inLater} size={22} />
          </button>
        ) : null}
        <button type="button" className="player-star" data-press="round" aria-label={copy.share} title={copy.share} onClick={() => onShare(podcastPlayer.position())}>
          <ShareIcon />
        </button>
      </header>
      <div className="player-layout">
        {/* 桌面上「关于这一集」在舞台下面，和广播一样；手机上排在最后。 */}
        <Left on={desktop} below={about}>
        <section className="player-hero pod-hero">
          <HeroSwap id={episode.id}>
            <div className="pod-stage">
              <Cover url={episode.imageUrl} size={128} className="large" />
              <div className="pod-stage-x">
                <h1 className="player-title clamp3" lang={name.japanese ? "ja" : undefined}>{name.text}</h1>
                <button type="button" className="pod-channel" onClick={onOpenChannel}>
                  <span className="clamp2" lang="ja">{episode.channelTitle}</span>
                  <ChevronRightIcon size={15} />
                </button>
                <p className="player-meta tnum">{[dayLabel(episode.day, language), copy.minutes(wholeMinutes(episode.durationSec))].join(" · ")}</p>
              </div>
            </div>
          </HeroSwap>
          {scrubber}
          <div className="transport pod-transport">
            <button type="button" className="pod-speed tnum" data-press="round" aria-label={`${copy.speed} ${speed}`} onClick={() => { haptic(); podcastPlayer.nextSpeed(); }}>
              {speed.toFixed(1)}×
            </button>
            <button type="button" className="transport-skip" data-press="round" aria-label={copy.back15} onClick={() => { haptic(); podcastPlayer.skip(-15); }}>
              <SkipIcon direction="back" seconds={15} />
            </button>
            {playButton}
            <button type="button" className="transport-skip" data-press="round" aria-label={copy.forward30} onClick={() => { haptic(); podcastPlayer.skip(30); }}>
              <SkipIcon direction="forward" seconds={30} />
            </button>
            <button type="button" className="transport-skip" data-press="round" aria-label={copy.next} disabled={next == null} onClick={() => { haptic(); podcastPlayer.step(1); }}>
              <StepIcon direction="next" />
            </button>
          </div>
          <Reveal show={error != null}><p className="pod-error" role="alert">{error === "gone" ? copy.goneError : copy.networkError}</p></Reveal>
        </section>
        </Left>

        <div className={`player-main pod-main ${source == null && upNext == null ? "single" : ""}`.trim()}>
          {upNext != null ? upNext : source == null ? null : threeColumns ? (
            <SubtitleWide source={source} compact={false} foot={null} head={<h2 className="section-title">{subtitleCopy(language).panelTitle}</h2>} />
          ) : <SubtitlePanel source={source} topic={topic} onExpand={desktop ? null : () => setSubtitlePageOpen(true)} />}
          <div className="pod-side">
          <Reveal show={people.length > 0}><PeopleRow groups={people} /></Reveal>
          <Reveal show={chapters != null && chapters.length > 0}>
            <Timeline language={language} chapters={chapters ?? []} parts={parts} translate={translate} at={at} episodeId={episode.id} full={threeColumns} />
          </Reveal>
          {next != null && upNext == null ? <UpNext language={language} episode={next} translate={translate} /> : null}
          {desktop ? null : about}
          </div>
        </div>
      </div>
    </div>
  );
}

/** 桌面的左栏：舞台和它下面的东西一起滚。手机上没有这一层。 */
function Left({ on, below, children }: { on: boolean; below: ReactNode; children: ReactNode }) {
  return on ? <div className="pod-left">{children}{below}</div> : <>{children}</>;
}

/** 这一集的时间轴：和回听的一样，只是没有歌；时间写的是第几分钟。 */
function Timeline({ language, chapters, parts, translate, at, episodeId, full }: {
  language: LanguageCode;
  chapters: readonly Chapter[];
  parts: ReturnType<typeof useChapterTexts>;
  translate: ReturnType<typeof useTranslate>;
  at: number;
  episodeId: string;
  /** 有地方：整集都列出来。 */
  full: boolean;
}) {
  const copy = podcastCopy(language);
  const [all, setAll] = useState<string | null>(null);
  const [opened, setOpened] = useState<string | null>(null);
  const whole = full || all === episodeId || chapters.length <= PARTS_SHOWN + 1;
  const now = chapters.findIndex((chapter) => at >= chapter.start && at < chapter.end);
  const from = whole ? 0 : Math.max(0, Math.min(now - PARTS_BEFORE, chapters.length - PARTS_SHOWN));
  const shown = whole ? chapters : chapters.slice(from, from + PARTS_SHOWN);
  return (
    <section className="log pod-log">
      <SectionHead title={copy.timeline}>
        <span className="section-sub tnum">{copy.parts(chapters.length)}</span>
        <TranslateButton translate={translate} kind="timeline" />
      </SectionHead>
      <div className="log-rows">
        {shown.map((chapter) => {
          const active = at >= chapter.start && at < chapter.end;
          return (
            <PartRow
              key={chapter.id}
              language={language}
              chapter={chapter}
              parts={parts}
              canAsk={translate.provider != null}
              progress={active ? (at - chapter.start) / (chapter.end - chapter.start) : null}
              open={opened === chapter.id}
              onToggle={() => setOpened((value) => (value === chapter.id ? null : chapter.id))}
            />
          );
        })}
      </div>
      {full || (whole && all !== episodeId) ? null : (
        <button type="button" className="see-all" onClick={() => setAll(whole ? null : episodeId)}>
          {whole ? copy.fewerParts : copy.allParts(chapters.length)}
          {whole ? null : <ChevronRightIcon size={14} />}
        </button>
      )}
    </section>
  );
}

function PartRow({ language, chapter, parts, canAsk, progress, open, onToggle }: {
  language: LanguageCode;
  chapter: Chapter;
  parts: ReturnType<typeof useChapterTexts>;
  canAsk: boolean;
  progress: number | null;
  open: boolean;
  onToggle: () => void;
}) {
  const copy = podcastCopy(language);
  const pcopy = playerCopy(language);
  const tcopy = translateCopy(language);
  const moments = useMoments();
  const [original, setOriginal] = useState(false);
  const text = parts.texts.get(chapter.id);
  const translated = text != null && !original;
  const title = chapterTitle(pcopy, chapter, translated ? text : undefined);
  const summary = translated ? text.summary : chapter.summary;
  const time = elapsed(chapter.start / 1000);
  const boxRef = useSmoothHeight<HTMLDivElement>(`${translated ? "to" : "ja"}|${open}`);
  const play = () => {
    haptic();
    podcastPlayer.seek(chapter.start / 1000);
    if (!podcastPlayer.state.playing && !podcastPlayer.state.loading) podcastPlayer.toggle();
  };
  const { guest } = chapter;
  const who = `${chapterWho(pcopy, chapter)} · ${pcopy.duration(Math.max(1, Math.round((chapter.end - chapter.start) / 60_000)))}`;
  return (
    <div className={`log-row log-part ${progress != null ? "active" : ""}`.trim()} aria-current={progress != null ? "true" : undefined}>
      <div className="log-time tnum">{time}</div>
      <div className="log-rail">
        {progress != null ? <span className="log-part-progress" style={{ transform: `scaleY(${progress.toFixed(3)})` }} /> : null}
        <span className="log-dot" />
      </div>
      <div className="log-body">
        <div ref={boxRef} className="log-part-copy">
          <button type="button" className="log-part-open" aria-expanded={open} disabled={summary === ""} onClick={onToggle}>
            <span key={translated ? "to" : "ja"} className={`log-part-title ${translated ? "swap" : ""}`.trim()} lang={translated ? undefined : "ja"}>{title}</span>
            {open && summary !== "" ? <span key={translated ? "summary-to" : "summary-ja"} className="log-part-summary swap" lang={translated ? undefined : "ja"}>{summary}</span> : null}
          </button>
          <div className="log-part-foot">
            {guest != null && moments != null ? (
              <button type="button" className="log-part-meta log-who-open tnum" onClick={() => moments.openPerson({ id: null, name: guest })}><span className="clip1">{who}</span></button>
            ) : <div className="log-part-meta tnum"><span className="clip1">{who}</span></div>}
            {!open ? null : text != null ? (
              <button type="button" className="log-part-swap" onClick={() => setOriginal((value) => !value)}>{original ? tcopy.translated : tcopy.original}</button>
            ) : parts.waiting(chapter) ? <span className="log-part-swap idle" role="status">{tcopy.translating}</span>
              : canAsk ? <button type="button" className="log-part-swap" onClick={() => parts.ask(chapter)}>{tcopy.translate}</button> : null}
          </div>
        </div>
        <button type="button" className="log-play" aria-label={copy.playFrom(time)} onClick={play}><PlayIcon size={11} /></button>
      </div>
    </div>
  );
}

/** 听完接着放：同一个播客里更新的一集。右边的字是开关。 */
function UpNext({ language, episode, translate }: { language: LanguageCode; episode: Episode; translate: ReturnType<typeof useTranslate> }) {
  const copy = podcastCopy(language);
  const { autoNext, heard } = usePodcastMemory();
  const name = episodeName(copy, language, episode, translate);
  return (
    <section className="pod-next">
      <SectionHead title={copy.upNext}>
        <button type="button" className="section-sub pod-sort" aria-pressed={autoNext} onClick={() => { haptic(); podcastMemory.setAutoNext(!autoNext); }}>
          {autoNext ? copy.autoNext : copy.stopAfter}
        </button>
      </SectionHead>
      <div className={`pod-row ${autoNext ? "" : "idle"}`.trim()}>
        <div className="pod-row-main">
          <button type="button" className="pod-row-open" onClick={() => { haptic(); podcastPlayer.step(1); }}>
            <Cover url={episode.thumbUrl} size={56} />
            <span className="pod-row-x">
              <strong className="clamp2" lang={name.japanese ? "ja" : undefined}>{name.text}</strong>
              <span className="pod-row-meta tnum">{dayLabel(episode.day, language)} · {copy.minutes(wholeMinutes(episode.durationSec))}</span>
              <LengthLine duration={episode.durationSec} heard={heardFraction(heard[episode.id])} />
            </span>
          </button>
          <RoundButton label={copy.play(name.text)} onClick={() => podcastPlayer.step(1)}><SmallPlayIcon /></RoundButton>
        </div>
      </div>
    </section>
  );
}

function About({ language, episode, title, translate, program }: { language: LanguageCode; episode: Episode; title: string; translate: ReturnType<typeof useTranslate>; program: LinkedProgram | null }) {
  const copy = podcastCopy(language);
  const tcopy = translateCopy(language);
  const moments = useMoments();
  const lines = useEpisodeLines(episode);
  if (lines.length === 0 && program == null) return null;
  return (
    <section className="pod-about">
      <SectionHead title={copy.about}>{lines.length > 0 ? <TranslateButton translate={translate} kind="about" /> : null}</SectionHead>
      <Excerpt translate={translate} kind="about" context={episode.channelTitle} lines={lines} />
      <div className="pod-about-links">
        {moments != null && lines.join("").length > 60 ? (
          <button
            type="button"
            className="text-link"
            onClick={() => moments.openReader({
              kind: "about", title, meta: `${episode.channelTitle} · ${dayLabel(episode.day, language)}`, lines,
              links: programLinks({ description: episode.description ?? "", info: null, url: null }, { website: tcopy.officialSite, contact: tcopy.contact }),
            })}
          >
            {tcopy.readFull}
          </button>
        ) : <span />}
        {moments != null && program != null ? (
          <button type="button" className="text-link pod-about-program appear" onClick={() => moments.openProgram(program.ref)}>
            {tcopy.programHome}
            <ChevronRightIcon size={14} />
          </button>
        ) : null}
      </div>
    </section>
  );
}
