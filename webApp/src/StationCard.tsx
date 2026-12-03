import { useState } from "react";
import type { CSSProperties } from "react";
import { fitLogo, wideLogoUrl } from "./stationLogo";
import type { StationProgramSlot, StationSummary } from "./types";

/** ready：有当前节目；loading：还没拿到数据；unavailable：请求过但没有（失败或该台不在数据里）。 */
export type StationProgramState = "ready" | "loading" | "unavailable";

// 换地区时前几张卡片依次淡入（只在触摸设备上，见 styles.css 的 card-enter）；后面的直接出现。
const ENTER_STAGGER_COUNT = 8;

// 台标尺寸：手机封面下面的签条、桌面右边的台标栏、没有封面时整块放台标。驾驶模式整体放大 1.2 倍。
const STRIP_LOGO = { maxW: 80, maxH: 18, area: 720 };
const SIDE_LOGO = { maxW: 74, maxH: 26, area: 1500 };
const SOLO_LOGO = { maxW: 96, maxH: 44, area: 2400 };

/**
 * 电台卡片：墨色细框圆角卡，卡片底边就是节目进度。Compose 的 StationCard 是同一套设计。
 * - wide（桌面，canvas「方案 A」）：左边 16:9 节目图；中间「台名（地区标签）…… 结束时间」、节目名两行、主持人；
 *   最右边一栏台标，一眼扫过去好找台。
 * - compact（手机，最早那一版）：左边上面是封面、下面一条白底台标；右边台名、节目名两行、「结束时间 · 主持人」。
 */
export function StationCard({
  station,
  active,
  playing,
  program,
  programState,
  progress,
  endLabel,
  areaLabel,
  emphasized = false,
  layout = "wide",
  enterIndex,
  onSelect,
}: {
  station: StationSummary;
  /** 当前选中的台（韓紅花双线框、红色台名）。 */
  active: boolean;
  /** 当前选中且正在出声：台名前的音柱会跳动。 */
  playing: boolean;
  program: StationProgramSlot | null;
  programState: StationProgramState;
  /** 节目已播出的比例（0–1）。 */
  progress: number;
  /** 如「〜12:45」，已按语言格式化。 */
  endLabel: string | null;
  /** 电台不属于当前浏览地区时，标出它的覆盖范围（如「近畿」「全国」）。 */
  areaLabel?: string | null;
  /** 驾驶模式：放大，隐藏主持人。 */
  emphasized?: boolean;
  layout?: "wide" | "compact";
  /** 在列表里的顺序：前 8 张进场时依次错开 35ms。 */
  enterIndex?: number;
  onSelect: () => void;
}) {
  const scale = emphasized ? 1.2 : 1;
  const [failedCoverUrl, setFailedCoverUrl] = useState<string | null>(null);
  const coverUrl = program?.imageUrl && program.imageUrl !== failedCoverUrl ? program.imageUrl : null;
  const performer = emphasized ? null : program?.performer;
  // 没有节目数据时台名本身就是标题，不再重复放眉标；台号和地区标签放到下面一行。
  const unavailable = programState === "unavailable";
  const compact = layout === "compact";
  // 手机：第三行是「结束时间 · 主持人」；桌面：结束时间在第一行右边，第三行只有主持人。
  const meta = program
    ? compact ? [endLabel, performer].filter(Boolean).join(" · ") || null : performer
    : unavailable ? station.id : null;
  const cover = coverUrl ? (
    <img
      className="station-cover"
      src={coverUrl}
      alt=""
      loading="lazy"
      referrerPolicy="no-referrer"
      onError={() => setFailedCoverUrl(coverUrl)}
    />
  ) : null;

  const staggered = enterIndex != null && enterIndex < ENTER_STAGGER_COUNT;
  return (
    <button
      type="button"
      className={`station-card ${compact ? "compact" : "wide"} ${active ? "active" : ""}`}
      data-press="card"
      data-enter={staggered ? "" : undefined}
      style={staggered ? ({ "--enter-i": enterIndex } as CSSProperties) : undefined}
      aria-label={program ? `${station.name}：${program.title}` : station.name}
      onClick={onSelect}
    >
      <span className={`station-media ${coverUrl ? "" : "solo"}`}>
        {cover != null && compact ? (
          <>
            {cover}
            <span className="station-logo-strip">
              <StationLogo station={station} size={STRIP_LOGO} scale={scale} />
            </span>
          </>
        ) : cover != null ? (
          cover
        ) : (
          <StationLogo station={station} size={SOLO_LOGO} scale={scale} />
        )}
      </span>

      <span className="station-copy">
        {unavailable ? null : (
          <span className="station-eyebrow">
            {active ? <EqualizerIcon playing={playing} /> : null}
            <span className="station-eyebrow-name">{station.name}</span>
            {areaLabel ? <span className="station-card-area">{areaLabel}</span> : null}
            {program && endLabel && !compact ? <span className="station-until tnum">{endLabel}</span> : null}
          </span>
        )}
        {programState === "loading" ? (
          <span className="station-skeleton" aria-hidden="true">
            <span />
            <span />
          </span>
        ) : (
          <strong key={program?.title ?? station.id} className="station-program-title appear">
            {program?.title ?? station.name}
          </strong>
        )}
        {meta || (unavailable && areaLabel) ? (
          <span key={meta ?? ""} className="station-program-meta appear">
            {unavailable && areaLabel ? <span className="station-card-area">{areaLabel}</span> : null}
            {meta ? <span className="station-program-meta-text">{meta}</span> : null}
          </span>
        ) : null}
      </span>

      {compact ? null : (
        <span className="station-side-logo" aria-hidden="true">
          <span className="logo-plate">
            <StationLogo station={station} size={SIDE_LOGO} scale={scale} />
          </span>
        </span>
      )}

      {program ? (
        <span className="station-progress" aria-hidden="true">
          <i style={{ width: `${(progress * 100).toFixed(1)}%` }} />
        </span>
      ) : null}
    </button>
  );
}

/** 当前台的小音柱：正在出声时跳动，暂停时静止。 */
function EqualizerIcon({ playing }: { playing: boolean }) {
  return (
    <span className={`station-eq ${playing ? "playing" : ""}`} aria-hidden="true">
      <i />
      <i />
      <i />
    </span>
  );
}

/**
 * 封面 + 台标（96:86，和手机卡片左边那块一样）：上面 16:10 节目图，下面一条台标；没有节目图时整块放台标。
 * 「我的」里收藏的电台格子用它（格子自己的边框和底色在外面）。
 */
export function StationArt({ station, coverUrl, scale }: { station: StationSummary; coverUrl: string | null; scale: number }) {
  const [failedCoverUrl, setFailedCoverUrl] = useState<string | null>(null);
  const shown = coverUrl && coverUrl !== failedCoverUrl ? coverUrl : null;
  return (
    <span className={`station-art ${shown ? "" : "solo"}`}>
      {shown ? (
        <>
          <img className="station-cover" src={shown} alt="" loading="lazy" referrerPolicy="no-referrer" onError={() => setFailedCoverUrl(shown)} />
          <span className="station-logo-strip">
            <StationLogo station={station} size={STRIP_LOGO} scale={scale} />
          </span>
        </>
      ) : (
        <StationLogo station={station} size={SOLO_LOGO} scale={scale * 0.85} />
      )}
    </span>
  );
}

/** 按测量好的墨迹范围裁掉台标的透明边；没有测量数据或高清图加载失败时，退回普通缩放的小图。 */
export function StationLogo({
  station,
  size,
  scale,
}: {
  station: StationSummary;
  size: { maxW: number; maxH: number; area: number };
  scale: number;
}) {
  const [failed, setFailed] = useState(false);
  const box = failed ? null : fitLogo(station.id, size.maxW * scale, size.maxH * scale, size.area * scale * scale);

  if (box == null) {
    return (
      <img
        className="station-logo-fallback"
        src={station.logoUrl}
        alt=""
        loading="lazy"
        referrerPolicy="no-referrer"
        style={{ maxWidth: size.maxW * scale, maxHeight: size.maxH * scale }}
      />
    );
  }

  return (
    <span className="station-logo-crop" style={{ width: box.inkW, height: box.inkH }}>
      <img
        src={wideLogoUrl(station.id)}
        alt=""
        loading="lazy"
        referrerPolicy="no-referrer"
        onError={() => setFailed(true)}
        style={{ width: box.imgW, height: box.imgH, left: -box.offsetX, top: -box.offsetY }}
      />
    </span>
  );
}
