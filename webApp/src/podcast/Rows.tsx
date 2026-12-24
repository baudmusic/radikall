import { useState, type CSSProperties, type ReactNode } from "react";
import { Reveal } from "../Reveal";
import { chapterSource, chapterText, needsTranslation } from "../chapters/useChapters";
import { playerCopy } from "../nowPlaying/copy";
import { PauseIcon } from "../nowPlaying/icons";
import { chapterTitle } from "../nowPlaying/LogPart";
import { RoundButton } from "../search/SearchView";
import { SmallPlayIcon } from "../sections/icons";
import { haptic } from "../touchMotion";
import { useWantTexts, type Translate } from "../translate/useTranslate";
import type { LanguageCode } from "../types";
import { peekEpisodeParts, type Channel, type Episode } from "./api";
import { podcastCopy } from "./copy";
import { channelFacts, elapsed, episodeName, relativeDay, wholeMinutes } from "./format";
import { LaterToggle, useChannelMenu, useEpisodeMenu } from "./menus";
import { Cover } from "./Parts";
import { podcastPlayer, usePodcast } from "./player";

/** 从榜单、搜索、节目主页点播客时做的事。 */
export interface PodcastActions {
  onOpenChannel: (channel: Channel) => void;
  /** 放最新的一集：要先问是哪一集，等的时候按钮上转一圈。 */
  onPlayLatest: (channel: Channel) => Promise<void>;
  /** 放这一集；[list] 是手上有的前后的集，没有时放起来以后再去取。 */
  onPlayEpisode: (episode: Episode, list: readonly Episode[] | null, at?: number) => void;
}

/** 正在放的那一集（那个播客）上是暂停，别的是播放。 */
export function EpisodePlay({ language, episode, name, onPlay }: { language: LanguageCode; episode: Episode; name: string; onPlay: () => void }) {
  const copy = podcastCopy(language);
  const current = usePodcast((playback) => playback.episode?.id === episode.id);
  const busy = usePodcast((playback) => playback.playing || playback.loading) && current;
  return (
    <RoundButton label={busy ? copy.pause : copy.play(name)} onClick={() => (current ? podcastPlayer.toggle() : onPlay())}>
      {busy ? <PauseIcon size={16} /> : <SmallPlayIcon />}
    </RoundButton>
  );
}

/** 点了要先问一次才能放的：等的时候按钮上转一圈。 */
export function AskingPlay({ current, label, pauseLabel, ask }: { /** 正在放（或者停着）的就是它。 */ current: boolean; label: string; pauseLabel: string; ask: () => Promise<void> }) {
  const [asking, setAsking] = useState(false);
  const busy = usePodcast((playback) => playback.playing || playback.loading) && current;
  return (
    <RoundButton
      label={busy ? pauseLabel : label}
      onClick={() => {
        if (current) {
          podcastPlayer.toggle();
          return;
        }
        if (asking) return;
        podcastPlayer.prime();
        setAsking(true);
        void ask().finally(() => setAsking(false));
      }}
    >
      {asking ? <span className="pod-asking" aria-hidden="true" /> : busy ? <PauseIcon size={16} /> : <SmallPlayIcon />}
    </RoundButton>
  );
}

/** 一个播客：方图、名字、哪个台多少集，▶ 放最新的一集。榜单里前面有名次。 */
export function ChannelRow({ language, channel, rank = null, index, now, selected = false, actions }: {
  language: LanguageCode;
  channel: Channel;
  rank?: number | null;
  index: number;
  now: number;
  /** 桌面上右边正看着的那一个。 */
  selected?: boolean;
  actions: PodcastActions;
}) {
  const copy = podcastCopy(language);
  const current = usePodcast((playback) => playback.episode?.channelId === channel.id);
  const press = useChannelMenu(language, channel);
  return (
    <li className={`chart-row stagger ${selected ? "selected" : ""}`.trim()} style={{ "--i": Math.min(index, 8) } as CSSProperties} {...press}>
      <div className={`chart-line pod-chart ${rank == null ? "plain" : ""}`.trim()}>
        {rank != null ? <Rank rank={rank} /> : null}
        <button type="button" className="chart-open pod-chart-open" data-press="row" aria-current={selected || undefined} onClick={() => actions.onOpenChannel(channel)}>
          <Cover url={channel.thumbUrl} size={56} />
          <span className="pod-chart-x">
            <span className="chart-t clamp2" lang="ja">{channel.title}</span>
            <span className="chart-m pod-chart-m tnum">
              <span className="clip1">{channel.stationName}</span>
              <span>{`${channel.stationName === "" ? "" : " · "}${channelFacts(copy, channel, now)}`}</span>
            </span>
          </span>
        </button>
        <AskingPlay current={current} label={copy.playLatest(channel.title)} pauseLabel={copy.pause} ask={() => actions.onPlayLatest(channel)} />
      </div>
    </li>
  );
}

const Rank = ({ rank }: { rank: number }) => <span className={`chart-n tnum ${rank <= 3 ? "top" : ""}`.trim()}>{rank}</span>;

/** 单集榜、搜索结果里的一集：点开是三段看点（榜单里跟着来的，不另外取），点哪段从哪段听。 */
export function EpisodeResultRow({ language, translate, episode, rank = null, index, now, open, onToggle, onPlay }: {
  language: LanguageCode;
  translate: Translate;
  episode: Episode;
  rank?: number | null;
  index: number;
  now: number;
  open: boolean;
  /** 没有看点可展开时为 null：点了直接放。 */
  onToggle: (() => void) | null;
  onPlay: (at?: number) => void;
}) {
  const copy = podcastCopy(language);
  const pcopy = playerCopy(language);
  const auto = translate.auto("discover");
  const name = episodeName(copy, language, episode, translate, false, "discover");
  const parts = (peekEpisodeParts(episode.id) ?? []).slice(0, 3);
  useWantTexts(translate, auto && open, "part", episode.channelTitle, parts.filter(needsTranslation).map(chapterSource));
  const press = useEpisodeMenu(language, episode, name.text, true);
  return (
    <li className="chart-row stagger" style={{ "--i": Math.min(index, 8) } as CSSProperties} {...press}>
      <div className={`chart-line pod-chart ${rank == null ? "plain" : ""}`.trim()}>
        {rank != null ? <Rank rank={rank} /> : null}
        <button type="button" className="chart-open pod-chart-open" data-press="row" aria-expanded={onToggle == null ? undefined : open} onClick={() => (onToggle ?? onPlay)()}>
          <Cover url={episode.thumbUrl} size={56} />
          <span className="pod-chart-x">
            <span key={name.japanese ? "ja" : "to"} className={`chart-t clamp2 ${name.japanese ? "" : "swap"}`.trim()} lang={name.japanese ? "ja" : undefined}>{name.text}</span>
            <span className="chart-m pod-chart-m tnum">
              <span className="clip1">{episode.channelTitle}</span>
              <span>{` · ${relativeDay(copy, episode.day, now)} · ${copy.minutes(wholeMinutes(episode.durationSec))}`}</span>
            </span>
          </span>
        </button>
        <EpisodePlay language={language} episode={episode} name={name.text} onPlay={() => onPlay()} />
      </div>
      <Reveal show={open && parts.length > 0}>
        <div className="pod-parts pod-chart-parts">
          {parts.map((part) => {
            const text = auto && needsTranslation(part) ? chapterText(translate.text("part", chapterSource(part))) : null;
            const time = elapsed(part.start / 1000);
            return (
              <PartButton key={part.id} time={time} label={copy.playFrom(time)} japanese={text == null} onClick={() => onPlay(part.start / 1000)}>
                {part.guest != null ? `${copy.guest(part.guest)} · ` : ""}{chapterTitle(pcopy, part, text ?? undefined)}
              </PartButton>
            );
          })}
          <LaterToggle language={language} episode={episode} />
        </div>
      </Reveal>
    </li>
  );
}

/** 「13:44 音楽に惹かれた原点」：点了从那里听。 */
export function PartButton({ time, label, japanese, onClick, children }: { time: string; label: string; japanese: boolean; onClick: () => void; children: ReactNode }) {
  return (
    <button
      type="button"
      className="pod-part"
      aria-label={label}
      onClick={() => {
        haptic();
        onClick();
      }}
    >
      <span className="tnum">{time}</span>
      <span key={japanese ? "ja" : "to"} className={japanese ? "" : "swap"} lang={japanese ? "ja" : undefined}>{children}</span>
    </button>
  );
}
