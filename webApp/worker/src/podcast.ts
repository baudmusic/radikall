/**
 * 一个播客最近的 20 集。radiko 没有公开取列表的接口，只有它网站上的频道页里有（不允许跨域，所以由 Worker 取）；
 * 那一页是 Next.js 做的，资料写在 self.__next_f.push(...) 里。取不到、版式变了时回空列表，前端再用公开的接口补最新一集。
 */
const CHANNEL_PAGE = "https://radiko.jp/podcast/channels/";

export const isPodcastId = (value: string): boolean => /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/u.test(value);

/** 前端用得到的几项，名字和 radiko 的接口一样（podcast/api.ts 用同一个函数读）。 */
const KEPT = [
  "id", "channelId", "title", "description", "imageUrl", "thumbnailImageUrl", "audio", "startAt", "hasTranscription", "hasChapter",
  "channelTitle", "channelStationName", "channelImageUrl", "channelLargeThumbnailImageUrl",
] as const;

export async function podcastEpisodes(channelId: string): Promise<unknown[] | null> {
  const upstream = await fetch(CHANNEL_PAGE + channelId, { headers: { "User-Agent": "Mozilla/5.0", "Accept-Language": "ja" } });
  if (upstream.status === 404) return null;
  if (!upstream.ok) throw new Error(`radiko podcast page answered ${upstream.status}`);
  return parseEpisodes(await upstream.text());
}

export function parseEpisodes(html: string): unknown[] {
  let data = "";
  for (const match of html.matchAll(/self\.__next_f\.push\(\[1,("(?:[^"\\]|\\.)*")\]\)/gu)) {
    data += JSON.parse(match[1]) as string;
  }
  const label = data.indexOf('"episodes":[');
  if (label < 0) return [];
  const from = label + '"episodes":'.length;
  const to = arrayEnd(data, from);
  if (to < 0) return [];
  const episodes = JSON.parse(data.slice(from, to)) as Record<string, unknown>[];
  return episodes.map((episode) => {
    const kept: Record<string, unknown> = {};
    for (const key of KEPT) {
      const value = episode[key];
      if (typeof value !== "string") kept[key] = value;
      else if (value.startsWith("$D")) kept[key] = value.slice(2);
      // 别的「$…」是没有值，或者太长、写在别处的文字：不带，前端要用时单独问那一集。
      else if (!value.startsWith("$")) kept[key] = value;
    }
    return kept;
  });
}

/** 从 [from] 处的「[」起，对应的「]」后面一位；没有时是 -1。 */
function arrayEnd(text: string, from: number): number {
  let depth = 0;
  let quoted = false;
  for (let i = from; i < text.length; i += 1) {
    const char = text[i];
    if (quoted) {
      if (char === "\\") i += 1;
      else if (char === '"') quoted = false;
    } else if (char === '"') quoted = true;
    else if (char === "[") depth += 1;
    else if (char === "]") {
      depth -= 1;
      if (depth === 0) return i + 1;
    }
  }
  return -1;
}
