import { useEffect, useLayoutEffect, useMemo, useRef, useState, type CSSProperties, type ReactNode } from "react";
import { HeadTabs, type ChartActions } from "../discover/ProgramChart";
import type { LibraryCopy } from "../libraryCopy";
import type { PopularProgram } from "../search/understand";
import { XIcon } from "../sections/icons";
import { haptic } from "../touchMotion";
import type { LanguageCode } from "../types";
import { genreCopy, type GenreCopy } from "./copy";
import { genreName, genreOf, GENRES, genreShort, type Axis } from "./genres";
import { labelWidth, placeBands } from "./layout";
import { columnsIn, ShowList } from "./ShowList";
import { idOn, otherAxis, type Show } from "./shows";
import { useShows } from "./useShows";

/** 选中的一类；[from] 是从这一类的哪里听起（0–1，按住滑到一段中间松手时）。 */
export interface GenrePick {
  axis: Axis;
  id: string;
  from: number;
}

/** 往下翻过这么多才收起另外几条刻度；往回翻这么多又放开。 */
const FOLD_AFTER = 40;
const UNFOLD_BACK = 36;
/** 手指横着走过这么多才算在滑。 */
const SLOP = 6;
const SLIDE_MS = 460;
/** 收起以后名单留这么久：淡完、页面也滑完了再拿掉，不和动画抢。 */
const LEAVE_MS = 520;
const EASE = "cubic-bezier(0.32, 0.72, 0, 1)";

const bandHeight = (strip: HTMLElement) => Number.parseFloat(getComputedStyle(strip).getPropertyValue("--band")) || 0;
const calm = () => window.matchMedia("(prefers-reduced-motion: reduce)").matches;

/**
 * 按类型找节目（canvas「Radikall 按类型找节目 · 合起来」）：老收音机的面板，几条刻度上下排着，一根红针竖穿过去。
 * 点一个字、或者按住左右滑，红针过去，下面原来的内容（[children]）让开，换成这一类最近 7 天能回听的节目。
 * 打开以后面板吸在顶上：名单往下翻，针跟着往右走，另外几条刻度收起来；往回翻一点又放开。
 */
export function GenreStage({ language, lcopy, wide, areaId, areaLabel, popular, stationName, now, pick, onPick, actions, children }: {
  language: LanguageCode;
  lcopy: LibraryCopy;
  wide: boolean;
  areaId: string;
  areaLabel: string;
  popular: readonly PopularProgram[];
  stationName: (stationId: string) => string;
  now: number;
  pick: GenrePick | null;
  onPick: (pick: GenrePick | null) => void;
  actions: ChartActions;
  children: ReactNode;
}) {
  const copy = useMemo(() => genreCopy(language), [language]);
  const [axis, setAxis] = useState<Axis>(pick?.axis ?? "type");
  /** 里面再按另一套挑：聊天 → 搞笑艺人。 */
  const [inner, setInner] = useState<string | null>(null);
  /** 手指正滑过的那个字。 */
  const [passing, setPassing] = useState<string | null>(null);
  const [folded, setFolded] = useState(false);
  const { shows, loading, failed, retry } = useShows(areaId, pick != null || passing != null, popular, now);

  const stage = useRef<HTMLDivElement>(null);
  const box = useRef<HTMLDivElement>(null);
  const face = useRef<HTMLDivElement>(null);
  const pan = useRef<HTMLDivElement>(null);
  const needle = useRef<HTMLElement>(null);
  const counter = useRef<HTMLElement>(null);

  // ───── 面板：名字量好宽度，印在刻度上 ─────
  const [width, setWidth] = useState(0);
  const [fonts, setFonts] = useState(0);
  useLayoutEffect(() => {
    const element = pan.current;
    if (element == null) return;
    const measure = () => setWidth(element.clientWidth);
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    let gone = false;
    void document.fonts?.ready.then(() => (gone ? undefined : setFonts((value) => value + 1)));
    return () => {
      gone = true;
      observer.disconnect();
    };
  }, []);
  const bands = useMemo(() => {
    if (width === 0 || pan.current == null) return [];
    const style = getComputedStyle(pan.current);
    const font = `700 ${style.fontSize} ${style.fontFamily}`;
    return placeBands(GENRES[axis].map((genre) => ({ id: genre.id, label: labelWidth(genreShort(genre, language), font), usual: genre.usual })), width);
    // 字体到了要重新量一遍。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [axis, fonts, language, width]);
  const segmentOf = (id: string) => bands.flat().find((segment) => segment.id === id) ?? null;

  // ───── 名单 ─────
  const chosen = pick == null || shows == null ? null : shows.filter((show) => idOn(show, pick.axis) === pick.id);
  const inside = chosen == null || inner == null || pick == null ? chosen : chosen.filter((show) => idOn(show, otherAxis(pick.axis)) === inner);
  const count = inside?.length ?? 0;
  const splits = useMemo(() => {
    if (pick == null || shows == null) return [];
    const other = otherAxis(pick.axis);
    const counts = new Map<string, number>();
    for (const show of shows) {
      const id = idOn(show, pick.axis) === pick.id ? idOn(show, other) : null;
      if (id != null) counts.set(id, (counts.get(id) ?? 0) + 1);
    }
    return GENRES[other].filter((genre) => counts.has(genre.id)).map((genre) => ({ genre, count: counts.get(genre.id) ?? 0 })).sort((a, b) => b.count - a.count);
  }, [pick, shows]);

  // ───── 位置：这一块在页面里从哪儿开始，名单翻到哪儿 ─────
  const safeTop = () => (box.current == null ? 0 : Number.parseFloat(getComputedStyle(box.current).top) || 0);
  const pinnedAt = () => (stage.current == null ? 0 : stage.current.getBoundingClientRect().top + window.scrollY - safeTop());
  const range = () => Math.max(1, document.documentElement.scrollHeight - window.innerHeight - pinnedAt());
  const moveNeedle = (x: number, glide: boolean) => {
    const element = needle.current;
    if (element == null) return;
    element.style.transition = glide ? "" : "none";
    element.style.transform = `translateX(${x.toFixed(1)}px)`;
  };
  const writeCount = (at: number, total: number) => {
    // 八天的没到齐时不写总数，免得先写个小的、过一会儿又变。
    if (counter.current != null) counter.current.textContent = total === 0 || loading ? "" : copy.at(Math.min(total, 1 + Math.round(at * (total - 1))), total);
  };

  // 滚动里要用到的最新值。
  const live = useRef({ pick, count, bands, wide, writeCount });
  live.current = { pick, count, bands, wide, writeCount };
  /** 程序自己滚的这一会儿，不当作用户在翻。 */
  const quietUntil = useRef(0);
  const dragging = useRef(false);

  useEffect(() => {
    if (pick == null) return;
    let last = window.scrollY;
    let back = 0;
    let frame = 0;
    const follow = () => {
      frame = 0;
      const y = window.scrollY;
      const step = y - last;
      last = y;
      const { pick: current, count: total, bands: rows, wide: desktop } = live.current;
      if (current == null || dragging.current) return;
      const down = y - pinnedAt();
      const at = Math.min(1, Math.max(0, down / range()));
      const segment = rows.flat().find((it) => it.id === current.id);
      if (performance.now() < quietUntil.current) return;
      if (segment != null) moveNeedle(segment.x + at * (segment.width - 4), false);
      live.current.writeCount(at, total);
      if (desktop) return;
      back = step < 0 ? back - step : 0;
      if (down < 12 || back > UNFOLD_BACK) setFolded(false);
      else if (step > 0 && down > FOLD_AFTER) setFolded(true);
    };
    const handleScroll = () => {
      if (frame === 0) frame = window.requestAnimationFrame(follow);
    };
    window.addEventListener("scroll", handleScroll, { passive: true });
    return () => {
      window.removeEventListener("scroll", handleScroll);
      window.cancelAnimationFrame(frame);
    };
    // 其余的都从 live 里读。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pick != null]);

  // 打开着的时候占的高度固定：刻度收起来时，下面的名单不会跟着往上跳。
  useLayoutEffect(() => {
    if (box.current == null || stage.current == null || face.current == null) return;
    if (pick == null) {
      box.current.style.removeProperty("height");
      return;
    }
    // 收着的时候每条刻度的高度不对，按条数补回来。
    const strips = [...face.current.querySelectorAll<HTMLElement>(".genre-band")];
    const full = face.current.offsetHeight + strips.reduce((sum, strip) => sum + Math.max(0, bandHeight(strip) - strip.offsetHeight), 0);
    box.current.style.height = `${full}px`;
    stage.current.style.setProperty("--genre-h", `${full}px`);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [bands, pick == null, language]);

  // ───── 打开、收起 ─────
  /** 打开之前页面停在哪儿，收起时回去。 */
  const returnTo = useRef(0);
  const restoring = useRef(0);
  /** 名单到了要翻到哪儿，用一次就清掉。 */
  const enterAt = useRef(0);
  const before = useRef<GenrePick | null>(pick);
  /** 收起以后，名单原地淡掉的那一会儿。 */
  const [closing, setClosing] = useState(false);
  const [previous, setPrevious] = useState(pick);
  if (previous !== pick) {
    enterAt.current = pick?.from ?? 0;
    setPrevious(pick);
    setClosing(previous != null && pick == null);
  }
  const listBox = useRef<HTMLDivElement>(null);
  const homeBox = useRef<HTMLDivElement>(null);
  const settled = useRef(0);

  /** 整页从 [from] 滑回原位：滚动一步到位，画面用 transform 补上。 */
  function slidePage(from: number): void {
    const page = stage.current?.closest<HTMLElement>(".search-view");
    if (page == null || Math.abs(from) < 1 || calm()) return;
    page.animate([{ transform: `translateY(${from}px)` }, { transform: "none" }], { duration: SLIDE_MS, easing: EASE });
  }

  useLayoutEffect(() => {
    const was = before.current;
    before.current = pick;
    if (was == null && pick == null) return;
    quietUntil.current = performance.now() + 160;
    if (pick != null) {
      const segment = segmentOf(pick.id);
      if (was == null && !wide) {
        returnTo.current = window.scrollY;
        // 按返回时回哪儿由这里定，不要浏览器再按历史记录恢复一次。
        window.clearTimeout(restoring.current);
        window.history.scrollRestoration = "manual";
        const target = pinnedAt();
        const shift = target - window.scrollY;
        window.scrollTo(0, target);
        slidePage(shift);
      } else if (window.scrollY >= pinnedAt() - 1) {
        // 名单清空时浏览器已经把位置夹到了开头，这里仍要明说一次，不然新名单一到又被它拉回去。
        window.scrollTo(0, pinnedAt());
      }
      setFolded(false);
      setInner(null);
      if (segment != null) moveNeedle(segment.x + pick.from * (segment.width - 4), true);
      writeCount(pick.from, count);
      return;
    }
    // 收起：名单原地淡掉，页面滑回打开之前的位置，针回到最左边。
    const scrolled = window.scrollY - pinnedAt();
    if (listBox.current != null) listBox.current.style.top = `${-Math.max(0, scrolled)}px`;
    window.clearTimeout(settled.current);
    settled.current = window.setTimeout(() => setClosing(false), LEAVE_MS);
    setFolded(false);
    setInner(null);
    moveNeedle(0, true);
    if (!wide) {
      restoring.current = window.setTimeout(() => {
        window.history.scrollRestoration = "auto";
      }, 800);
      const from = window.scrollY;
      const pinned = Math.min(from, pinnedAt());
      window.scrollTo(0, returnTo.current);
      slidePage(window.scrollY - pinned);
    } else if (scrolled > 0) {
      window.scrollTo(0, pinnedAt());
    }
    // 只在选的那一类换了时。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pick]);
  useEffect(() => () => window.clearTimeout(settled.current), []);

  // 让开的那一块淡完以后不再参与排版：名单里每来一种新的字，浏览器都会把整页的字重排一遍。
  useLayoutEffect(() => {
    const element = homeBox.current;
    if (element == null || pick == null) return;
    const timer = window.setTimeout(() => element.setAttribute("data-asleep", ""), 260);
    return () => {
      window.clearTimeout(timer);
      element.removeAttribute("data-asleep");
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pick == null]);

  // 面板重新排过（转屏、换语言、换另一套）：针直接站到该在的地方。
  useLayoutEffect(() => {
    if (pick == null || dragging.current) return;
    const segment = segmentOf(pick.id);
    if (segment != null && performance.now() > quietUntil.current) moveNeedle(segment.x, false);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [bands]);

  // 离开发现页（换分区、开始搜索、切到播客）：下次来是合着的。
  const close = useRef(onPick);
  close.current = onPick;
  useEffect(() => () => close.current(null), []);

  const listKey = pick == null ? "" : `${pick.axis}:${pick.id}:${inner ?? ""}:${areaId}`;
  // 先让针和面板动起来，名单晚一拍再画，不挤在同一帧里。
  const [armed, setArmed] = useState("");
  useEffect(() => {
    if (listKey === "") return;
    let timer = 0;
    const frame = window.requestAnimationFrame(() => {
      timer = window.setTimeout(() => setArmed(listKey), 0);
    });
    return () => {
      window.cancelAnimationFrame(frame);
      window.clearTimeout(timer);
    };
  }, [listKey]);
  const rows = useMemo(() => (armed === listKey ? inside : null), [armed, inside == null, listKey, shows]); // eslint-disable-line react-hooks/exhaustive-deps
  /** 正列着的（收起以后还留一会儿）。 */
  const listing = useRef<{ key: string; rows: readonly Show[] | null; from: number } | null>(null);
  if (pick != null) listing.current = { key: listKey, rows, from: listing.current?.key === listKey && listing.current.rows != null ? listing.current.from : inner == null ? enterAt.current : 0 };
  const listed = pick != null || closing ? listing.current : null;

  // 从一段中间松的手：名单一到就翻到那儿。
  useLayoutEffect(() => {
    const from = enterAt.current;
    writeCount(from, count);
    if (pick == null || rows == null) return;
    enterAt.current = 0;
    if (from === 0) return;
    quietUntil.current = performance.now() + 160;
    window.scrollTo(0, pinnedAt() + from * range());
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [listKey, rows == null]);
  // 网慢时先列了一部分，后来到齐了：档数跟着改。
  useEffect(() => {
    if (pick != null && count > 0) writeCount(Math.min(1, Math.max(0, (window.scrollY - pinnedAt()) / range())), count);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [count, loading]);

  /**
   * 换一批节目之前先回到名单开头。要在旧名单还在的时候滚：等它清空了，浏览器自己先把位置夹到开头，
   * 这时再说「滚到开头」等于没动，新名单一到又回到原来的深处。
   */
  function rewind(): void {
    quietUntil.current = performance.now() + 160;
    if (pick != null && window.scrollY > pinnedAt()) window.scrollTo(0, pinnedAt());
  }

  // ───── 点、按住滑 ─────
  const drag = useRef<{ x: number; y: number; id: number; on: boolean; hit: { id: string; at: number; x: number } | null } | null>(null);
  const slid = useRef(false);

  function under(clientX: number, clientY: number): { id: string; at: number; x: number } | null {
    const element = pan.current;
    if (element == null) return null;
    const frame = element.getBoundingClientRect();
    const scale = frame.width / element.offsetWidth || 1;
    const strips = [...element.querySelectorAll<HTMLElement>(".genre-band")];
    let row = strips.findIndex((strip) => strip.offsetHeight > 10);
    strips.forEach((strip, index) => {
      if (strip.offsetHeight > 10 && (clientY - frame.top) / scale >= strip.offsetTop) row = index;
    });
    const band = bands[row];
    if (band == null || band.length === 0) return null;
    const end = band[band.length - 1];
    const x = Math.max(band[0].x, Math.min(end.x + end.width - 2, (clientX - frame.left) / scale));
    const segment = [...band].reverse().find((it) => x >= it.x) ?? band[0];
    return { id: segment.id, x, at: Math.max(0, Math.min(0.999, (x - segment.x) / segment.width)) };
  }

  function handleMove(clientX: number, clientY: number, pointerId: number): void {
    const state = drag.current;
    if (state == null) return;
    if (!state.on) {
      if (Math.abs(clientX - state.x) < SLOP) return;
      state.on = true;
      slid.current = true;
      dragging.current = true;
      pan.current?.setPointerCapture(pointerId);
    }
    const hit = under(clientX, clientY);
    if (hit == null) return;
    if (state.hit?.id !== hit.id) {
      if (state.hit != null) haptic();
      setPassing(hit.id);
    }
    state.hit = hit;
    moveNeedle(hit.x, false);
    if (pick != null && hit.id === pick.id && count > 0) {
      window.scrollTo(0, pinnedAt() + hit.at * range());
      writeCount(hit.at, count);
    }
  }

  function handleEnd(cancelled: boolean): void {
    const state = drag.current;
    drag.current = null;
    if (state == null || !state.on) return;
    quietUntil.current = performance.now() + 160;
    dragging.current = false;
    setPassing(null);
    window.setTimeout(() => {
      slid.current = false;
    }, 0);
    const hit = state.hit;
    if (hit == null) return;
    if (cancelled) {
      const segment = pick == null ? null : segmentOf(pick.id);
      moveNeedle(segment?.x ?? 0, true);
    } else if (hit.id !== pick?.id) {
      rewind();
      onPick({ axis, id: hit.id, from: hit.at });
    }
  }

  function choose(id: string): void {
    if (slid.current) return;
    haptic();
    if (pick?.id === id) {
      window.scrollTo({ top: pinnedAt(), behavior: calm() ? "auto" : "smooth" });
      return;
    }
    // 按下去马上看得见：针先走、字先变粗，换名单放到下一帧。
    const segment = segmentOf(id);
    rewind();
    if (segment != null) moveNeedle(segment.x, true);
    setPassing(id);
    window.requestAnimationFrame(() => window.setTimeout(() => {
      setPassing(null);
      onPick({ axis, id, from: 0 });
    }, 0));
  }

  // 名单只在内容变了时重画，点的时候用最新的动作。
  const latest = useRef({ actions, stationName });
  latest.current = { actions, stationName };
  const steady = useMemo(() => ({
    actions: {
      onReplay: (program, at) => latest.current.actions.onReplay(program, at),
      onOpenDetail: (target) => latest.current.actions.onOpenDetail(target),
    } satisfies ChartActions,
    stationName: (stationId: string) => latest.current.stationName(stationId),
    onNudge: (by: number) => {
      quietUntil.current = performance.now() + 160;
      // 已经在名单开头时，上面的空白没有被翻过去，不用跟着挪。
      window.scrollTo(0, Math.max(Math.min(window.scrollY, pinnedAt()), window.scrollY + by));
    },
  }), []);

  const lit = passing ?? pick?.id ?? null;
  const name = lit == null ? "" : genreName(genreOf(axis, lit), language);
  return (
    <div ref={stage} className={`genre-stage ${wide ? "wide" : ""}`.trim()} data-open={pick == null ? undefined : ""}>
      <div ref={box} className="genre-box">
        <section ref={face} className="genre-face" data-fold={folded ? "" : undefined} aria-label={copy.byType}>
          <HeadTabs
            tabs={[{ value: "type" as const, label: copy.byType }, { value: "host" as const, label: copy.byHost }]}
            value={axis}
            onChange={(next) => {
              if (next === axis) return;
              rewind();
              setAxis(next);
              if (pick != null) onPick({ axis: next, id: GENRES[next][0].id, from: 0 });
            }}
          >
            <span className="section-sub clip1">{areaLabel} · {copy.week}</span>
          </HeadTabs>
          <div
            ref={pan}
            className="genre-pan"
            onPointerDown={(event) => {
              if (event.button !== 0) return;
              drag.current = { x: event.clientX, y: event.clientY, id: event.pointerId, on: false, hit: null };
              slid.current = false;
            }}
            onPointerMove={(event) => {
              // 鼠标在外面松开的：不再算按着。
              if (event.pointerType === "mouse" && event.buttons === 0) drag.current = null;
              handleMove(event.clientX, event.clientY, event.pointerId);
            }}
            onPointerUp={() => handleEnd(false)}
            onPointerCancel={() => handleEnd(true)}
          >
            {bands.map((band, row) => (
              <div key={`${axis}${row}`} className="genre-band" data-on={band.some((segment) => segment.id === lit) ? "" : undefined}>
                {band.map((segment, index) => (
                  <button
                    key={segment.id}
                    type="button"
                    className="genre-mark"
                    style={{ left: segment.x, width: segment.width, "--i": row * 5 + index } as CSSProperties}
                    data-on={segment.id === lit ? "" : undefined}
                    aria-pressed={segment.id === pick?.id}
                    onClick={() => choose(segment.id)}
                  >
                    <span>{genreShort(genreOf(axis, segment.id), language)}</span>
                  </button>
                ))}
              </div>
            ))}
            <i ref={needle} className="genre-needle" aria-hidden="true" />
          </div>
          {pick == null ? null : (
            <div className="genre-info">
              <div className="genre-now">
                <h2>{name}</h2>
                <small ref={counter} className="tnum" data-off={passing != null && passing !== pick.id ? "" : undefined} />
                <button type="button" onClick={() => onPick(null)}><XIcon size={15} />{copy.close}</button>
              </div>
              <Splits key={`${pick.axis}:${pick.id}`} copy={copy} language={language} splits={splits} value={inner} onChange={(id) => {
                haptic();
                rewind();
                const segment = segmentOf(pick.id);
                if (segment != null) moveNeedle(segment.x, true);
                setFolded(false);
                setInner(id);
              }} />
              <span className={`search-line ${loading ? "run" : ""}`.trim()} aria-hidden="true"><i /></span>
            </div>
          )}
        </section>
      </div>
      <div className="genre-below">
        <div ref={homeBox} className="genre-home" data-away={pick == null ? undefined : ""}>{children}</div>
        {listed == null ? null : (
          <div
            key={listed.key}
            ref={listBox}
            className="genre-list"
            data-leaving={closing ? "" : undefined}
            aria-hidden={closing || undefined}
            data-dim={passing != null && passing !== pick?.id ? "" : undefined}
          >
            {listed.rows != null && listed.rows.length > 0 ? (
              <ShowList language={language} lcopy={lcopy} copy={copy} columns={columnsIn(width, wide)} shows={listed.rows} from={listed.from} paused={closing} {...steady} />
            ) : listed.rows != null ? (
              <p className="search-empty appear">{copy.none}</p>
            ) : failed ? (
              <p className="search-empty appear">{copy.failed}<button type="button" className="text-link" onClick={retry}>{copy.retry}</button></p>
            ) : null}
          </div>
        )}
      </div>
    </div>
  );
}

/** 这一类里再按另一套挑；红点是现在选的。 */
function Splits({ copy, language, splits, value, onChange }: {
  copy: GenreCopy;
  language: LanguageCode;
  splits: readonly { genre: Parameters<typeof genreName>[0]; count: number }[];
  value: string | null;
  onChange: (id: string | null) => void;
}) {
  const strip = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const element = strip.current;
    const on = element?.querySelector<HTMLElement>('[aria-pressed="true"]');
    if (element == null || on == null) return;
    element.scrollTo({ left: on.offsetLeft - element.clientWidth / 2 + on.offsetWidth / 2, behavior: calm() ? "auto" : "smooth" });
  }, [value]);
  const option = (id: string | null, label: string, count: number | null) => (
    <button key={id ?? "all"} type="button" aria-pressed={value === id} onClick={() => (value === id ? undefined : onChange(id))}>
      {label}
      {count == null ? null : <small className="tnum">{count}</small>}
    </button>
  );
  return (
    <div ref={strip} className="genre-splits" role="group">
      {splits.length === 0 ? null : [option(null, copy.all, null), ...splits.map(({ genre, count }) => option(genre.id, genreName(genre, language), count))]}
    </div>
  );
}
