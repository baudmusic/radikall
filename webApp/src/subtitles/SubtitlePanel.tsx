/**
 * 播放页上的字幕（回听、打开了字幕时才有；直播时要在播放页上另外打开，见 LiveSubtitlePrompt）。日文小字在上、中文大字在下，前一句淡一点留在上面；
 * 跳过的音乐段显示「♪」，还没转写到的地方显示「正在转写」。位置每 200 ms 读一次播放器的 PROGRAM-DATE-TIME。
 */
import { useEffect, useMemo, useState, useSyncExternalStore } from "react";
import type { LanguageCode } from "../types";
import { subtitleCopy } from "./copy";
import type { CueLookup, EngineStatus, ProblemKind, SubtitleEngine } from "./engine/subtitleEngine";
import { subtitlesReady } from "./providers";
import { updateSubtitleSettings, useSubtitleSettings } from "./settings";
import { useScreenWake } from "./useScreenWake";
import type { SubtitleEngineState } from "./useSubtitleEngine";

const noopSubscribe = () => () => undefined;
/** 一句结束后、下一句还没到时，最多再留这么久（不闪）。 */
const HOLD_MS = 1500;

export function SubtitlePanel({
  language,
  state,
  getPosition,
  isPlaying,
  onClose,
}: {
  language: LanguageCode;
  state: SubtitleEngineState;
  getPosition: () => number | null;
  /** 正在播放：这时字幕面板在屏幕上就保持常亮。 */
  isPlaying: boolean;
  /** 「关闭字幕」。默认是关掉设置里的开关；直播时只关这一次的直播字幕。 */
  onClose?: () => void;
}) {
  const copy = subtitleCopy(language);
  const settings = useSubtitleSettings();
  const { engine } = state;
  useScreenWake(engine != null && isPlaying, (text) => engine?.note("screen", text));
  const subscribe = useMemo(() => (engine == null ? noopSubscribe : engine.subscribe.bind(engine)), [engine]);
  const version = useSyncExternalStore(subscribe, () => engine?.version ?? 0);
  const [position, setPosition] = useState<number | null>(() => getPosition());
  const [diagOpen, setDiagOpen] = useState(false);
  const [copyState, setCopyState] = useState<"idle" | "copied" | "failed">("idle");
  const [reportText, setReportText] = useState<string | null>(null);

  useEffect(() => {
    const timer = window.setInterval(() => setPosition(getPosition()), 200);
    return () => window.clearInterval(timer);
  }, [getPosition]);

  const lookup: CueLookup | null = useMemo(
    () => (engine == null || position == null ? null : engine.lookup(position)),
    // version 变了说明有新字幕或新译文。
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [engine, position, version],
  );

  let cue = lookup?.cue ?? null;
  let previous = lookup?.previous ?? null;
  if (cue == null && previous != null && position != null && position - previous.end < HOLD_MS && lookup?.music == null) {
    cue = previous;
    previous = null;
  }

  const statusText = !subtitlesReady(settings) ? copy.needKey : describeStatus(copy, state, engine?.status ?? null);
  const errorPhase = engine?.status.phase === "error";
  // 转写正常、只是翻译出了问题：状态那一行改说这个，字幕先显示日文。
  const translateProblem = errorPhase ? null : engine?.translateProblem ?? null;

  async function copyReport() {
    if (engine == null) return;
    const text = engine.report();
    setReportText(text);
    try {
      await navigator.clipboard.writeText(text);
      setCopyState("copied");
    } catch {
      setCopyState("failed");
    }
  }

  return (
    <section className="subtitle-panel" aria-label={copy.panelTitle}>
      <header className="subtitle-head">
        <h2 className="section-title">
          {copy.panelTitle}
          <span className="subtitle-beta">{copy.beta}</span>
        </h2>
        <span className={`subtitle-status ${errorPhase || translateProblem != null ? "error" : ""}`}>
          {translateProblem != null ? copy.translateProblem(describeProblem(copy, translateProblem.kind, translateProblem.detail)) : statusText}
        </span>
        <div className="subtitle-actions">
          <button type="button" className="subtitle-link" aria-expanded={diagOpen} onClick={() => setDiagOpen((open) => !open)}>
            {copy.diagnostics}
          </button>
          <button type="button" className="subtitle-link" onClick={onClose ?? (() => updateSubtitleSettings({ enabled: false }))}>
            {copy.close}
          </button>
        </div>
      </header>

      <div className="subtitle-stage" aria-live="polite">
        {previous != null && previous.id !== cue?.id ? (
          <p key={`p${previous.id}`} className="subtitle-previous">{previous.zh ?? previous.ja}</p>
        ) : null}
        {cue != null ? (
          <div key={cue.id} className="subtitle-current appear">
            {settings.showJapanese ? <p className="subtitle-ja" lang="ja">{cue.ja}</p> : null}
            <p className="subtitle-zh" lang="zh-CN">{cue.zh ?? (cue.zhState === "error" ? "" : "…")}</p>
          </div>
        ) : lookup?.music != null ? (
          <p className="subtitle-music appear">{copy.music}</p>
        ) : engine != null && lookup != null && !lookup.covered && !errorPhase ? (
          <p className="subtitle-waiting">{copy.waiting}</p>
        ) : lookup?.failed ? (
          <p className="subtitle-waiting">{copy.chunkFailed}</p>
        ) : null}
      </div>

      {diagOpen ? (
        <div className="subtitle-diag">
          {engine != null ? engine.diag.summary().map((line) => <p key={line}>{line}</p>) : <p>{statusText}</p>}
          {translateProblem != null ? <p className="subtitle-diag-error">{translateProblem.detail}</p> : null}
          {engine?.status.detail ? <p className="subtitle-diag-error">{engine.status.detail}</p> : null}
          <div className="subtitle-diag-actions">
            <button type="button" className="settings-button" onClick={() => void copyReport()} disabled={engine == null}>
              {copyState === "copied" ? copy.copied : copy.copyReport}
            </button>
            <label className="subtitle-check">
              <input type="checkbox" checked={settings.showJapanese} onChange={(event) => updateSubtitleSettings({ showJapanese: event.target.checked })} />
              {copy.showJapanese}
            </label>
          </div>
          {copyState === "failed" && reportText != null ? (
            <>
              <p>{copy.copyFailed}</p>
              <textarea className="subtitle-report" readOnly value={reportText} onFocus={(event) => event.currentTarget.select()} />
            </>
          ) : null}
        </div>
      ) : null}
    </section>
  );
}

/**
 * 直播时字幕不自动开：声音要跟着晚一点，而且直播一开就是几个小时，费用一直在走。在这里点一下才开，
 * 只管这一次打开的页面。
 */
export function LiveSubtitlePrompt({ language, onOpen }: { language: LanguageCode; onOpen: () => void }) {
  const copy = subtitleCopy(language);
  return (
    <section className="subtitle-panel subtitle-live-prompt" aria-label={copy.liveTitle}>
      <div>
        <h2 className="section-title">
          {copy.liveTitle}
          <span className="subtitle-beta">{copy.beta}</span>
        </h2>
        <p>{copy.liveNote}</p>
      </div>
      <button type="button" className="settings-button" onClick={onOpen}>
        {copy.liveOpen}
      </button>
    </section>
  );
}

function describeStatus(copy: ReturnType<typeof subtitleCopy>, state: SubtitleEngineState, status: EngineStatus | null): string {
  if (state.loadError != null) return state.loadError;
  if (state.loading || status == null) return copy.status.loading;
  switch (status.phase) {
    case "starting":
      return copy.status.starting;
    case "model":
      return copy.status.model(Math.round((status.progress ?? 0) * 100));
    case "working":
      return copy.status.working;
    case "live":
      return copy.status.live;
    case "ahead":
      return copy.status.ahead(formatAhead(status.aheadMs ?? 0));
    case "paused":
      return copy.status.paused;
    case "done":
      return copy.status.done;
    case "error":
      return describeProblem(copy, status.error ?? "other", status.detail);
    default:
      return "";
  }
}

/** 服务拒绝时把它的原话也带上（多半写着是模型名不对还是别的），其他几种一句话就说清了。 */
function describeProblem(copy: ReturnType<typeof subtitleCopy>, kind: ProblemKind, detail?: string): string {
  return kind === "rejected" && detail ? `${copy.errors.rejected}（${detail.replace(/^\w*Error: /, "")}）` : copy.errors[kind];
}

function formatAhead(ms: number): string {
  const seconds = Math.round(ms / 1000);
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`;
}
