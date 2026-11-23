import { JAPAN_MAP } from "../japanMap";
import type { PlayerCopy } from "./copy";

/**
 * 可收听地区地图：真实轮廓，可收听的都道府县填色，当前地区用韓紅花。
 * 冲绳在右下角放大 2 倍的虚线小框里；北方四岛只画虚线轮廓，不填色。
 * 默认左上角叠着「7 个地区可收听」和图例（日本海那一块是空的）；
 * 宽屏方案 C 里地图和说明左右分开，这时 showSummary 为 false，说明由 AreaMapSummary 另外放。
 */
export function ServiceAreaMap({
  copy,
  areaIds,
  currentAreaId,
  nationwide,
  areaNames,
  showSummary = true,
}: {
  copy: PlayerCopy;
  areaIds: ReadonlySet<string>;
  currentAreaId: string | null;
  nationwide: boolean;
  /** 读屏用的地区名，已按顺序排好。 */
  areaNames: readonly string[];
  showSummary?: boolean;
}) {
  const inset = JAPAN_MAP.okinawaInset;
  return (
    <div className="area-map">
      <svg
        className="area-map-svg"
        viewBox={`0 0 ${JAPAN_MAP.width} ${JAPAN_MAP.height}`}
        role="img"
        aria-label={copy.mapLabel(areaNames.join("、"))}
      >
        {Object.entries(JAPAN_MAP.prefectures).map(([id, d]) => (
          <path
            key={id}
            d={d}
            className={id === currentAreaId ? "cur" : areaIds.has(id) ? "on" : "off"}
          />
        ))}
        <path d={JAPAN_MAP.northernTerritories} className="nt" />
        <rect className="inset" x={inset.x} y={inset.y} width={inset.width} height={inset.height} rx={8} />
        <text className="inset-label" x={inset.x} y={inset.y - 9}>
          {copy.okinawa}
        </text>
      </svg>
      {showSummary ? (
        <div className="area-map-summary">
          <AreaMapSummary copy={copy} count={areaIds.size} nationwide={nationwide} />
        </div>
      ) : null}
    </div>
  );
}

/** 「7 个地区可收听」和三种颜色的图例。 */
export function AreaMapSummary({
  copy,
  count,
  nationwide,
}: {
  copy: PlayerCopy;
  count: number;
  nationwide: boolean;
}) {
  return (
    <>
      <div className="area-map-count">
        <span className="tnum">{count}</span>
        <span>{nationwide ? copy.nationwideCount : copy.areaCount}</span>
      </div>
      <div className="area-map-legend">
        <span><i className="cur" />{copy.legendCurrent}</span>
        <span><i className="on" />{copy.legendOn}</span>
        <span><i className="off" />{copy.legendOff}</span>
      </div>
    </>
  );
}
