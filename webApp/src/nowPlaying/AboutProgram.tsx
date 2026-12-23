import { useMoments, type ReaderText } from "../moments";
import { ChevronRightIcon } from "../sections/icons";
import { translateCopy } from "../translate/copy";
import { GistText } from "../translate/GistText";
import { TranslateButton } from "../translate/TranslateButton";
import { useTranslate } from "../translate/useTranslate";
import type { LanguageCode } from "../types";
import type { PlayerCopy } from "./copy";

/** 关于本节目：最多三行（开着「译」时是译好的要点）。全文另开一页读，不把下面的时间轴往下推；网站、收藏、每一期在节目主页里。 */
export function AboutProgram({
  copy,
  language,
  title,
  text,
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
  const source = text.lines.join("\n");
  return (
    <section className="about">
      <div className="about-head">
        <h2 className="section-title">{copy.aboutTitle}</h2>
        {source !== "" ? <TranslateButton translate={translate} kind="about" /> : null}
      </div>
      {source === "" ? (
        pending ? null : <p className="about-empty appear">{copy.noDescription}</p>
      ) : (
        <GistText key={source} translate={translate} kind="about" format="about" context={title} source={source} className="about-text appear" />
      )}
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
