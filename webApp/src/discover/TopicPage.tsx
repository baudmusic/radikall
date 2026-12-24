import { useMemo, useState } from "react";
import { isReplayableAt, tokyoCompactTimestamp } from "../broadcastDay";
import { laterKey, useLibrary, type LaterItem } from "../library";
import { useMoments } from "../moments";
import { ChevronIcon, PauseIcon, PlayIcon } from "../nowPlaying/icons";
import { clockOf, dayLabel } from "../nowPlaying/time";
import { showTitle } from "../people/people";
import { Reveal } from "../Reveal";
import { LaterIcon, ShareIcon, SmallPlayIcon } from "../sections/icons";
import { useLongPress } from "../sections/StationMenu";
import { haptic } from "../touchMotion";
import { TranslateButton } from "../translate/TranslateButton";
import { useSmoothHeight } from "../translate/useSmoothHeight";
import type { LanguageCode } from "../types";
import { talkProgram } from "./chain";
import type { DiscoverCopy } from "./copy";
import { DayAxis, DayStrip, useStripWidth } from "./DayStrip";
import { topicMillis, type ChainNow } from "./TopicList";
import { talkMillis, type Topic, type TopicTalk } from "./topics";
import { useTopicTexts } from "./useTopicText";

const stampOf = (millis: number) => tokyoCompactTimestamp(new Date(millis));

/**
 * 一个话题（canvas「一个话题」）：一条跨电台的时间轴，和播放页的「节目时间轴」同一种行，只是每一行换一个台。
 * 点「连着听」在这里就开始放，正在听的那一行和谱上的那一块变红；只是新闻里念到的收在最下面，不算在连着听里。
 */
export function TopicPage({ language, copy, topic, dayKey, areaName, stationName, playable, chain, nowMillis, onToggle, onPlayFrom, onPlayPart }: {
  language: LanguageCode;
  copy: DiscoverCopy;
  topic: Topic;
  dayKey: string;
  areaName: string;
  stationName: (stationId: string) => string;
  /** 能连着听的那几档。 */
  playable: readonly TopicTalk[];
  /** 正在连着听这个话题；没有时为 null。 */
  chain: ChainNow | null;
  nowMillis: number;
  /** 大按钮：开始、暂停、接着放。 */
  onToggle: () => void;
  /** 从这一档开始连着听。 */
  onPlayFrom: (talk: TopicTalk) => void;
  /** 只听新闻里的这一段。 */
  onPlayPart: (talk: TopicTalk) => void;
}) {
  const moments = useMoments();
  const topics = useMemo(() => [topic], [topic]);
  const texts = useTopicTexts(language, topics, topic);
  const text = texts.topic(topic);
  const headRef = useSmoothHeight<HTMLDivElement>(text.japanese ? "ja" : "to");
  const [strip, width] = useStripWidth(() => Math.min(window.innerWidth, 520) - 32);
  // 几乎只有新闻的话题：没有别的可看，新闻直接展开。
  const [newsOpen, setNewsOpen] = useState(topic.talks.length === 0);
  const nextDay = topic.talks.findIndex((talk) => stampOf(talk.parts[0].start).slice(0, 8) > dayKey);
  const total = playable.reduce((sum, talk) => sum + talkMillis(talk), 0);

  const share = () => {
    // 分享的是正在听的那一档；还没开始听时是第一档。
    const talk = topic.talks.find((it) => it.id === chain?.talkId) ?? playable[0];
    if (moments == null || talk == null) return;
    const at = talk.parts[0].start;
    moments.share({ program: talkProgram(talk), at, about: { kind: "part", title: text.title, who: talk.performer || showTitle(talk.title), imageUrl: null, start: at } });
  };

  return (
    <div className="topic-page">
      <p className="topic-kicker tnum">{[copy.topicsTitle, areaName, dayLabel(dayKey, language)].join(" · ")}</p>
      <div ref={headRef} className="topic-head">
        <div className="topic-head-row">
          <h2 key={text.japanese ? "ja" : "to"} className={text.japanese ? undefined : "swap"} lang={text.japanese ? "ja" : undefined}>{text.title}</h2>
          <TranslateButton translate={texts.translate} kind="discover" />
        </div>
        {text.description !== "" ? <p key={text.japanese ? "d-ja" : "d-to"} className={text.japanese ? undefined : "swap"} lang={text.japanese ? "ja" : undefined}>{text.description}</p> : null}
      </div>
      {playable.length > 0 ? (
        <div className="topic-actions">
          <button type="button" className="topic-go" data-press="pill" aria-pressed={chain?.playing === true} onClick={() => { haptic(); onToggle(); }}>
            <span className="topic-go-disc">
              <span className="glyph-swap" key={chain?.playing ? "pause" : "play"}>{chain?.playing ? <PauseIcon size={20} /> : <PlayIcon size={22} />}</span>
            </span>
            <span>
              <strong>{copy.playAll}</strong>
              <span className="tnum">{copy.programsAndLength(playable.length, total)}</span>
            </span>
          </button>
          {moments != null ? (
            <button type="button" className="pill" data-press="pill" onClick={share}>
              <ShareIcon size={16} />
              {moments.copy.share}
            </button>
          ) : null}
        </div>
      ) : null}
      <div ref={strip} className="topic-strip">
        <DayStrip topic={topic} dayKey={dayKey} width={width} active={chain?.talkId ?? null} />
        <DayAxis copy={copy} />
      </div>
      {topic.talks.length === 0 ? <p className="topic-only-news">{copy.onlyNews}</p> : null}
      <div className="topic-rows">
        {topic.talks.map((talk, index) => (
          <div key={talk.id}>
            {index === nextDay ? <div className="log-row topic-midnight"><span /><div className="log-rail" /><span className="tnum">{copy.afterMidnight(dayLabel(stampOf(talk.parts[0].start).slice(0, 8), language))}</span></div> : null}
            <TalkRow
              copy={copy}
              talk={talk}
              said={talk.said == null ? null : texts.said(talk.said)}
              stationName={stationName(talk.stationId)}
              active={chain?.talkId === talk.id}
              playable={isReplayableAt(talk, nowMillis) && playable.includes(talk)}
              onPlay={() => onPlayFrom(talk)}
            />
          </div>
        ))}
      </div>
      {topic.news.length > 0 ? (
        <section className="topic-news">
          <button type="button" className="topic-news-head" aria-expanded={newsOpen} onClick={() => setNewsOpen((value) => !value)}>
            <span>{copy.newsFold(topic.news.length)}</span>
            <span className="topic-news-note">{copy.newsNote}</span>
            <span className="topic-news-chev"><ChevronIcon direction="down" size={16} /></span>
          </button>
          <Reveal show={newsOpen}>
            <div className="topic-news-rows">
              {topic.news.map((talk) => (
                <button key={talk.id} type="button" data-press="row" disabled={!isReplayableAt(talk, nowMillis)} onClick={() => onPlayPart(talk)}>
                  <span className="tnum">{clockOf(stampOf(talk.parts[0].start))}</span>
                  <span className="clip1" lang="ja">{showTitle(talk.title)}</span>
                  <span className="topic-news-note tnum">{stationName(talk.stationId)} · {copy.length(talkMillis(talk))}</span>
                </button>
              ))}
            </div>
          </Reveal>
        </section>
      ) : null}
    </div>
  );
}

/** 一行：几点、哪档节目、哪个台、谁在说、多久，和那一段在说什么。点节目看它的主页，▶ 从这里连着听；长按能加到稍后听、分享。 */
function TalkRow({ copy, talk, said, stationName, active, playable, onPlay }: {
  copy: DiscoverCopy;
  talk: TopicTalk;
  said: { text: string; japanese: boolean } | null;
  stationName: string;
  active: boolean;
  playable: boolean;
  onPlay: () => void;
}) {
  const moments = useMoments();
  const { later } = useLibrary();
  const title = showTitle(talk.title);
  const { start, end } = talk.parts[0];
  const time = clockOf(stampOf(start));
  const program = talkProgram(talk);
  const press = useLongPress((element) => {
    if (moments == null || !playable) return;
    const item: LaterItem = {
      stationId: talk.stationId, title: talk.title, performer: talk.performer, imageUrl: talk.imageUrl, startAt: talk.startAt, endAt: talk.endAt,
      part: { title: said?.text ?? title, from: stampOf(start), to: stampOf(end) },
    };
    const added = later.some((it) => laterKey(it) === laterKey(item));
    moments.openMenu(element, title, [
      { icon: <SmallPlayIcon size={15} />, label: moments.copy.playFromHere, note: time, run: onPlay },
      { icon: <LaterIcon on={added} />, label: added ? moments.copy.laterRemove : moments.copy.laterPart, note: copy.length(end - start), run: () => moments.toggleLater(item) },
      {
        icon: <ShareIcon size={18} />,
        label: moments.copy.sharePart,
        run: () => moments.share({ program, at: start, about: { kind: "part", title: said?.text ?? title, who: talk.performer || title, imageUrl: null, start } }),
      },
    ]);
  });
  return (
    <div className={`log-row log-part topic-row ${active ? "active" : ""}`.trim()} aria-current={active ? "true" : undefined} {...press}>
      <div className="log-time tnum">{time}</div>
      <div className="log-rail"><span className="log-dot" /></div>
      <div className="log-body">
        <div className="log-part-copy">
          <button type="button" className="log-part-open" onClick={() => moments?.openProgram(program)}>
            <span className="log-part-title" lang="ja">{title}</span>
            <span className="topic-row-meta clip1 tnum">{[stationName, copy.length(talkMillis(talk)), talk.performer].filter(Boolean).join(" · ")}</span>
            {said != null ? <span key={said.japanese ? "ja" : "to"} className={`log-part-summary ${said.japanese ? "" : "swap"}`.trim()} lang={said.japanese ? "ja" : undefined}>{said.text}</span> : null}
          </button>
        </div>
        <button type="button" className="log-play" aria-label={copy.playFrom(title)} disabled={!playable} onClick={onPlay}>
          <PlayIcon size={11} />
        </button>
      </div>
    </div>
  );
}
