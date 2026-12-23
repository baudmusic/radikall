/**
 * 加载出来的东西淡入（styles.css 的 .appear、.swap 和图片），但只淡入一次：
 * - 播放页、设置、弹层（节目主页、人物、读全文）打开、换一页时，一开始就有的内容直接显示：滑动本身就是入场，
 *   再从全透明淡入一遍就成了闪。后来才到的照常入场一次（滑动途中到的等停稳了再放，slide.ts）。
 * - 外面一块正在淡入时，里面的不再各淡各的。
 * - 这次打开网页以来显示过的图片，浏览器有缓存，直接显示。
 * 用 MutationObserver 在新元素第一次画出来之前打上 data-still，元素以后一直不再淡入。
 */
const OPENING_MS = 520;
const FADES = ".appear, .swap, .arrive";
/** 列表一行行入场的：切回一个已经看过的分区时不再来一遍。 */
const LISTS = ".stagger, [data-enter]";
/** 这些自己会带着里面的东西一起入场。 */
const ENTRANCES = ".appear:not([data-still]), .swap:not([data-still]), .arrive:not([data-still]), .stagger:not([data-still])";

/** 播放页、设置、弹层整个加进来，或者弹层里换了一页（SheetLayer.tsx）。 */
const SHEET_PAGE = ".overlay-shell, .detail-layer, .sheet-page";

let quietUntil = 0;

/** 换一个分区了：接下来这半秒里出现的内容不淡入。 */
export function openQuietly(): void {
  quietUntil = performance.now() + OPENING_MS;
}

/** 显示过的图片，和它的宽高比（播放页的封面按它先占好地方）。 */
const shownImages = new Map<string, string>();

export const imageRatio = (src: string): string | null => shownImages.get(src) ?? null;

function showImage(image: HTMLImageElement, still: boolean): void {
  if (still) {
    image.setAttribute("data-still", "");
    // 只免掉这一次的淡入，图片自己的别的过渡（悬停放大）照旧。
    window.setTimeout(() => image.removeAttribute("data-still"), 120);
  }
  image.setAttribute("data-loaded", "");
}

function settle(node: Element, opening: boolean): void {
  const quiet = opening || node.matches(SHEET_PAGE);
  const fading = [...(node.matches(FADES) ? [node] : []), ...node.querySelectorAll(FADES)];
  for (const element of fading) {
    const outer = element.parentElement?.closest(ENTRANCES);
    // 外面那块也是这次一起加进来的（以前就在的早淡完了）。
    if (quiet || (outer != null && node.contains(outer))) element.setAttribute("data-still", "");
  }
  if (quiet) {
    for (const element of [...(node.matches(LISTS) ? [node] : []), ...node.querySelectorAll(LISTS)]) element.setAttribute("data-still", "");
  }
  const images = [...(node instanceof HTMLImageElement ? [node] : []), ...node.querySelectorAll("img")];
  for (const image of images) {
    if ((image.complete && image.naturalWidth > 0) || shownImages.has(image.src)) showImage(image, true);
  }
}

export function installFades(): () => void {
  const handleLoad = (event: Event) => {
    if (!(event.target instanceof HTMLImageElement)) return;
    const { src, naturalWidth, naturalHeight } = event.target;
    if (naturalWidth > 0) shownImages.set(src, `${naturalWidth} / ${naturalHeight}`);
    showImage(event.target, false);
  };
  for (const image of Array.from(document.images)) {
    if (image.complete && image.naturalWidth > 0) showImage(image, false);
  }
  document.addEventListener("load", handleLoad, true);
  const observer = new MutationObserver((records) => {
    const quiet = performance.now() < quietUntil;
    for (const record of records) {
      for (const node of record.addedNodes) {
        if (node instanceof Element) settle(node, quiet);
      }
    }
  });
  observer.observe(document.body, { childList: true, subtree: true });
  return () => {
    observer.disconnect();
    document.removeEventListener("load", handleLoad, true);
  };
}
