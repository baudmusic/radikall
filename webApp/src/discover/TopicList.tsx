import type { CSSProperties } from "react";
import { PauseIcon } from "../nowPlaying/icons";
import { RoundButton } from "../search/SearchView";
import { SmallPlayIcon } from "../sections/icons";
import type { LanguageCode } from "../types";
import type { DiscoverCopy } from "./copy";
import { DayAxis, DayStrip, useStripWidth } from "./DayStrip";
import { talkMillis, type Topic, type TopicDay } from "./topics";
import { useTopicTexts } from "./useTopicText";

/** 正在连着听哪个话题的哪一档。 */
export interface ChainNow {
  topicId: string;
  talkId: string;
  playing: boolean;
}

export const topicMillis = (topic: Topic): number => topic.talks.reduce((sum, talk) => sum + talkMillis(talk), 0);

/**
 * 今日话题的列表（canvas「发现页」）：每个话题一行标题、一行多少档在聊，下面是一天的谱；桌面上谱放在右边，十个话题对着同一条时间轴。
 * 点标题打开话题，点 ▶ 从第一档开始连着听。
 */
export function TopicList({ language, copy, day, topics, wide, now, canPlay, onOpen, onPlay }: {
  language: LanguageCode;
  copy: DiscoverCopy;
  day: TopicDay;
  topics: readonly Topic[];
  wide: boolean;
  now: ChainNow | null;
  /** 还有能回听的才有 ▶。 */
  canPlay: (topic: Topic) => boolean;
  onOpen: (topic: Topic) => void;
  onPlay: (topic: Topic) => void;
}) {
  const texts = useTopicTexts(language, topics);
  const [axis, width] = useStripWidth(() => (wide ? 480 : Math.min(window.innerWidth, 979) - 32));
  return (
    <div className={`topic-list ${wide ? "wide" : ""}`.trim()}>
      <div ref={axis} className="topic-axis"><DayAxis copy={copy} /></div>
      {topics.map((topic, index) => {
        const text = texts.topic(topic);
        const current = now?.topicId === topic.id ? now : null;
        const facts = [
          topic.talks.length > 0 ? `${copy.talking(topic.talks.length)} · ${copy.length(topicMillis(topic))}` : null,
          topic.news.length > 0 ? copy.inNews(topic.news.length) : null,
        ].filter(Boolean).join(" · ");
        return (
          <div key={topic.id} className="topic-item stagger" style={{ "--i": Math.min(index, 8) } as CSSProperties}>
            <button type="button" className="topic-open" data-press="row" onClick={() => onOpen(topic)}>
              <span key={text.japanese ? "ja" : "to"} className={`topic-title ${text.japanese ? "" : "swap"}`.trim()} lang={text.japanese ? "ja" : undefined}>{text.title}</span>
              <span className="topic-facts tnum">{facts}</span>
            </button>
            {canPlay(topic) ? (
              <RoundButton className={`topic-play ${current != null ? "red" : ""}`.trim()} label={current?.playing ? copy.pause : copy.playAllOf(text.title)} onClick={() => onPlay(topic)}>
                {current?.playing ? <PauseIcon size={16} /> : <SmallPlayIcon />}
              </RoundButton>
            ) : null}
            <DayStrip topic={topic} dayKey={day.dayKey} width={width} active={current?.talkId ?? null} />
          </div>
        );
      })}
    </div>
  );
}
