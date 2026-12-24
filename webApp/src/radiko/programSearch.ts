import { api } from "../api/client";
import { directFetch, directFirst } from "./direct";
import { randomId } from "./randomId";

const HOST = "api-next.annex-cf.radiko.jp";
/** radiko 一页最多 40 条，再大就报错。 */
const PAGE_ROWS = 40;

/**
 * radiko 的节目搜索（data 是 radiko 的原样，解析在 search/understand.ts），浏览器直接问，连不上才经 Worker。
 * area 为空时不限地区；全国搜索时联播的台把一页占满，所以可以一次取前几页拼起来。
 */
export function searchPrograms(key: string, area: string, pages = 1): Promise<unknown> {
  return directFirst(
    HOST,
    async (signal) => {
      const uid = randomId();
      const page = async (index: number): Promise<unknown[]> => {
        const params = new URLSearchParams({
          key, filter: "", start_day: "", end_day: "", area_id: area, region_id: "", cur_area_id: area,
          uid, row_limit: String(PAGE_ROWS), page_idx: String(index), app_id: "pc", action_id: "0",
        });
        const body = (await (await directFetch(`https://${HOST}/v1/programs/legacy/perl/program/search?${params}`, signal)).json()) as { data?: unknown[] };
        return Array.isArray(body.data) ? body.data : [];
      };
      // 第一页必须有回音；后面的页没取到就少几条，和经 Worker 时一样。
      const [first, ...rest] = Array.from({ length: pages }, (_, index) => page(index));
      const more = Promise.all(rest.map((request) => request.catch(() => [])));
      return { data: [...(await first), ...(await more).flat()] };
    },
    () => api.searchPrograms(key, area, pages),
  );
}
