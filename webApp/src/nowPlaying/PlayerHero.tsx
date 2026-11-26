import type { ReactNode } from "react";
import type { ProgramEntry, StationSummary } from "../types";
import type { PlayerCopy } from "./copy";
import { ChevronIcon } from "./icons";
import { StarIcon } from "../sections/icons";

/** 收藏开关（播放页顶栏的 ☆ 收藏这个台、「关于本节目」里的 ☆ 收藏这档节目）。 */
export interface FavoriteToggle {
  saved: boolean;
  label: string;
  savedLabel: string;
  onToggle: () => void;
}

/**
 * 播放页顶栏：收起按钮、「台名 · 地区」、右边台标底板。回听时台标换成「● 回到直播」。
 * 手机上和下面的舞台连成一块颜色；桌面上是页面底色的横条。
 */
export function PlayerTopBar({
  copy,
  station,
  subtitle,
  onClose,
  onReturnToLive,
  favorite = null,
}: {
  copy: PlayerCopy;
  station: StationSummary | null;
  subtitle: string | null;
  onClose: () => void;
  /** 只在回听时出现。 */
  onReturnToLive: (() => void) | null;
  /** 台名右边的 ☆：收藏这个台（「我的」里点一下就能听）。 */
  favorite?: FavoriteToggle | null;
}) {
  return (
    <header className="player-topbar">
      <button type="button" className="player-topbar-close" aria-label={copy.collapse} onClick={onClose}>
        <ChevronIcon direction="down" />
      </button>
      <div className="player-topbar-title clip1">
        <strong>{station?.name ?? ""}</strong>
        {subtitle ? <span> · {subtitle}</span> : null}
      </div>
      {favorite != null ? (
        <button
          type="button"
          className={`player-star ${favorite.saved ? "on" : ""}`}
          data-press="round"
          aria-pressed={favorite.saved}
          aria-label={favorite.saved ? favorite.savedLabel : favorite.label}
          title={favorite.saved ? favorite.savedLabel : favorite.label}
          onClick={favorite.onToggle}
        >
          <StarIcon on={favorite.saved} />
        </button>
      ) : null}
      {onReturnToLive != null ? (
        <button type="button" className="player-live-pill" onClick={onReturnToLive}>
          <i aria-hidden="true" />
          {copy.returnToLive}
        </button>
      ) : station != null ? (
        <div className="player-logo-plate">
          <img src={station.logoUrl} alt={station.name} loading="lazy" referrerPolicy="no-referrer" />
        </div>
      ) : null}
    </header>
  );
}

/** 舞台：整宽封面（按原比例完整显示，不裁切）、时段、标题、主持人，下面接进度条和按钮。 */
export function PlayerHero({
  station,
  program,
  meta,
  children,
}: {
  station: StationSummary;
  program: ProgramEntry | null;
  meta: string;
  children: ReactNode;
}) {
  return (
    <section className="player-hero">
      {program?.imageUrl ? (
        <img className="player-cover" src={program.imageUrl} alt="" referrerPolicy="no-referrer" />
      ) : (
        <div className="player-cover-fallback">
          <div className="player-logo-plate large">
            <img src={station.logoUrl} alt="" referrerPolicy="no-referrer" />
          </div>
        </div>
      )}
      <div className="player-meta tnum">{meta}</div>
      {/* 节目信息取到、或者换了一档时淡入（key 变了就是新的一块）。 */}
      <h1 key={program?.title ?? station.id} className="player-title clamp2 appear">{program?.title ?? station.name}</h1>
      {program?.performer ? (
        <div key={program.performer} className="player-performer clip1 appear">{program.performer}</div>
      ) : null}
      {children}
    </section>
  );
}
