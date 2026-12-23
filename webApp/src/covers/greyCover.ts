/** radiko 没有封面时不留空，而是给一张灰图。Worker 和网页都用这条判断。 */
export function isGreyCover(url: string | null): boolean {
  return !url || url.includes("/jacket_placeholder");
}
