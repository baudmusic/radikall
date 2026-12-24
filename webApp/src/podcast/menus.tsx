import { createContext, useContext } from "react";
import { libraryCopy } from "../libraryCopy";
import { useMoments } from "../moments";
import { savedCopy } from "../savedCopy";
import { BellIcon, ChevronRightIcon, LaterIcon, ShareIcon, SmallPlayIcon, StarIcon } from "../sections/icons";
import { useLongPress } from "../sections/StationMenu";
import type { LanguageCode } from "../types";
import type { Episode } from "./api";
import { podcastCopy } from "./copy";
import { podcastMemory, usePodcastMemory } from "./memory";
import { podcastPlayer } from "./player";

export interface ChannelRef {
  id: string;
  title: string;
  stationName: string;
  imageUrl: string | null;
}

/** 收藏、稍后听、分享播客：做完底部有一条能撤销、能「去看」的提示，由 App 提供。 */
export interface PodcastKeep {
  toggleSaved: (channel: ChannelRef) => void;
  setAlerts: (channel: ChannelRef, on: boolean) => void;
  toggleLater: (episode: Episode) => void;
  shareChannel: (id: string) => void;
  shareEpisode: (id: string) => void;
  openChannel: (channel: ChannelRef) => void;
  playLatest: (channel: ChannelRef) => Promise<void>;
  play: (episode: Episode, at: number) => void;
}

export const PodcastKeepContext = createContext<PodcastKeep | null>(null);
export const usePodcastKeep = (): PodcastKeep | null => useContext(PodcastKeepContext);

/** 长按（电脑上右键）一个播客：最新一集、收藏、提醒、分享。 */
export function useChannelMenu(language: LanguageCode, channel: ChannelRef) {
  const moments = useMoments();
  const keep = usePodcastKeep();
  const copy = podcastCopy(language);
  const lcopy = libraryCopy(language);
  return useLongPress((element) => {
    if (moments == null || keep == null) return;
    const saved = podcastMemory.savedOf(channel.id);
    moments.openMenu(element, channel.title, [
      { icon: <SmallPlayIcon size={15} />, label: copy.latestEpisode, run: () => { podcastPlayer.prime(); void keep.playLatest(channel); } },
      { icon: <StarIcon on={saved != null} size={16} />, label: saved != null ? lcopy.removeFromFavorites : lcopy.favoriteAction, run: () => keep.toggleSaved(channel) },
      { icon: <BellIcon on={saved?.alerts === true} size={16} />, label: copy.alerts, note: saved?.alerts ? copy.on : undefined, run: () => keep.setAlerts(channel, saved?.alerts !== true) },
      { icon: <ShareIcon size={16} />, label: copy.share, run: () => keep.shareChannel(channel.id) },
    ]);
  });
}

/** 长按一集：从头听、稍后听、分享；[home] 时再加去播客主页。 */
export function useEpisodeMenu(language: LanguageCode, episode: Episode, name: string, home: boolean) {
  const moments = useMoments();
  const keep = usePodcastKeep();
  const copy = podcastCopy(language);
  const scopy = savedCopy(language);
  return useLongPress((element) => {
    if (moments == null || keep == null) return;
    const added = podcastMemory.state.later.some((item) => item.id === episode.id);
    moments.openMenu(element, name, [
      { icon: <SmallPlayIcon size={15} />, label: scopy.playFromStart, run: () => keep.play(episode, 0) },
      { icon: <LaterIcon on={added} />, label: added ? scopy.laterRemove : copy.laterEpisode, run: () => keep.toggleLater(episode) },
      { icon: <ShareIcon size={16} />, label: copy.share, run: () => keep.shareEpisode(episode.id) },
      ...(home ? [{ icon: <ChevronRightIcon size={16} />, label: copy.podcastHome, run: () => keep.openChannel({ id: episode.channelId, title: episode.channelTitle, stationName: episode.stationName, imageUrl: episode.imageUrl }) }] : []),
    ]);
  });
}

/** 展开的一集下面的「稍后听」。 */
export function LaterToggle({ language, episode }: { language: LanguageCode; episode: Episode }) {
  const keep = usePodcastKeep();
  const scopy = savedCopy(language);
  const { later } = usePodcastMemory();
  const on = later.some((item) => item.id === episode.id);
  if (keep == null) return null;
  return (
    <button type="button" className={`text-link episode-later pod-later ${on ? "on" : ""}`.trim()} aria-pressed={on} onClick={() => keep.toggleLater(episode)}>
      <LaterIcon on={on} size={15} />
      {on ? scopy.laterAdded : scopy.laterAdd}
    </button>
  );
}
