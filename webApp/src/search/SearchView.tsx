import { useLayoutEffect, useRef, useState } from "react";
import type { CSSProperties, ReactNode } from "react";
import { broadcastClock, broadcastDayKey } from "../broadcastDay";
import { favoriteKey, reminderId } from "../library";
import type { LibraryCopy } from "../libraryCopy";
import { dayLabel, monthDay } from "../nowPlaying/time";
import { BellIcon, ChevronRightIcon, SearchTabIcon, SmallPlayIcon, StarIcon, XIcon } from "../sections/icons";
import { SectionHead } from "../sections/MainTabs";
import type { DetailTarget } from "../program/week";
import { useLongPress } from "../sections/StationMenu";
import { StationLogo } from "../StationCard";
import { PeopleResults } from "../people/PeopleResults";
import { savedCopy } from "../savedCopy";
import { haptic } from "../touchMotion";
import type { LanguageCode, ProgramEntry, StationSummary } from "../types";
import { isEmptyOutcome, seriesKey, type PopularProgram, type SearchGroup, type SearchHit } from "./understand";
import type { ProgramSearchState, SearchFilter } from "./useProgramSearch";

export interface SearchActions {
  onOpenPerson: (person: { id: string | null; name: string; imageUrl?: string | null }) => void;
  onQueryChange: (query: string) => void;
  onSubmit: (query: string) => void;
  onSearchOriginal: () => void;
  onFilter: (filter: SearchFilter) => void;
  onRemoveRecent: (query: string) => void;
  onClearRecent: () => void;
  onPlayStation: (station: StationSummary) => void;
  onPlayLive: (stationId: string) => void;
  onReplay: (program: ProgramEntry) => void;
  onRemind: (hit: SearchHit) => void;
  onToggleFavorite: (hit: SearchHit) => void;
  /** 点节目名（整行）：打开节目详情。 */
  onOpenDetail: (target: DetailTarget) => void;
  /** 长按 / 右键电台格子。 */
  onStationMenu: (station: StationSummary, element: HTMLElement) => void;
}

export function hitToProgram(hit: { stationId: string; title: string; performer: string; startAt: string; endAt: string; imageUrl: string | null }, timefreeAvailable = true): ProgramEntry {
  return {
    stationId: hit.stationId,
    title: hit.title,
    description: "",
    performer: hit.performer || null,
    startAt: hit.startAt,
    endAt: hit.endAt,
    info: null,
    imageUrl: hit.imageUrl,
    url: null,
    timefreeAvailable,
  };
}

/** 「11/25 周三」和按 radiko 播出日写的时刻「25:00」。 */
export function dayAndClock(startAt: string, language: LanguageCode): [string, string] {
  const dayKey = broadcastDayKey(startAt);
  return [dayLabel(dayKey, language), broadcastClock(startAt, dayKey)];
}

/** 结果最多前 8 行依次出现（错开 35ms），后面的直接出现。 */
const STAGGER_ROWS = 8;

/**
 * 节目搜索（canvas「第五轮 · 搜索」「多语言搜索」）。Compose 的 SearchScreen 是同一套设计。
 * 还没输入：最近搜索 + 「大家在回听」（回听人气排行，一列像目录一样的字，前三名的号码是韓紅花）。
 * 有结果：「按 … 搜索」一行（换过写法时）、筛选、最佳匹配、正在播 / 将播出 / 可以回听、折起来的「只在介绍里提到」。
 * 桌面：搜索框在顶栏里，人气排行放右边一栏。
 */
export function SearchView({
  language,
  copy,
  query,
  search,
  filter,
  popular,
  areaLabel,
  scopeLabel,
  recentSearches,
  stationMatches,
  stationsById,
  reminderIds,
  favoriteKeys,
  favoriteStationIds,
  wide,
  showField,
  actions,
  hint = null,
}: {
  language: LanguageCode;
  copy: LibraryCopy;
  query: string;
  search: ProgramSearchState;
  filter: SearchFilter;
  popular: PopularProgram[];
  /** 人气排行的地区（「东京 · 过去 7 天」）。 */
  areaLabel: string;
  /** 节目搜索的范围（「全国 · 共 12 档」）。 */
  scopeLabel: string;
  recentSearches: string[];
  stationMatches: StationSummary[];
  stationsById: Map<string, StationSummary>;
  reminderIds: Set<string>;
  favoriteKeys: Set<string>;
  favoriteStationIds: Set<string>;
  wide: boolean;
  showField: boolean;
  actions: SearchActions;
  /** 还没输入时最上面的提示（新版导览「用中文也能搜」）。 */
  hint?: ReactNode;
}) {
  const stationName = (id: string) => stationsById.get(id)?.name ?? id;
  const blank = query.trim() === "";
  // 筛选和结果一变，整块重新淡入、前几行依次出现。
  const outcome = search.outcome;
  const version = outcome == null ? "none" : `${search.plan?.original}|${search.originalOnly}|${filter}`;

  // 「大家在回听」：数据到了才整块出现（不先出一个空标题），标题淡入，下面一行行错开 35ms 浮上来。
  const popularBlock = popular.length === 0 ? null : (
    <section className="search-section popular-block" key={`popular-${areaLabel}`}>
      <SectionHead title={copy.popularTitle}>
        <span className="section-sub">{copy.popularSubtitle(areaLabel)}</span>
      </SectionHead>
      <ol className="rank-list">
        {popular.slice(0, wide ? 10 : 8).map((program, index) => {
          const [day, clock] = dayAndClock(program.startAt, language);
          return (
            <li key={`${program.stationId}@${program.startAt}`} className="stagger" style={{ "--i": index + 1 } as CSSProperties}>
              <button
                type="button"
                className="rank-row"
                data-press="row"
                onClick={() => actions.onOpenDetail({ ...program })}
              >
                <span className={`rank-n tnum ${index < 3 ? "top" : ""}`}>{index + 1}</span>
                <span className="rank-x">
                  <span className="rank-t clamp2">{program.title}</span>
                  <span className="rank-m clip1">{[stationName(program.stationId), `${day} ${clock}`, program.performer].filter(Boolean).join(" · ")}</span>
                </span>
              </button>
            </li>
          );
        })}
      </ol>
    </section>
  );

  return (
    <div className={`search-view ${wide ? "wide" : ""}`}>
      {showField ? (
        <form
          className="search-top"
          role="search"
          onSubmit={(event) => {
            event.preventDefault();
            (document.activeElement as HTMLElement | null)?.blur();
            actions.onSubmit(query);
          }}
        >
          <ProgramSearchField copy={copy} value={query} onChange={actions.onQueryChange} autoFocus={blank} />
        </form>
      ) : null}
      <span className={`search-line ${search.loading ? "run" : ""}`} aria-hidden="true">
        <i />
      </span>

      {blank ? (
        <div className="search-columns">
          <div className="search-main">
            {hint}
            {recentSearches.length > 0 ? (
              <section className="search-section">
                <SectionHead title={copy.recentSearches}>
                  <button type="button" className="text-button" onClick={actions.onClearRecent}>
                    {copy.clearAction}
                  </button>
                </SectionHead>
                <div className="chip-row">
                  {recentSearches.map((item) => (
                    <span key={item} className="query-chip">
                      <button type="button" onClick={() => actions.onSubmit(item)}>
                        {item}
                      </button>
                      <button type="button" className="query-chip-x" aria-label={`${copy.removeAction} ${item}`} onClick={() => actions.onRemoveRecent(item)}>
                        <XIcon />
                      </button>
                    </span>
                  ))}
                </div>
              </section>
            ) : null}
            {wide ? null : popularBlock}
          </div>
          {wide ? <aside className="search-aside">{popularBlock}</aside> : null}
        </div>
      ) : (
        <div className="search-columns">
          <div className="search-main">
            {outcome != null || search.failed ? (
              <div className="search-meta appear" key={`meta-${search.plan?.original}-${search.originalOnly}`}>
                {outcome?.understood && !search.originalOnly ? (
                  <p className="understood">
                    {copy.searchedAsPrefix}
                    <b>{outcome.understood}</b>
                    {copy.searchedAsSuffix}
                    <button type="button" className="understood-alt" onClick={actions.onSearchOriginal}>
                      {copy.searchOriginalInstead(search.plan?.original ?? query)}
                    </button>
                  </p>
                ) : null}
                {outcome != null ? (
                  <div className="search-filter-row">
                    <FilterSegment
                      label={copy.filterLabel}
                      options={[
                        ["all", copy.filterAll],
                        ["past", copy.filterPast],
                        ["upcoming", copy.filterUpcoming],
                      ]}
                      value={filter}
                      onChange={actions.onFilter}
                    />
                    <span className="search-count">
                      {copy.searchCount(scopeLabel, new Set([...outcome.now, ...outcome.upcoming, ...outcome.past].map((group) => seriesKey(group.hit.title))).size)}
                    </span>
                  </div>
                ) : null}
              </div>
            ) : null}

            {search.plan != null && filter === "all" ? <PeopleResults language={language} copy={savedCopy(language)} keys={search.plan.keys} onOpen={actions.onOpenPerson} /> : null}

            {stationMatches.length > 0 && filter === "all" ? (
              <StationMatches
                copy={copy}
                stations={stationMatches}
                favoriteIds={favoriteStationIds}
                wide={wide}
                onPlay={actions.onPlayStation}
                onMenu={actions.onStationMenu}
              />
            ) : null}

            {search.failed ? <p className="search-empty appear">{copy.searchFailed}</p> : null}
            {outcome != null && isEmptyOutcome(outcome) && !search.loading && stationMatches.length === 0 ? (
              <p className="search-empty appear">{copy.noSearchResults(search.plan?.original ?? query)}</p>
            ) : null}

            {outcome != null ? (
              <Results
                key={version}
                language={language}
                copy={copy}
                filter={filter}
                outcome={outcome}
                originalQuery={search.plan?.original ?? query}
                stationName={stationName}
                stationsById={stationsById}
                reminderIds={reminderIds}
                favoriteKeys={favoriteKeys}
                wide={wide}
                actions={actions}
              />
            ) : null}
          </div>
          {wide ? <aside className="search-aside">{popularBlock}</aside> : null}
        </div>
      )}
    </div>
  );
}

function Results({
  language,
  copy,
  filter,
  outcome,
  originalQuery,
  stationName,
  stationsById,
  reminderIds,
  favoriteKeys,
  wide,
  actions,
}: {
  language: LanguageCode;
  copy: LibraryCopy;
  filter: SearchFilter;
  outcome: NonNullable<ProgramSearchState["outcome"]>;
  originalQuery: string;
  stationName: (id: string) => string;
  stationsById: Map<string, StationSummary>;
  reminderIds: Set<string>;
  favoriteKeys: Set<string>;
  wide: boolean;
  actions: SearchActions;
}) {
  let rowIndex = 0;
  const stagger = () => {
    const index = rowIndex++;
    return index < STAGGER_ROWS ? ({ "--i": index } as CSSProperties) : undefined;
  };
  const best = filter === "all" ? outcome.best : null;
  // 「全部」里最佳匹配卡片已经有这档节目的回听、提醒：下面几段不再重复列它。
  const bestSeries = best != null ? seriesKey(best.hit.title) : null;

  const section = (title: string, hint: string | null, all: SearchGroup[], action: (group: SearchGroup) => ReactNode) => {
    const groups = bestSeries == null ? all : all.filter((group) => seriesKey(group.hit.title) !== bestSeries);
    return groups.length === 0 ? null : (
      <section className="search-section">
        <SectionHead title={title}>{hint ? <span className="section-sub">{hint}</span> : null}</SectionHead>
        {groups.map((group) => (
          <ResultRow
            key={`${group.hit.stationId}@${group.hit.startAt}`}
            language={language}
            copy={copy}
            group={group}
            stationName={stationName}
            style={stagger()}
            action={action}
            favorite={favoriteKeys.has(favoriteKey(group.hit))}
            onOpen={actions.onOpenDetail}
          />
        ))}
      </section>
    );
  };

  const bestCard = best != null ? (
    <BestMatchCard
      language={language}
      copy={copy}
      group={best}
      alias={originalQuery}
      station={stationsById.get(best.hit.stationId) ?? null}
      latestPast={outcome.past.find((it) => seriesKey(it.hit.title) === bestSeries && it.hit.timefreeAvailable) ?? null}
      nextUp={outcome.upcoming.find((it) => seriesKey(it.hit.title) === bestSeries) ?? null}
      reminderIds={reminderIds}
      favorite={favoriteKeys.has(favoriteKey(best.hit))}
      actions={actions}
      style={stagger()}
    />
  ) : null;
  const now = filter === "all"
    ? section(copy.searchSectionNow, null, outcome.now, (group) => (
        <RoundButton className="red" label={copy.playAction} onClick={() => actions.onPlayLive(group.hit.stationId)}>
          <SmallPlayIcon />
        </RoundButton>
      ))
    : null;
  const upcoming = filter !== "past"
    ? section(copy.searchSectionUpcoming, copy.searchUpcomingHint, outcome.upcoming, (group) => (
        <BellButton on={reminderIds.has(reminderId(group.hit))} label={copy.remindAction} onClick={() => actions.onRemind(group.hit)} />
      ))
    : null;
  const past = filter !== "upcoming"
    ? section(copy.searchSectionPast, copy.searchPastHint, outcome.past, (group) =>
        group.hit.timefreeAvailable ? (
          <RoundButton label={copy.playAction} onClick={() => actions.onReplay(hitToProgram(group.hit, true))}>
            <SmallPlayIcon />
          </RoundButton>
        ) : (
          <span className="row-note">{copy.notReplayable}</span>
        ),
      )
    : null;
  const mentions = filter === "all" && outcome.mentions.length > 0 ? (
    <MentionsFold
      language={language}
      copy={copy}
      mentions={outcome.mentions}
      keyText={outcome.understood ?? originalQuery}
      stationName={stationName}
      actions={actions}
    />
  ) : null;

  // 桌面（canvas「桌面 · 搜索」）：左边最佳匹配、正在播、将播出，右边可以回听；两边都有内容时才分两栏。
  const left = [bestCard, now, upcoming].some((it) => it != null);
  const right = past != null || mentions != null;
  if (wide && left && right) {
    return (
      <div className="search-results two">
        <div>
          {bestCard}
          {now}
          {upcoming}
        </div>
        <div>
          {past}
          {mentions}
        </div>
      </div>
    );
  }
  return (
    <div className="search-results">
      {bestCard}
      {now}
      {upcoming}
      {past}
      {mentions}
    </div>
  );
}

/**
 * 一档节目：左边日期和开始时刻（播出日写法），中间节目名两行和「台 · 时段 · 主持人」，右边动作。
 * 同一个节目还有别的几次播出时，下面一行「还有 N 次播出」，点开在下面列出每一次（各自带动作）。
 */
function ResultRow({
  language,
  copy,
  group,
  stationName,
  style,
  action,
  favorite = false,
  onOpen,
}: {
  language: LanguageCode;
  copy: LibraryCopy;
  group: SearchGroup;
  stationName: (id: string) => string;
  style?: CSSProperties;
  action?: (group: SearchGroup) => ReactNode;
  /** 已收藏的节目：台名前面一颗韓紅花小星（只是标记）。 */
  favorite?: boolean;
  onOpen: (target: DetailTarget) => void;
}) {
  const [open, setOpen] = useState(false);
  const hit = group.hit;
  const [day, clock] = dayAndClock(hit.startAt, language);
  const endClock = broadcastClock(hit.endAt, broadcastDayKey(hit.startAt));
  const live = hit.status === "now";
  const others = group.otherAirings ?? [];
  return (
    <div className={`result-item ${style ? "stagger" : ""} ${open ? "open" : ""}`} style={style}>
      <div className="result-row">
        <span className="result-time row-open-aux" aria-hidden="true" onClick={() => onOpen({ ...hit })}>
          <span className="result-day">{live ? copy.today : day}</span>
          <span className="result-clock tnum">{clock}</span>
        </span>
        <span className="result-x">
          <button type="button" className="row-open result-open-x" onClick={() => onOpen({ ...hit })}>
            <span className="result-t clamp2">{hit.title}</span>
            <span className="result-m clip1">
              {favorite ? (
                <span className="fav-mark" aria-label={copy.favoritedLabel}>
                  <StarIcon on size={11} />
                </span>
              ) : null}
              {live ? <span className="live-tag">{copy.onAirNowTag}</span> : null}
              {live ? " · " : null}
              {[stationsLabel(group, stationName, copy), `${clock}–${endClock}`, hit.performer].filter(Boolean).join(" · ")}
            </span>
          </button>
          {others.length > 0 ? (
            <button type="button" className="airings-toggle" aria-expanded={open} onClick={() => setOpen((value) => !value)}>
              {open ? copy.hideAirings : copy.moreAirings(others.length)}
              <span className="airings-chev" aria-hidden="true">
                <ChevronRightIcon size={14} />
              </span>
            </button>
          ) : null}
        </span>
        {action?.(group)}
      </div>
      {others.length > 0 ? (
        <div className="airings-body">
          <div>
            {others.map((airing, index) => (
              <AiringRow
                key={`${airing.hit.stationId}@${airing.hit.startAt}`}
                language={language}
                copy={copy}
                airing={airing}
                leadTitle={hit.title}
                stationName={stationName}
                style={open && index < STAGGER_ROWS ? ({ "--i": index } as CSSProperties) : undefined}
                action={action}
                onOpen={onOpen}
              />
            ))}
          </div>
        </div>
      ) : null}
    </div>
  );
}

/**
 * 同一个节目另一期的名字里和代表那一期不一样的部分（「COCOLO Earth Colors -CHINESE-」→「-CHINESE-」），
 * 从两者共同开头里最后一个空格、「・」之后算起；一样时为 null，找不到分界时用整个名字。
 */
export function titleDifference(leadTitle: string, title: string): string | null {
  if (title === leadTitle) return null;
  let common = 0;
  while (common < leadTitle.length && common < title.length && leadTitle[common] === title[common]) common += 1;
  const boundary = Math.max(...[" ", "　", "・"].map((separator) => title.lastIndexOf(separator, common - 1)));
  if (boundary <= 0) return title;
  const rest = title.slice(boundary + 1).trim();
  return rest || title;
}

function stationsLabel(group: SearchGroup, stationName: (id: string) => string, copy: LibraryCopy): string {
  const name = stationName(group.hit.stationId);
  return group.alsoOn.length === 0 ? name : `${name} ${copy.alsoOnStations(group.alsoOn.length + 1)}`;
}

/** 同一个节目的另一次播出：缩进在节目名下面，「11/23 周一 19:00 · 台」，节目名不一样（分期）时补在后面。 */
function AiringRow({
  language,
  copy,
  airing,
  leadTitle,
  stationName,
  style,
  action,
  onOpen,
}: {
  language: LanguageCode;
  copy: LibraryCopy;
  airing: SearchGroup;
  leadTitle: string;
  stationName: (id: string) => string;
  style?: CSSProperties;
  action?: (group: SearchGroup) => ReactNode;
  onOpen: (target: DetailTarget) => void;
}) {
  const hit = airing.hit;
  const [day, clock] = dayAndClock(hit.startAt, language);
  return (
    <div className={`airing-row ${style ? "stagger" : ""}`} style={style}>
      <button type="button" className="row-open airing-x" onClick={() => onOpen({ ...hit })}>
        <span className="airing-when tnum">{`${day} ${clock}`}</span>
        <span className="airing-m clip1">
          {[stationsLabel(airing, stationName, copy), titleDifference(leadTitle, hit.title)].filter(Boolean).join(" · ")}
        </span>
      </button>
      {action?.(airing)}
    </div>
  );
}

/** 简称 / 通称命中时置顶的一张细框卡：台标、节目名、「「サンソン」是这档节目的通称」，下面回听 / 提醒 / 收藏三个胶囊。 */
function BestMatchCard({
  language,
  copy,
  group,
  alias,
  station,
  latestPast,
  nextUp,
  reminderIds,
  favorite,
  actions,
  style,
}: {
  language: LanguageCode;
  copy: LibraryCopy;
  group: SearchGroup;
  alias: string;
  station: StationSummary | null;
  latestPast: SearchGroup | null;
  nextUp: SearchGroup | null;
  reminderIds: Set<string>;
  favorite: boolean;
  actions: SearchActions;
  style?: CSSProperties;
}) {
  const hit = group.hit;
  const [day, clock] = dayAndClock(hit.startAt, language);
  const shortDay = (startAt: string) => monthDay(broadcastDayKey(startAt));
  const remindOn = nextUp != null && reminderIds.has(reminderId(nextUp.hit));
  return (
    <div className="best-card stagger best" style={style}>
      <div className="best-label">{copy.bestMatch}</div>
      <button type="button" className="row-open best-head" onClick={() => actions.onOpenDetail({ ...hit })}>
        <span className="best-plate">{station ? <StationLogo station={station} size={{ maxW: 54, maxH: 18, area: 700 }} scale={1} /> : null}</span>
        <span className="best-x">
          <span className="best-t clamp2">{hit.title}</span>
          <span className="best-m clip1">{[station?.name ?? hit.stationId, `${day} ${clock}`, hit.performer].filter(Boolean).join(" · ")}</span>
        </span>
      </button>
      <p className="best-why">{copy.aliasExplanation(alias)}</p>
      <div className="best-actions">
        {latestPast ? (
          <button type="button" className="pill" data-press="pill" onClick={() => actions.onReplay(hitToProgram(latestPast.hit, true))}>
            <SmallPlayIcon />
            {copy.replayOn(shortDay(latestPast.hit.startAt))}
          </button>
        ) : null}
        {nextUp ? (
          <button type="button" className={`pill bell ${remindOn ? "on" : ""}`} data-press="pill" onClick={() => actions.onRemind(nextUp.hit)}>
            <BellIcon on={remindOn} size={15} />
            {copy.remindOn(shortDay(nextUp.hit.startAt))}
          </button>
        ) : null}
        <button
          type="button"
          className={`pill fav ${favorite ? "on" : ""}`}
          data-press="pill"
          aria-pressed={favorite}
          onClick={() => {
            haptic();
            actions.onToggleFavorite(hit);
          }}
        >
          <StarIcon on={favorite} size={16} />
          {favorite ? copy.favoritedLabel : copy.favoriteAction}
        </button>
      </div>
    </div>
  );
}

/**
 * 搜到的电台（和以前首页的电台搜索一样跨区：台名、台号、地区名）。台标格子，点一下就开始听；
 * 多的时候先列两行，「全部 N 个电台」展开。
 */
function StationMatches({
  copy,
  stations,
  favoriteIds,
  wide,
  onPlay,
  onMenu,
}: {
  copy: LibraryCopy;
  stations: StationSummary[];
  favoriteIds: Set<string>;
  wide: boolean;
  onPlay: (station: StationSummary) => void;
  onMenu: (station: StationSummary, element: HTMLElement) => void;
}) {
  const [expanded, setExpanded] = useState(false);
  const limit = wide ? 12 : 8;
  const shown = expanded ? stations : stations.slice(0, limit);
  return (
    <section className="search-section">
      <SectionHead title={copy.searchSectionStations}>
        {stations.length > limit ? (
          <button type="button" className="text-button" onClick={() => setExpanded((value) => !value)}>
            {expanded ? copy.showFewerStations : copy.showAllStations(stations.length)}
          </button>
        ) : null}
      </SectionHead>
      <div className="logo-grid">
        {shown.map((station, index) => (
          <StationMatchCell
            key={station.id}
            station={station}
            favorite={favoriteIds.has(station.id)}
            favoriteLabel={copy.favoritedLabel}
            index={index}
            onPlay={onPlay}
            onMenu={onMenu}
          />
        ))}
      </div>
    </section>
  );
}

/** 搜到的电台格子：点一下就开始听，长按 / 右键看在播什么；已收藏的右上角一颗韓紅花小星。 */
function StationMatchCell({
  station,
  favorite,
  favoriteLabel,
  index,
  onPlay,
  onMenu,
}: {
  station: StationSummary;
  favorite: boolean;
  favoriteLabel: string;
  index: number;
  onPlay: (station: StationSummary) => void;
  onMenu: (station: StationSummary, element: HTMLElement) => void;
}) {
  const press = useLongPress((element) => onMenu(station, element));
  return (
    <button
      type="button"
      className="logo-cell stagger"
      style={{ "--i": index < STAGGER_ROWS ? index : 0 } as CSSProperties}
      data-press="card"
      aria-label={station.name}
      title={station.name}
      onClick={() => onPlay(station)}
      {...press}
    >
      <StationLogo station={station} size={{ maxW: 72, maxH: 22, area: 900 }} scale={1} />
      {favorite ? (
        <span className="cell-fav-mark" aria-label={favoriteLabel}>
          <StarIcon on size={10} />
        </span>
      ) : null}
    </button>
  );
}

/** 只在节目介绍里提到的（多半是播了这个人的歌）：默认折成一行，点开时高度展开、里面的行依次淡入。 */
function MentionsFold({
  language,
  copy,
  mentions,
  keyText,
  stationName,
  actions,
}: {
  language: LanguageCode;
  copy: LibraryCopy;
  mentions: SearchGroup[];
  keyText: string;
  stationName: (id: string) => string;
  actions: SearchActions;
}) {
  const [open, setOpen] = useState(false);
  const stations = [...new Set(mentions.map((group) => stationName(group.hit.stationId)))].slice(0, 3).join("、");
  return (
    <div className={`mentions ${open ? "open" : ""}`}>
      <button type="button" className="mentions-head" aria-expanded={open} onClick={() => setOpen((value) => !value)}>
        <span className="mentions-x">
          <span className="mentions-t">{copy.mentionsOnly(mentions.length, keyText)}</span>
          <span className="mentions-m clip1">{stations}</span>
        </span>
        <span className="mentions-chev">
          <ChevronRightIcon />
        </span>
      </button>
      <div className="mentions-body">
        <div>
          {mentions.map((group, index) => (
            <ResultRow
              key={`${group.hit.stationId}@${group.hit.startAt}`}
              language={language}
              copy={copy}
              group={group}
              stationName={stationName}
              onOpen={actions.onOpenDetail}
              style={open && index < STAGGER_ROWS ? ({ "--i": index } as CSSProperties) : undefined}
              action={(airing) =>
                airing.hit.status === "past" && airing.hit.timefreeAvailable ? (
                  <RoundButton label={copy.playAction} onClick={() => actions.onReplay(hitToProgram(airing.hit, true))}>
                    <SmallPlayIcon />
                  </RoundButton>
                ) : null
              }
            />
          ))}
        </div>
      </div>
    </div>
  );
}

/** 36px 细框圆按钮（▶ 回听、正在播的红色 ▶）。 */
export function RoundButton({
  label,
  className,
  onClick,
  children,
}: {
  label: string;
  className?: string;
  onClick: () => void;
  children: ReactNode;
}) {
  return (
    <button
      type="button"
      className={`round-action ${className ?? ""}`.trim()}
      data-press="round"
      aria-label={label}
      onClick={() => {
        haptic();
        onClick();
      }}
    >
      {children}
    </button>
  );
}

/**
 * 铃铛圆按钮。设好提醒后变成瑠璃实心：底色 240ms 渐变、一圈细环往外扩散、铃铛轻轻摇两下（canvas MotionRound5 第 6 条）。
 * 只在「从没设到设好」的那一下播动画，刚打开页面时已经设好的不动。
 */
export function BellButton({ on, label, onClick }: { on: boolean; label: string; onClick: () => void }) {
  const previous = useRef(on);
  const [ring, setRing] = useState(0);
  useLayoutEffect(() => {
    if (on && !previous.current) setRing((value) => value + 1);
    previous.current = on;
  }, [on]);
  return (
    <button
      type="button"
      className={`round-action bell ${on ? "on" : ""}`}
      data-press="round"
      aria-label={label}
      aria-pressed={on}
      onClick={() => {
        haptic();
        onClick();
      }}
    >
      <span className="bell-wobble" key={`w${ring}`} data-run={ring > 0 ? "" : undefined}>
        <BellIcon on={on} />
      </span>
      {ring > 0 ? <span className="bell-ping" key={`p${ring}`} aria-hidden="true" /> : null}
    </button>
  );
}

/** 搜索页的筛选：细框胶囊，墨色滑块 320ms 滑到新选项（各格按文字宽度）。 */
function FilterSegment<T extends string>({
  label,
  options,
  value,
  onChange,
}: {
  label: string;
  options: Array<[T, string]>;
  value: T;
  onChange: (value: T) => void;
}) {
  const refs = useRef<Array<HTMLButtonElement | null>>([]);
  const [indicator, setIndicator] = useState<{ x: number; w: number } | null>(null);
  const index = options.findIndex(([option]) => option === value);
  useLayoutEffect(() => {
    const button = refs.current[index];
    if (button) setIndicator({ x: button.offsetLeft, w: button.offsetWidth });
  }, [index, options.map(([, text]) => text).join("|")]);
  return (
    <div className="filter-seg" role="radiogroup" aria-label={label}>
      {indicator ? <span className="filter-seg-ind" aria-hidden="true" style={{ width: indicator.w, transform: `translateX(${indicator.x}px)` }} /> : null}
      {options.map(([option, text], i) => (
        <button
          key={option}
          ref={(element) => {
            refs.current[i] = element;
          }}
          type="button"
          role="radio"
          aria-checked={option === value}
          onClick={() => {
            if (option !== value) haptic();
            onChange(option);
          }}
        >
          {text}
        </button>
      ))}
    </div>
  );
}

/** 细边框胶囊搜索框；输入时细框 240ms 变成瑠璃。有字时右边一个清空的 ✕。 */
export function ProgramSearchField({
  copy,
  value,
  onChange,
  autoFocus = false,
  className,
}: {
  copy: LibraryCopy;
  value: string;
  onChange: (value: string) => void;
  autoFocus?: boolean;
  className?: string;
}) {
  const inputRef = useRef<HTMLInputElement | null>(null);
  return (
    <label className={`program-search ${className ?? ""}`.trim()}>
      <SearchTabIcon size={20} />
      <input
        ref={inputRef}
        type="search"
        enterKeyHint="search"
        aria-label={copy.searchPlaceholder}
        placeholder={copy.searchPlaceholder}
        value={value}
        autoFocus={autoFocus}
        onChange={(event) => onChange(event.target.value)}
      />
      {value ? (
        <button
          type="button"
          className="program-search-clear"
          aria-label={copy.clearQuery}
          onClick={() => {
            onChange("");
            inputRef.current?.focus();
          }}
        >
          <XIcon />
        </button>
      ) : null}
    </label>
  );
}
