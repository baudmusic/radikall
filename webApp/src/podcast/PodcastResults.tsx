import { useState } from "react";
import { SectionHead } from "../sections/MainTabs";
import { TranslateButton } from "../translate/TranslateButton";
import { useTranslate, useWantTexts } from "../translate/useTranslate";
import type { LanguageCode } from "../types";
import type { PodcastHits } from "./api";
import { podcastCopy } from "./copy";
import { titleSource } from "./format";
import { ChannelRow, EpisodeResultRow, type PodcastActions } from "./Rows";

/** 频道、单集各先露这么多。 */
const SHOWN = 3;

/** 搜索结果里的播客：先是对上的播客，再是标题、介绍里提到的单集。点一集直接放。 */
export function PodcastResults({ language, hits, now, actions }: { language: LanguageCode; hits: PodcastHits; now: number; actions: PodcastActions }) {
  const copy = podcastCopy(language);
  const translate = useTranslate(language);
  const [all, setAll] = useState(false);
  const limit = all ? undefined : SHOWN;
  const channels = hits.channels.slice(0, limit);
  const episodes = hits.episodes.slice(0, limit);
  const count = hits.channels.length + hits.episodes.length;
  useWantTexts(translate, translate.auto("discover"), "text", copy.podcast, episodes.map(titleSource).filter((source): source is string => source != null));
  return (
    <section className="search-section pod-results appear">
      <SectionHead title={copy.podcast}>
        {count > channels.length + episodes.length ? <button type="button" className="text-button" onClick={() => setAll(true)}>{copy.all(count)}</button> : null}
        {episodes.some((episode) => titleSource(episode) != null) ? <TranslateButton translate={translate} kind="discover" /> : null}
      </SectionHead>
      <ul className="chart-list">
        {channels.map((channel, index) => <ChannelRow key={channel.id} language={language} channel={channel} index={index} now={now} actions={actions} />)}
        {episodes.map((episode, index) => (
          <EpisodeResultRow
            key={episode.id}
            language={language}
            translate={translate}
            episode={episode}
            index={channels.length + index}
            now={now}
            open={false}
            onToggle={null}
            onPlay={(at) => actions.onPlayEpisode(episode, null, at)}
          />
        ))}
      </ul>
    </section>
  );
}
