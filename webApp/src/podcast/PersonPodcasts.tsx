import { useEffect, useState } from "react";
import type { PersonShow } from "../people/people";
import { SectionHead } from "../sections/MainTabs";
import { ChevronRightIcon } from "../sections/icons";
import { slideDone } from "../slide";
import { TranslateButton } from "../translate/TranslateButton";
import { useTranslate, useWantTexts } from "../translate/useTranslate";
import type { LanguageCode } from "../types";
import { podcastCopy } from "./copy";
import { titleSource } from "./format";
import { fetchPersonPodcasts, type PersonPodcasts as Found } from "./people";
import { ChannelRow, EpisodeResultRow, type PodcastActions } from "./Rows";

const SHOWN = 5;

/** 人物主页最下面：他主持的播客（方图，和上面的广播节目分得开），再是做客的那几集，新的在前面。 */
export function PersonPodcasts({ language, name, shows, now, actions }: { language: LanguageCode; name: string; shows: readonly PersonShow[]; now: number; actions: PodcastActions }) {
  const copy = podcastCopy(language);
  const translate = useTranslate(language);
  const [found, setFound] = useState<Found | null>(null);
  const [all, setAll] = useState({ hosted: false, guested: false });
  useEffect(() => {
    let cancelled = false;
    fetchPersonPodcasts(name, shows).catch(() => null).then(async (value) => {
      await slideDone();
      if (!cancelled) setFound(value);
    });
    return () => {
      cancelled = true;
    };
    // 节目只在第一次用来找挂着的播客，换了显示哪个台不用重找。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [name]);
  const hosted = found?.hosted.slice(0, all.hosted ? undefined : SHOWN) ?? [];
  const guested = found?.guested.slice(0, all.guested ? undefined : SHOWN) ?? [];
  useWantTexts(translate, translate.auto("discover"), "text", copy.podcast, guested.map(titleSource).filter((source): source is string => source != null));
  if (found == null) return null;
  const more = (part: "hosted" | "guested", count: number) => (count > SHOWN && !all[part] ? (
    <button type="button" className="see-all" data-press="row" onClick={() => setAll((value) => ({ ...value, [part]: true }))}>
      {copy.all(count)}
      <ChevronRightIcon size={14} />
    </button>
  ) : null);
  return (
    <>
      {hosted.length > 0 ? (
        <section className="detail-section appear">
          <SectionHead title={copy.podcast}><span className="section-sub tnum">{copy.shows(found.hosted.length)}</span></SectionHead>
          <ul className="chart-list">{hosted.map((channel, index) => <ChannelRow key={channel.id} language={language} channel={channel} index={index} now={now} actions={actions} />)}</ul>
          {more("hosted", found.hosted.length)}
        </section>
      ) : null}
      {guested.length > 0 ? (
        <section className="detail-section appear">
          <SectionHead title={copy.guestSpots}>
            <span className="section-sub tnum">{copy.episodes(found.guested.length)}</span>
            {guested.some((episode) => titleSource(episode) != null) ? <TranslateButton translate={translate} kind="discover" /> : null}
          </SectionHead>
          <ul className="chart-list">
            {guested.map((episode, index) => (
              <EpisodeResultRow key={episode.id} language={language} translate={translate} episode={episode} index={index} now={now} open={false} onToggle={null} onPlay={(at) => actions.onPlayEpisode(episode, null, at)} />
            ))}
          </ul>
          {more("guested", found.guested.length)}
        </section>
      ) : null}
    </>
  );
}
