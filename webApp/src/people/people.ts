/**
 * 出演的人：资料来自 radiko 的人物接口，前后一周上了哪些节目来自节目搜索。都不用登录、允许跨域，浏览器直接请求，不占 Worker 的额度。
 * 结果只留在内存里；接口没有公开承诺，取不到时出演、人物主页空着，别的功能照旧。
 */
import { CONTENT_BASE, fetchRecord, getJson, nameKey, PEOPLE_BASE } from "../chapters/radikoContent";
import { randomId } from "../radiko/randomId";
import { cleanQuery, foldText, groupHits, hitKey, parseSearchHits, seriesKey, toHiragana, type SearchHit } from "../search/understand";

export interface Person {
  /** radiko 的人物编号；人物库里没有的（只在主持人一栏里出现过）为 null。 */
  id: string | null;
  name: string;
  /** 平假名读音。 */
  kana: string;
  imageUrl: string | null;
  /** 日文简介，没有时为空。 */
  description: string;
}

export interface CastMember extends Person {
  guest: boolean;
}

/** 一个人上的一档节目，前后一周的每一次播出。 */
export interface PersonShow {
  key: string;
  title: string;
  stationId: string;
  imageUrl: string | null;
  guest: boolean;
  /** 从早到晚。guestName：主持的节目这一期请了谁。 */
  airings: Array<SearchHit & { guestName: string | null }>;
}

interface RawActor {
  key?: string | number;
  id?: string | number;
  name?: string;
  nameKana?: string;
  description?: string;
  images?: { url?: string; sizeType?: string }[];
}

function toPerson(raw: RawActor | undefined, id: string | null): Person | null {
  const name = raw?.name?.trim();
  if (raw == null || !name) return null;
  const images = raw.images ?? [];
  const image = images.find((item) => item.sizeType === "s") ?? images.find((item) => item.sizeType === "m") ?? images[0];
  const key = raw.key ?? raw.id ?? id;
  return {
    id: key == null ? null : String(key),
    name,
    kana: toHiragana(raw.nameKana ?? ""),
    imageUrl: image?.url || null,
    description: (raw.description ?? "").replace(/<[^>]+>/gu, " ").replace(/[ \t]+/gu, " ").trim(),
  };
}

const people = new Map<string, Promise<Person | null>>();
/** 按名字找到过的人，再打开他的主页时不用等。 */
const knownPeople = new Map<string, Person>();

export const peekPerson = (name: string): Person | undefined => knownPeople.get(nameKey(name));

function note(person: Person | null): Person | null {
  if (person != null && !knownPeople.has(nameKey(person.name))) knownPeople.set(nameKey(person.name), person);
  return person;
}

/** 出错的不记，下次再问；确实没有的记着。 */
function remember<T>(cache: Map<string, Promise<T>>, key: string, load: () => Promise<T>): Promise<T> {
  const known = cache.get(key);
  if (known != null) return known;
  const request = load();
  cache.set(key, request);
  request.catch(() => cache.delete(key));
  return request;
}

const peopleById = new Map<string, Person | null>();
/** 按编号已经取到的；还没取是 undefined。 */
export const peekPersonById = (id: string): Person | null | undefined => peopleById.get(id);

export function fetchPersonById(id: string): Promise<Person | null> {
  return remember(people, id, async () => {
    const body = await getJson<{ actor?: RawActor }>(`${PEOPLE_BASE}/actors/${encodeURIComponent(id)}`);
    const person = note(toPerson(body?.actor, id));
    peopleById.set(id, person);
    return person;
  });
}

const byName = new Map<string, Promise<Person | null>>();

/** 按名字找人：名字一字不差才算（空格、全角半角不计较），宁可没有也不认错。 */
export function findPerson(name: string): Promise<Person | null> {
  const wanted = nameKey(name);
  return remember(byName, wanted, async () => {
    const body = await getJson<{ actors?: RawActor[] }>(`${PEOPLE_BASE}/actors/search?${new URLSearchParams({ actorName: name.trim(), limit: "5" })}`);
    const found = body?.actors?.find((actor) => nameKey(actor.name ?? "") === wanted);
    return note(toPerson(found, null));
  });
}

const searches = new Map<string, Promise<Person[]>>();

/** 名字里带这几个字的人：姓、片假名读音、罗马字都行。一字不差的排最前，其次是有照片的。 */
export function searchPeople(query: string): Promise<Person[]> {
  const wanted = nameKey(query);
  return remember(searches, wanted, async () => {
    // 接口先数够 limit 个再筛，写小了会漏。
    const body = await getJson<{ actors?: RawActor[] }>(`${PEOPLE_BASE}/actors/search?${new URLSearchParams({ actorName: query.trim(), limit: "100" })}`);
    const rank = (person: Person) => (nameKey(person.name) === wanted ? 0 : person.imageUrl != null ? 1 : 2);
    return (body?.actors ?? [])
      .map((actor) => toPerson(actor, null))
      .filter((person): person is Person => person != null)
      .map((person) => note(person)!)
      .sort((a, b) => rank(a) - rank(b));
  });
}

/** 主持人一栏在「ゲスト」之后的部分。 */
export function guestPart(performer: string): string {
  return /(?:ゲスト|GUEST)\s*[:：]?\s*(.+)$/iu.exec(performer.normalize("NFKC"))?.[1]?.trim() ?? "";
}

/** 主持人一栏在「ゲスト」之前的部分。 */
export function hostPart(performer: string): string {
  return performer.normalize("NFKC").replace(/[\s、,/]*(?:ゲスト|GUEST)\s*[:：]?\s*.+$/iu, "").trim();
}

/** 主持人一栏里的一个个名字，括号里的所属、身份去掉。 */
function names(part: string): string[] {
  return splitNames(part).map(nameKey).filter((name) => name.length >= 2);
}

/** 同上，保留原来的大小写和名字中间的空格（拿去人物库里问的时候用）。 */
export function splitNames(part: string): string[] {
  return part.normalize("NFKC").replace(/\([^()]*\)/gu, " ").split(/[/、,;・&\n]|\s{2,}/u).map((name) => name.trim()).filter((name) => nameKey(name).length >= 2);
}

/** 这一栏里有没有这个人：单独一项，或者和别的字写在一起、名字又够长（不容易撞）。 */
export function includesName(part: string, name: string): boolean {
  const wanted = nameKey(name);
  return names(part).includes(wanted) || nameKey(part.replace(/[（(][^）)]*[）)]/gu, "")) === wanted
    || (wanted.length >= 3 && nameKey(part).includes(wanted));
}

const casts = new Map<string, Promise<CastMember[]>>();
const knownCasts = new Map<string, CastMember[]>();

/** 已经取到的出演者；还没取到时是 undefined。 */
export const peekCast = (stationId: string, startAt: string): CastMember[] | undefined => knownCasts.get(`${stationId}@${startAt}`);

/** 一档节目出演的人（嘉宾排最后）。没有登记时为空。 */
export function fetchCast(stationId: string, startAt: string, performer: string): Promise<CastMember[]> {
  return remember(casts, `${stationId}@${startAt}`, async () => {
    const program = await fetchRecord(stationId, startAt);
    if (program == null) return [];
    const members = await Promise.all(program.actorIds.slice(0, 12).map((id) => fetchPersonById(id).catch(() => null)));
    // 从收藏点进来的，记着的出演者里可能没写嘉宾：再看这一次登记的。
    const guests = guestPart(performer) || guestPart(program.performer);
    const cast = members
      .filter((person): person is Person => person != null)
      .map((person) => ({ ...person, guest: guests !== "" && includesName(guests, person.name) }))
      .sort((a, b) => Number(a.guest) - Number(b.guest));
    knownCasts.set(`${stationId}@${startAt}`, cast);
    return cast;
  });
}

/**
 * 一页最多 40 条，三四十个台联播的节目一次播出就占满一页：全国搜前两页，再单独搜东京、大阪（大台都在这两处），拼起来才不漏。
 */
const SEARCHES: ReadonlyArray<{ area: string; page: number }> = [
  { area: "JP13", page: 0 }, { area: "JP27", page: 0 }, { area: "", page: 0 }, { area: "", page: 1 },
];

export async function searchPage(name: string, area: string, page: number): Promise<SearchHit[]> {
  const params = new URLSearchParams({
    key: name, filter: "", start_day: "", end_day: "", area_id: area, region_id: "", cur_area_id: area,
    uid: randomId(), row_limit: "40", page_idx: String(page), app_id: "pc", action_id: "0",
  });
  return parseSearchHits(await getJson(`${CONTENT_BASE}/programs/legacy/perl/program/search?${params}`));
}

/** 一档节目拆成几段登记的「(1)」「(11時台)」，合在一起时不写。 */
export const showTitle = (title: string): string => cleanQuery(title).replace(/\s*\((?:\d+|\d+時台)\)$/u, "");

/** 有的节目每期节目名后面带着这一期的题目：同一个台、开头一大段相同的算一档，只留相同的那一段。 */
function commonTitle(a: string, b: string): string | null {
  const left = cleanQuery(a);
  const right = cleanQuery(b);
  let length = 0;
  while (length < Math.min(left.length, right.length) && left[length] === right[length]) length += 1;
  const boundary = (text: string) => length === text.length || /[\s「『(（<\[【#▽▼~〜-]/u.test(text[length]) || /[\s「『(（<\[【#▽▼~〜」』)）-]/u.test(text[length - 1] ?? "");
  const common = left.slice(0, length).trim();
  return common.length >= 6 && boundary(left) && boundary(right) ? common.replace(/[\s「『(（<\[【#▽▼~〜-]+$/u, "") : null;
}

const found = new Map<string, { at: number; request: Promise<SearchHit[]> }>();
const SHOWS_TTL_MS = 30 * 60_000;

/** 这个人前后一周上的节目：radiko 搜索的结果里，主持人一栏确实写着这个名字的（只在介绍里提到的不算）。 */
export async function fetchShows(name: string, preferredStations: Set<string>): Promise<PersonShow[]> {
  const key = nameKey(name);
  let known = found.get(key);
  if (known == null || Date.now() - known.at >= SHOWS_TTL_MS) {
    const request = Promise.all(SEARCHES.map(({ area, page }) => searchPage(name, area, page)))
      .then((pages) => [...new Map(pages.flat().map((hit) => [hitKey(hit), hit])).values()]);
    known = { at: Date.now(), request };
    found.set(key, known);
    request.catch(() => found.delete(key));
  }
  return groupShows(await known.request, name, preferredStations);
}

/** 同一档在好几个台不同时间播（重播、各地自己排时间）：只留一个台的，正在浏览的地区优先，其次播得最多的。 */
function keepOneStation(show: PersonShow, preferredStations: Set<string>): void {
  const counts = new Map<string, number>();
  for (const hit of show.airings) counts.set(hit.stationId, (counts.get(hit.stationId) ?? 0) + 1);
  if (counts.size < 2) return;
  const ranked = [...counts].sort((a, b) => Number(preferredStations.has(b[0])) - Number(preferredStations.has(a[0])) || b[1] - a[1]);
  show.stationId = ranked[0][0];
  show.airings = show.airings.filter((hit) => hit.stationId === show.stationId);
}

export function groupShows(hits: readonly SearchHit[], name: string, preferredStations: Set<string>): PersonShow[] {
  const result: PersonShow[] = [];
  // 同一时刻在几十个台联播的合成一条。
  const airings = groupHits(hits.filter((hit) => includesName(hit.performer, name)), preferredStations).map((group) => group.hit);
  for (const hit of airings.sort((a, b) => a.startAt.localeCompare(b.startAt))) {
    const guests = guestPart(hit.performer);
    const guest = guests !== "" && includesName(guests, name);
    const series = seriesKey(hit.title);
    const airing = { ...hit, guestName: guest || guests === "" ? null : guests };
    const same = result.find((show) => show.guest === guest && (show.key === series || (show.stationId === hit.stationId && commonTitle(show.title, hit.title) != null)));
    if (same == null) {
      result.push({ key: series, title: showTitle(hit.title), stationId: hit.stationId, imageUrl: hit.imageUrl, guest, airings: [airing] });
    } else {
      if (same.key !== series) same.title = commonTitle(same.title, hit.title) ?? same.title;
      // 联播的台登记的写法不一样时合不到一起，这里同一时刻只留一条。
      if (!same.airings.some((it) => it.startAt === hit.startAt)) same.airings.push(airing);
      same.imageUrl ??= hit.imageUrl;
    }
  }
  for (const show of result) keepOneStation(show, preferredStations);
  // 播得多的排前面；一样多时按下一次播出的先后。
  return result.sort((a, b) => Number(a.guest) - Number(b.guest) || b.airings.length - a.airings.length || foldText(a.title).localeCompare(foldText(b.title)));
}
