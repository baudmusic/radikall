/** 谁先翻：字幕永远先走。字幕引擎在自己的 chunk 里，用这里告诉页面文字的翻译队列「字幕还缺译文」。 */
type Needs = (withinMs: number) => boolean;

let needs: Needs | null = null;

export function setSubtitleTurn(next: Needs): () => void {
  needs = next;
  return () => {
    if (needs === next) needs = null;
  };
}

/** 字幕开着：它自己最多同时发两个请求，页面文字少发一个。 */
export const subtitlesRunning = (): boolean => needs != null;

/** 播放位置往后这么久以内，还有没翻好的字幕。 */
export const subtitlesNeedTurn = (withinMs: number): boolean => needs?.(withinMs) ?? false;
