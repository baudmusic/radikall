import { useState } from "react";
import type { ReaderText } from "../moments";
import { useMoments } from "../moments";
import { ExternalIcon } from "../nowPlaying/icons";
import type { LanguageCode } from "../types";
import { translateCopy } from "./copy";
import { useSmoothHeight } from "./useSmoothHeight";
import { useTranslate, useWantTexts } from "./useTranslate";

/** 读全文（canvas ⑥ 第 4 块）：译文和原文切换。打开才翻，一行行出来；网址、投稿、话题收成下面几个按钮。 */
export function Reader({ language, text }: { language: LanguageCode; text: ReaderText }) {
  const translate = useTranslate(language);
  const moments = useMoments();
  const copy = translateCopy(language);
  const [picked, setPicked] = useState<"translated" | "original" | null>(null);
  const shown = !translate.needed || translate.provider == null ? "original" : picked ?? (translate.auto(text.kind) ? "translated" : "original");
  useWantTexts(translate, shown === "translated", "text", text.title, text.lines, true);
  const first = shown === "translated" ? text.lines.findIndex((line) => translate.text("text", line) == null && !translate.failed("text", line)) : -1;
  return (
    <div className="reader">
      <div className="reader-top">
        <p className="reader-meta tnum">{text.meta}</p>
        {translate.needed ? (
          <div className="log-filter" role="group" aria-label={copy.textLanguage}>
            {(["translated", "original"] as const).map((value) => (
              <button
                key={value}
                type="button"
                aria-pressed={shown === value}
                onClick={() => {
                  if (value === "translated" && translate.provider == null) {
                    moments?.openTranslateSettings();
                    return;
                  }
                  setPicked(value);
                }}
              >
                {value === "translated" ? copy.translated : copy.original}
              </button>
            ))}
          </div>
        ) : null}
      </div>
      <h2 className="detail-title reader-title">{text.title}</h2>
      <div className="reader-body">
        {text.lines.map((line, index) => {
          const translated = shown === "translated" ? translate.text("text", line) || null : null;
          return <Line key={`${index}-${shown}`} text={translated ?? line} translated={translated != null} pending={shown === "translated" && translated == null && first >= 0} />;
        })}
        {first >= 0 ? <p className="reader-note" role="status">{copy.translating}</p> : null}
      </div>
      {text.links.length > 0 ? (
        <div className="reader-links">
          {text.links.map((link) => (
            <a key={link.url} className="pill" data-press="pill" href={link.url} target="_blank" rel="noreferrer">
              {link.label}
              <ExternalIcon />
            </a>
          ))}
        </div>
      ) : null}
    </div>
  );
}

/** 一行：日文先淡着，译文到了原地换上，高度平滑地变，下面的不跳。 */
function Line({ text, translated, pending }: { text: string; translated: boolean; pending: boolean }) {
  const ref = useSmoothHeight<HTMLParagraphElement>(text);
  return (
    <p ref={ref} className={pending ? "pending" : undefined} lang={translated ? undefined : "ja"}>
      <span key={translated ? "to" : "ja"} className={translated ? "reader-line swap" : "reader-line"}>{text}</span>
    </p>
  );
}
