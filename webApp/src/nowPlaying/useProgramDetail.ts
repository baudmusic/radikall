import { useEffect, useState } from "react";
import { api } from "../api/client";
import { fetchRecord } from "../chapters/radikoContent";
import { slideDone } from "../slide";
import type { ProgramText } from "./programText";

const cache = new Map<string, ProgramText>();

/** 直接问 radiko（两段合起来和 Worker 给的一字不差，12-23 对过 14 档）；它没有登记时再问 Worker。 */
async function load(stationId: string, startAt: string): Promise<ProgramText> {
  const record = await fetchRecord(stationId, startAt).catch(() => null);
  if (record != null) return { description: record.summary, info: record.description || null, url: record.url };
  return api.getProgramDetail(stationId, startAt);
}

/**
 * 一档节目的完整简介：节目表为了小只带一小段，打开详情、回听时单独取一次。
 * stationId 或 startAt 为 null 时不取。取不到时为 null。
 */
export function useProgramDetail(stationId: string | null, startAt: string | null): { program: ProgramText | null; loading: boolean } {
  const key = stationId != null && startAt != null ? `${stationId}@${startAt}` : null;
  const [state, setState] = useState<{ key: string | null; program: ProgramText | null; loading: boolean }>(() => ({
    key,
    program: key != null ? cache.get(key) ?? null : null,
    loading: key != null && !cache.has(key),
  }));

  useEffect(() => {
    if (key == null || stationId == null || startAt == null) {
      setState({ key, program: null, loading: false });
      return;
    }
    const cached = cache.get(key);
    if (cached) {
      setState({ key, program: cached, loading: false });
      return;
    }
    setState({ key, program: null, loading: true });
    let cancelled = false;
    load(stationId, startAt)
      .then(async (program) => {
        cache.set(key, program);
        await slideDone();
        if (!cancelled) setState({ key, program, loading: false });
      })
      .catch(() => {
        if (!cancelled) setState({ key, program: null, loading: false });
      });
    return () => {
      cancelled = true;
    };
  }, [key, stationId, startAt]);

  return state.key === key ? { program: state.program, loading: state.loading } : { program: null, loading: key != null };
}
