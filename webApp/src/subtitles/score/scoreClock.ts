/** 差这么多以内（radiko 一个分片 5 秒）滑过去。 */
const GLIDE_MS = 6_000;
const RATE = 7;
const LEAVE_MS = 160;
const ENTER_MS = 320;

/**
 * 五音谱自己走的表：播放器报的位置有的浏览器一跳一跳的，这里每一帧匀速走。和播放器差一点时平滑地追上去，不跳；
 * 差得多的是拖到了别处：先淡出，换到新的地方再淡入。和 App 的 ScoreClock.kt 是同一套规则，改一边要一起改。
 */
export class ScoreClock {
  /** 画面现在画的是哪一刻（毫秒）；还不知道时是 null。 */
  shown: number | null = null;
  /** 0 是全显示，1 是全淡掉。 */
  veil = 0;
  private speed = 0;
  private leaving = false;

  /** 走一帧。[at] 是播放器现在的位置，[elapsed] 是离上一帧多少毫秒。返回画面该画哪一刻。 */
  step(at: number, elapsed: number, playing: boolean): number {
    if (this.shown == null) {
      this.shown = at;
      return at;
    }
    const next = playing ? this.shown + elapsed : this.shown;
    const gap = next - at;
    if (this.leaving || Math.abs(gap) > GLIDE_MS) {
      this.leaving = true;
      this.speed = 0;
      this.shown = next;
      this.veil += elapsed / LEAVE_MS;
      if (this.veil >= 1) {
        this.veil = 1;
        this.shown = at;
        this.leaving = false;
      }
      return this.shown;
    }
    this.veil = Math.max(0, this.veil - elapsed / ENTER_MS);
    // 临界阻尼：起步和停下都是慢慢的，不来回晃。
    const seconds = Math.min(200, elapsed) / 1_000;
    const decay = Math.exp(-RATE * seconds);
    const push = (this.speed + RATE * gap) * seconds;
    this.speed = (this.speed - RATE * push) * decay;
    this.shown = at + (gap + push) * decay;
    return this.shown;
  }
}
