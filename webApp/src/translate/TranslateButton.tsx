import { useMoments } from "../moments";
import { autoTranslate, getSubtitleSettings, setAutoTranslate, type TranslateKind } from "../subtitles/settings";
import { haptic } from "../touchMotion";
import { translateCopy } from "./copy";
import { notePressed, type Translate } from "./useTranslate";

/**
 * 标题旁边的「译」：这一类文字以后都自动翻，再点一下变回日文；和设置页里的是同一个开关。
 * 还没填 key 时先记下要开，带用户去填。界面是日文时不出现。
 */
export function TranslateButton({ translate, kind }: { translate: Translate; kind: TranslateKind }) {
  const moments = useMoments();
  if (!translate.needed) return null;
  const copy = translateCopy(translate.language);
  const on = translate.auto(kind);
  return (
    <button
      type="button"
      className="translate-button"
      data-press="round"
      aria-pressed={on}
      aria-label={copy.autoLabel(kind)}
      title={copy.autoLabel(kind)}
      onClick={() => {
        haptic();
        if (translate.provider == null) {
          setAutoTranslate(kind, true);
          moments?.openTranslateSettings();
          return;
        }
        notePressed();
        const next = !autoTranslate(getSubtitleSettings(), kind);
        setAutoTranslate(kind, next);
        moments?.say(next ? copy.autoOn(kind) : copy.autoOff(kind));
      }}
    >
      {copy.badge}
    </button>
  );
}
