/**
 * 播客里的人，和播客对应的节目。radiko 的播客接口不给出演者，只给所属节目的编号：
 * 挂着节目的，主持人和节目主页写的一样；没挂的从播客名、介绍里认，名字在人物库里对得上才算；
 * 嘉宾从这一集的标题、章节里来。反过来，一个人主持、做客的播客按名字去搜，只是提到名字的不算。
 * 全都直接问 radiko，不占 Worker 的额度；打开播客主页、播放页、人物主页时才问，问过的记着。
 */
import { programStatusAt } from "../broadcastDay";
import { fetchRecord, fetchSeason, nameKey, type Chapter } from "../chapters/radikoContent";
import { programParagraphs } from "../nowPlaying/programText";
import { fetchCast, findPerson, hostPart, includesName, searchPage, searchPeople, splitNames, type Person, type PersonShow } from "../people/people";
import { cleanQuery, type SearchHit } from "../search/understand";
import { fetchChannel, fetchSeasonChannels, searchNamed, type Channel, type Episode } from "./api";
import { isSameShow } from "./match";

/** 播客对应的节目：最近一次播出（没有就是下一次），和前后一周的每一次。 */
export interface LinkedProgram {
  ref: SearchHit;
  airings: readonly SearchHit[];
  /** 登记的节目名。 */
  title: string;
}

/** 一栏人：认出来的有照片能点；认不出的照写文字。 */
export interface Credits {
  people: readonly Person[];
  written: string;
}

export const plainText = (html: string): string => programParagraphs({ description: html, info: null }).join("\n").normalize("NFKC");

function remember<T>(cache: Map<string, Promise<T>>, key: string, load: () => Promise<T>, values?: Map<string, T>): Promise<T> {
  const known = cache.get(key);
  if (known != null) return known;
  const request = load();
  cache.set(key, request);
  request.then((value) => values?.set(key, value), () => cache.delete(key));
  return request;
}

/** 重复的只留第一个。 */
function unique<T>(items: readonly T[], key: (item: T) => string): T[] {
  const seen = new Set<string>();
  return items.filter((item) => {
    const id = key(item);
    return !seen.has(id) && seen.add(id) != null;
  });
}

// ───────────── 对应的节目 ─────────────

const programs = new Map<string, Promise<LinkedProgram | null>>();
const knownPrograms = new Map<string, LinkedProgram | null>();
export const peekProgramOf = (channelId: string): LinkedProgram | null | undefined => knownPrograms.get(channelId);

/** 登记的名字整个搜不到（符号写法不一样）时，只用开头那一段再搜一次。 */
function searchWords(title: string): string[] {
  const whole = cleanQuery(title);
  const head = whole.split(/[~〜～―–—|｜「『(（【]/u)[0].trim();
  return head !== whole && head.length >= 4 ? [whole, head] : [whole];
}

/** 这个播客是哪档节目的；没有挂节目、节目已经停播时为 null。[areaOf]：这个台在哪个地区，按地区搜才不会被联播挤掉。 */
export function fetchProgramOf(channel: Channel, areaOf: (stationId: string) => string | undefined): Promise<LinkedProgram | null> {
  return remember(programs, channel.id, async () => {
    const [seasonId] = channel.seasonIds;
    const season = seasonId == null ? null : await fetchSeason(seasonId);
    if (season == null || season.name === "") return null;
    for (const words of searchWords(season.name)) {
      const hits = (await searchPage(words, areaOf(channel.stationId) ?? "", 0)).filter((hit) => isSameShow(hit.title, season.name));
      const stationId = hits.some((hit) => hit.stationId === channel.stationId) ? channel.stationId : hits[0]?.stationId;
      const airings = unique(hits.filter((hit) => hit.stationId === stationId), (hit) => hit.startAt).sort((a, b) => a.startAt.localeCompare(b.startAt));
      const ref = airings.filter((hit) => programStatusAt(hit, Date.now()) !== "upcoming").pop() ?? airings[0];
      if (ref == null) continue;
      // 名字相近的可能是另一档：登记的编号对不上就不连。
      const record = await fetchRecord(ref.stationId, ref.startAt);
      if (record?.seasonId != null && record.seasonId !== seasonId && !isSameShow(channel.title, ref.title)) return null;
      return { ref, airings, title: season.name };
    }
    return null;
  }, knownPrograms);
}

// ───────────── 主持 ─────────────

const hosts = new Map<string, Promise<Credits>>();
const knownHosts = new Map<string, Credits>();
export const peekHosts = (channelId: string): Credits | undefined => knownHosts.get(channelId);
const MAX_ASKED = 6;

/** 一个个名字去人物库里找，找到的按原来的顺序。 */
async function findAll(wanted: readonly string[]): Promise<Person[]> {
  const found = await Promise.all(wanted.slice(0, MAX_ASKED).map((name) => findPerson(name).catch(() => null)));
  return unique(found.filter((person): person is Person => person != null), (person) => nameKey(person.name));
}

/** 主持这个播客的人。[program] 是它对应的节目。 */
export function fetchHosts(channel: Channel, program: LinkedProgram | null): Promise<Credits> {
  return remember(hosts, channel.id, async () => {
    const text = plainText(channel.description);
    if (program != null) {
      const { ref } = program;
      // 节目里剪出来的一个环节：播客名开头写着的人是这个环节自己的，不一定在节目的出演者里。
      const own = isSameShow(channel.title, program.title) ? [] : await findAll(titleNames(channel.title));
      const cast = (await fetchCast(ref.stationId, ref.startAt, ref.performer)).filter((person) => !person.guest);
      const written = hostPart(ref.performer);
      const people = unique([...own, ...(cast.length > 0 ? cast : await findAll(splitNames(written)))], (person) => nameKey(person.name));
      const mentioned = (person: Person) => includesName(channel.title, person.name) || includesName(text, person.name);
      if (people.length > 0) return { people: [...people.filter(mentioned), ...people.filter((person) => !mentioned(person))], written };
      if (written !== "") return { people, written };
    }
    const people = await writtenHosts(channel.title, text);
    // 一个都没认出来：「出演：」后面写着的照写。
    return { people, written: people.length > 0 ? "" : labelledNames(text).filter((name) => name.length <= 12).slice(0, 4).join(" / ") };
  }, knownHosts);
}

const LABELLED = /(?:出演者?|パーソナリティー?|(?<![A-Za-z])(?:MC|DJ)|ナビゲーター|語り手|お相手|聞き手|進行|パートナー)\s*[>】\]]?\s*[:：】>]\s*([^\n。]{2,80})/giu;
const SPEAKER = /([\p{sc=Han}\p{sc=Katakana}ー々・A-Za-z]{3,12})(?:\([^()]*\))?\s*(?:が|による|の(?:2|二|ふた|3|三)人)/gu;
/** 播客名里不是人名的字。 */
const NOT_NAMES = /ポッドキャスト|podcast|ラジオ|radio|チャンネル|channel|オールナイトニッポン|season\s*\d*/giu;

/**
 * 从播客名和介绍里挑出可能是人名的字，拿去人物库里问。
 * 「出演：」后面的最可靠；再是播客名开头到「の」「と」为止；最后是介绍里「…が」前面的那几个字。
 */
export function writtenNames(title: string, text: string): string[] {
  const [opening = ""] = titleHead(title);
  const pieces = opening.split(TOGETHER).filter((part) => part.length >= 2);
  const runs = opening.match(/\p{sc=Han}{2,}|[\p{sc=Katakana}ー]{3,}/gu) ?? [];
  const speakers = [...text.matchAll(SPEAKER)].map((match) => match[1]);
  return unique([...labelledNames(text), opening, ...pieces, ...runs, ...speakers].filter((name) => name.length >= 2), nameKey).slice(0, MAX_ASKED);
}

const TOGETHER = /[・&×✕/、,と]/u;
const labelledNames = (text: string): string[] => [...text.matchAll(LABELLED)].flatMap((match) => splitNames(match[1]));

/** 播客名切成一截一截：赞助商、括号里的、「ラジオ」这些字不要，到「の」为止。 */
const titleHead = (title: string): string[] =>
  title.normalize("NFKC").replace(/【[^】]*】|\[[^\]]*\]|\([^()]*\)/gu, " ").replace(/^.*?\bpresents\b/iu, "").replace(NOT_NAMES, " ").split(/[「『!?☆♪~〜\s]|の(?=.)/u).map((part) => part.trim()).filter((part) => part.length >= 2);

/** 播客名开头的两截里，可能是人名的。 */
const titleNames = (title: string): string[] =>
  unique(titleHead(title).slice(0, 2).flatMap((part) => [part, ...part.split(TOGETHER)]).filter((part) => part.length >= 3), nameKey).slice(0, 4);

/** 人物库里的名字和写着的一字不差，或者整个名字就写在播客名、介绍里（「大吉ポッドキャスト」→ 博多大吉）。 */
async function writtenHosts(title: string, text: string): Promise<Person[]> {
  const whole = `${nameKey(title)}\n${nameKey(text)}`;
  const found = await Promise.all(writtenNames(title, text).map(async (name) => {
    const wanted = nameKey(name);
    const people = await searchPeople(name).catch(() => []);
    return people.filter((person) => {
      const key = nameKey(person.name);
      return key === wanted ? key.length >= 3 || person.imageUrl != null : key.length >= 3 && whole.includes(key);
    });
  }));
  const people = unique(found.flat(), (person) => nameKey(person.name));
  // 「トム・ブラウン」对上了，就不要「トム」。
  return people.filter((person) => !people.some((other) => other !== person && nameKey(other.name).includes(nameKey(person.name)))).slice(0, 4);
}

// ───────────── 这一集的嘉宾 ─────────────

/** 去掉敬称，比较名字用。 */
const bareName = (name: string): string => name.trim().replace(/(?<=.{2})(?:さん|氏|様|ちゃん)$/u, "");

/** 这一集请了谁：标题里写的、章节标题里写的、介绍里「ゲスト：」后面的。 */
export function guestNames(episode: Pick<Episode, "title" | "description">, chapters: readonly Pick<Chapter, "guest">[]): string[] {
  const described = /ゲスト\s*[:：]\s*([^\n。]{2,40})/u.exec(plainText(episode.description ?? ""))?.[1] ?? "";
  const written = [episode.title.guest ?? "", ...chapters.map((chapter) => chapter.guest ?? "")].filter((part) => part !== "");
  const all = (written.length > 0 ? written : [described]).map((part) => part.normalize("NFKC").replace(/\([^()]*\)/gu, " ").trim()).filter((part) => part.length >= 2).map(bareName);
  return unique(all, nameKey).filter((name, index, list) => !list.some((other, at) => at !== index && nameKey(other).length > 2 && nameKey(name) !== nameKey(other) && nameKey(name).startsWith(nameKey(other)))).slice(0, 4);
}

const guests = new Map<string, Promise<Person[]>>();
const knownGuests = new Map<string, Person[]>();
/** 键是几个名字用「|」连起来。 */
export const peekGuests = (key: string): Person[] | undefined => knownGuests.get(key);

/** 嘉宾的照片和编号。几个人写在一起的，整个找不到就拆开找；人物库里没有的只有名字。 */
export function fetchGuests(wanted: readonly string[]): Promise<Person[]> {
  return remember(guests, wanted.join("|"), async () => {
    const found = await Promise.all(wanted.map(async (name) => {
      const known = await findPerson(name).catch(() => null);
      if (known != null) return [known];
      const parts = name.split(/[・&×/、,]/u).map((part) => bareName(part)).filter((part) => part.length >= 2);
      const people = parts.length > 1 ? await findAll(parts) : [];
      return people.length > 0 ? people : [{ id: null, name, kana: "", imageUrl: null, description: "" }];
    }));
    return unique(found.flat(), (person) => nameKey(person.name)).slice(0, 6);
  }, knownGuests);
}

// ───────────── 一个人的播客 ─────────────

export interface PersonPodcasts {
  /** 主持的、固定出演的。 */
  hosted: readonly Channel[];
  /** 做客的那几集，新的在前面。 */
  guested: readonly Episode[];
}

const escaped = (text: string): string => text.replace(/[\\^$.*+?()[\]{}|/]/gu, "\\$&");
const LATIN = /^[A-Za-z0-9]+$/u;

/**
 * 名字的字之间可能有空格；后面又跟着汉字的是另一个人（「太田光」和「太田光代」）。
 * 两个字的名字，前面也不能是汉字；英文名字前后不能再有字母。
 */
function nameRule(name: string): string {
  const letters = [...name.normalize("NFKC").replace(/\s+/gu, "")];
  const before = /^[A-Za-z0-9]/u.test(letters[0] ?? "") ? "(?<![A-Za-z0-9])" : letters.length < 3 ? "(?<!\\p{sc=Han})" : "";
  const after = /[A-Za-z0-9]$/u.test(letters[letters.length - 1] ?? "") ? "(?![A-Za-z0-9])" : "";
  return `${before}${letters.map(escaped).join("\\s*")}${after}(?!(?!氏|様|第|前編|後編|回|初|生|出演|登場|来店|特集)\\p{sc=Han})`;
}
const HONORIFIC = "(?:さん|氏|様|アナウンサー|アナ)?(?:\\([^()]*\\))?";

/** 播客名、介绍里写着这个人主持、固定出演。 */
export function hostsChannel(channel: Pick<Channel, "title" | "description">, name: string): boolean {
  const title = channel.title.normalize("NFKC");
  const person = nameRule(name);
  // 两个字的名字容易撞上别的字：单独写成一项、或者播客名就是他打头的才算。
  if (nameKey(name).length < 3) return includesName(title, name) || new RegExp(`^${person}(?=[のとはが・&×、\\s])`, "u").test(title.replace(/【[^】]*】/gu, "").trim());
  // 「LiSA」和「Lisa」不是一个人。
  if (new RegExp(person, LATIN.test(nameKey(name)) ? "u" : "iu").test(title)) return true;
  return new RegExp(`(?:出演者?|パーソナリティー?|(?<![A-Za-z])(?:MC|DJ|NA)(?![A-Za-z])|ナビゲーター|ナレーション|語り手|お相手|聞き手|進行|パートナー)[^\\n。]{0,40}${person}|${person}${HONORIFIC}[^\\n。]{0,12}(?:パーソナリティ|ナビゲート|担当|お送り|お届け|務め|送る|贈る|語る|の(?:2|二|ふた|3|三)人)`, "iu").test(plainText(channel.description));
}

/** 这一集是请了这个人来，不只是提到名字、放了他的歌、聊他的新专辑。 */
export function isGuestIn(episode: Pick<Episode, "rawTitle" | "title" | "description">, name: string): boolean {
  if (episode.title.guest != null && includesName(episode.title.guest, name)) return true;
  const person = nameRule(name);
  const title = episode.rawTitle.normalize("NFKC");
  // 「…さんが登場」「…さんを迎えて」；「…の新曲」「…ANN出演」说的是别的事。
  const comes = `${person}${HONORIFIC}(?:\\s*|\\s*[がをにとも、&・!\\s][^\\n。「」『』の]{0,8})(?:登場|出演|迎え|来[店訪]|対談|に(?:聞|訊|伺)|が語|と語|ゲスト(?!\\s*[:：に]))`;
  const asGuest = (gap: number) => `(?<!来週の|次回の|先週の|前回の)(?:ゲスト|GUEST)[^\\n。!?/」』]{0,${gap}}${person}`;
  if (new RegExp(`${asGuest(24)}|(?:with|対談|コメンテーター)[^。!?/」』]{0,16}${person}|${comes}|[×✕]\\s*${person}|${person}${HONORIFIC}\\s*[×✕]|^\\s*${person}(?:さん|氏|様)(?:$|[_(\\s]|第|前編|後編)|^\\s*${person}\\s*(?:$|\\(|第|前編|後編)`, "iu").test(title)) return true;
  // 标题写明了嘉宾是别人。
  if (/ゲスト|GUEST/iu.test(title) && !new RegExp(person, "iu").test(title)) return false;
  return new RegExp(`${asGuest(30)}|${comes}`, "iu").test(plainText(episode.description ?? ""));
}

const personPodcasts = new Map<string, Promise<PersonPodcasts>>();
/** 同一个播客里有这么多集的标题，名字前后的字都一样（「吉田明世のTRAD日誌」）：是他自己的固定栏目。 */
const REGULAR_EPISODES = 3;

/** 标题里名字和它前后的几个字；写在『』「」【】里的是歌名、节目名、话题，不算。没写名字的为 null。 */
function cornerOf(episode: Episode, name: string): string | null {
  const match = new RegExp(`.{0,2}${nameRule(name)}(?!さん).{1,3}`, "iu").exec(episode.rawTitle.normalize("NFKC").replace(/『[^』]*』|【[^】]*】|「[^」]*」/gu, " "));
  return match == null ? null : `${episode.channelId}|${match[0].replace(/\d+/gu, "0")}`;
}

/** 固定节目最多看这么多档挂着哪些播客。 */
const MAX_SHOWS = 5;

/** 一个人主持的播客、做客的那几集。[shows] 是他前后一周的节目：固定节目的播客也算他的。 */
export function fetchPersonPodcasts(name: string, shows: readonly PersonShow[]): Promise<PersonPodcasts> {
  return remember(personPodcasts, nameKey(name), async () => {
    const regular = shows.filter((show) => !show.guest).slice(0, MAX_SHOWS);
    const [found, ...linked] = await Promise.all([
      searchNamed(name),
      ...regular.map(async (show) => {
        const last = show.airings[show.airings.length - 1];
        const seasonId = (await fetchRecord(last.stationId, last.startAt).catch(() => null))?.seasonId;
        return seasonId == null ? [] : (await fetchSeasonChannels(seasonId).catch(() => null)) ?? [];
      }),
    ]);
    const guested = found.episodes.filter((episode) => isGuestIn(episode, name)).sort((a, b) => b.publishedAt - a.publishedAt);
    const corners = new Map<string, number>();
    for (const episode of found.episodes) {
      const corner = guested.includes(episode) ? null : cornerOf(episode, name);
      if (corner != null) corners.set(corner, (corners.get(corner) ?? 0) + 1);
    }
    const withCorner = [...new Set([...corners].filter(([, count]) => count >= REGULAR_EPISODES).map(([corner]) => corner.split("|")[0]))];
    const known = unique([...found.channels.filter((channel) => hostsChannel(channel, name)), ...linked.flat()], (channel) => channel.id);
    const more = withCorner.filter((id) => !known.some((channel) => channel.id === id)).slice(0, 3);
    const regularIn = await Promise.all(more.map((id) => fetchChannel(id).catch(() => null)));
    const hosted = [...known, ...regularIn.filter((channel): channel is Channel => channel != null)].sort((a, b) => (b.updatedAt ?? 0) - (a.updatedAt ?? 0));
    const own = new Set(hosted.map((channel) => channel.id));
    return { hosted, guested: guested.filter((episode) => !own.has(episode.channelId)) };
  });
}
