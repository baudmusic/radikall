import { useLayoutEffect, useRef, useState } from "react";
import type { PlayerCopy } from "./copy";
import { ExternalIcon } from "./icons";

/** 关于本节目：默认 3 行，放不下时才出现「展开全文」；有网站时右边是「节目网站」。 */
export function AboutProgram({
  copy,
  blocks,
  url,
}: {
  copy: PlayerCopy;
  blocks: readonly string[];
  url: string | null;
}) {
  const textRef = useRef<HTMLDivElement | null>(null);
  const [expanded, setExpanded] = useState(false);
  const [overflowing, setOverflowing] = useState(false);
  const text = blocks.join("\n");

  useLayoutEffect(() => {
    setExpanded(false);
  }, [text]);

  useLayoutEffect(() => {
    const element = textRef.current;
    // 换成没有简介的节目时，上一档留下的「文字超出」要清掉，不然会多出一个「展开全文」。
    if (element == null) {
      setOverflowing(false);
      return;
    }
    if (expanded) {
      return;
    }
    const measure = () => setOverflowing(element.scrollHeight > element.clientHeight + 1);
    measure();
    const observer = typeof ResizeObserver === "undefined" ? null : new ResizeObserver(measure);
    observer?.observe(element);
    return () => observer?.disconnect();
  }, [expanded, text]);

  return (
    <section className="about">
      <h2 className="section-title">{copy.aboutTitle}</h2>
      {blocks.length === 0 ? (
        <p className="about-empty appear">{copy.noDescription}</p>
      ) : (
        <div key={text} ref={textRef} className={`about-text appear ${expanded ? "expanded" : ""}`}>
          {blocks.map((block, index) => (
            <p key={`${index}-${block.slice(0, 16)}`}>{block}</p>
          ))}
        </div>
      )}
      {overflowing || expanded || url ? (
        <div className="about-actions">
          {overflowing || expanded ? (
            <button type="button" className="link-button" onClick={() => setExpanded((value) => !value)}>
              {expanded ? copy.showLess : copy.showFull}
            </button>
          ) : (
            <span />
          )}
          {url ? (
            <a className="link-button" href={url} target="_blank" rel="noreferrer">
              {copy.website}
              <ExternalIcon />
            </a>
          ) : null}
        </div>
      ) : null}
    </section>
  );
}
