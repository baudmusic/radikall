import { forwardRef, memo, startTransition, useCallback, useEffect, useImperativeHandle, useLayoutEffect, useRef, useState } from "react";
import type { CSSProperties, ReactNode } from "react";
import { broadcastClock, programStatusAt } from "../broadcastDay";
import { useImage } from "../images";
import { DAY_MINUTES, type AreaDay, type DayProgram } from "../radiko/areaDay";
import { BellIcon } from "../sections/icons";
import { StationLogo } from "../StationCard";
import type { StationSummary } from "../types";
import type { TimetableCopy } from "./copy";

/** 表格的尺寸，和 timetable.css 里的 --tt-* 是同一组数。 */
export interface GridSize {
  /** 一分钟多宽。 */
  px: number;
  /** 左边电台那一列。 */
  side: number;
  row: number;
  /** 正在播的节目够这么宽才带图。 */
  picture: number;
}

export const PHONE_SIZE: GridSize = { px: 4.4, side: 64, row: 72, picture: 250 };
export const WIDE_SIZE: GridSize = { px: 4.4, side: 176, row: 72, picture: 230 };

/** 表头（钟点那一行）的高度。 */
export const RULER = 26;
/** 十来分钟的放不下字，只画线。 */
const NO_TEXT = 40;
/** 一刻钟的只写节目名。 */
const TITLE_ONLY = 62;
/** 只画看得到的前后各三小时：一天五百来档，全画上手机滑起来会卡。 */
const AHEAD_MINUTES = 180;
/** 刚打开时先只画看得见的，入场动画放完（或者一滑）再补上两边。 */
const OPENING_MINUTES = 20;
const OPENING_MS = 1_000;
/** 滑过这么多分钟才重新算一次要画哪些。 */
const CHUNK_MINUTES = 60;
/** 露出来的只有这么窄时不带图，全留给字；再窄就不写了，免得露出半个字。 */
const SLIM = 176;
const GONE = 36;
/** 右边露出这么多，字就按露出来的宽度折行；再少就照整档的宽度排，让屏幕边挡住。 */
const FIT_RIGHT = 150;
/** 离左边这么近的先粘好：滑得快时，粘住的那一下不会晚一帧。 */
const PIN_AHEAD = 200;
/** 停下来这么久才算停稳。 */
const SETTLE_MS = 130;
const LOGO = { maxW: 48, maxH: 26, area: 860 };

export interface GridHandle {
  /** 横着滑到某一分钟（对齐在左边）。 */
  scrollTo: (minute: number, smooth: boolean) => void;
  /** 让这一档露出来；[covered] 是底下被卡片挡住的高度。 */
  reveal: (row: number, program: DayProgram, covered: number) => void;
  /** 换了日期：从那一侧滑进来。 */
  slide: (direction: 1 | -1) => void;
}

/** 正在放的那一档：直播时 startAt 为 null，就是那个台正在播的。 */
export interface PlayingKey {
  stationId: string;
  startAt: string | null;
  /** 回听到哪里了（0–1）。 */
  progress: number;
}

/** 入场：下一行比上一行晚这么久，从左边扫到右边一共这么久。 */
const ROW_STEP_MS = 26;
const SWEEP_MS = 200;
const EASE = "cubic-bezier(0.22, 1, 0.36, 1)";

const calm = () => window.matchMedia("(prefers-reduced-motion: reduce)").matches;

/**
 * 全部电台的节目表：一行一个台，时间往右走（canvas「Radikall 节目表」）。
 * 每一档下面的线就是颜色规则：红的能回听，蓝的播到现在，细线还没播，虚线不能回听；整块填色的只有正在听的那一档。
 * 拖动时字的排法不变：左边露出一截的那一档，字停在左边，这一档快走完时整块被带出去（pin）。
 * 停稳了才看要不要按露出来的宽度重新折行，换的时候新旧两版交叉淡入（fit）。
 */
export const TimetableGrid = forwardRef<GridHandle, {
  copy: TimetableCopy;
  size: GridSize;
  stations: readonly StationSummary[];
  day: AreaDay;
  loading: boolean;
  dayKey: string;
  /** 现在是这一天的第几分钟；不是今天时为 null。 */
  nowMinute: number | null;
  nowMillis: number;
  nowLabel: string;
  startMinute: number;
  selectedKey: string | null;
  playing: PlayingKey | null;
  reminderIds: ReadonlySet<string>;
  onPick: (program: DayProgram) => void;
  onStation: (station: StationSummary) => void;
  /** 每次滑动：左边是第几分钟，一屏多少分钟。 */
  onView: (minute: number, span: number) => void;
  children?: ReactNode;
}>(function TimetableGrid({
  copy, size, stations, day, loading, dayKey, nowMinute, nowMillis, nowLabel, startMinute, selectedKey, playing, reminderIds, onPick, onStation, onView, children,
}, handle) {
  const scroller = useRef<HTMLDivElement>(null);
  const body = useRef<HTMLDivElement>(null);
  const [chunk, setChunk] = useState(() => Math.floor(startMinute / CHUNK_MINUTES));
  const [span, setSpan] = useState(120);
  const [opened, setOpened] = useState(false);
  useEffect(() => {
    const timer = window.setTimeout(() => startTransition(() => setOpened(true)), OPENING_MS);
    return () => window.clearTimeout(timer);
  }, []);
  const latest = useRef({ onView, onPick, onStation, size });
  latest.current = { onView, onPick, onStation, size };

  const moving = useRef(false);

  /** 左边快要露不全的几档粘住。只换定位方式，字不重新排。 */
  const pin = useCallback(() => {
    const element = scroller.current;
    if (element == null) return;
    const left = element.scrollLeft;
    for (const cell of element.querySelectorAll<HTMLElement>(".tt-cell")) {
      const x = Number(cell.dataset.x);
      cell.toggleAttribute("data-pin", x < left + PIN_AHEAD && x + Number(cell.dataset.w) > left - PIN_AHEAD);
    }
  }, []);

  /** 字按露出来的宽度折行。[soft]：排法变了的交叉淡入，不然直接到位（还没画出来的时候）。 */
  const fit = useCallback((soft: boolean) => {
    const element = scroller.current;
    if (element == null) return;
    const left = element.scrollLeft;
    const view = element.clientWidth - latest.current.size.side;
    const changes: { cell: HTMLElement; see: string; old: HTMLElement | null; before: string }[] = [];
    for (const cell of element.querySelectorAll<HTMLElement>(".tt-cell")) {
      const x = Number(cell.dataset.x);
      const end = x + Number(cell.dataset.w);
      const visible = Math.min(end, left + view) - Math.max(x, left);
      const cutLeft = x < left - 1 && end > left + 1;
      const cutRight = end > left + view + 1 && x < left + view;
      const see = cutLeft || (cutRight && visible >= FIT_RIGHT) ? `${Math.round(visible)}px` : "";
      if (cell.style.getPropertyValue("--see") !== see) changes.push({ cell, see, old: null, before: "" });
    }
    // 先一起量、再一起改、再一起量，免得一档一档地来回重排。
    const inside = ({ cell }: { cell: HTMLElement }) => cell.querySelector<HTMLElement>(".tt-in:not([data-ghost])");
    // 每一行字有多宽：折行的地方没变，宽度就都没变，不用换。
    const range = document.createRange();
    const shape = (item: { cell: HTMLElement }) => {
      const text = inside(item);
      if (text == null) return "";
      const title = text.querySelector(".tt-title");
      const meta = text.querySelector(".tt-meta");
      if (title != null) range.selectNodeContents(title);
      const lines = title == null ? [] : [...range.getClientRects()].map((line) => Math.round(line.width));
      const cut = meta != null && meta.scrollWidth > meta.clientWidth ? meta.clientWidth : 0;
      return `${item.cell.hasAttribute("data-slim")}|${item.cell.hasAttribute("data-gone")}|${cut}|${lines.join()}`;
    };
    if (soft && !calm()) {
      for (const change of changes) {
        const text = inside(change);
        change.before = shape(change);
        change.old = text == null ? null : (text.cloneNode(true) as HTMLElement);
        if (text != null && change.old != null) change.old.style.cssText = `position:absolute;top:0;left:${text.offsetLeft}px;width:${Math.ceil(text.getBoundingClientRect().width) + 1}px;max-width:none;`;
      }
    }
    for (const { cell, see } of changes) {
      if (see === "") cell.style.removeProperty("--see");
      else cell.style.setProperty("--see", see);
      const width = see === "" ? Infinity : Number.parseInt(see, 10);
      cell.toggleAttribute("data-slim", width < SLIM);
      cell.toggleAttribute("data-gone", width < GONE);
    }
    const swapped = changes.filter((change) => change.old != null && shape(change) !== change.before);
    for (const change of swapped) {
      const ghost = change.old!;
      ghost.dataset.ghost = "";
      ghost.setAttribute("aria-hidden", "true");
      change.cell.append(ghost);
      ghost.animate([{ opacity: 1 }, { opacity: 0 }], { duration: 160, easing: "ease-out", fill: "forwards" }).finished.finally(() => ghost.remove());
      inside(change)?.animate([{ opacity: 0 }, { opacity: 1 }], { duration: 260, delay: 60, easing: "ease-out", fill: "backwards" });
    }
  }, []);

  const sync = useCallback(() => {
    const element = scroller.current;
    if (element == null) return;
    const { px, side } = latest.current.size;
    const minute = element.scrollLeft / px;
    const visible = (element.clientWidth - side) / px;
    element.style.setProperty("--tt-view", `${element.clientWidth - side}px`);
    setChunk(Math.floor(minute / CHUNK_MINUTES));
    setSpan(Math.ceil(visible / 30) * 30);
    pin();
    latest.current.onView(minute, visible);
  }, [pin]);

  // 停稳了没有：手指离开、又有一小会儿没再滑。
  const settling = useRef(0);
  const touching = useRef(false);
  const settle = useCallback(() => {
    window.clearTimeout(settling.current);
    settling.current = window.setTimeout(() => {
      if (touching.current) return;
      moving.current = false;
      fit(true);
    }, SETTLE_MS);
  }, [fit]);
  const handleScroll = () => {
    moving.current = true;
    setOpened(true);
    sync();
    settle();
  };
  useEffect(() => {
    const element = scroller.current;
    if (element == null) return;
    const down = () => {
      touching.current = true;
      setOpened(true);
    };
    const up = (event: TouchEvent) => {
      touching.current = event.touches.length > 0;
      if (!touching.current) settle();
    };
    element.addEventListener("touchstart", down, { passive: true });
    element.addEventListener("touchend", up, { passive: true });
    element.addEventListener("touchcancel", up, { passive: true });
    return () => {
      window.clearTimeout(settling.current);
      element.removeEventListener("touchstart", down);
      element.removeEventListener("touchend", up);
      element.removeEventListener("touchcancel", up);
    };
  }, [settle]);

  // 第一次画出来之前就停在开始的位置，不让人看到它滑过去。
  useLayoutEffect(() => {
    const element = scroller.current;
    if (element == null) return;
    element.scrollLeft = startMinute * size.px;
    sync();
    // 只在打开时、换了尺寸时。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [size]);
  // 新画出来的格子：滑着的时候只粘住，停着的时候按露出来的宽度排好。
  useLayoutEffect(() => {
    pin();
    if (!moving.current) fit(false);
  });

  // ───── 入场：线从左往右画出来，节目跟着滑进来；数据晚到的、换了地区的也这样进来 ─────
  const entered = useRef<{ dayKey: string; stations: ReadonlySet<string>; filled: ReadonlySet<string> } | null>(null);
  useLayoutEffect(() => {
    const element = scroller.current;
    if (element == null) return;
    const before = entered.current;
    const listed = stations.map((station) => station.id);
    const filled = listed.filter((id) => day.has(id));
    entered.current = { dayKey, stations: new Set(listed), filled: new Set(filled) };
    if (calm()) return;
    // 换日期时数据已经有了：整张表从旁边滑进来（slide），不再一格格进。
    const fresh = new Set(before == null || before.dayKey === dayKey ? filled.filter((id) => before == null || !before.filled.has(id)) : []);
    const arrivals = new Set(listed.filter((id) => before == null || !before.stations.has(id)));
    if (fresh.size === 0 && arrivals.size === 0) {
      // 只看收藏的电台：剩下的几行一起浮上来，不是突然少了一大截。
      if (before != null && before.dayKey === dayKey && before.stations.size !== listed.length) {
        body.current?.animate([{ opacity: 0, transform: "translateY(16px)" }, { opacity: 1, transform: "none" }], { duration: 360, easing: EASE });
      }
      return;
    }
    const bounds = element.getBoundingClientRect();
    const first = Math.floor(element.scrollTop / size.row);
    const last = first + Math.ceil(bounds.height / size.row);
    const left = element.scrollLeft;
    const view = element.clientWidth - size.side;
    element.querySelectorAll<HTMLElement>(".tt-row").forEach((row, index) => {
      if (index < first || index > last) return;
      const id = listed[index];
      const wait = (index - first) * ROW_STEP_MS;
      if (arrivals.has(id)) {
        row.querySelector(".tt-station > *")?.animate([{ opacity: 0, transform: "translateX(-10px)" }, { opacity: 1, transform: "none" }], { duration: 360, delay: wait, easing: EASE, fill: "backwards" });
      }
      if (!fresh.has(id)) return;
      for (const cell of row.querySelectorAll<HTMLElement>(".tt-cell")) {
        const x = Number(cell.dataset.x);
        const width = Number(cell.dataset.w);
        if (x > left + view || x + width < left) continue;
        const delay = wait + (Math.max(0, x - left) / view) * SWEEP_MS;
        cell.querySelector(".tt-in")?.animate([{ opacity: 0, transform: "translateX(18px)" }, { opacity: 1, transform: "none" }], { duration: 420, delay: delay + 60, easing: EASE, fill: "backwards" });
        cell.querySelector(".tt-staff")?.animate([{ transform: "scaleX(0)" }, { transform: "none" }], { duration: 480, delay, easing: EASE, fill: "backwards" });
      }
    });
    if (before == null) {
      element.querySelector(".tt-now")?.animate([{ transform: "scaleY(0)" }, { transform: "none" }], { duration: 620, delay: 80, easing: EASE, fill: "backwards" });
      element.querySelector(".tt-now-pill")?.animate([{ opacity: 0, transform: "translateX(-50%) scale(0.6)" }, { opacity: 1, transform: "translateX(-50%)" }], { duration: 360, easing: EASE, fill: "backwards" });
    }
  }, [day, dayKey, size, stations]);

  useEffect(() => {
    const element = scroller.current;
    if (element == null) return;
    const observer = new ResizeObserver(sync);
    observer.observe(element);
    return () => observer.disconnect();
  }, [sync]);

  // 鼠标按住拖；手指用浏览器自己的滑动。拖过以后松手那一下不算点了节目。
  const dragged = useRef(false);
  useEffect(() => {
    const element = scroller.current;
    if (element == null) return;
    let from: { x: number; y: number; left: number; top: number } | null = null;
    const down = (event: PointerEvent) => {
      dragged.current = false;
      if (event.pointerType !== "mouse" || event.button !== 0) return;
      from = { x: event.clientX, y: event.clientY, left: element.scrollLeft, top: element.scrollTop };
    };
    const move = (event: PointerEvent) => {
      if (from == null) return;
      const x = event.clientX - from.x;
      const y = event.clientY - from.y;
      if (!dragged.current && Math.abs(x) + Math.abs(y) < 6) return;
      dragged.current = true;
      element.dataset.drag = "";
      element.scrollLeft = from.left - x;
      element.scrollTop = from.top - y;
    };
    const up = () => {
      from = null;
      delete element.dataset.drag;
    };
    element.addEventListener("pointerdown", down);
    window.addEventListener("pointermove", move);
    window.addEventListener("pointerup", up);
    window.addEventListener("pointercancel", up);
    return () => {
      element.removeEventListener("pointerdown", down);
      window.removeEventListener("pointermove", move);
      window.removeEventListener("pointerup", up);
      window.removeEventListener("pointercancel", up);
    };
  }, []);

  useImperativeHandle(handle, () => ({
    scrollTo: (minute, smooth) => scroller.current?.scrollTo({ left: minute * latest.current.size.px, behavior: smooth && !calm() ? "smooth" : "auto" }),
    reveal: (row, program, covered) => {
      const element = scroller.current;
      if (element == null) return;
      const { px, side, row: height } = latest.current.size;
      const view = element.clientWidth - side;
      const x = program.from * px;
      const width = (program.to - program.from) * px;
      const y = RULER + row * height;
      const room = element.clientHeight - covered;
      // 已经露出一大截的不动：手指刚点过它，表格不该自己跑。
      const visible = Math.min(x + width, element.scrollLeft + view) - Math.max(x, element.scrollLeft);
      const left = visible < Math.min(width, 90)
        ? Math.max(0, Math.floor((x - view * 0.2) / (30 * px)) * 30 * px)
        : element.scrollLeft;
      const top = y + height > element.scrollTop + room ? y + height - room : y - RULER < element.scrollTop ? y - RULER : element.scrollTop;
      if (left !== element.scrollLeft || top !== element.scrollTop) element.scrollTo({ left, top, behavior: calm() ? "auto" : "smooth" });
    },
    slide: (direction) => {
      if (calm()) return;
      body.current?.animate(
        [{ transform: `translateX(${direction * 48}px)`, opacity: 0 }, { transform: "none", opacity: 1 }],
        { duration: 380, easing: "cubic-bezier(0.32, 0.72, 0, 1)" },
      );
    },
  }), []);

  const pick = useCallback((program: DayProgram) => {
    if (!dragged.current) latest.current.onPick(program);
  }, []);
  const listen = useCallback((station: StationSummary) => {
    if (!dragged.current) latest.current.onStation(station);
  }, []);

  const ahead = opened ? AHEAD_MINUTES : OPENING_MINUTES;
  const from = chunk * CHUNK_MINUTES - ahead;
  const to = (chunk + 1) * CHUNK_MINUTES + span + ahead;
  const hours = Array.from({ length: 24 }, (_, index) => index);
  const pillNear = (hour: number) => nowMinute != null && Math.abs(nowMinute - hour * 60 - 8 / size.px) * size.px < 52;
  return (
    <div ref={scroller} className="tt-scroll" role="group" aria-label={copy.gridLabel} onScroll={handleScroll}>
      <div className="tt-sheet" style={{ width: size.side + DAY_MINUTES * size.px }}>
        <div className="tt-ruler tnum">
          <span className="tt-corner" />
          {hours.map((hour) => (
            <span key={hour} className="tt-hour" style={{ left: size.side + hour * 60 * size.px, opacity: pillNear(hour) ? 0 : 1 }}>{hour + 5}</span>
          ))}
          {nowMinute != null ? <span className="tt-now-pill" style={{ left: size.side + nowMinute * size.px }}>{nowLabel}</span> : null}
        </div>
        {hours.map((hour) => (
          <i key={hour} className="tt-line" style={{ left: size.side + hour * 60 * size.px }} aria-hidden="true" />
        ))}
        {hours.map((hour) => (
          <i key={hour} className="tt-line half" style={{ left: size.side + (hour * 60 + 30) * size.px }} aria-hidden="true" />
        ))}
        {nowMinute != null ? <i className="tt-now" style={{ left: size.side + nowMinute * size.px }} aria-hidden="true" /> : null}
        <div ref={body} className="tt-body">
          {stations.map((station) => (
            <Row
              key={station.id}
              copy={copy}
              size={size}
              station={station}
              programs={day.get(station.id) ?? null}
              loading={loading}
              dayKey={dayKey}
              from={from}
              to={to}
              nowMinute={nowMinute}
              nowMillis={nowMillis}
              selected={selectedKey != null && selectedKey.startsWith(`${station.id}@`) ? selectedKey : null}
              playingAt={playing?.stationId === station.id ? playing.startAt ?? "live" : null}
              playingProgress={playing?.stationId === station.id ? playing.progress : 0}
              reminders={[...reminderIds].filter((id) => id.startsWith(`${station.id}@`)).join("|")}
              onPick={pick}
              onStation={listen}
            />
          ))}
        </div>
        {children}
      </div>
    </div>
  );
});

const Row = memo(function Row({ copy, size, station, programs, loading, dayKey, from, to, nowMinute, nowMillis, selected, playingAt, playingProgress, reminders, onPick, onStation }: {
  copy: TimetableCopy;
  size: GridSize;
  station: StationSummary;
  programs: readonly DayProgram[] | null;
  loading: boolean;
  dayKey: string;
  from: number;
  to: number;
  nowMinute: number | null;
  nowMillis: number;
  selected: string | null;
  playingAt: string | null;
  playingProgress: number;
  reminders: string;
  onPick: (program: DayProgram) => void;
  onStation: (station: StationSummary) => void;
}) {
  return (
    <div className="tt-row">
      <button type="button" className="tt-station" data-press="tab" aria-label={`${station.name}：${copy.listenLive}`} onClick={() => onStation(station)}>
        <span className="tt-logo"><StationLogo station={station} size={LOGO} scale={1} /></span>
        <span className="tt-station-name clip1">{station.name}</span>
      </button>
      {programs == null
        ? loading ? <i className="tt-wait" aria-hidden="true" /> : null
        : programs.filter((program) => program.to > from && program.from < to).map((program) => {
          const live = nowMinute != null && program.from <= nowMinute && nowMinute < program.to;
          return (
            <Cell
              key={program.startAt}
              size={size}
              program={program}
              dayKey={dayKey}
              nowMinute={nowMinute}
              nowMillis={nowMillis}
              selected={selected === `${program.stationId}@${program.startAt}`}
              playing={playingAt === program.startAt ? "replay" : playingAt === "live" && live ? "live" : null}
              progress={playingAt === program.startAt ? playingProgress : 0}
              reminded={reminders.includes(program.startAt)}
              onPick={onPick}
            />
          );
        })}
    </div>
  );
});

const Cell = memo(function Cell({ size, program, dayKey, nowMinute, nowMillis, selected, playing, progress, reminded, onPick }: {
  size: GridSize;
  program: DayProgram;
  dayKey: string;
  nowMinute: number | null;
  nowMillis: number;
  selected: boolean;
  playing: "live" | "replay" | null;
  progress: number;
  reminded: boolean;
  onPick: (program: DayProgram) => void;
}) {
  const x = program.from * size.px;
  const width = (program.to - program.from) * size.px;
  const status = programStatusAt(program, nowMillis);
  const clock = broadcastClock(program.startAt, dayKey);
  const text = width < NO_TEXT ? "none" : width < TITLE_ONLY ? "title" : "full";
  const done = playing === "replay" ? progress : status === "on-air" ? ((nowMinute ?? program.from) - program.from) / (program.to - program.from) : status === "replayable" ? 1 : 0;
  const pictured = status === "on-air" && !program.offAir && width >= size.picture;
  const picture = useImage(pictured ? program.imageUrl : null);
  // 停下来以后颜色还要落回线里：记着刚才是蓝的还是红的。
  const tone = useRef<"live" | "replay">("live");
  if (playing != null) tone.current = playing;
  if (program.offAir) {
    return (
      <div className="tt-cell off" data-x={x} data-w={width} style={{ left: size.side + x, width }}>
        {text === "none" ? null : <span className="tt-in"><span className="tt-title" lang="ja">{program.title}</span></span>}
      </div>
    );
  }
  return (
    <button
      type="button"
      className={`tt-cell ${status} ${playing != null ? "playing" : ""} ${selected ? "selected" : ""}`}
      data-tone={tone.current}
      data-press="cell"
      data-picture={picture.src != null ? "" : undefined}
      data-text={text}
      data-x={x}
      data-w={width}
      style={{ left: size.side + x, width, "--w": `${width}px` } as CSSProperties}
      aria-label={`${clock} ${program.title}`}
      aria-pressed={selected}
      onClick={() => onPick(program)}
    >
      {text === "none" ? null : (
        <span className="tt-in">
          {picture.src != null ? <img className="tt-picture" src={picture.src} alt="" loading="lazy" referrerPolicy="no-referrer" onError={picture.onError} /> : null}
          {text === "full" ? <span className="tt-meta tnum" lang="ja">{clock}{program.performer == null ? "" : `\u2002${program.performer}`}</span> : null}
          <span className="tt-title" lang="ja">{reminded ? <span className="tt-bell"><BellIcon on size={13} /></span> : null}{program.title}</span>
        </span>
      )}
      <span className="tt-staff"><i style={{ width: `${Math.min(100, Math.max(0, done * 100)).toFixed(2)}%` }} /></span>
    </button>
  );
});
