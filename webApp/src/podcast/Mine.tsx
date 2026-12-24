import { useState } from "react";
import { LaterRow } from "../later/LaterList";
import type { LibraryCopy } from "../libraryCopy";
import { PauseIcon } from "../nowPlaying/icons";
import type { SavedCopy } from "../savedCopy";
import { RoundButton } from "../search/SearchView";
import { ChevronRightIcon, SmallPlayIcon, XIcon } from "../sections/icons";
import { SectionHead } from "../sections/MainTabs";
import { RemovableList } from "../sections/RemovableList";
import { TranslateButton } from "../translate/TranslateButton";
import { useTranslate, useWantTexts } from "../translate/useTranslate";
import type { LaterItem } from "../library";
import type { LanguageCode } from "../types";
import type { Episode } from "./api";
import { podcastCopy } from "./copy";
import { episodeName, relativeDay, titleSource, wholeMinutes } from "./format";
import { useHeadlines } from "./hooks";
import type { LaterEntry } from "./later";
import { heardFraction, newEpisodes, usePodcastMemory, type HeardEpisode, type SavedPodcast } from "./memory";
import { useChannelMenu } from "./menus";
import { Cover, LengthLine } from "./Parts";
import { podcastPlayer, usePodcast } from "./player";
import { AskingPlay, EpisodePlay } from "./Rows";

/** 「我的」里播客的那几块要做的事（canvas「① 我的：和广播放在一起」）。 */
export interface PodcastMineActions {
  /** 接着听：只记着编号，要先问一次音频在哪。 */
  onResume: (item: HeardEpisode) => Promise<void>;
  onForget: (item: HeardEpisode) => void;
  onPlay: (episode: Episode) => void;
  /** 更新里的一集不想听：划掉，等下一集。 */
  onDismiss: (podcast: SavedPodcast, episode: Episode) => void;
  onOpenChannel: (channel: { id: string; title: string; stationName: string; imageUrl: string | null }) => void;
  onRemoveSaved: (podcast: SavedPodcast) => void;
}

/** 听到一半的一集：方图，线的长短是这一集的长短，红的是听过的。 */
export function HeardRow({ language, item, editing, actions }: { language: LanguageCode; item: HeardEpisode; editing: boolean; actions: PodcastMineActions }) {
  const copy = podcastCopy(language);
  const current = usePodcast((playback) => playback.episode?.id === item.id);
  const fraction = heardFraction(item);
  const resume = () => (current ? Promise.resolve(podcastPlayer.toggle()) : actions.onResume(item));
  return (
    <div className="history-row appear">
      <button type="button" className="history-main" disabled={editing} onClick={() => { podcastPlayer.prime(); void resume(); }}>
        <Cover url={item.imageUrl} size={52} />
        <span className="history-x">
          <span className="history-t clip1">{item.title}</span>
          <span className="history-m pod-chart-m tnum">
            <span className="clip1">{item.channelTitle}</span>
            <span>{` · ${copy.left(wholeMinutes(item.duration - item.at))}`}</span>
          </span>
          <LengthLine duration={item.duration} heard={fraction} />
        </span>
      </button>
      {editing ? (
        <RoundButton className="quiet" label={`${copy.forget} ${item.title}`} onClick={() => actions.onForget(item)}><XIcon size={13} /></RoundButton>
      ) : (
        <AskingPlay current={current} label={copy.play(item.title)} pauseLabel={copy.pause} ask={() => actions.onResume(item)} />
      )}
    </div>
  );
}

/** 收藏的播客里新的那几集。没有新的时整块不出现。 */
export function PodcastUpdates({ language, now, limit, editing, actions }: { language: LanguageCode; now: number; limit: number; editing: boolean; actions: PodcastMineActions }) {
  const copy = podcastCopy(language);
  const translate = useTranslate(language);
  const memory = usePodcastMemory();
  const [all, setAll] = useState(false);
  const list = newEpisodes(memory);
  const shown = all ? list : list.slice(0, limit);
  const episodes = shown.map(({ episode }) => episode);
  const headlineRef = useHeadlines(episodes);
  useWantTexts(translate, translate.auto("episode"), "text", copy.podcast, episodes.map(titleSource).filter((source): source is string => source != null));
  if (list.length === 0) return null;
  return (
    <section className="mine-section appear">
      <SectionHead title={copy.updates}>
        <span className="section-sub tnum">{copy.unheard(list.length)}</span>
        {episodes.some((episode) => titleSource(episode) != null) ? <TranslateButton translate={translate} kind="episode" /> : null}
      </SectionHead>
      <RemovableList
        items={shown}
        idOf={({ episode }) => episode.id}
        empty={null}
        onRemove={({ podcast, episode }) => actions.onDismiss(podcast, episode)}
        render={({ podcast, episode }, leave) => {
          const name = episodeName(copy, language, episode, translate);
          return (
            <div ref={headlineRef(episode)} data-episode={episode.id} className="later-row">
              <button type="button" className="row-open later-main" disabled={editing} onClick={() => actions.onOpenChannel(podcast)}>
                <Cover url={episode.thumbUrl} size={56} />
                <span className="later-x">
                  <span key={name.japanese ? "ja" : "to"} className={`later-t clip1 ${name.japanese ? "" : "swap"}`.trim()} lang={name.japanese ? "ja" : undefined}>{name.text}</span>
                  <span className="later-m pod-chart-m tnum">
                    <span className="clip1">{podcast.title}</span>
                    <span>{` · ${relativeDay(copy, episode.day, now)} · ${copy.minutes(wholeMinutes(episode.durationSec))}`}</span>
                  </span>
                  <LengthLine duration={episode.durationSec} heard={0} />
                </span>
              </button>
              {editing ? (
                <RoundButton className="quiet" label={`${copy.dismissNew} ${name.text}`} onClick={leave}><XIcon size={13} /></RoundButton>
              ) : <EpisodePlay language={language} episode={episode} name={name.text} onPlay={() => actions.onPlay(episode)} />}
            </div>
          );
        }}
      />
      {list.length > limit ? (
        <button type="button" className="see-all" data-press="row" onClick={() => setAll((value) => !value)}>
          {all ? copy.fewer : copy.all(list.length)}
          {all ? null : <ChevronRightIcon size={14} />}
        </button>
      ) : null}
    </section>
  );
}

/** 收藏的播客：一排方图，有新的一集时名字前面一个红点。 */
export function SavedPodcasts({ language, limit, editing, actions }: { language: LanguageCode; limit: number; editing: boolean; actions: PodcastMineActions }) {
  const copy = podcastCopy(language);
  const memory = usePodcastMemory();
  const [all, setAll] = useState(false);
  const fresh = new Set(newEpisodes(memory).map(({ podcast }) => podcast.id));
  const { saved } = memory;
  if (saved.length === 0) return null;
  return (
    <section className="mine-section">
      <SectionHead title={copy.savedTitle}>
        {saved.length > limit ? (
          <button type="button" className="text-button section-all tnum" aria-expanded={all} onClick={() => setAll((value) => !value)}>
            {all ? copy.fewer : copy.all(saved.length)}
            {all ? null : <ChevronRightIcon size={14} />}
          </button>
        ) : null}
      </SectionHead>
      <div className="pod-tiles">
        {(all || editing ? saved : saved.slice(0, limit)).map((podcast) => (
          <SavedTile key={podcast.id} language={language} podcast={podcast} fresh={fresh.has(podcast.id)} editing={editing} actions={actions} />
        ))}
      </div>
    </section>
  );
}

function SavedTile({ language, podcast, fresh, editing, actions }: { language: LanguageCode; podcast: SavedPodcast; fresh: boolean; editing: boolean; actions: PodcastMineActions }) {
  const copy = podcastCopy(language);
  const press = useChannelMenu(language, podcast);
  return (
    <button
      type="button"
      className="pod-tile appear"
      data-press="card"
      aria-label={editing ? `${copy.unsave} ${podcast.title}` : fresh ? `${podcast.title}（${copy.hasNew}）` : podcast.title}
      onClick={() => (editing ? actions.onRemoveSaved(podcast) : actions.onOpenChannel(podcast))}
      {...(editing ? {} : press)}
    >
      <span className="pod-tile-box">
        {podcast.imageUrl != null ? <img src={podcast.imageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" /> : null}
        {editing ? <span className="tile-x" aria-hidden="true"><XIcon size={11} /></span> : null}
      </span>
      <span className="pod-tile-t clamp2" lang="ja">{fresh ? <i aria-hidden="true" /> : null}{podcast.title}</span>
    </button>
  );
}

/** 稍后听里的一项：回听是长方形的图和到期的方块，播客是方图，写「不会过期」。 */
export function LaterEntryRow({ language, copy, lcopy, entry, stationName, now, editing, onPlay, onOpen, onRemove }: {
  language: LanguageCode;
  copy: SavedCopy;
  lcopy: LibraryCopy;
  entry: LaterEntry;
  stationName: (stationId: string) => string;
  now: number;
  editing: boolean;
  onPlay: () => void;
  onOpen: () => void;
  onRemove: () => void;
}) {
  if (entry.kind === "radio") {
    const item: LaterItem = entry.item;
    return <LaterRow language={language} copy={copy} lcopy={lcopy} item={item} stationName={stationName(item.stationId)} now={now} editing={editing} onPlay={onPlay} onOpen={onOpen} onRemove={onRemove} />;
  }
  return <LaterEpisode language={language} removeLabel={copy.laterRemove} episode={entry.episode} editing={editing} onPlay={onPlay} onOpen={onOpen} onRemove={onRemove} />;
}

function LaterEpisode({ language, removeLabel, episode, editing, onPlay, onOpen, onRemove }: { language: LanguageCode; removeLabel: string; episode: Episode; editing: boolean; onPlay: () => void; onOpen: () => void; onRemove: () => void }) {
  const copy = podcastCopy(language);
  const translate = useTranslate(language);
  const { heard } = usePodcastMemory();
  const headlineRef = useHeadlines([episode]);
  const source = titleSource(episode);
  useWantTexts(translate, translate.auto("episode"), "text", episode.channelTitle, source == null ? [] : [source]);
  const name = episodeName(copy, language, episode, translate);
  const fraction = heardFraction(heard[episode.id]);
  const length = fraction > 0 && fraction < 1 ? copy.left(wholeMinutes(episode.durationSec * (1 - fraction))) : copy.minutes(wholeMinutes(episode.durationSec));
  return (
    <div ref={headlineRef(episode)} data-episode={episode.id} className="later-row">
      <button type="button" className="row-open later-main" disabled={editing} onClick={onOpen}>
        <Cover url={episode.thumbUrl} size={56} />
        <span className="later-x">
          <span key={name.japanese ? "ja" : "to"} className={`later-t clip1 ${name.japanese ? "" : "swap"}`.trim()} lang={name.japanese ? "ja" : undefined}>{name.text}</span>
          <span className="later-m clip1" lang="ja">{episode.channelTitle}</span>
          <span className="later-m clip1 tnum">{`${length} · ${copy.neverExpires}`}</span>
        </span>
      </button>
      {editing ? (
        <RoundButton className="quiet" label={removeLabel} onClick={onRemove}><XIcon size={13} /></RoundButton>
      ) : (
        <LaterPlay language={language} episode={episode} name={name.text} onPlay={onPlay} />
      )}
    </div>
  );
}

const LaterPlay = ({ language, episode, name, onPlay }: { language: LanguageCode; episode: Episode; name: string; onPlay: () => void }) => {
  const copy = podcastCopy(language);
  const current = usePodcast((playback) => playback.episode?.id === episode.id);
  const busy = usePodcast((playback) => playback.playing || playback.loading) && current;
  return (
    <RoundButton label={busy ? copy.pause : copy.play(name)} onClick={() => (busy ? podcastPlayer.toggle() : onPlay())}>
      {busy ? <PauseIcon size={16} /> : <SmallPlayIcon />}
    </RoundButton>
  );
};
