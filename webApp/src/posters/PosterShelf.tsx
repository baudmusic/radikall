import { useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import type { CSSProperties } from "react";
import { chapterText } from "../chapters/useChapters";
import { useElementWidth } from "../hooks";
import { useImage } from "../images";
import { Reveal } from "../Reveal";
import { ChevronRightIcon } from "../sections/icons";
import { haptic } from "../touchMotion";
import { useTranslate, useWantTexts } from "../translate/useTranslate";
import type { LanguageCode } from "../types";
import type { Poster } from "./api";
import { postersCopy } from "./copy";
import type { Posters } from "./usePosters";

/** 官方海报的宽高比。 */
const RATIO = 656 / 240;
/** 桌面上海报多宽；手机上占满一行。 */
const WIDE_POSTER = 404;
const WIDE_SPINE = 58;
/** 平时底下那根线左端的红色小段，和小节标题一样长。 */
const TICK = 28;
/** 两张海报之间的空隙（和 posters.css 的 --poster-gap 一致）。 */
const GAP = 12;
/** 抽出来的动画放完，换成能滑的那一层。 */
const PULL_MS = 640;
/** 滑动停下来这么久才算停稳。 */
const REST_MS = 90;
const AHEAD_MS = 1_500;

/**
 * 首页的唱片架（canvas「Radikall 首页海报 构思」甲）：平时只有一排竖着的名字，像唱片的侧脊，不自己动。
 * 点一张，海报从缝里抽出来；桌面上别的还立在两边，手机上别的收进底下那根线，
 * 抽出来以后左右滑换一张：海报跟着手指走，用的是浏览器自己的滑动（惯性、停靠、回弹都是系统的手感），红色小段一起走。
 * 再点一下，打开特集或播客。
 */
export function PosterShelf({ language, posters, wide, onOpen }: {
  language: LanguageCode;
  posters: Posters;
  wide: boolean;
  onOpen: (poster: Poster) => void;
}) {
  const { list, seen, onSeen } = posters;
  return (
    <Reveal show={list.length > 0}>
      <Shelf language={language} list={list} seen={seen} wide={wide} onSeen={onSeen} onOpen={onOpen} />
    </Reveal>
  );
}

function Shelf({ language, list, seen, wide, onSeen, onOpen }: {
  language: LanguageCode;
  list: readonly Poster[];
  seen: ReadonlySet<string>;
  wide: boolean;
  onSeen: (id: string) => void;
  onOpen: (poster: Poster) => void;
}) {
  const copy = postersCopy(language);
  const [width, measure] = useElementWidth<HTMLElement>();
  const [openId, setOpenId] = useState<string | null>(null);
  const index = list.findIndex((poster) => poster.id === openId);
  const open = index < 0 ? null : list[index];
  // 收起时说明那一行还要慢慢合上：先留着刚才的字。
  const last = useRef(open);
  if (open != null) last.current = open;
  function pull(at: number): void {
    const poster = list[at];
    if (poster == null) return;
    haptic();
    setOpenId(poster.id);
    onSeen(poster.id);
  }

  function enter(poster: Poster): void {
    haptic();
    onOpen(poster);
  }

  // 不是按流量算的网络：架子摆好以后，趁空把图都先下好（一共不到 1 MB），一抽就有。
  const [ahead, setAhead] = useState(false);
  useEffect(() => {
    const link = (navigator as Navigator & { connection?: { saveData?: boolean; type?: string } }).connection;
    if (link?.saveData || link?.type === "cellular") return;
    const timer = window.setTimeout(() => setAhead(true), AHEAD_MS);
    return () => window.clearTimeout(timer);
  }, []);

  // ───── 手机上左右滑：抽出来以后，上面盖一层能滑的 ─────
  const track = useRef<HTMLDivElement>(null);
  const tickRef = useRef<HTMLElement>(null);
  const [sliding, setSliding] = useState(false);
  const isOpen = open != null;
  useEffect(() => {
    if (wide || !isOpen) {
      setSliding(false);
      return;
    }
    const timer = window.setTimeout(() => setSliding(true), PULL_MS);
    return () => window.clearTimeout(timer);
  }, [isOpen, wide]);
  // 盖上去之前先滑到抽出来的那一张：两层一模一样，看不出换了。
  useLayoutEffect(() => {
    if (sliding && track.current != null) track.current.scrollLeft = index * (width + GAP);
    // 只在盖上去、宽度变了时；滑到哪张由手指决定。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [sliding, width]);
  const rest = useRef(0);
  useEffect(() => () => window.clearTimeout(rest.current), []);
  function handleSlide(): void {
    const element = track.current;
    if (element == null || !sliding || width === 0) return;
    const at = Math.min(list.length - 1, Math.max(0, element.scrollLeft / (width + GAP)));
    if (tickRef.current != null) {
      tickRef.current.style.transition = "none";
      tickRef.current.style.transform = `translateX(${(at * width) / list.length}px)`;
    }
    window.clearTimeout(rest.current);
    rest.current = window.setTimeout(() => {
      const poster = list[Math.round(at)];
      if (poster == null || Math.abs(at - Math.round(at)) > 0.02) return;
      if (tickRef.current != null) tickRef.current.style.removeProperty("transition");
      if (poster.id === openId) return;
      haptic();
      setOpenId(poster.id);
      onSeen(poster.id);
    }, REST_MS);
  }

  // ───── 说明那一行：开着「译」时是译文 ─────
  const translate = useTranslate(language);
  const auto = translate.auto("discover");
  const shown = last.current;
  const source = shown == null ? null : `${shown.name}｜-`;
  useWantTexts(translate, auto && open != null, "part", "", useMemo(() => (source == null ? [] : [source]), [source]));
  const translated = auto && source != null ? chapterText(translate.text("part", source))?.title ?? null : null;

  const posterWidth = wide ? WIDE_POSTER : width;
  const tick = open == null ? { left: 0, width: TICK } : wide ? { left: index * WIDE_SPINE, width: TICK } : { left: (index * width) / list.length, width: width / list.length };
  return (
    <section
      ref={measure}
      className={`shelf ${wide ? "wide" : ""}`}
      data-open={open != null ? "" : undefined}
      aria-label={copy.shelf}
      style={{ "--poster-w": `${posterWidth}px`, "--poster-h": `${Math.round(posterWidth / RATIO)}px`, "--spine-w": `${WIDE_SPINE}px` } as CSSProperties}
    >
      <div className="shelf-stage">
      <div className="shelf-row">
        {list.map((poster, at) => (
          <Spine
            key={poster.id}
            poster={poster}
            label={poster.id === openId ? copy.open(poster.spine) : copy.pull(poster.spine)}
            on={poster.id === openId}
            // 抽出来的那张和它两边的先下好，滑过去时就有。
            near={ahead || (open != null && Math.abs(at - index) <= 1)}
            fresh={!seen.has(poster.id)}
            hidden={!wide && open != null && poster.id !== openId}
            onClick={() => (poster.id === openId ? enter(poster) : pull(at))}
          />
        ))}
      </div>
      {wide || open == null ? null : (
        <div ref={track} className="shelf-track" data-on={sliding ? "" : undefined} onScroll={handleSlide}>
          {list.map((poster, at) => (
            <button
              key={poster.id}
              type="button"
              aria-label={copy.open(poster.spine)}
              tabIndex={poster.id === openId ? undefined : -1}
              onClick={() => (poster.id === openId ? enter(poster) : track.current?.scrollTo({ left: at * (width + GAP), behavior: "smooth" }))}
            >
              <PosterArt poster={poster} wanted={ahead || Math.abs(at - index) <= 1} />
            </button>
          ))}
        </div>
      )}
      </div>
      <div className="shelf-board"><i ref={tickRef} style={{ width: tick.width, transform: `translateX(${tick.left}px)` }} /></div>
      <div className="shelf-note" aria-hidden={open == null}>
        <div style={wide ? { paddingLeft: tick.left } : undefined}>
          <button type="button" className="shelf-name" tabIndex={open == null ? -1 : undefined} onClick={() => open != null && enter(open)}>
            <span key={`${shown?.id}|${translated == null}`} className="clip1 appear" lang={translated == null ? "ja" : undefined}>{translated ?? shown?.name}</span>
            <ChevronRightIcon size={14} />
          </button>
          <button type="button" className="shelf-back" tabIndex={open == null ? -1 : undefined} onClick={() => {
            haptic();
            setOpenId(null);
          }}>{copy.putBack}</button>
        </div>
      </div>
    </section>
  );
}

function Spine({ poster, label, on, near, fresh, hidden, onClick }: {
  poster: Poster;
  label: string;
  on: boolean;
  near: boolean;
  fresh: boolean;
  hidden: boolean;
  onClick: () => void;
}) {
  // 手指一碰到就开始下图，抽出来时大多已经到了。
  const [touched, setTouched] = useState(false);
  return (
    <button
      type="button"
      className={`spine ${on ? "on" : ""}`}
      aria-label={label}
      aria-expanded={on}
      tabIndex={hidden ? -1 : undefined}
      onPointerDown={() => setTouched(true)}
      onClick={onClick}
    >
      <PosterArt poster={poster} wanted={on || near || touched} />
      <span className="spine-name" lang="ja"><Vertical text={poster.spine} /></span>
      {fresh ? <i className="spine-new" aria-hidden="true" /> : null}
    </button>
  );
}

/** 一张海报。要过一次的图留着。 */
function PosterArt({ poster, wanted }: { poster: Poster; wanted: boolean }) {
  const kept = useRef(false);
  if (wanted) kept.current = true;
  const image = useImage(kept.current ? poster.imageUrl : null);
  return (
    <span className="poster">
      {/* 图还没到（或者下不来）时，纸上先有名字。 */}
      <span className="poster-word" lang="ja">{poster.spine}</span>
      {image.src != null ? <img src={image.src} alt="" draggable={false} referrerPolicy="no-referrer" onError={image.onError} /> : null}
    </span>
  );
}

/**
 * 竖着写的名字。网页字体切片时去掉了竖排用的数据（tools/build_web_fonts.py），浏览器会把每个字的位置算得偏大：
 * 汉字、假名一个字一格，格子的高度自己定。两位以内的数字横着放在一格里，英文整段横躺。
 */
function Vertical({ text }: { text: string }) {
  const parts = text.match(/\d+|[A-Za-z][\w'’&.\-]*|\s+|./gu) ?? [];
  return (
    <span>
      {parts.map((part, index) => (/^\d{1,2}$/u.test(part)
        ? <span key={index} className="v-num">{part}</span>
        : /^(?:\d|[A-Za-z])/u.test(part) ? <span key={index} className="v-run">{part}</span>
        : /^\s/u.test(part) ? " " : <span key={index} className="v-char">{part}</span>))}
    </span>
  );
}
