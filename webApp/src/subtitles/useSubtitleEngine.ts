/**
 * 打开字幕、正在回听（或者直播时在播放页上打开了直播字幕）、转写和翻译都有可用的服务（硅基流动 key，或高级里的自定义）时才 import 字幕引擎（单独一个 chunk）并启动；
 * 任何一项不满足就停掉。引擎按「这一档节目 + 服务设置」建，换节目或改设置就换一个（术语表也随之重来）；
 * 直播按电台建，节目换档时引擎自己换术语表，字幕不断。
 */
import { useEffect, useRef, useState } from "react";
import type { ProgramEntry, TimefreeSessionResponse } from "../types";
import type { LiveOptions, SubtitleEngine } from "./engine/subtitleEngine";
import type { Provider } from "./providers";

export interface SubtitleEngineParams {
  active: boolean;
  /** 转写、翻译各用哪家（resolveProviders 的结果）；缺一个就不启动。 */
  asr: Provider | null;
  mt: Provider | null;
  /** 回听的那一档；直播时是现在的节目（还不知道的话，起止时间留空）。 */
  program: ProgramEntry | null;
  /** 有就是直播。 */
  live: LiveOptions | null;
  stationName: string;
  preferredAreaId: string;
  isPlaying: boolean;
  getPosition: () => number | null;
  getPlayerSession: () => TimefreeSessionResponse | null;
}

export interface SubtitleEngineState {
  engine: SubtitleEngine | null;
  /** 正在下载字幕模块（引擎 chunk）。 */
  loading: boolean;
  loadError: string | null;
}

export function useSubtitleEngine(params: SubtitleEngineParams): SubtitleEngineState {
  const { active, asr, mt, program, stationName, preferredAreaId, isPlaying } = params;
  // 服务设置按内容比较（每次渲染都是新对象）。
  const providersKey = asr != null && mt != null ? JSON.stringify([asr, mt]) : null;
  const providersRef = useRef({ asr, mt });
  providersRef.current = { asr, mt };
  const getPositionRef = useRef(params.getPosition);
  getPositionRef.current = params.getPosition;
  const getSessionRef = useRef(params.getPlayerSession);
  getSessionRef.current = params.getPlayerSession;
  const [state, setState] = useState<SubtitleEngineState>({ engine: null, loading: false, loadError: null });
  const isLive = params.live != null;
  const liveRef = useRef(params.live);
  liveRef.current = params.live;
  const programKey = program == null ? null : isLive ? `live:${program.stationId}` : `${program.stationId}:${program.startAt}:${program.endAt}`;
  const programRef = useRef(program);
  programRef.current = program;

  useEffect(() => {
    const currentProgram = programRef.current;
    const { asr: asrProvider, mt: mtProvider } = providersRef.current;
    if (!active || currentProgram == null || providersKey == null || asrProvider == null || mtProvider == null) {
      setState({ engine: null, loading: false, loadError: null });
      return;
    }
    let cancelled = false;
    let engine: SubtitleEngine | null = null;
    setState({ engine: null, loading: true, loadError: null });
    import("./engine/subtitleEngine").then(
      (module) => {
        if (cancelled) return;
        engine = module.createSubtitleEngine({
          asr: asrProvider,
          mt: mtProvider,
          program: currentProgram,
          live: isLive
            ? {
                getSession: () => liveRef.current?.getSession() ?? null,
                getProgram: (atMs) => liveRef.current?.getProgram(atMs) ?? null,
                holdBack: (ms) => liveRef.current?.holdBack(ms),
              }
            : undefined,
          stationName,
          preferredAreaId,
          getPosition: () => getPositionRef.current(),
          getPlayerSession: () => getSessionRef.current(),
        });
        setState({ engine, loading: false, loadError: null });
        // 开发时方便在控制台里看引擎状态（构建后没有）。
        if (import.meta.env.DEV) (window as unknown as { __subtitles?: SubtitleEngine }).__subtitles = engine;
      },
      (error: Error) => {
        if (!cancelled) setState({ engine: null, loading: false, loadError: error.message });
      },
    );
    return () => {
      cancelled = true;
      engine?.stop();
    };
    // programKey 代表 program（只在换节目时重建）。
  }, [active, providersKey, programKey, isLive, stationName, preferredAreaId]);

  useEffect(() => {
    state.engine?.setPlaying(isPlaying);
  }, [isPlaying, state.engine]);

  return state;
}
