import { useCallback, useEffect, useMemo, useSyncExternalStore } from "react";
import { resolveProviders, type Provider } from "../subtitles/providers";
import { autoTranslate, useSubtitleSettings, type TranslateKind } from "../subtitles/settings";
import type { LanguageCode } from "../types";
import { translationTarget, type TextFormat } from "./prompts";
import { subscribeTexts, textFailed, textFor, textsVersion, wantTexts } from "./store";

export interface Translate {
  language: LanguageCode;
  /** 界面是日文时不用翻，「译」这些都不出现。 */
  needed: boolean;
  /** 有可用的翻译服务（填了 key，或者高级里的自定义）。 */
  provider: Provider | null;
  auto: (kind: TranslateKind) => boolean;
  text: (format: TextFormat, source: string) => string | undefined;
  failed: (format: TextFormat, source: string) => boolean;
}

/** 页面文字的翻译：取译文，译文到了重新渲染。 */
export function useTranslate(language: LanguageCode): Translate {
  const settings = useSubtitleSettings();
  const version = useSyncExternalStore(subscribeTexts, textsVersion, textsVersion);
  const provider = useMemo(() => resolveProviders(settings).mt, [settings]);
  const needed = translationTarget(language) != null;
  return useMemo(() => {
    void version;
    return {
      language,
      needed,
      provider: needed ? provider : null,
      auto: (kind) => needed && provider != null && autoTranslate(settings, kind),
      text: (format, source) => textFor(format, language, source),
      failed: (format, source) => textFailed(format, language, source),
    };
  }, [language, needed, provider, settings, version]);
}

/** 刚点了「译」：接下来要的译文算用户点的，翻不成要告诉他。 */
let pressedAt = 0;
export function notePressed(): void {
  pressedAt = Date.now();
}
const justPressed = () => Date.now() - pressedAt < 1_500;

/** on 时把这几段翻好；离开页面、关掉时，还没开始翻的就不翻了。 */
export function useWantTexts(translate: Translate, on: boolean, format: TextFormat, context: string, sources: readonly string[], tapped = false): void {
  const { provider, language } = translate;
  const joined = sources.join("\u0000");
  useEffect(() => {
    if (!on || provider == null || joined === "") return;
    return wantTexts({ provider, format, language, context, sources: joined.split("\u0000"), tapped: tapped || justPressed() });
  }, [on, provider, format, language, context, joined, tapped]);
}

/** 用户点了「翻译」：只翻这几段。 */
export function useAskTexts(translate: Translate): (format: TextFormat, context: string, sources: readonly string[]) => void {
  const { provider, language } = translate;
  return useCallback((format, context, sources) => {
    if (provider != null) wantTexts({ provider, format, language, context, sources, tapped: true });
  }, [language, provider]);
}
