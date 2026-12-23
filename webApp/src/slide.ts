/**
 * 播放页正在滑上来：途中浏览器优先保证滑得顺，这时更新的内容会压到停下的那一刻一起冒出来。
 * 所以途中到的数据先等一等，停稳了再交给页面，内容就能一块接一块地进来。
 */
let until = 0;

/** 开始滑了，大约 [ms] 毫秒后停稳。 */
export function slideStarts(ms: number): void {
  until = performance.now() + ms;
}

/** 等正在滑的那一层停稳；没有在滑时马上继续。 */
export async function slideDone(): Promise<void> {
  for (let left = until - performance.now(); left > 0; left = until - performance.now()) {
    await new Promise((resolve) => window.setTimeout(resolve, left));
  }
}
