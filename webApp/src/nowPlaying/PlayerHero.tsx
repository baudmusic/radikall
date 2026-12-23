import { useState, type CSSProperties, type ReactNode } from "react";
import type { ProgramEntry, StationSummary } from "../types";
import type { PlayerCopy } from "./copy";
import { ChevronIcon } from "./icons";
import { ShareIcon, StarIcon } from "../sections/icons";

/** 收藏开关（播放页顶栏的 ☆ 收藏这个台；收藏节目在节目主页里）。 */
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
  share = null,
}: {
  copy: PlayerCopy;
  station: StationSummary | null;
  subtitle: string | null;
  onClose: () => void;
  /** 只在回听时出现。 */
  onReturnToLive: (() => void) | null;
  /** 台名右边的 ☆：收藏这个台（「我的」里点一下就能听）。 */
  favorite?: FavoriteToggle | null;
  /** 分享现在这一刻。 */
  share?: { label: string; onShare: () => void } | null;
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
      {share != null ? (
        <button type="button" className="player-star" data-press="round" aria-label={share.label} title={share.label} onClick={share.onShare}>
          <ShareIcon />
        </button>
      ) : null}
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
        <button type="button" className="player-live-pill" onClick={onReturnToLive} data-tour="replay">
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

/**
 * 舞台：整宽封面（按原比例完整显示，不裁切）、时段、标题、主持人，下面接进度条和按钮。
 * 桌面上窗口矮时封面按高度等比缩小（居中），整张卡片正好放进那一栏，不出滚动条；
 * 为此外框要知道图片的宽高比（--cover-ratio，图片到之前按 radiko 节目图的 16:10）。
 */
export function PlayerHero({
  station,
  program,
  meta,
  onOpenProgram = null,
  children,
}: {
  station: StationSummary;
  program: ProgramEntry | null;
  meta: string;
  /** 点节目名：节目主页。 */
  onOpenProgram?: (() => void) | null;
  children: ReactNode;
}) {
  const [coverRatio, setCoverRatio] = useState<{ url: string; ratio: string } | null>(null);
  const imageUrl = program?.imageUrl ?? null;
  const ratio = coverRatio != null && coverRatio.url === imageUrl ? coverRatio.ratio : null;
  return (
    <section className="player-hero">
      {imageUrl ? (
        <div className="player-cover-frame" style={ratio != null ? ({ "--cover-ratio": ratio } as CSSProperties) : undefined}>
          <img
            className="player-cover"
            src={imageUrl}
            alt=""
            referrerPolicy="no-referrer"
            onLoad={(event) => {
              const { naturalWidth, naturalHeight } = event.currentTarget;
              if (naturalWidth > 0 && naturalHeight > 0) {
                setCoverRatio({ url: imageUrl, ratio: `${naturalWidth} / ${naturalHeight}` });
              }
            }}
          />
        </div>
      ) : (
        <div className="player-cover-fallback">
          <div className="player-logo-plate large">
            <img src={station.logoUrl} alt="" referrerPolicy="no-referrer" />
          </div>
        </div>
      )}
      <div className="player-meta tnum">{meta}</div>
      {/* 节目信息取到、或者换了一档时淡入（key 变了就是新的一块）。 */}
      <h1 key={program?.title ?? station.id} className="player-title appear">
        {onOpenProgram != null && program != null ? (
          <button type="button" className="player-title-open clamp2" onClick={onOpenProgram}>{program.title}</button>
        ) : <span className="clamp2">{program?.title ?? station.name}</span>}
      </h1>
      {program?.performer ? (
        <div key={program.performer} className="player-performer clip1 appear">{program.performer}</div>
      ) : null}
      {children}
    </section>
  );
}
