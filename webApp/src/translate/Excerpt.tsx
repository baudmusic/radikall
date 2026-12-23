import type { TranslateKind } from "../subtitles/settings";
import { useSmoothHeight } from "./useSmoothHeight";
import { useWantTexts, type Translate } from "./useTranslate";

/** 折叠起来的一段最多看得到这么多字的日文：先翻这几行，其余的「读全文」时再翻（译文按行记着，不会翻两遍）。 */
export const EXCERPT_CHARS = 150;

/** 开头几行，够 [chars] 个字为止。 */
export function firstLines(lines: readonly string[], chars: number): readonly string[] {
  let size = 0;
  const end = lines.findIndex((line) => (size += line.length) >= chars);
  return end < 0 ? lines : lines.slice(0, end + 1);
}

/** 这几行的译文；没翻齐、不用翻时为 null。 */
export function translatedLines(translate: Translate, on: boolean, lines: readonly string[]): string[] | null {
  if (!on || lines.length === 0) return null;
  const texts = lines.map((line) => translate.text("text", line) ?? (translate.failed("text", line) ? line : null));
  // 全都没翻成，等于没翻。
  if (lines.every((line) => translate.text("text", line) == null)) return null;
  return texts.every((text): text is string => text != null) ? texts : null;
}

/** 折叠成三行的一段文字，日文或者译文；下面的「读全文」由外面放。译文到了换上去，高度平滑地变。 */
export function Excerpt({
  translate,
  kind,
  context,
  lines,
  className = "",
}: {
  translate: Translate;
  kind: TranslateKind;
  context: string;
  /** 日文，一行一段。 */
  lines: readonly string[];
  className?: string;
}) {
  const on = translate.auto(kind);
  const shown = firstLines(lines, EXCERPT_CHARS);
  useWantTexts(translate, on, "text", context, shown);
  const translated = translatedLines(translate, on, shown);
  const text = (translated ?? shown).join("\n");
  const ref = useSmoothHeight<HTMLParagraphElement>(text);
  return (
    <p ref={ref} className={`gist ${className}`.trim()} lang={translated == null ? "ja" : undefined}>
      <span key={translated == null ? "ja" : "to"} className={`gist-text clamp3 ${translated == null ? "" : "swap"}`.trim()}>{text}</span>
    </p>
  );
}
