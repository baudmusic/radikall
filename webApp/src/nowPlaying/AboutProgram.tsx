import { useRef } from "react";
import { useMoments, type ReaderText } from "../moments";
import { ChevronRightIcon } from "../sections/icons";
import { Reveal } from "../Reveal";
import { SlideSwap } from "../SlideSwap";
import { translateCopy } from "../translate/copy";
import { Excerpt } from "../translate/Excerpt";
import { TranslateButton } from "../translate/TranslateButton";
import { useTranslate } from "../translate/useTranslate";
import type { LanguageCode } from "../types";
import type { PlayerCopy } from "./copy";

/** 关于本节目：折叠成三行，开着「译」时是译文。全文另开一页读，不把下面的时间轴往下推；网站、收藏、每一期在节目主页里。 */
export function AboutProgram({
  copy,
  language,
  title,
  text: latest,
  onOpenHome,
  pending = false,
}: {
  copy: PlayerCopy;
  language: LanguageCode;
  title: string;
  /** 读全文的内容；没有简介时 lines 是空的。 */
  text: ReaderText;
  onOpenHome: (() => void) | null;
  /** 简介还在取（从搜索、「我的」进来的回听，要等节目表）：先空着，不说「暂无节目介绍」。 */
  pending?: boolean;
}) {
  const translate = useTranslate(language);
  const moments = useMoments();
  const tcopy = translateCopy(language);
  // 换了一档、完整的简介还在取：先留着手上的，取到了一次换掉，不先换成一小段、再换成全文。
  const held = useRef<ReaderText | null>(null);
  if (!pending) held.current = latest;
  const text = held.current ?? { ...latest, lines: [] };
  const source = text.lines.join("\n");
  return (
    <section className="about">
      <div className="about-head">
        <h2 className="section-title">{copy.aboutTitle}</h2>
        {source !== "" ? <TranslateButton translate={translate} kind="about" /> : null}
      </div>
      {/* 简介晚一点到：撑开着进来，下面的日志慢慢让开；换了一档就淡过去。 */}
      <Reveal show={source !== "" || !pending}>
        <SlideSwap id={`about:${source}`}>
          {source === "" ? <p className="about-empty">{copy.noDescription}</p> : (
            <Excerpt translate={translate} kind="about" context={title} lines={text.lines} className="about-text" />
          )}
        </SlideSwap>
      </Reveal>
      <div className="about-actions">
        {source !== "" && moments != null ? (
          <button type="button" className="link-button" onClick={() => moments.openReader(text)}>{tcopy.readFull}</button>
        ) : <span />}
        {onOpenHome != null ? (
          <button type="button" className="link-button" onClick={onOpenHome}>
            {tcopy.programHome}
            <ChevronRightIcon size={15} />
          </button>
        ) : null}
      </div>
    </section>
  );
}
