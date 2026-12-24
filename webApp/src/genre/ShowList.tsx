import { memo, useEffect, useLayoutEffect, useRef, useState, type CSSProperties } from "react";
import { broadcastDayKey } from "../broadcastDay";
import type { ChartActions } from "../discover/ProgramChart";
import { laterKey, library } from "../library";
import type { LibraryCopy } from "../libraryCopy";
import { useMoments } from "../moments";
import { dayLabel } from "../nowPlaying/time";
import { dayAndClock, RoundButton } from "../search/SearchView";
import { ChevronRightIcon, LaterIcon, SmallPlayIcon } from "../sections/icons";
import { useLongPress } from "../sections/StationMenu";
import { translateCopy } from "../translate/copy";
import type { LanguageCode } from "../types";
import type { GenreCopy } from "./copy";
import type { Show } from "./shows";

/** 一次画这么多行。 */
const BATCH = 20;
/** 屏幕上下各多画几屏。 */
const AHEAD = 1.5;
/** 一下子跳到很远的地方（按住红针滑）：停下来这么久才画那儿的。 */
const SEAT_MS = 90;
/** 桌面上一栏至少多宽、栏间留多宽（和 genre.css 一致）。 */
const COLUMN = 380;
const GAP = 40;
/** 手停下来这么久，才把上面估多了的那点高度去掉。 */
const IDLE_MS = 260;
const OPENING_MS = 700;

export const columnsIn = (width: number, wide: boolean): number => (wide ? Math.max(1, Math.floor((width + GAP) / (COLUMN + GAP))) : 1);

interface Span {
  start: number;
  end: number;
  /** 换了一个地方重新画：整段重来，不接着原来的。 */
  seat: number;
}

/**
 * 一类节目的名单，最多三百多档：只画眼前和上下一屏半，翻到哪儿画到哪儿，没画的用空白占着高度，翻动的长短才对。
 * 往上补时从上面的空白里扣掉同样的高度，看着的那几行不动。
 */
export const ShowList = memo(function ShowList({ language, lcopy, copy, columns, shows, from, paused, stationName, actions, onNudge }: {
  language: LanguageCode;
  lcopy: LibraryCopy;
  copy: GenreCopy;
  columns: number;
  shows: readonly Show[];
  /** 从名单的哪儿打开（0–1）。 */
  from: number;
  /** 正在收起：不再跟着页面滚动补画。 */
  paused: boolean;
  stationName: (stationId: string) => string;
  actions: ChartActions;
  /** 这里要自己挪一下滚动位置。 */
  onNudge: (by: number) => void;
}) {
  const total = shows.length;
  const batch = Math.max(BATCH, 8 * columns);
  const [span, setSpan] = useState<Span>(() => {
    // 名单到底时最后一屏也要满：越靠后，屏幕最上面那行离松手的位置越远。
    const anchor = from === 0 ? 0 : Math.max(0, Math.floor(from * (total - 7 * columns)) - 3 * columns);
    const start = anchor - (anchor % columns);
    return { start, end: start + batch, seat: 0 };
  });
  const [opened] = useState(span.start);
  const start = Math.min(span.start, total);
  const end = Math.min(span.end, total);
  const above = useRef<HTMLDivElement>(null);
  const list = useRef<HTMLUListElement>(null);
  const below = useRef<HTMLDivElement>(null);
  const size = useRef({ row: 0, seat: -1, start, height: 0, above: 0 });

  useLayoutEffect(() => {
    if (list.current == null || above.current == null || below.current == null) return;
    const known = size.current;
    const height = list.current.offsetHeight;
    if (known.row === 0) known.row = height / Math.max(1, Math.ceil((end - start) / columns));
    if (known.seat !== span.seat) {
      known.seat = span.seat;
      known.above = (start / columns) * known.row;
    } else if (start < known.start) {
      known.above -= height - known.height;
      if (known.above < 0) {
        onNudge(-known.above);
        known.above = 0;
      }
    }
    known.start = start;
    known.height = height;
    above.current.style.height = `${known.above}px`;
    below.current.style.height = `${Math.ceil((total - end) / columns) * known.row}px`;
  }, [columns, end, onNudge, span.seat, start, total]);

  // 翻到边上了就接着画；跳到了没画的地方，停下来再画那儿的。
  useEffect(() => {
    if (paused) return;
    let frame = 0;
    let timer = 0;
    const seat = () => {
      const { row } = size.current;
      const top = above.current?.getBoundingClientRect().top ?? 0;
      const index = Math.max(0, Math.floor(-top / Math.max(1, row)) * columns);
      const next = Math.max(0, Math.min(index, total - 7 * columns));
      const first = next - (next % columns);
      setSpan((previous) => ({ start: first, end: first + batch, seat: previous.seat + 1 }));
    };
    const settle = () => {
      const extra = size.current.above;
      if (start > 0 || extra === 0) return;
      // 上面都画出来了，估多的那点高度去掉。
      size.current.above = 0;
      if (above.current != null) above.current.style.height = "0px";
      onNudge(-extra);
    };
    const check = () => {
      frame = 0;
      window.clearTimeout(timer);
      const box = list.current?.getBoundingClientRect();
      if (box == null) return;
      const screen = window.innerHeight;
      const reach = screen * AHEAD;
      if ((box.bottom < 0 && end < total) || (box.top > screen && start > 0)) timer = window.setTimeout(seat, SEAT_MS);
      else if (end < total && box.bottom < screen + reach) setSpan((previous) => ({ ...previous, end: end + batch }));
      else if (start > 0 && box.top > -reach) setSpan((previous) => ({ ...previous, start: Math.max(0, start - batch) }));
      else timer = window.setTimeout(settle, IDLE_MS);
    };
    const handleScroll = () => {
      if (frame === 0) frame = window.requestAnimationFrame(check);
    };
    // 刚打开的那一批正在浮上来，下一批等一等。
    timer = window.setTimeout(check, span.seat === 0 && start === opened && end - start <= batch ? OPENING_MS : 0);
    window.addEventListener("scroll", handleScroll, { passive: true });
    return () => {
      window.removeEventListener("scroll", handleScroll);
      window.cancelAnimationFrame(frame);
      window.clearTimeout(timer);
    };
  }, [batch, columns, end, onNudge, opened, paused, span.seat, start, total]);

  const home = translateCopy(language).programHome;
  return (
    <>
      <div ref={above} />
      <ul key={span.seat} ref={list} className={`genre-shows ${span.seat === 0 ? "" : "appear"}`.trim()} style={{ "--columns": columns } as CSSProperties}>
        {shows.slice(start, end).map((show, index) => {
          const order = span.seat === 0 ? start + index - opened : -1;
          return (
            <ShowRow
              key={show.key}
              language={language}
              lcopy={lcopy}
              copy={copy}
              home={home}
              show={show}
              order={order >= 0 && order < batch ? Math.min(order, 9) : null}
              stationName={stationName(show.latest.stationId)}
              actions={actions}
            />
          );
        })}
      </ul>
      <div ref={below} />
    </>
  );
});

/** 一档一行：▶ 放最近一期，点名字进节目主页（每一期都在那儿）。 */
const ShowRow = memo(function ShowRow({ language, lcopy, copy, home, show, order, stationName, actions }: {
  language: LanguageCode;
  lcopy: LibraryCopy;
  copy: GenreCopy;
  home: string;
  show: Show;
  /** 打开时第几个浮上来；后来补的为 null，不用动画。 */
  order: number | null;
  stationName: string;
  actions: ChartActions;
}) {
  const moments = useMoments();
  const { latest, title } = show;
  const [day, clock] = dayAndClock(latest.startAt, language);
  const performer = title.includes(latest.performer.normalize("NFKC")) ? "" : latest.performer;
  const press = useLongPress((element) => {
    if (moments == null) return;
    const item = { ...latest, part: null };
    const added = library.state.later.some((it) => laterKey(it) === laterKey(item));
    moments.openMenu(element, title, [
      { icon: <SmallPlayIcon size={15} />, label: moments.copy.playFromStart, run: () => actions.onReplay(latest) },
      { icon: <LaterIcon on={added} />, label: added ? moments.copy.laterRemove : moments.copy.laterProgram, run: () => moments.toggleLater(item) },
      { icon: <ChevronRightIcon size={16} />, label: home, run: () => actions.onOpenDetail({ ...latest }) },
    ]);
  });
  return (
    <li className={`genre-show ${order == null ? "" : "rise"}`.trim()} style={order == null ? undefined : ({ "--i": order } as CSSProperties)} {...press}>
      <span className="chart-art">{latest.imageUrl != null ? <img src={latest.imageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" /> : null}</span>
      <button type="button" className="chart-open" data-press="row" onClick={() => actions.onOpenDetail({ ...latest })}>
        <span className="chart-t clamp2" lang="ja">{title}</span>
        {performer !== "" ? <span className="chart-m clip1" lang="ja">{performer}</span> : null}
        <span className="chart-m clip1 tnum">{stationName} · {show.days > 1 ? `${dayLabel(broadcastDayKey(latest.startAt), language)} · ${copy.airings(show.days)}` : `${day} ${clock}`}</span>
      </button>
      <RoundButton label={`${lcopy.playAction} ${title}`} onClick={() => actions.onReplay(latest)}>
        <SmallPlayIcon />
      </RoundButton>
    </li>
  );
});
