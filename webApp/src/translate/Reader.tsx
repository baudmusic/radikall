import { useState } from "react";
import type { ReaderText } from "../moments";
import { useMoments } from "../moments";
import { ExternalIcon } from "../nowPlaying/icons";
import type { LanguageCode } from "../types";
import { translateCopy } from "./copy";
import { useTranslate, useWantTexts } from "./useTranslate";

/** 读全文（canvas ⑥ 第 4 块）：译文和原文切换。打开才翻，一行行出来；网址、投稿、话题收成下面几个按钮。 */
export function Reader({ language, text }: { language: LanguageCode; text: ReaderText }) {
  const translate = useTranslate(language);
  const moments = useMoments();
  const copy = translateCopy(language);
  const [picked, setPicked] = useState<"translated" | "original" | null>(null);
  const shown = !translate.needed || translate.provider == null ? "original" : picked ?? (translate.auto(text.kind) ? "translated" : "original");
  useWantTexts(translate, shown === "translated", "full", text.title, text.lines, true);
  const first = shown === "translated" ? text.lines.findIndex((line) => translate.text("full", line) == null && !translate.failed("full", line)) : -1;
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
          const translated = shown === "translated" ? translate.text("full", line) || null : null;
          return (
            <p key={`${index}-${translated == null ? "ja" : "to"}`} className={`${translated == null ? "" : "appear"} ${shown === "translated" && translated == null && first >= 0 ? "pending" : ""}`.trim()} lang={translated == null ? "ja" : undefined}>
              {translated ?? line}
            </p>
          );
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
