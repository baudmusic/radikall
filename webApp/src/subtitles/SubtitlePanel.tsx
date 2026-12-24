/**
 * 播放页上的字幕（canvas 第八轮）：
 * - SubtitlePanel：播放页里的一块。标题行写这一段在聊什么，右边放大和 ⋯。
 * - SubtitlePage：手机上放大以后占满一页，舞台收成一条（由播放页传进来）。
 * - SubtitleWide：桌面右栏切到「字幕」。
 * - LiveSubtitlePrompt：直播时要自己打开。
 * 显示日文、中文还是都看，在 ⋯、整页字幕底下和设置里都能换，是同一个设置。
 */
import { useEffect, useRef, useState, type ReactNode } from "react";
import { useBackLayer } from "../backStack";
import { SlideSwap } from "../SlideSwap";
import type { LanguageCode } from "../types";
import { subtitleCopy } from "./copy";
import { updateSubtitleSettings, useSubtitleSettings, type SubtitleDisplay, type SubtitleTextSize } from "./settings";
import { SubtitleBoard, useEngineVersion, type SubtitleSource } from "./SubtitleBoard";

/** 这一段是谁、在聊什么（来自章节）；没有章节时标题行只写「字幕」。 */
export interface SubtitleTopic {
  who: string;
  title: string;
  imageUrl: string | null;
}

const TEXT_SIZES: readonly SubtitleTextSize[] = ["small", "medium", "large"];
export const DISPLAYS: readonly SubtitleDisplay[] = ["ja", "zh", "both"];

export function SubtitlePanel({ source, topic, onExpand }: { source: SubtitleSource; topic: SubtitleTopic | null; onExpand: (() => void) | null }) {
  const copy = subtitleCopy(source.language);
  return (
    <section className="subtitle-panel" aria-label={copy.panelTitle}>
      <header className="subtitle-head">
        <TopicLine topic={topic} fallback={copy.panelTitle} />
        {onExpand == null ? null : (
          <button type="button" className="subtitle-icon" aria-label={copy.expand} title={copy.expand} onClick={onExpand}>
            <ExpandIcon />
          </button>
        )}
        <SubtitleMenu source={source} />
      </header>
      <SubtitleBoard source={source} size="inline" />
    </section>
  );
}

function TopicLine({ topic, fallback }: { topic: SubtitleTopic | null; fallback: string }) {
  if (topic == null) return <h2 className="subtitle-topic"><strong>{fallback}</strong></h2>;
  return (
    <h2 key={topic.title} className="subtitle-topic clip1 appear">
      <strong>{topic.who}</strong>
      <span>{topic.title}</span>
    </h2>
  );
}

export function SubtitlePage({ source, topic, stage }: { source: SubtitleSource; topic: SubtitleTopic | null; stage: ReactNode }) {
  const copy = subtitleCopy(source.language);
  return (
    // 这一页自己滚，不要触发播放页的「下拉收起」。
    <div className="subtitle-page" data-no-sheet-drag="" role="dialog" aria-label={copy.panelTitle}>
      {stage}
      {/* 摘要出现、消失（放歌时没有）、换成下一段：淡过去，下面的字幕滑着让开。 */}
      <SlideSwap id={topic?.title ?? ""} push="next" className="subtitle-page-swap">{topic == null ? null : (
        <div className="subtitle-page-topic">
          {topic.imageUrl != null ? <span className="log-face"><img src={topic.imageUrl} alt="" referrerPolicy="no-referrer" /></span> : null}
          <div>
            <strong className="clip1">{topic.who}</strong>
            <span className="clip1">{topic.title}</span>
          </div>
        </div>
      )}</SlideSwap>
      <SubtitleBoard source={source} size="page" />
      <footer className="subtitle-page-foot">
        <DisplayPicker language={source.language} />
        <TextSizePill language={source.language} />
        <span />
        <SubtitleMenu source={source} up brief />
      </footer>
    </div>
  );
}

/** 桌面右栏：放在「时间轴 / 字幕」切换的下面，右上角是选项。 */
export function SubtitleWide({ source, head, foot, compact }: {
  source: SubtitleSource;
  head: ReactNode;
  foot: ReactNode;
  /** 窗口矮、栏又窄时：字小一点，选项收进 ⋯。 */
  compact: boolean;
}) {
  const copy = subtitleCopy(source.language);
  return (
    <section className="log subtitle-wide" aria-label={copy.panelTitle}>
      <div className="log-head">
        {head}
        <div className="subtitle-wide-options">
          {compact ? null : (
            <>
              <DisplayPicker language={source.language} />
              <TextSizePill language={source.language} />
            </>
          )}
          <SubtitleMenu source={source} brief={!compact} />
        </div>
      </div>
      <SubtitleBoard source={source} size={compact ? "column" : "wide"} />
      {foot}
    </section>
  );
}

function nextSize(size: SubtitleTextSize): SubtitleTextSize {
  return TEXT_SIZES[(TEXT_SIZES.indexOf(size) + 1) % TEXT_SIZES.length];
}

/** 日文 / 中文 / 都看。 */
function DisplayPicker({ language }: { language: LanguageCode }) {
  const copy = subtitleCopy(language);
  const { display } = useSubtitleSettings();
  return (
    <div className="log-filter subtitle-display" role="group" aria-label={copy.displayTitle}>
      {DISPLAYS.map((value) => (
        <button key={value} type="button" aria-pressed={display === value} onClick={() => updateSubtitleSettings({ display: value })}>
          {copy.displays[value]}
        </button>
      ))}
    </div>
  );
}

function TextSizePill({ language }: { language: LanguageCode }) {
  const copy = subtitleCopy(language);
  const { textSize } = useSubtitleSettings();
  return (
    <button type="button" className="subtitle-pill" onClick={() => updateSubtitleSettings({ textSize: nextSize(textSize) })}>
      {copy.textSize} {copy.textSizes[textSize]}
    </button>
  );
}

/** ⋯：日文 / 中文 / 都看、字号、诊断、关闭字幕。平时用不到的都收在这里；旁边已经有前两个按钮时（brief）不再重复。 */
function SubtitleMenu({ source, up = false, brief = false }: { source: SubtitleSource; up?: boolean; brief?: boolean }) {
  const copy = subtitleCopy(source.language);
  const settings = useSubtitleSettings();
  const [open, setOpen] = useState(false);
  const [diagOpen, setDiagOpen] = useState(false);
  const rootRef = useRef<HTMLDivElement | null>(null);
  useBackLayer(open, () => setOpen(false));
  useBackLayer(diagOpen, () => setDiagOpen(false));
  useEffect(() => {
    if (!open) return;
    const outside = (event: PointerEvent) => {
      if (event.target instanceof Node && !rootRef.current?.contains(event.target)) setOpen(false);
    };
    // 菜单开着时 Esc 只关菜单，不收起播放页。
    const escape = (event: KeyboardEvent) => {
      if (event.key !== "Escape") return;
      event.stopPropagation();
      setOpen(false);
    };
    document.addEventListener("pointerdown", outside);
    document.addEventListener("keydown", escape, true);
    return () => {
      document.removeEventListener("pointerdown", outside);
      document.removeEventListener("keydown", escape, true);
    };
  }, [open]);
  return (
    <div ref={rootRef} className="subtitle-menu">
      <button type="button" className="subtitle-icon" aria-label={copy.options} title={copy.options} aria-expanded={open} onClick={() => setOpen((value) => !value)}>
        <MoreIcon />
      </button>
      {open ? (
        <div className={`subtitle-menu-list ${up ? "up" : ""}`}>
          {brief ? null : (
            <>
              {DISPLAYS.map((value) => (
                <button key={value} type="button" aria-pressed={settings.display === value} onClick={() => updateSubtitleSettings({ display: value })}>
                  <span>{copy.displays[value]}</span>
                  {settings.display === value ? <CheckIcon /> : null}
                </button>
              ))}
              <button type="button" onClick={() => updateSubtitleSettings({ textSize: nextSize(settings.textSize) })}>
                <span>{copy.textSize}</span>
                <em>{copy.textSizes[settings.textSize]}</em>
              </button>
            </>
          )}
          <button type="button" onClick={() => { setOpen(false); setDiagOpen(true); }}>
            <span>{copy.diagnostics}</span>
          </button>
          <button type="button" onClick={() => { setOpen(false); source.onClose(); }}>
            <span>{copy.close}</span>
          </button>
        </div>
      ) : null}
      {diagOpen ? <SubtitleDiagnostics source={source} onClose={() => setDiagOpen(false)} /> : null}
    </div>
  );
}

/** 诊断：出问题时看、复制给开发者。 */
function SubtitleDiagnostics({ source, onClose }: { source: SubtitleSource; onClose: () => void }) {
  const copy = subtitleCopy(source.language);
  const { engine } = source.state;
  useEngineVersion(engine);
  const [copyState, setCopyState] = useState<"idle" | "copied" | "failed">("idle");
  const [reportText, setReportText] = useState<string | null>(null);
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
    <div className="subtitle-diag" role="dialog" aria-label={copy.diagnostics}>
      <header>
        <strong>{copy.diagnostics}</strong>
        <button type="button" className="subtitle-link" onClick={onClose}>{copy.closeDiagnostics}</button>
      </header>
      {engine != null ? engine.diag.summary().map((line) => <p key={line}>{line}</p>) : <p>{source.state.loadError ?? copy.status.loading}</p>}
      {engine?.translateProblem != null ? <p className="subtitle-diag-error">{engine.translateProblem.detail}</p> : null}
      {engine?.status.detail ? <p className="subtitle-diag-error">{engine.status.detail}</p> : null}
      <button type="button" className="settings-button" onClick={() => void copyReport()} disabled={engine == null}>
        {copyState === "copied" ? copy.copied : copy.copyReport}
      </button>
      {copyState === "failed" && reportText != null ? (
        <>
          <p>{copy.copyFailed}</p>
          <textarea className="subtitle-report" readOnly value={reportText} onFocus={(event) => event.currentTarget.select()} />
        </>
      ) : null}
    </div>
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
      <h2>{copy.liveTitle}</h2>
      <p>{copy.liveNote}</p>
      <button type="button" className="subtitle-pill strong" onClick={onOpen}>{copy.liveOpen}</button>
    </section>
  );
}

const line = { fill: "none", stroke: "currentColor", strokeWidth: 1.8, strokeLinecap: "round", strokeLinejoin: "round" } as const;

function ExpandIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" aria-hidden="true" {...line}>
      <path d="M14 5h5v5M19 5l-6 6M10 19H5v-5M5 19l6-6" />
    </svg>
  );
}

function MoreIcon() {
  return (
    <svg width="20" height="20" viewBox="0 0 24 24" aria-hidden="true" fill="currentColor">
      <circle cx="5.5" cy="12" r="1.7" />
      <circle cx="12" cy="12" r="1.7" />
      <circle cx="18.5" cy="12" r="1.7" />
    </svg>
  );
}

function CheckIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" aria-hidden="true" {...line} strokeWidth={2}>
      <path d="M5 12.5l4.5 4.5L19 7.5" />
    </svg>
  );
}
