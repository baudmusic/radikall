/**
 * 提前处理到播放位置往后多远（spec 第 6 节）：换位置后先只提前 LEAD_MIN_MS，连续听下去每听 1 分钟加 1 分钟，
 * 最多 LEAD_MAX_MS。以前固定 5 分钟，来回拖的人每拖一次都多转写 5 分钟（12-19 iPhone 测试 5 分钟拖了 6 次，
 * 转写了 1719 s 音频）。1.5 分钟够 +30 s 按钮连按两次还落在处理过的地方；处理一窗（60 s）只要几秒，不会追不上。
 */
export const LEAD_MIN_MS = 90_000;
export const LEAD_MAX_MS = 5 * 60_000;
/** 位置变化超过预期这么多算「换位置」，连续收听从头算。播放器的 −15 s / +30 s 按钮、暂停都不算。 */
export const JUMP_MS = 45_000;

export function leadFor(listenedMs: number): number {
  return Math.min(LEAD_MAX_MS, LEAD_MIN_MS + Math.max(0, listenedMs));
}

/** 判成换位置的那一次：位置比推算的差了多少（正数往后），之前停了多久（暂停或在后台，没停是 0）。 */
export interface ListenReset {
  deltaMs: number;
  stoppedMs: number;
}

/** 这次连续听了多久（播放时间）。 */
export class ListenTracker {
  private anchor: number | null = null;
  private last: { position: number; at: number; frozen: boolean } | null = null;
  /** 最近一次 observe 判成了换位置就是那次的情况，否则 null（第一次 observe 不算）。 */
  reset: ListenReset | null = null;

  /**
   * 报告现在的播放位置，返回连续收听的时长。按上次看到的位置加上经过的时间推算现在应该在哪，
   * 差得超过 JUMP_MS（或者退到了起点之前）就是换了位置，从这里重新算。
   */
  observe(position: number, now: number = performance.now()): number {
    const last = this.last;
    const expected = last == null ? position : last.position + (last.frozen ? 0 : now - last.at);
    this.reset = null;
    if (this.anchor == null) {
      this.anchor = position;
    } else if (Math.abs(position - expected) > JUMP_MS || position < this.anchor) {
      this.reset = { deltaMs: position - expected, stoppedMs: last?.frozen ? now - last.at : 0 };
      this.anchor = position;
    }
    this.last = { position, at: now, frozen: false };
    return position - this.anchor;
  }

  /**
   * 暂停或页面在后台：这段时间不按时间推算位置（暂停不算换位置）。锁屏或切到别的 App 接着听超过 JUMP_MS，
   * 回来时位置比停下时往后跳了一截，也算换位置、从 LEAD_MIN_MS 起：那段时间没在看字幕，回来多半只是看一眼，
   * 跟拖动一样，不值得一下提前 5 分钟。
   */
  pause(): void {
    if (this.last != null) this.last.frozen = true;
  }
}
