import { useMemo } from "react";
import { chapterText } from "../chapters/useChapters";
import { useTranslate, useWantTexts, type Translate } from "../translate/useTranslate";
import type { LanguageCode } from "../types";
import type { Topic } from "./topics";

const topicSource = (topic: Topic): string => `${topic.title}｜${topic.description || "-"}`;
const saidSource = (said: string): string => `${said}｜-`;

export interface TopicText {
  title: string;
  description: string;
  /** 还是日文（没开自动翻译、译文还没到）。 */
  japanese: boolean;
}

export interface TopicTexts {
  translate: Translate;
  topic: (topic: Topic) => TopicText;
  /** 那一段在说什么。 */
  said: (said: string) => { text: string; japanese: boolean };
}

/** 话题的标题、介绍（[topics]）和每一段在说什么（[talksOf] 那个话题的）的译文；没开自动翻译时就是日文。 */
export function useTopicTexts(language: LanguageCode, topics: readonly Topic[], talksOf: Topic | null = null): TopicTexts {
  const translate = useTranslate(language);
  const auto = translate.auto("discover");
  const ids = topics.map((topic) => topic.id).join("|");
  // eslint-disable-next-line react-hooks/exhaustive-deps
  const sources = useMemo(() => topics.map(topicSource), [ids]);
  const said = useMemo(() => [...new Set((talksOf?.talks ?? []).flatMap((talk) => (talk.said == null ? [] : [saidSource(talk.said)])))], [talksOf]);
  useWantTexts(translate, auto, "part", "", sources);
  useWantTexts(translate, auto, "part", talksOf?.title ?? "", said);
  return useMemo(() => ({
    translate,
    topic: (topic) => {
      const text = auto ? chapterText(translate.text("part", topicSource(topic))) : null;
      return text == null
        ? { title: topic.title, description: topic.description, japanese: true }
        : { title: text.title, description: text.summary === "" ? topic.description : text.summary, japanese: false };
    },
    said: (value) => {
      const text = auto ? chapterText(translate.text("part", saidSource(value))) : null;
      return text == null ? { text: value, japanese: true } : { text: text.title, japanese: false };
    },
  }), [auto, translate]);
}
