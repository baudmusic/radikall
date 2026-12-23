import { translateCopy } from "./copy";
import type { TextFormat } from "./prompts";
import { useSmoothHeight } from "./useSmoothHeight";
import { useWantTexts, type Translate } from "./useTranslate";
import type { TranslateKind } from "../subtitles/settings";

/**
 * 一段最多三行的文字：开着自动翻译时是译好的要点，否则是日文的开头。译文放在日文的位置，到了淡入，高度平滑地收过去。
 * 下面的「读全文」由外面放。
 */
export function GistText({
  translate,
  kind,
  format,
  context,
  source,
  className = "",
}: {
  translate: Translate;
  kind: TranslateKind;
  format: Exclude<TextFormat, "part" | "full">;
  context: string;
  /** 日文，可以有换行。 */
  source: string;
  className?: string;
}) {
  const on = translate.auto(kind);
  useWantTexts(translate, on, format, context, source === "" ? [] : [source]);
  const gist = on ? translate.text(format, source) || null : null;
  const ref = useSmoothHeight<HTMLParagraphElement>(gist ?? source);
  return (
    <p ref={ref} className={`gist ${className}`.trim()} lang={gist == null ? "ja" : undefined}>
      <span key={gist == null ? "ja" : "gist"} className={`gist-text clamp3 ${gist == null ? "" : "appear"}`.trim()}>{gist ?? source}</span>
    </p>
  );
}

export const readFullLabel = (translate: Translate): string => translateCopy(translate.language).readFull;
