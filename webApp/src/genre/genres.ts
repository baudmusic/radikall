import type { LanguageCode } from "../types";

/**
 * 面板上印的字：什么节目、谁在说。radiko 给每档节目标的两套类型（节目表里的 <genre>），意思相近的并在一起。
 * 顺序和每段的长短按 [usual] 排：东京 2026-12 的一周里各有多少档。写死在这里，面板就像印好的，数据到了也不会挪动。
 */
export type Axis = "type" | "host";

type Five = [zhCN: string, zhTW: string, en: string, ja: string, ko: string];
const INDEX: Record<LanguageCode, number> = { "zh-CN": 0, "zh-TW": 1, en: 2, ja: 3, ko: 4 };

export interface Genre {
  id: string;
  /** radiko 的编号。 */
  codes: readonly string[];
  name: Five;
  /** 面板上地方小，印短一点的。 */
  short?: Five;
  usual: number;
}

/** 官方没标类型的也不能丢。 */
export const OTHER = "other";

const TYPES: readonly Genre[] = [
  { id: "talk", codes: ["P007"], usual: 356, name: ["聊天", "聊天", "Talk", "トーク", "토크"] },
  { id: "music", codes: ["P005"], usual: 312, name: ["音乐", "音樂", "Music", "音楽", "음악"] },
  { id: "variety", codes: ["P006"], usual: 137, name: ["综艺", "綜藝", "Variety", "バラエティ", "버라이어티"] },
  { id: "info", codes: ["P003"], usual: 70, name: ["资讯", "資訊", "Info", "情報", "정보"] },
  { id: "news", codes: ["P001"], usual: 47, name: ["新闻", "新聞", "News", "ニュース・天気・交通", "뉴스"], short: ["新闻", "新聞", "News", "ニュース", "뉴스"] },
  { id: "anime", codes: ["P008"], usual: 38, name: ["动漫", "動漫", "Anime", "アニラジ", "애니"] },
  { id: "culture", codes: ["P015", "P012"], usual: 37, name: ["知识", "知識", "Learning", "教養・趣味", "교양"], short: ["知识", "知識", "Learning", "教養", "교양"] },
  { id: "life", codes: ["P021"], usual: 26, name: ["生活", "生活", "Lifestyle", "ライフスタイル", "라이프스타일"], short: ["生活", "生活", "Life", "暮らし", "생활"] },
  { id: "money", codes: ["P013", "P020"], usual: 21, name: ["经济", "經濟", "Business", "経済・投資", "경제"], short: ["经济", "經濟", "Business", "経済", "경제"] },
  { id: "shopping", codes: ["P018"], usual: 21, name: ["购物", "購物", "Shopping", "ショッピング", "쇼핑"], short: ["购物", "購物", "Shopping", "通販", "쇼핑"] },
  { id: "sports", codes: ["P002"], usual: 19, name: ["体育", "體育", "Sports", "スポーツ", "스포츠"] },
  { id: "racing", codes: ["P019"], usual: 16, name: ["赛马赛艇", "賽馬賽艇", "Racing", "公営競技", "경마·경정"], short: ["赛马", "賽馬", "Racing", "競馬など", "경마"] },
  { id: "drama", codes: ["P004"], usual: 11, name: ["广播剧", "廣播劇", "Drama", "ドラマ", "드라마"] },
  { id: "faith", codes: ["P016"], usual: 7, name: ["宗教", "宗教", "Religion", "宗教", "종교"] },
  { id: "health", codes: ["P017", "P010", "P011"], usual: 6, name: ["健康", "健康", "Health", "健康・医療・福祉", "건강"], short: ["健康", "健康", "Health", "健康", "건강"] },
  { id: "documentary", codes: ["P009"], usual: 3, name: ["纪实", "紀實", "Documentary", "ドキュメンタリー", "다큐멘터리"], short: ["纪实", "紀實", "Docs", "記録", "다큐"] },
  { id: "rakugo", codes: ["P014"], usual: 2, name: ["落语", "落語", "Rakugo", "落語", "라쿠고"] },
  { id: "film", codes: ["P022"], usual: 2, name: ["电影", "電影", "Film", "映画", "영화"] },
  { id: OTHER, codes: [], usual: 261, name: ["其它", "其他", "Other", "その他", "기타"] },
];

const HOSTS: readonly Genre[] = [
  { id: "musician", codes: ["C004"], usual: 200, name: ["音乐人", "音樂人", "Musicians", "ミュージシャン", "뮤지션"], short: ["音乐人", "音樂人", "Musicians", "音楽家", "뮤지션"] },
  { id: "talent", codes: ["C010"], usual: 128, name: ["艺人", "藝人", "TV personalities", "タレント", "방송인"], short: ["艺人", "藝人", "TV stars", "タレント", "방송인"] },
  { id: "dj", codes: ["C015"], usual: 126, name: ["电台 DJ", "電台 DJ", "Radio DJs", "ラジオDJ", "라디오 DJ"], short: ["电台 DJ", "電台 DJ", "DJs", "DJ", "DJ"] },
  { id: "announcer", codes: ["C001"], usual: 112, name: ["播音员", "播音員", "Announcers", "アナウンサー", "아나운서"], short: ["播音员", "播音員", "Announcers", "アナ", "아나운서"] },
  { id: "intellectual", codes: ["C012"], usual: 96, name: ["文化人", "文化人", "Experts", "文化人", "문화인"] },
  { id: "comedian", codes: ["C009"], usual: 93, name: ["搞笑艺人", "搞笑藝人", "Comedians", "芸人", "개그맨"] },
  { id: "idol-f", codes: ["C008"], usual: 50, name: ["女偶像", "女偶像", "Female idols", "女性アイドル", "여성 아이돌"], short: ["女偶像", "女偶像", "Idols (f)", "女性アイドル", "여성 아이돌"] },
  { id: "idol-m", codes: ["C007"], usual: 42, name: ["男偶像", "男偶像", "Male idols", "男性アイドル", "남성 아이돌"], short: ["男偶像", "男偶像", "Idols (m)", "男性アイドル", "남성 아이돌"] },
  { id: "actor", codes: ["C002"], usual: 36, name: ["男演员", "男演員", "Actors", "俳優", "배우"] },
  { id: "critic", codes: ["C014"], usual: 35, name: ["评论家", "評論家", "Critics", "評論家", "평론가"] },
  { id: "voice-f", codes: ["C006"], usual: 34, name: ["女声优", "女聲優", "Voice actresses", "女性声優", "여성 성우"], short: ["女声优", "女聲優", "Voices (f)", "女性声優", "여성 성우"] },
  { id: "voice-m", codes: ["C005"], usual: 26, name: ["男声优", "男聲優", "Voice actors", "男性声優", "남성 성우"], short: ["男声优", "男聲優", "Voices (m)", "男性声優", "남성 성우"] },
  { id: "actress", codes: ["C003"], usual: 26, name: ["女演员", "女演員", "Actresses", "女優", "여배우"] },
  { id: "athlete", codes: ["C013"], usual: 12, name: ["运动员", "運動員", "Athletes", "アスリート", "운동선수"] },
  { id: "politician", codes: ["C011"], usual: 3, name: ["政治家", "政治家", "Politicians", "政治家", "정치인"] },
];

export const GENRES: Record<Axis, readonly Genre[]> = { type: TYPES, host: HOSTS };

const byCode = (list: readonly Genre[]) => new Map(list.flatMap((genre) => genre.codes.map((code) => [code, genre.id] as const)));
const TYPE_OF = byCode(TYPES);
const HOST_OF = byCode(HOSTS);

export const typeOf = (code: string): string => TYPE_OF.get(code) ?? OTHER;
/** 没标主持人类型的为 null（只在「全部」里出现）。 */
export const hostOf = (code: string): string | null => HOST_OF.get(code) ?? null;

export const genreName = (genre: Genre, language: LanguageCode): string => genre.name[INDEX[language] ?? 2];
export const genreShort = (genre: Genre, language: LanguageCode): string => (genre.short ?? genre.name)[INDEX[language] ?? 2];
export const genreOf = (axis: Axis, id: string): Genre => GENRES[axis].find((genre) => genre.id === id) ?? GENRES[axis][0];
