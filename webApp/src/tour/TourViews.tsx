import { useEffect, useRef, useState } from "react";
import type { CSSProperties, KeyboardEvent, ReactNode } from "react";
import { BellIcon, StarIcon, XIcon } from "../sections/icons";
import { PlayIcon } from "../nowPlaying/icons";
import type { TourCopy } from "./tourCopy";
import type { ActiveTip, TipId } from "./useTour";

/*
 * 新版导览的三种样子（canvas「第七轮 · 新版导览」）：
 * - WelcomeTour：欢迎页。手机整页；桌面是窗口中间一张卡片，背后虚化（不压灰）。
 * - TourTipLayer：挂在目标旁边的小纸条（胡粉卡片 + 墨色细框，标题前一个韓紅花小点），目标上一圈呼吸圈。
 * - SearchHint：搜索页里写在页面上的提示（不浮起来），搜过一次或点 ✕ 就不再出现。
 */

export function WelcomeTour({ copy, wide, onClose }: { copy: TourCopy; wide: boolean; onClose: () => void }) {
  const [leaving, setLeaving] = useState(false);
  // 打开时把焦点放进这一页（读屏从标题开始读，Tab 先到「开始收听」），但不在按钮上画焦点框。
  const cardRef = useRef<HTMLDivElement | null>(null);
  useEffect(() => cardRef.current?.focus({ preventScroll: true }), []);
  const close = () => {
    if (leaving) return;
    setLeaving(true);
    window.setTimeout(onClose, 200);
  };
  const items: Array<[ReactNode, string, string]> = [
    [<LiveDemo key="live" copy={copy} />, copy.welcomeLiveTitle, copy.welcomeLiveBody],
    [<SongDemo key="song" />, copy.welcomeSongTitle, copy.welcomeSongBody],
    [<SearchDemo key="search" />, copy.welcomeSearchTitle, copy.welcomeSearchBody],
    [<LibraryDemo key="library" copy={copy} />, copy.welcomeLibraryTitle, copy.welcomeLibraryBody],
  ];
  return (
    <div
      className={`welcome-tour ${wide ? "wide" : ""} ${leaving ? "leaving" : ""}`}
      role="dialog"
      aria-modal="true"
      aria-labelledby="welcome-tour-title"
      onKeyDown={(event: KeyboardEvent) => {
        if (event.key === "Escape") close();
      }}
    >
      <div ref={cardRef} className="welcome-card" tabIndex={-1}>
        <img className="welcome-logo" src="/logo3.png" alt="Radikall" />
        <h1 id="welcome-tour-title" className="welcome-title">{copy.welcomeTitle}</h1>
        <p className="welcome-subtitle">{copy.welcomeSubtitle}</p>
        <div className="welcome-list">
          {items.map(([demo, title, body], index) => (
            <div key={title} className="welcome-item" style={{ "--d": `${120 + index * 60}ms` } as CSSProperties}>
              {demo}
              <div className="welcome-item-x">
                <h2>{title}</h2>
                <p>{body}</p>
              </div>
            </div>
          ))}
        </div>
        <div className="welcome-foot">
          <button type="button" className="welcome-start" onClick={close}>
            {copy.welcomeStart}
          </button>
          <p className="welcome-again">{copy.welcomeAgain}</p>
        </div>
      </div>
    </div>
  );
}

/** 蓝色舞台上的小进度条：圆点往回拖，舞台变成韓紅花；拖回来又变蓝。 */
function LiveDemo({ copy }: { copy: TourCopy }) {
  return (
    <div className="wdemo wdemo-live" aria-hidden="true">
      <span className="wd-label a">{copy.demoLive}</span>
      <span className="wd-label b">{copy.demoReplay}</span>
      <span className="wd-track" />
      <span className="wd-fill" />
      <span className="wd-thumb" />
    </div>
  );
}

/** 日志里的一行：▶ 被点一下。 */
function SongDemo() {
  return (
    <div className="wdemo wdemo-song framed" aria-hidden="true">
      <span className="wd-time tnum">11:21</span>
      <span className="wd-name">晴天</span>
      <span className="wd-artist">JAY CHOU</span>
      <span className="wd-play">
        <PlayIcon size={11} />
      </span>
      <span className="wd-tap" />
    </div>
  );
}

/** 搜索框里「山下达郎」换成日文写法「山下達郎」，下面出来结果。 */
function SearchDemo() {
  return (
    <div className="wdemo wdemo-search framed" aria-hidden="true">
      <span className="wd-pill">
        <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round">
          <circle cx="11" cy="11" r="6.5" />
          <path d="M16 16l4.5 4.5" />
        </svg>
        <span className="wd-q q1">山下达郎</span>
        <span className="wd-q q2">山下達郎</span>
      </span>
      <span className="wd-result">
        サンデー・ソングブック
        <span>TOKYO FM</span>
      </span>
    </div>
  );
}

/** ☆ 和铃铛亮起来，底下的分区导航停在「我的」。 */
function LibraryDemo({ copy }: { copy: TourCopy }) {
  return (
    <div className="wdemo wdemo-library framed" aria-hidden="true">
      <span className="wd-icons">
        <span className="wd-ic star">
          <StarIcon on={false} size={16} />
          <span className="on">
            <StarIcon on size={16} />
          </span>
        </span>
        <span className="wd-ic bell">
          <BellIcon on={false} size={16} />
          <span className="on">
            <BellIcon on size={16} />
          </span>
        </span>
      </span>
      {/* 英文这种长标签字再小一号（和 Compose 的 LibraryDemo 同一个规则）。 */}
      <span className={`wd-tabs ${copy.demoTabs.join("").length > 12 ? "small" : ""}`}>
        <span>{copy.demoTabs[0]}</span>
        <span>{copy.demoTabs[1]}</span>
        <span className="me">{copy.demoTabs[2]}</span>
      </span>
    </div>
  );
}

interface TipText {
  title: string;
  body: string;
  /** 目标在蓝色 / 红色舞台上（呼吸圈用胡粉）还是在页面上（用瑠璃）。 */
  onStage: boolean;
  finger: "tap" | "hold" | null;
}

function tipText(id: TipId, copy: TourCopy, touch: boolean, target: HTMLElement): TipText {
  switch (id) {
    case "scrub":
      return { title: copy.scrubTitle, body: touch ? copy.scrubBodyTouch : copy.scrubBodyMouse, onStage: true, finger: null };
    case "replay":
      return { title: copy.replayTitle, body: copy.replayBody, onStage: true, finger: null };
    case "log":
      // 还没放过歌（整档在说话、刚开播）时挂在节目旁的 ▶ 上，说的是「从这一档开头听」。
      return target.dataset.tourVariant === "program"
        ? { title: copy.logProgramTitle, body: copy.logProgramBody, onStage: false, finger: touch ? "tap" : null }
        : { title: copy.logTitle, body: copy.logBody, onStage: false, finger: touch ? "tap" : null };
    case "mineHold":
      return { title: touch ? copy.holdTitleTouch : copy.holdTitleMouse, body: copy.holdBody, onStage: false, finger: touch ? "hold" : null };
  }
}

const GAP = 14;
const EDGE = 12;

/** 挂在目标旁边的小纸条：放得下就在目标下面，否则在上面；每一帧跟着目标走（播放页拖动、页面滚动时不脱开）。 */
export function TourTipLayer({ tip, copy, touch, onDismiss }: { tip: ActiveTip | null; copy: TourCopy; touch: boolean; onDismiss: () => void }) {
  if (tip == null) return null;
  return <TipBubble key={`${tip.id}`} tip={tip} copy={copy} touch={touch} onDismiss={onDismiss} />;
}

function TipBubble({ tip, copy, touch, onDismiss }: { tip: ActiveTip; copy: TourCopy; touch: boolean; onDismiss: () => void }) {
  const boxRef = useRef<HTMLDivElement | null>(null);
  const ringRef = useRef<HTMLSpanElement | null>(null);
  const fingerRef = useRef<HTMLSpanElement | null>(null);
  const text = tipText(tip.id, copy, touch, tip.target);

  useEffect(() => {
    let frame = 0;
    const radius = (() => {
      const value = window.getComputedStyle(tip.target).borderTopLeftRadius;
      return value.endsWith("%") ? "999px" : `${(Number.parseFloat(value) || 0) + 6}px`;
    })();
    const place = () => {
      const box = boxRef.current;
      if (box != null) {
        const rect = tip.target.getBoundingClientRect();
        const width = box.offsetWidth;
        const height = box.offsetHeight;
        const viewportWidth = window.innerWidth;
        const viewportHeight = window.innerHeight;
        const centerX = rect.left + rect.width / 2;
        const below = rect.bottom + GAP + height <= viewportHeight - EDGE || rect.top - GAP - height < EDGE;
        const top = below ? rect.bottom + GAP : rect.top - GAP - height;
        const left = Math.min(Math.max(centerX - width / 2, EDGE), viewportWidth - EDGE - width);
        const arrow = Math.min(Math.max(centerX - left - 6, 14), width - 26);
        box.style.transform = `translate(${left.toFixed(1)}px, ${top.toFixed(1)}px)`;
        box.style.setProperty("--ax", `${arrow.toFixed(1)}px`);
        box.dataset.side = below ? "below" : "above";
        const ring = ringRef.current;
        if (ring != null) {
          ring.style.transform = `translate(${(rect.left - 6).toFixed(1)}px, ${(rect.top - 6).toFixed(1)}px)`;
          ring.style.width = `${rect.width + 12}px`;
          ring.style.height = `${rect.height + 12}px`;
          ring.style.borderRadius = radius;
        }
        const finger = fingerRef.current;
        if (finger != null) {
          finger.style.transform = `translate(${(centerX - 22).toFixed(1)}px, ${(rect.top + rect.height / 2 - 22).toFixed(1)}px)`;
        }
      }
      frame = window.requestAnimationFrame(place);
    };
    place();
    return () => window.cancelAnimationFrame(frame);
  }, [tip]);

  // 点别处（包括真的去做那个动作）就收起；不拦这次点击，该干什么照样干什么。
  useEffect(() => {
    const handle = (event: PointerEvent) => {
      if (boxRef.current?.contains(event.target as Node)) return;
      onDismiss();
    };
    document.addEventListener("pointerdown", handle, true);
    return () => document.removeEventListener("pointerdown", handle, true);
  }, [onDismiss]);

  return (
    <div className="tour-layer">
      <span ref={ringRef} className={`tour-ring ${text.onStage ? "on-stage" : ""}`} aria-hidden="true" />
      {text.finger != null ? (
        <span ref={fingerRef} className="tour-finger-anchor" aria-hidden="true">
          <span className={`tour-finger ${text.finger}`} />
          {text.finger === "hold" ? <span className="tour-hold" /> : null}
        </span>
      ) : null}
      <div ref={boxRef} className="tour-tip" role="status" aria-live="polite">
        <div className="tour-tip-in">
          <strong className="tour-tip-title">{text.title}</strong>
          <p className="tour-tip-body">{text.body}</p>
          <div className="tour-tip-actions">
            <button type="button" className="tour-tip-ok" onClick={onDismiss}>
              {copy.gotIt}
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}

/** 搜索页还没输入时的提示：写在页面里，点例子就搜，搜过一次或点 ✕ 以后不再出现。 */
export function SearchHint({ copy, onTry, onClose }: { copy: TourCopy; onTry: (query: string) => void; onClose: () => void }) {
  return (
    <section className="search-hint appear" aria-label={copy.searchHintTitle}>
      <h2 className="search-hint-title">{copy.searchHintTitle}</h2>
      <p className="search-hint-body">{copy.searchHintBody}</p>
      <div className="chip-row">
        {copy.searchHintExamples.map((example) => (
          <button key={example} type="button" className="query-chip search-hint-chip" onClick={() => onTry(example)}>
            {example}
          </button>
        ))}
      </div>
      <button type="button" className="search-hint-close" aria-label={copy.closeHint} onClick={onClose}>
        <XIcon size={13} />
      </button>
    </section>
  );
}
