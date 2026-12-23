import { useEffect, useRef, useState, type CSSProperties, type ReactNode } from "react";
import { imageRatio } from "../fades";
import { useSmoothHeight } from "../translate/useSmoothHeight";

const SWAP_MS = 420;
/** 新封面最多等这么久，还没下载好也先换过去。 */
const COVER_WAIT_MS = 1_200;

/**
 * 换了一档节目：旧的字往上淡出，新的从下面浮上来，高度平滑地变。[id] 变了才算换了一档，同一档里改字（还剩几分钟）直接改。
 */
export function HeroSwap({ id, children }: { id: string; children: ReactNode }) {
  const last = useRef<ReactNode>(children);
  const [now, setNow] = useState(id);
  const [leaving, setLeaving] = useState<{ id: string; node: ReactNode } | null>(null);
  if (now !== id) {
    setNow(id);
    setLeaving({ id: now, node: last.current });
  } else {
    last.current = children;
  }
  useEffect(() => {
    if (leaving == null) return;
    const timer = window.setTimeout(() => setLeaving(null), SWAP_MS);
    return () => window.clearTimeout(timer);
  }, [leaving]);
  const box = useSmoothHeight<HTMLDivElement>(id);
  return (
    <div ref={box} className="hero-swap" data-swapping={leaving != null || undefined}>
      {leaving != null && leaving.id !== id ? <div key={leaving.id} className="hero-swap-old" aria-hidden="true">{leaving.node}</div> : null}
      <div key={id} className="hero-swap-new">{children}</div>
    </div>
  );
}

/**
 * 节目图：换了一张时，旧的留着，等新的下载好再在上面淡掉。外框按图的宽高比先占好地方（看过的图记着比例），
 * 图到了不会把下面的字推下去。
 */
export function HeroCover({ url }: { url: string }) {
  const [shown, setShown] = useState(url);
  const [leaving, setLeaving] = useState<string | null>(null);
  const [ratios, setRatios] = useState<ReadonlyMap<string, string>>(() => new Map());
  useEffect(() => {
    if (url === shown) return;
    let done = false;
    const image = new Image();
    const go = () => {
      if (done) return;
      done = true;
      if (image.naturalWidth > 0) setRatios((previous) => new Map(previous).set(url, `${image.naturalWidth} / ${image.naturalHeight}`));
      setLeaving(shown);
      setShown(url);
    };
    image.referrerPolicy = "no-referrer";
    image.onload = go;
    image.onerror = go;
    image.src = url;
    const timer = window.setTimeout(go, COVER_WAIT_MS);
    return () => {
      done = true;
      window.clearTimeout(timer);
    };
  }, [url, shown]);
  useEffect(() => {
    if (leaving == null) return;
    const timer = window.setTimeout(() => setLeaving(null), SWAP_MS);
    return () => window.clearTimeout(timer);
  }, [leaving]);
  const ratio = ratios.get(shown) ?? imageRatio(shown);
  return (
    <div className="player-cover-frame" data-swapping={leaving != null || undefined} style={ratio != null ? ({ "--cover-ratio": ratio } as CSSProperties) : undefined}>
      <img
        key={shown}
        className="player-cover"
        src={shown}
        alt=""
        referrerPolicy="no-referrer"
        onLoad={(event) => {
          const { naturalWidth, naturalHeight } = event.currentTarget;
          if (naturalWidth > 0 && naturalHeight > 0) setRatios((previous) => (previous.has(shown) ? previous : new Map(previous).set(shown, `${naturalWidth} / ${naturalHeight}`)));
        }}
      />
      {leaving != null && leaving !== shown ? <img key={leaving} className="player-cover leaving" src={leaving} alt="" aria-hidden="true" referrerPolicy="no-referrer" /> : null}
    </div>
  );
}
