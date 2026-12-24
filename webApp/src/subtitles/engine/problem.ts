/** 转写、翻译服务出的错分成哪几类（回听、直播的字幕引擎和播客的共用）。 */
import { ApiError } from "./siliconflow";

export type ProblemKind = "nokey" | "key" | "balance" | "limit" | "rejected" | "network" | "other";

export function problemKind(error: unknown): ProblemKind {
  if (!(error instanceof ApiError)) return "other";
  if (error.kind === "network") return "network";
  if (error.status === 401 || error.status === 403) return "key";
  if (error.status === 402) return "balance";
  if (error.status === 429) return "limit";
  return error.status >= 400 && error.status < 500 ? "rejected" : "other";
}

/** 过一会再试可能就好了的。 */
export const isTransient = (kind: ProblemKind): boolean => kind === "network" || kind === "limit" || kind === "other";
