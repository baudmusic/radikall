import type { ReactNode } from "react";
import type { LibraryCopy } from "../libraryCopy";
import { dayLabel } from "../nowPlaying/time";
import { Reveal } from "../Reveal";
import type { SavedCopy } from "../savedCopy";
import type { PopularProgram } from "../search/understand";
import { ChevronRightIcon, XIcon } from "../sections/icons";
import { SectionHead } from "../sections/MainTabs";
import { TranslateButton } from "../translate/TranslateButton";
import { useTranslate } from "../translate/useTranslate";
import type { LanguageCode } from "../types";
import { podcastCopy } from "../podcast/copy";
import { haptic } from "../touchMotion";
import { useReady } from "../useReady";
import { GenreStage, type GenrePick } from "../genre/GenreStage";
import type { DiscoverCopy } from "./copy";
import { ChartHead, PopularList, TrendList, type ChartActions, type ChartTab } from "./ProgramChart";
import { TopicList, type ChainNow } from "./TopicList";
import type { Topic } from "./topics";
import type { Topics } from "./useTopics";

/** 手机上每块先露几条，桌面上露几条；其余的点「全部」。 */
const PHONE = { topics: 4, chart: 5 };
const WIDE_CHART = 8;
/** 话题第一次要一两秒才整理好：最多等这么久，再晚到的平滑地撑开。 */
const WAIT_MS = 1_200;

export type DiscoverPage = "topics" | ChartTab;

/** 发现页的两边：广播（今日话题、飙升榜）和播客。 */
export type DiscoverSide = "radio" | "podcast";

export interface DiscoverProps {
  language: LanguageCode;
  copy: DiscoverCopy;
  lcopy: LibraryCopy;
  scopy: SavedCopy;
  topics: Topics;
  trend: readonly PopularProgram[];
  popular: readonly PopularProgram[];
  /** 话题实际是哪个地区的。 */
  topicArea: string;
  popularArea: string;
  nationwide: string;
  stationName: (stationId: string) => string;
  now: number;
  chain: ChainNow | null;
  chartTab: ChartTab;
  onChartTab: (tab: ChartTab) => void;
  canPlayTopic: (topic: Topic) => boolean;
  onOpenTopic: (topic: Topic) => void;
  onPlayTopic: (topic: Topic) => void;
  onSeeAll: (page: DiscoverPage) => void;
  chart: ChartActions;
  /** 「按类型找节目」看哪个地区、打开着哪一类。 */
  genreAreaId: string;
  genre: GenrePick | null;
  onGenre: (pick: GenrePick | null) => void;
}

/**
 * 发现页还没输入时的内容：一行大字切「广播 / 播客」（canvas「Radikall 播客 · 找播客」），下面只有选中的那一边。
 * 播客那边切过来才画、才去取，停在广播时一个播客的请求都没有。
 */
export function Discover({ side, onSide, podcasts, ...props }: DiscoverProps & { wide: boolean; hint: ReactNode; side: DiscoverSide; onSide: (side: DiscoverSide) => void; podcasts: () => ReactNode }) {
  const pcopy = podcastCopy(props.language);
  const labels: Record<DiscoverSide, string> = { radio: pcopy.radio, podcast: pcopy.podcast };
  return (
    <>
      <div className="discover-sides" role="tablist" aria-label={props.lcopy.tabSearch}>
        {(["radio", "podcast"] as const).map((value) => (
          <button
            key={value}
            type="button"
            role="tab"
            aria-selected={value === side}
            onClick={() => {
              if (value === side) return;
              haptic();
              onSide(value);
            }}
          >
            {labels[value]}
          </button>
        ))}
      </div>
      <div key={side} className="tab-view">{side === "radio" ? <RadioSide {...props} /> : podcasts()}</div>
    </>
  );
}

/** 最近搜索：点开搜索框才出现（手机在框下面撑开，桌面在框下面浮着），不占发现页的地方。 */
export function RecentSearches({ lcopy, items, onSearch, onRemove, onClear }: { lcopy: LibraryCopy; items: readonly string[]; onSearch: (query: string) => void; onRemove: (query: string) => void; onClear: () => void }) {
  return (
    // 按下时不让搜索框失去焦点，不然还没点到这一行就收起来了。
    <div className="recent-row" role="group" aria-label={lcopy.recentSearches} onMouseDown={(event) => event.preventDefault()}>
      {items.map((item) => (
        <span key={item} className="query-chip">
          <button type="button" onClick={() => onSearch(item)}>{item}</button>
          <button type="button" className="query-chip-x" aria-label={`${lcopy.removeAction} ${item}`} onClick={() => onRemove(item)}><XIcon /></button>
        </span>
      ))}
      <button type="button" className="text-button" onClick={onClear}>{lcopy.clearAction}</button>
    </div>
  );
}

/**
 * 广播那一边（canvas「发现」）：最上面是按类型找节目的面板，点开一类时下面的让开；
 * 下面是今日话题、飙升榜（和「大家在回听」并成一块）。桌面上左边是全部话题，右边是榜。
 */
function RadioSide(props: DiscoverProps & { wide: boolean; hint: ReactNode }) {
  const { language, wide, topics, hint } = props;
  const ready = useReady(topics.day != null || topics.settled, WAIT_MS);
  const day = topics.day;
  const topicsBlock = (
    <Reveal show={ready && day != null}>
      {day == null ? null : (
        <section className="search-section">
          <TopicsHead title={props.copy.topicsTitle} {...props} dayKey={day.dayKey} language={language} />
          <TopicList
            language={language}
            copy={props.copy}
            day={day}
            topics={wide ? day.topics : day.topics.slice(0, PHONE.topics)}
            wide={wide}
            now={props.chain}
            canPlay={props.canPlayTopic}
            onOpen={props.onOpenTopic}
            onPlay={props.onPlayTopic}
          />
          {!wide && day.topics.length > PHONE.topics ? <SeeAll label={props.scopy.all(day.topics.length)} onClick={() => props.onSeeAll("topics")} /> : null}
        </section>
      )}
    </Reveal>
  );
  const chartBlock = ready ? <ChartSection {...props} limit={wide ? WIDE_CHART : PHONE.chart} /> : null;
  return (
    <GenreStage
      language={language}
      lcopy={props.lcopy}
      wide={wide}
      areaId={props.genreAreaId}
      areaLabel={props.popularArea}
      popular={props.popular}
      stationName={props.stationName}
      now={props.now}
      pick={props.genre}
      onPick={props.onGenre}
      actions={props.chart}
    >
      <span className={`search-line ${ready ? "" : "run"}`.trim()} aria-hidden="true"><i /></span>
      <div className="search-columns discover">
        <div className="search-main">
          {hint}
          {topicsBlock}
          {wide ? null : chartBlock}
        </div>
        {wide ? <aside className="search-aside">{chartBlock}</aside> : null}
      </div>
    </GenreStage>
  );
}

function SeeAll({ label, onClick }: { label: string; onClick: () => void }) {
  return (
    <button type="button" className="see-all" data-press="row" onClick={onClick}>
      {label}
      <ChevronRightIcon size={14} />
    </button>
  );
}

function TopicsHead({ language, copy, title, topicArea, dayKey }: { language: LanguageCode; copy: DiscoverCopy; title: string; topicArea: string; dayKey: string }) {
  const translate = useTranslate(language);
  return (
    <SectionHead title={title}>
      <span className="section-sub tnum">{topicArea} · {dayLabel(dayKey, language)}</span>
      <TranslateButton translate={translate} kind="discover" />
    </SectionHead>
  );
}

/** 飙升榜和大家在回听。哪个没取到就只留另一个。 */
function ChartSection(props: DiscoverProps & { limit: number | null }) {
  const { language, copy, lcopy, trend, popular, limit } = props;
  const translate = useTranslate(language);
  const tab: ChartTab = trend.length === 0 ? "popular" : popular.length === 0 ? "trend" : props.chartTab;
  const programs = tab === "trend" ? trend : popular;
  const tabs = (["trend", "popular"] as const).filter((value) => (value === "trend" ? trend : popular).length > 0);
  if (programs.length === 0) return null;
  const shown = limit == null ? programs : programs.slice(0, limit);
  return (
    <section className="search-section">
      {limit == null ? (
        <SectionHead title={copy.chartCount(programs.length)}>
          <span className="section-sub">{tab === "trend" ? props.nationwide : lcopy.popularSubtitle(props.popularArea)}</span>
          {tab === "trend" ? <TranslateButton translate={translate} kind="discover" /> : null}
        </SectionHead>
      ) : (
        <ChartHead language={language} copy={copy} lcopy={lcopy} tab={tab} tabs={tabs} nationwide={props.nationwide} areaLabel={props.popularArea} onTab={props.onChartTab} />
      )}
      {tab === "trend" ? (
        <TrendList key="trend" language={language} copy={copy} lcopy={lcopy} programs={shown} stationName={props.stationName} now={props.now} actions={props.chart} />
      ) : (
        <PopularList key="popular" language={language} lcopy={lcopy} programs={shown} stationName={props.stationName} now={props.now} actions={props.chart} />
      )}
      {limit != null && programs.length > limit ? <SeeAll label={props.scopy.all(programs.length)} onClick={() => props.onSeeAll(tab)} /> : null}
    </section>
  );
}

/** 桌面上搜索结果右边的榜单。 */
export const DiscoverAside = (props: DiscoverProps) => <ChartSection {...props} limit={WIDE_CHART} />;

/** 点「全部」以后的整张：手机上是一页，桌面上在右边一栏里。 */
export function DiscoverFull({ page, ...props }: DiscoverProps & { page: DiscoverPage }) {
  const { language, copy, lcopy, topics } = props;
  if (page !== "topics") return <div className="discover-full"><ChartSection {...props} chartTab={page} limit={null} /></div>;
  if (topics.day == null) return null;
  return (
    <div className="discover-full">
      <section className="search-section">
        <TopicsHead title={copy.topicCount(topics.day.topics.length)} {...props} dayKey={topics.day.dayKey} language={language} />
        <TopicList language={language} copy={copy} day={topics.day} topics={topics.day.topics} wide={false} now={props.chain} canPlay={props.canPlayTopic} onOpen={props.onOpenTopic} onPlay={props.onPlayTopic} />
      </section>
    </div>
  );
}

/** 整张列表的标题（手机顶栏、弹层的名字）。 */
export const discoverPageTitle = (page: DiscoverPage, copy: DiscoverCopy, lcopy: LibraryCopy): string =>
  page === "topics" ? copy.topicsTitle : page === "trend" ? copy.trendTitle : lcopy.popularTitle;
