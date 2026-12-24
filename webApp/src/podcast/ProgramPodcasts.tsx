import { useMemo, useRef, useState } from "react";
import { Reveal } from "../Reveal";
import { useNearViewport } from "../hooks";
import { DayBlocks } from "../later/LaterList";
import { programParagraphs } from "../nowPlaying/programText";
import { monthDay, weekdayOf } from "../nowPlaying/time";
import { ChevronRightIcon } from "../sections/icons";
import { SectionHead } from "../sections/MainTabs";
import { firstLines, translatedLines } from "../translate/Excerpt";
import { useWantTexts, type Translate } from "../translate/useTranslate";
import type { LanguageCode } from "../types";
import type { Channel, Episode } from "./api";
import { podcastCopy } from "./copy";
import { channelFacts, episodeName, shortDay, titleSource, wholeMinutes } from "./format";
import { useEpisodeChapters, useEpisodes, useHeadlines } from "./hooks";
import { segmentTitle } from "./match";
import { heardFraction, usePodcastMemory } from "./memory";
import { useEpisodeMenu } from "./menus";
import { Cover, LengthLine } from "./Parts";
import { EpisodeParts } from "./PodcastHome";
import { usePodcast } from "./player";
import { EpisodePlay, type PodcastActions } from "./Rows";

/** 接在「每一期」下面的先列这么多集，其余的去播客主页看。 */
const SHOWN = 5;
/** 一行大概这么高：列表还没到时先占着地方，下面的东西不跳。 */
const ROW_PX = 72;

/**
 * 接在「每一期」下面（canvas「① 节目主页」）：回听走满一排小方块，再早的就是播客。
 * 同一期两边都有时只列回听（带歌），播客从最早一期回听之前开始。有哪些集滚到这里才去取。
 */
export function EarlierAsPodcast({ language, translate, channel, before, now, actions }: {
  language: LanguageCode;
  translate: Translate;
  channel: Channel;
  /** 最早一期能回听的是哪天（yyyyMMdd）；一期都没有时为 null。 */
  before: string | null;
  now: number;
  actions: PodcastActions;
}) {
  const copy = podcastCopy(language);
  const ref = useRef<HTMLDivElement>(null);
  const near = useNearViewport(ref, "200px");
  const [seen, setSeen] = useState(false);
  if (near && !seen) setSeen(true);
  const list = useEpisodes(seen ? channel.id : null);
  const waiting = !seen || list === undefined;
  const older = useMemo(() => (list ?? []).filter((episode) => before == null || episode.day < before).slice(0, SHOWN), [before, list]);
  const [open, setOpen] = useState<string | null>(null);
  const headlineRef = useHeadlines(older);
  useWantTexts(translate, translate.auto("episode"), "text", channel.title, older.map(titleSource).filter((source): source is string => source != null));
  return (
    <div ref={ref} className="pod-earlier">
      <button type="button" className="pod-seam" data-press="row" onClick={() => actions.onOpenChannel(channel)}>
        <span className="pod-seam-line" aria-hidden="true">{before != null ? <DayBlocks /> : null}</span>
        <Cover url={channel.thumbUrl} size={52} />
        <span className="pod-seam-x">
          <strong>{before != null ? copy.earlier : copy.asPodcast}</strong>
          <span>{copy.noExpiry}</span>
        </span>
        <span className="pod-seam-count tnum">{copy.episodes(channel.episodeCount)}<ChevronRightIcon size={14} /></span>
      </button>
      {waiting ? <div aria-hidden="true" style={{ height: Math.min(SHOWN, channel.episodeCount) * ROW_PX }} /> : older.length === 0 ? null : (
        <div className="appear">
          {older.map((episode) => (
            <EarlierEpisode
              key={episode.id}
              language={language}
              translate={translate}
              episode={episode}
              now={now}
              open={open === episode.id}
              rowRef={headlineRef(episode)}
              onToggle={() => setOpen(open === episode.id ? null : episode.id)}
              onPlay={(at) => actions.onPlayEpisode(episode, list, at)}
            />
          ))}
          <button type="button" className="see-all" data-press="row" onClick={() => actions.onOpenChannel(channel)}>
            {copy.all(channel.episodeCount)}
            <ChevronRightIcon size={14} />
          </button>
        </div>
      )}
    </div>
  );
}

/** 和上面回听的一行对齐：日期、标题、▶；多一条线，长短就是这一集的长短，红的是听过的。 */
function EarlierEpisode({ language, translate, episode, now, open, rowRef, onToggle, onPlay }: {
  language: LanguageCode;
  translate: Translate;
  episode: Episode;
  now: number;
  open: boolean;
  rowRef: ((element: HTMLElement | null) => void) | undefined;
  onToggle: () => void;
  onPlay: (at?: number) => void;
}) {
  const copy = podcastCopy(language);
  const { heard } = usePodcastMemory();
  const fraction = heardFraction(heard[episode.id]);
  const current = usePodcast((playback) => playback.episode?.id === episode.id);
  const name = episodeName(copy, language, episode, translate);
  const chapters = useEpisodeChapters(open ? episode : null);
  const total = episode.durationSec;
  // 隔了大半年的写上年份，占星期的位置。
  const [year] = shortDay(episode.day, now).split("/").length === 3 ? [episode.day.slice(0, 4)] : [null];
  const press = useEpisodeMenu(language, episode, name.text, false);
  return (
    <div ref={rowRef} data-episode={episode.id} className={`episode pod-earlier-row ${current ? "current" : ""}`.trim()} data-open={open || undefined} {...press}>
      <div className="episode-day tnum">
        {monthDay(episode.day)}
        <span>{year ?? weekdayOf(episode.day, language)}</span>
      </div>
      <div className="episode-x">
        <button type="button" className="episode-open" aria-expanded={open} onClick={onToggle}>
          <span key={name.japanese ? "ja" : "to"} className={`episode-name clamp2 ${name.japanese ? "" : "swap"}`.trim()} lang={name.japanese ? "ja" : undefined}>{name.text}</span>
          <span className="pod-row-meta tnum">{fraction >= 1 ? copy.finished : fraction > 0 ? copy.left(wholeMinutes(total * (1 - fraction))) : copy.minutes(wholeMinutes(total))}</span>
          <LengthLine duration={total} heard={fraction} chapters={open ? chapters : null} />
        </button>
        <Reveal show={open && chapters !== undefined}>
          <EpisodeParts language={language} translate={translate} episode={episode} chapters={chapters ?? []} onPlay={onPlay} />
        </Reveal>
      </div>
      <EpisodePlay language={language} episode={episode} name={name.text} onPlay={() => onPlay()} />
    </div>
  );
}

const SHOWN_CHANNELS = 6;

/** 名字和节目不一样的播客：节目里剪出来的一个个环节（canvas「② 一档拆成五个播客」）。 */
export function SegmentPodcasts({ language, translate, title, channels, now, actions }: {
  language: LanguageCode;
  translate: Translate;
  /** 节目名。 */
  title: string;
  channels: readonly Channel[];
  now: number;
  actions: PodcastActions;
}) {
  const copy = podcastCopy(language);
  const [all, setAll] = useState(false);
  const shown = all ? channels : channels.slice(0, SHOWN_CHANNELS);
  const auto = translate.auto("episode");
  const abouts = useMemo(() => new Map(channels.map((channel) => [channel.id, firstLines(programParagraphs({ description: channel.description, info: null }), 24).slice(0, 2)])), [channels]);
  useWantTexts(translate, auto, "text", title, shown.flatMap((channel) => abouts.get(channel.id) ?? []));
  return (
    <section className="detail-section">
      <SectionHead title={copy.podcast}><span className="section-sub">{channels.length > 1 ? copy.segments : copy.segment}</span></SectionHead>
      <ul className="pod-list">
        {shown.map((channel) => {
          const lines = abouts.get(channel.id) ?? [];
          const translated = translatedLines(translate, auto, lines);
          const about = (translated ?? lines).join(" ");
          return (
            <li key={channel.id} className="pod-row">
              <button type="button" className="pod-row-open" data-press="row" onClick={() => actions.onOpenChannel(channel)}>
                <Cover url={channel.thumbUrl} size={64} />
                <span className="pod-row-x">
                  <strong className="clamp2" lang="ja">{segmentTitle(channel, title)}</strong>
                  {about !== "" ? <span key={translated == null ? "ja" : "to"} className={`pod-row-about clip1 ${translated == null ? "" : "swap"}`.trim()} lang={translated == null ? "ja" : undefined}>{about}</span> : null}
                  <span className="pod-row-meta tnum">{channelFacts(copy, channel, now)}</span>
                </span>
                <ChevronRightIcon size={16} />
              </button>
            </li>
          );
        })}
      </ul>
      {channels.length > SHOWN_CHANNELS && !all ? (
        <button type="button" className="see-all" data-press="row" onClick={() => setAll(true)}>
          {copy.all(channels.length)}
          <ChevronRightIcon size={14} />
        </button>
      ) : null}
    </section>
  );
}
