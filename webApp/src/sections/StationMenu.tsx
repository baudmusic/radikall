import { useEffect, useLayoutEffect, useRef, useState } from "react";
import type { CSSProperties, MouseEvent as ReactMouseEvent, PointerEvent as ReactPointerEvent, ReactNode } from "react";
import { broadcastClock, broadcastDayKey } from "../broadcastDay";
import type { LibraryCopy } from "../libraryCopy";
import { StationArt, StationLogo } from "../StationCard";
import { haptic } from "../touchMotion";
import type { StationProgramSlot, StationSummary } from "../types";
import { ChevronRightIcon, SmallPlayIcon, StarIcon } from "./icons";

const HOLD_MS = 420;

/**
 * 长按（触摸 420ms）或右键：打开菜单。长按松手后的那一下点击不再当成「点了格子」。
 * 手指移动超过 8px 就当成在滚动，不算长按。
 */
export function useLongPress(onLongPress: (element: HTMLElement) => void) {
  const timer = useRef<number | null>(null);
  const origin = useRef<{ x: number; y: number } | null>(null);
  const fired = useRef(false);
  const clear = () => {
    if (timer.current != null) window.clearTimeout(timer.current);
    timer.current = null;
    origin.current = null;
  };
  useEffect(() => clear, []);
  return {
    onPointerDown: (event: ReactPointerEvent<HTMLElement>) => {
      fired.current = false;
      if (event.pointerType === "mouse") return;
      const element = event.currentTarget;
      origin.current = { x: event.clientX, y: event.clientY };
      timer.current = window.setTimeout(() => {
        timer.current = null;
        fired.current = true;
        haptic();
        onLongPress(element);
      }, HOLD_MS);
    },
    onPointerMove: (event: ReactPointerEvent<HTMLElement>) => {
      const start = origin.current;
      if (start != null && Math.hypot(event.clientX - start.x, event.clientY - start.y) > 8) clear();
    },
    onPointerUp: clear,
    onPointerCancel: clear,
    onPointerLeave: clear,
    onContextMenu: (event: ReactMouseEvent<HTMLElement>) => {
      event.preventDefault();
      if (fired.current) return;
      clear();
      fired.current = true;
      onLongPress(event.currentTarget);
    },
    onClickCapture: (event: ReactMouseEvent<HTMLElement>) => {
      if (fired.current) {
        fired.current = false;
        event.preventDefault();
        event.stopPropagation();
      }
    },
  };
}

type Rect = { left: number; top: number; width: number; height: number };

/**
 * 长按弹出来的菜单（canvas「长按电台格子」「长按时间轴里的一段」）：按住的那一块浮起来（放大、带阴影），背后的页面虚化（不压灰），
 * 下面一张菜单；下面放不下时放上面。点空白处、滚动、按 Esc 收起。
 */
function MenuLayer<T extends { rect: Rect }>({
  target,
  onDismiss,
  liftClass,
  lift,
  label,
  children,
}: {
  target: T | null;
  onDismiss: () => void;
  liftClass: (target: T) => string;
  lift: (target: T) => ReactNode;
  label: (target: T) => string;
  children: (target: T, act: (run: () => void) => () => void) => ReactNode;
}) {
  const [shown, setShown] = useState<T | null>(target);
  const [stage, setStage] = useState<"opening" | "open" | "closing">("opening");
  const menuRef = useRef<HTMLDivElement | null>(null);
  const downOnBackdrop = useRef(false);
  const [place, setPlace] = useState<{ left: number; top: number; up: boolean } | null>(null);

  useEffect(() => {
    if (target != null) {
      setShown(target);
      setPlace(null);
      setStage("opening");
      const frame = window.requestAnimationFrame(() => window.requestAnimationFrame(() => setStage("open")));
      return () => window.cancelAnimationFrame(frame);
    }
    if (shown == null) return;
    setStage("closing");
    const timer = window.setTimeout(() => setShown(null), 220);
    return () => window.clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [target]);

  useEffect(() => {
    if (target == null) return;
    const close = (event: KeyboardEvent) => {
      if (event.key === "Escape") onDismiss();
    };
    const scroll = () => onDismiss();
    window.addEventListener("keydown", close);
    window.addEventListener("scroll", scroll, { passive: true });
    window.addEventListener("resize", scroll);
    return () => {
      window.removeEventListener("keydown", close);
      window.removeEventListener("scroll", scroll);
      window.removeEventListener("resize", scroll);
    };
  }, [target, onDismiss]);

  // 菜单放在按住的那一块下面；下面放不下时放上面。左边对齐，不超出屏幕。
  useLayoutEffect(() => {
    const menu = menuRef.current;
    if (shown == null || menu == null) return;
    const gap = 12;
    const width = menu.offsetWidth;
    const height = menu.offsetHeight;
    const { rect } = shown;
    const left = Math.min(Math.max(12, rect.left - 4), window.innerWidth - width - 12);
    const below = rect.top + rect.height + gap;
    const up = below + height > window.innerHeight - 12 && rect.top - gap - height > 12;
    setPlace({ left, top: up ? rect.top - gap - height : Math.min(below, window.innerHeight - height - 12), up });
  }, [shown]);

  if (shown == null) return null;
  const { rect } = shown;
  const act = (run: () => void) => () => {
    haptic();
    onDismiss();
    run();
  };
  return (
    <div className="station-menu-layer" data-stage={stage}>
      {/* 长按松手时那一下点击会落在背景上：只有在背景上按下去的点击才收起菜单。 */}
      <div
        className="station-menu-backdrop"
        onPointerDown={() => {
          downOnBackdrop.current = true;
        }}
        onClick={() => {
          if (downOnBackdrop.current) onDismiss();
          downOnBackdrop.current = false;
        }}
        onContextMenu={(event) => {
          event.preventDefault();
          onDismiss();
        }}
      />
      <div
        className={`station-menu-lift ${liftClass(shown)}`}
        style={{ left: rect.left, top: rect.top, width: rect.width, height: rect.height }}
        aria-hidden="true"
      >
        {lift(shown)}
      </div>
      <div
        ref={menuRef}
        className={`station-menu ${place?.up ? "up" : ""}`}
        role="menu"
        aria-label={label(shown)}
        style={(place ? { left: place.left, top: place.top } : { left: rect.left, top: rect.top + rect.height + 12, visibility: "hidden" }) as CSSProperties}
      >
        {children(shown, act)}
      </div>
    </div>
  );
}

export interface StationMenuTarget {
  station: StationSummary;
  rect: Rect;
  /** 按住的是「我的」里带节目图的格子（收藏的电台）：浮起来的那格也是节目图 + 台标。 */
  withArt?: boolean;
}

/** 长按电台格子：正在播什么（点了看节目详情，不用先开始播）、开始收听、收藏 / 取消收藏。 */
export function StationMenu({
  copy,
  target,
  slot,
  favorite,
  onDismiss,
  onPlay,
  onOpenProgram,
  onToggleFavorite,
}: {
  copy: LibraryCopy;
  target: StationMenuTarget | null;
  slot: StationProgramSlot | null;
  favorite: boolean;
  onDismiss: () => void;
  onPlay: (station: StationSummary) => void;
  onOpenProgram: (station: StationSummary, slot: StationProgramSlot) => void;
  onToggleFavorite: (station: StationSummary) => void;
}) {
  const range = slot != null ? `${broadcastClock(slot.startAt, broadcastDayKey(slot.startAt))}–${broadcastClock(slot.endAt, broadcastDayKey(slot.startAt))}` : null;
  return (
    <MenuLayer
      target={target}
      onDismiss={onDismiss}
      label={(shown) => shown.station.name}
      liftClass={(shown) => `logo-cell ${shown.withArt ? "art-cell" : ""}`}
      lift={(shown) => (shown.withArt ? (
        <StationArt station={shown.station} coverUrl={slot?.imageUrl ?? null} scale={1.15} />
      ) : (
        <StationLogo station={shown.station} size={{ maxW: 56, maxH: 16, area: 620 }} scale={1} />
      ))}
    >
      {({ station }, act) => (
        <>
          {slot != null ? (
            <button type="button" role="menuitem" className="station-menu-now" onClick={act(() => onOpenProgram(station, slot))}>
              <span className="station-menu-now-x">
                <span className="station-menu-now-l">{copy.nowOnAirRange(range ?? "")}</span>
                <span className="station-menu-now-t clamp2">{slot.title}</span>
                {slot.performer ? <span className="station-menu-now-m clip1">{slot.performer}</span> : null}
              </span>
              <ChevronRightIcon size={16} />
            </button>
          ) : (
            <div className="station-menu-name">{station.name}</div>
          )}
          <button type="button" role="menuitem" className="station-menu-item" onClick={act(() => onPlay(station))}>
            <SmallPlayIcon size={15} />
            {copy.listenAction}
          </button>
          <button type="button" role="menuitem" className={`station-menu-item ${favorite ? "red" : ""}`} onClick={act(() => onToggleFavorite(station))}>
            <StarIcon on={favorite} size={18} />
            {favorite ? copy.unfavoriteAction : copy.favoriteStationMenu}
          </button>
        </>
      )}
    </MenuLayer>
  );
}

export interface RowMenuItem {
  icon: ReactNode;
  label: string;
  /** 右边的小字（从几点听、多长）。 */
  note?: string;
  red?: boolean;
  run: () => void;
}

export interface RowMenuTarget {
  rect: Rect;
  /** 按住的那一行的样子，浮起来时用。 */
  html: string;
  className: string;
  label: string;
  items: RowMenuItem[];
}

/** 长按（电脑上右键）时间轴里的一行：从这里听、稍后听、分享。 */
export function RowMenu({ target, onDismiss }: { target: RowMenuTarget | null; onDismiss: () => void }) {
  return (
    <MenuLayer
      target={target}
      onDismiss={onDismiss}
      label={(shown) => shown.label}
      liftClass={() => "row-lift"}
      // 复制的是页面上已经画好的那一行（React 转义过的内容），不是外来的 HTML。
      lift={(shown) => <div className={shown.className} dangerouslySetInnerHTML={{ __html: shown.html }} />}
    >
      {(shown, act) => shown.items.map((item) => (
        <button key={item.label} type="button" role="menuitem" className={`station-menu-item ${item.red ? "red" : ""}`} onClick={act(item.run)}>
          {item.icon}
          <span className="station-menu-item-t">{item.label}</span>
          {item.note ? <span className="station-menu-item-n tnum">{item.note}</span> : null}
        </button>
      ))}
    </MenuLayer>
  );
}

export function rowMenuTarget(element: HTMLElement, label: string, items: RowMenuItem[]): RowMenuTarget {
  return { rect: rectOf(element), html: element.innerHTML, className: element.className, label, items };
}

/** 取一个元素在视口里的位置（打开菜单时记下按住的那一格）。 */
export function rectOf(element: HTMLElement): Rect {
  const r = element.getBoundingClientRect();
  return { left: r.left, top: r.top, width: r.width, height: r.height };
}
