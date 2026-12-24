/**
 * radiko 节目表 XML 的解析。首页的「现在在播」由浏览器直接取（areaNow.ts），周节目表由 Worker 取，两边用同一份。
 */
import type { AreaNowPlayingResponse, ProgramEntry } from "../types";
import { narrowAlphanumerics } from "./text";

const programRegex = /<prog\b([^>]*)>([\s\S]*?)<\/prog>/gu;
const attributeRegex = /(\w+)="([^"]*)"/gu;
const stationBlockRegex = /<station id="([^"]+)">([\s\S]*?)<\/station>/gu;

export interface AreaNowFeed {
  areaId: string;
  /** radiko 建议的刷新间隔（<ttl>，秒）。 */
  ttlSeconds: number;
  /** 每个电台按开始时间排好的「当前 + 下一档」节目，字段完整。 */
  programsByStation: Map<string, ProgramEntry[]>;
}

/** 给首页卡片用的精简版：只留标题、主持人、封面和起止时间，不带大段简介。 */
export function buildAreaNowPlayingResponse(feed: AreaNowFeed): AreaNowPlayingResponse {
  const stations: AreaNowPlayingResponse["stations"] = {};
  for (const [stationId, programs] of feed.programsByStation) {
    stations[stationId] = programs.map((program) => ({
      title: program.title,
      performer: program.performer,
      imageUrl: program.imageUrl,
      startAt: program.startAt,
      endAt: program.endAt,
    }));
  }
  return { areaId: feed.areaId, ttlSeconds: feed.ttlSeconds, stations };
}

export function parseAreaNowFeed(areaId: string, xml: string): AreaNowFeed {
  const ttlSeconds = Number.parseInt(xml.match(/<ttl>(\d+)<\/ttl>/u)?.[1] ?? "", 10);
  const programsByStation = new Map<string, ProgramEntry[]>();
  for (const [, stationId, body] of xml.matchAll(stationBlockRegex)) {
    programsByStation.set(
      stationId,
      parsePrograms(stationId, body).sort((left, right) => left.startAt.localeCompare(right.startAt)),
    );
  }
  return {
    areaId,
    ttlSeconds: Number.isFinite(ttlSeconds) && ttlSeconds > 0 ? ttlSeconds : 300,
    programsByStation,
  };
}

export function parsePrograms(stationId: string, xml: string): ProgramEntry[] {
  return [...xml.matchAll(programRegex)].map((match) => {
    const attributes = Object.fromEntries(
      [...match[1].matchAll(attributeRegex)].map((attribute) => [attribute[1], attribute[2]]),
    );
    const payload = match[2];
    const performer = extractTag(payload, "pfm");

    return {
      stationId,
      title: narrowAlphanumerics(decodeXmlText(extractTag(payload, "title") ?? "")),
      description: extractTag(payload, "desc") ?? "",
      performer: performer == null ? null : narrowAlphanumerics(decodeXmlText(performer)),
      startAt: attributes.ft ?? "",
      endAt: attributes.to ?? "",
      info: extractTag(payload, "info"),
      imageUrl: extractTag(payload, "img"),
      url: extractTag(payload, "url"),
      // 0 = 可以回听；1、2 是 radiko 标记的「不能回听」（例如部分艺人出演的节目、NHK）。缺省按可以。
      timefreeAvailable: (extractTag(payload, "ts_in_ng") ?? "0") === "0",
    } satisfies ProgramEntry;
  }).filter((program) => program.startAt !== "" && program.endAt !== "");
}

/**
 * 节目标题、主持人、歌名、艺人名是纯文本，但 radiko 会转义 & 和 '（如 `&amp;`、`&apos;`），这里还原。
 * 简介和 info 本身是转义过的 HTML，交给前端的描述处理逻辑，不在这里动。
 */
export function decodeXmlText(value: string): string {
  return value.replace(/&(#x[0-9a-f]+|#\d+|amp|lt|gt|quot|apos);/giu, (entity, body: string) => {
    const lower = body.toLowerCase();
    if (lower.startsWith("#x")) return String.fromCodePoint(Number.parseInt(lower.slice(2), 16));
    if (lower.startsWith("#")) return String.fromCodePoint(Number.parseInt(lower.slice(1), 10));
    return { amp: "&", lt: "<", gt: ">", quot: "\"", apos: "'" }[lower] ?? entity;
  });
}

function extractTag(payload: string, tag: string): string | null {
  const match = payload.match(new RegExp(`<${tag}>([\\s\\S]*?)<\\/${tag}>`, "u"));
  return match?.[1]?.trim() ?? null;
}
