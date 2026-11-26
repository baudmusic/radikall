import { useEffect, useState } from "react";
import { api } from "../api/client";
import type { ProgramEntry } from "../types";

const cache = new Map<string, ProgramEntry>();

/**
 * 回听那一档的完整信息（简介、info）：节目表为了小只带一小段简介、不带 info，
 * 回听页的「关于本节目」单独取一次。stationId 或 startAt 为 null 时不取。取不到时为 null。
 */
export function useProgramDetail(stationId: string | null, startAt: string | null): { program: ProgramEntry | null; loading: boolean } {
  const key = stationId != null && startAt != null ? `${stationId}@${startAt}` : null;
  const [state, setState] = useState<{ key: string | null; program: ProgramEntry | null; loading: boolean }>(() => ({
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
    api
      .getProgramDetail(stationId, startAt)
      .then((program) => {
        cache.set(key, program);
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
