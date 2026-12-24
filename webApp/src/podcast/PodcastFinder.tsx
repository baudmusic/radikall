import { useEffect, useRef, useState, type ReactNode } from "react";
import { HeadTabs } from "../discover/ProgramChart";
import { useMediaQuery } from "../hooks";
import { ChevronRightIcon } from "../sections/icons";
import { SectionHead } from "../sections/MainTabs";
import { haptic } from "../touchMotion";
import { TranslateButton } from "../translate/TranslateButton";
import { useTranslate, useWantTexts } from "../translate/useTranslate";
import type { LanguageCode } from "../types";
import { CATEGORIES, CHART_ALL, CHART_FIRST, peekCategoryPage, refreshCharts, type Category, type Channel, type Episode } from "./api";
import { podcastCopy } from "./copy";
import { titleSource } from "./format";
import { useCategoryPage, useChannelChart, useEpisodeChart } from "./hooks";
import { ChannelRow, EpisodeResultRow, type PodcastActions } from "./Rows";

type Chart = "channels" | "episodes";
/** 收起时露出这么多。 */
const SHOWN = 10;

/** 去别的分区、点进一个播客再回来时，还停在刚才看的地方。只在这次打开的页面里记着。 */
const place: { category: Category | null; chart: Chart; all: Record<Chart, boolean>; cursors: Map<Category, string[]>; picked: Channel | null } = {
  category: null,
  chart: "channels",
  all: { channels: false, episodes: false },
  cursors: new Map(),
  picked: null,
};

export interface PodcastFinderProps {
  language: LanguageCode;
  now: number;
  wide: boolean;
  actions: PodcastActions;
  /** 桌面上右边看的那一个播客。 */
  renderChannel: (channel: Channel) => ReactNode;
}

/**
 * 发现页的播客那一边（canvas「② 播客那一边」）：一排筛选加一张榜，不一块接一块往下堆。
 * 选「榜单」看频道榜、单集榜，选分类就把下面换成那一类。切过来才去取，一次一个请求。
 * 桌面（「② 桌面：左边找，右边看这一个」）：分类竖着放左边，够宽时右边直接看点中的那个播客。
 */
export function PodcastFinder(props: PodcastFinderProps) {
  const { language, wide, actions, renderChannel } = props;
  useState(() => {
    if (refreshCharts()) place.cursors.clear();
  });
  const copy = podcastCopy(language);
  const beside = useMediaQuery("(min-width: 1200px)") && wide;
  const [category, setCategory] = useState(place.category);
  const [chart, setChart] = useState(place.chart);
  const [picked, setPicked] = useState(place.picked);
  const pick = (channel: Channel) => {
    place.picked = channel;
    setPicked(channel);
  };
  const row = useRef<HTMLDivElement>(null);
  const rowActions: PodcastActions = beside ? { ...actions, onOpenChannel: pick } : actions;
  const choose = (next: Category | null, element: HTMLElement) => {
    if (next !== category) haptic();
    place.category = next;
    setCategory(next);
    const box = row.current;
    if (box != null && !wide) box.scrollTo({ left: element.offsetLeft - (box.clientWidth - element.offsetWidth) / 2, behavior: "smooth" });
  };
  // 回来时，选中的那个分类要看得见。
  useEffect(() => {
    const box = row.current;
    const element = box?.querySelector<HTMLElement>('[aria-pressed="true"]');
    if (box != null && element != null) box.scrollLeft = element.offsetLeft - (box.clientWidth - element.offsetWidth) / 2;
  }, []);
  return (
    <div className={`pod-find ${wide ? "wide" : ""} ${beside ? "beside" : ""}`.trim()}>
      <div ref={row} className="pod-cats" role="group" aria-label={copy.categories}>
        {[null, ...CATEGORIES].map((value) => (
          <button key={value ?? "charts"} type="button" className={wide ? "pod-cat" : "pill"} data-press={wide ? undefined : "pill"} aria-pressed={value === category} onClick={(event) => choose(value, event.currentTarget)}>
            {value == null ? copy.charts : copy.categoryNames[CATEGORIES.indexOf(value)]}
          </button>
        ))}
      </div>
      <div className="pod-find-list">
        {category != null ? (
          <CategoryList key={category} {...props} actions={rowActions} picked={beside ? picked : null} category={category} />
        ) : (
          <section className="search-section">
            <HeadTabs
              tabs={[{ value: "channels", label: copy.channelChart }, { value: "episodes", label: copy.episodeChart }]}
              value={chart}
              onChange={(value) => {
                place.chart = value;
                setChart(value);
              }}
            >
              <span className="section-sub clip1">{copy.chartHint}</span>
              {chart === "episodes" ? <EpisodeChartTranslate language={language} /> : null}
            </HeadTabs>
            {chart === "channels" ? <ChannelChart {...props} actions={rowActions} picked={beside ? picked : null} onFirst={beside ? (channel) => (place.picked == null ? pick(channel) : undefined) : null} /> : <EpisodeChart {...props} actions={rowActions} />}
          </section>
        )}
      </div>
      {beside ? <aside className="pod-find-aside">{picked != null ? <div key={picked.id} className="appear">{renderChannel(picked)}</div> : null}</aside> : null}
    </div>
  );
}

function EpisodeChartTranslate({ language }: { language: LanguageCode }) {
  return <TranslateButton translate={useTranslate(language)} kind="discover" />;
}

/** 还没到时留着地方、上面一条细线来回走；没取到时写一句，能再试。 */
function Waiting({ language, failed, onRetry }: { language: LanguageCode; failed: boolean; onRetry: () => void }) {
  const copy = podcastCopy(language);
  return failed ? (
    <p className="empty-line appear">
      {copy.chartFailed}
      <button type="button" className="text-link pod-retry" onClick={onRetry}>{copy.retry}</button>
    </p>
  ) : (
    <div className="pod-find-wait" role="status" aria-label={copy.loading}><span className="search-line run" aria-hidden="true"><i /></span></div>
  );
}

function ChannelChart(props: PodcastFinderProps & { picked: Channel | null; onFirst: ((channel: Channel) => void) | null }) {
  const [attempt, setAttempt] = useState(0);
  return <ChannelChartBody key={attempt} {...props} onRetry={() => setAttempt((value) => value + 1)} />;
}

function ChannelChartBody({ language, now, actions, picked, onFirst, onRetry }: PodcastFinderProps & { picked: Channel | null; onFirst: ((channel: Channel) => void) | null; onRetry: () => void }) {
  const copy = podcastCopy(language);
  const [all, setAll] = useState(place.all.channels);
  const whole = useChannelChart(all ? CHART_ALL : null);
  const first = useChannelChart(whole == null ? CHART_FIRST : null);
  const list = whole ?? first;
  const top = list?.[0];
  useEffect(() => {
    if (top != null) onFirst?.(top);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [top?.id]);
  if (list == null) return <Waiting language={language} failed={list === null} onRetry={onRetry} />;
  const shown = all ? list : list.slice(0, SHOWN);
  return (
    <>
      <ol className="chart-list">
        {shown.map((channel, index) => (
          <ChannelRow key={channel.id} language={language} channel={channel} rank={index + 1} index={index - (index >= CHART_FIRST ? CHART_FIRST : index >= SHOWN ? SHOWN : 0)} now={now} selected={channel.id === picked?.id} actions={actions} />
        ))}
      </ol>
      {!all ? (
        <button type="button" className="see-all" data-press="row" onClick={() => { haptic(); place.all.channels = true; setAll(true); }}>
          {copy.all(CHART_ALL)}
          <ChevronRightIcon size={14} />
        </button>
      ) : whole == null ? <Waiting language={language} failed={whole === null} onRetry={onRetry} /> : null}
    </>
  );
}

function EpisodeChart(props: PodcastFinderProps) {
  const [attempt, setAttempt] = useState(0);
  return <EpisodeChartBody key={attempt} {...props} onRetry={() => setAttempt((value) => value + 1)} />;
}

function EpisodeChartBody({ language, now, actions, onRetry }: PodcastFinderProps & { onRetry: () => void }) {
  const copy = podcastCopy(language);
  const translate = useTranslate(language);
  const list = useEpisodeChart(true);
  const [all, setAll] = useState(place.all.episodes);
  // 第一名先开着，一次只开一集。
  const [picked, setPicked] = useState<string | null | undefined>(undefined);
  const shown: readonly Episode[] = list == null ? [] : all ? list : list.slice(0, SHOWN);
  useWantTexts(translate, translate.auto("discover"), "text", copy.podcast, shown.map(titleSource).filter((source): source is string => source != null));
  if (list == null) return <Waiting language={language} failed={list === null} onRetry={onRetry} />;
  const open = picked === undefined ? list[0]?.id ?? null : picked;
  return (
    <>
      <ol className="chart-list">
        {shown.map((episode, index) => (
          <EpisodeResultRow
            key={episode.id}
            language={language}
            translate={translate}
            episode={episode}
            rank={index + 1}
            index={index - (index >= SHOWN ? SHOWN : 0)}
            now={now}
            open={open === episode.id}
            onToggle={() => setPicked(open === episode.id ? null : episode.id)}
            onPlay={(at) => actions.onPlayEpisode(episode, null, at)}
          />
        ))}
      </ol>
      {all || list.length <= SHOWN ? null : (
        <button type="button" className="see-all" data-press="row" onClick={() => { haptic(); place.all.episodes = true; setAll(true); }}>
          {copy.all(list.length)}
          <ChevronRightIcon size={14} />
        </button>
      )}
    </>
  );
}

/** 一类里的播客，刚更新的在前面，一次 20 个；要看更多时点一下才去取。 */
function CategoryList(props: PodcastFinderProps & { category: Category; picked: Channel | null }) {
  const [attempt, setAttempt] = useState(0);
  return <CategoryListBody key={attempt} {...props} onRetry={() => setAttempt((value) => value + 1)} />;
}

function CategoryListBody({ language, now, actions, category, picked, onRetry }: PodcastFinderProps & { category: Category; picked: Channel | null; onRetry: () => void }) {
  const copy = podcastCopy(language);
  const [cursors, setCursors] = useState<readonly string[]>(() => place.cursors.get(category) ?? [""]);
  const last = useCategoryPage(`${category}|${cursors[cursors.length - 1]}`);
  const pages = cursors.map((cursor) => peekCategoryPage(`${category}|${cursor}`));
  const more = () => {
    if (last?.next == null) return;
    haptic();
    const next = [...cursors, last.next];
    place.cursors.set(category, next);
    setCursors(next);
  };
  const channels = pages.flatMap((page, pageIndex) => (page?.channels ?? []).map((channel, index) => ({ channel, index: pageIndex === pages.length - 1 ? index : 0 })));
  return (
    <section className="search-section">
      <SectionHead title={copy.categoryNames[CATEGORIES.indexOf(category)]}><span className="section-sub">{copy.newestUpdated}</span></SectionHead>
      <ol className="chart-list">
        {channels.map(({ channel, index }) => (
          <ChannelRow key={channel.id} language={language} channel={channel} index={index} now={now} selected={channel.id === picked?.id} actions={actions} />
        ))}
      </ol>
      {last == null ? <Waiting language={language} failed={last === null} onRetry={onRetry} /> : last.next != null ? <button type="button" className="see-all" data-press="row" onClick={more}>{copy.moreShows}</button> : null}
    </section>
  );
}
