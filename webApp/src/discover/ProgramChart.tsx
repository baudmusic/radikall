import { useLayoutEffect, useRef, useState, type CSSProperties, type ReactNode } from "react";
import { isReplayableAt } from "../broadcastDay";
import { laterKey, useLibrary } from "../library";
import type { LibraryCopy } from "../libraryCopy";
import { useMoments } from "../moments";
import { dayLabel } from "../nowPlaying/time";
import { showTitle } from "../people/people";
import { Highlights } from "../program/Highlights";
import type { DetailTarget } from "../program/week";
import { Reveal } from "../Reveal";
import { dayAndClock, RoundButton } from "../search/SearchView";
import type { PopularProgram } from "../search/understand";
import { ChevronRightIcon, LaterIcon, SmallPlayIcon } from "../sections/icons";
import { useLongPress } from "../sections/StationMenu";
import { haptic } from "../touchMotion";
import { translateCopy } from "../translate/copy";
import { TranslateButton } from "../translate/TranslateButton";
import { useTranslate } from "../translate/useTranslate";
import type { LanguageCode } from "../types";
import type { DiscoverCopy } from "./copy";

export type ChartTab = "trend" | "popular";

export interface ChartActions {
  onReplay: (program: PopularProgram, atMillis?: number) => void;
  onOpenDetail: (target: DetailTarget) => void;
}

const keyOf = (program: PopularProgram) => `${program.stationId}@${program.startAt}`;

/** 两个标题就是切换：选中的墨色加粗，下面那一小段韓紅花滑过去。右边放小字和按钮。 */
export function HeadTabs<T extends string>({ tabs, value, onChange, children }: { tabs: readonly { value: T; label: string }[]; value: T; onChange: (value: T) => void; children?: ReactNode }) {
  const refs = useRef(new Map<T, HTMLButtonElement | null>());
  const [tick, setTick] = useState(0);
  const labels = tabs.map((tab) => tab.label).join("|");
  useLayoutEffect(() => setTick(refs.current.get(value)?.offsetLeft ?? 0), [value, labels]);
  return (
    <div className="section-head chart-head" style={{ "--tick": `${tick}px` } as CSSProperties}>
      <div className="chart-tabs" role="tablist">
        {tabs.map((tab) => (
          <button
            key={tab.value}
            ref={(element) => {
              refs.current.set(tab.value, element);
            }}
            type="button"
            role="tab"
            aria-selected={tab.value === value}
            onClick={() => {
              if (tab.value !== value) haptic();
              onChange(tab.value);
            }}
          >
            {tab.label}
          </button>
        ))}
      </div>
      {children}
    </div>
  );
}

export function ChartHead({ language, copy, lcopy, tab, tabs, nationwide, areaLabel, onTab }: {
  language: LanguageCode;
  copy: DiscoverCopy;
  lcopy: LibraryCopy;
  tab: ChartTab;
  /** 取到了的才有标题。 */
  tabs: readonly ChartTab[];
  /** 「全国」。 */
  nationwide: string;
  areaLabel: string;
  onTab: (tab: ChartTab) => void;
}) {
  const translate = useTranslate(language);
  const title: Record<ChartTab, string> = { trend: copy.trendTitle, popular: lcopy.popularTitle };
  return (
    <HeadTabs tabs={tabs.map((value) => ({ value, label: title[value] }))} value={tab} onChange={onTab}>
      <span className="section-sub clip1">{tab === "trend" ? nationwide : lcopy.popularSubtitle(areaLabel)}</span>
      {tab === "trend" ? <TranslateButton translate={translate} kind="discover" /> : null}
    </HeadTabs>
  );
}

/**
 * 飙升榜（canvas「飙升榜」）：点一档展开它的三段看点，点哪段从哪里听，一次只开一档，第一名先开着。
 * radiko 只给名次，不给涨了多少，所以没有涨幅和箭头。
 */
export function TrendList({ language, copy, lcopy, programs, stationName, now, actions }: {
  language: LanguageCode;
  copy: DiscoverCopy;
  lcopy: LibraryCopy;
  programs: readonly PopularProgram[];
  stationName: (stationId: string) => string;
  now: number;
  actions: ChartActions;
}) {
  const [picked, setPicked] = useState<string | null | undefined>(undefined);
  const first = programs[0];
  const open = picked === undefined ? (first == null ? null : keyOf(first)) : picked;
  return (
    <ol className="chart-list">
      {programs.map((program, index) => (
        <TrendRow
          key={keyOf(program)}
          language={language}
          copy={copy}
          lcopy={lcopy}
          program={program}
          rank={index + 1}
          stationName={stationName(program.stationId)}
          open={open === keyOf(program)}
          now={now}
          onToggle={() => setPicked(open === keyOf(program) ? null : keyOf(program))}
          actions={actions}
        />
      ))}
    </ol>
  );
}

function TrendRow({ language, copy, lcopy, program, rank, stationName, open, now, onToggle, actions }: {
  language: LanguageCode;
  copy: DiscoverCopy;
  lcopy: LibraryCopy;
  program: PopularProgram;
  rank: number;
  stationName: string;
  open: boolean;
  now: number;
  onToggle: () => void;
  actions: ChartActions;
}) {
  const moments = useMoments();
  const { later } = useLibrary();
  const translate = useTranslate(language);
  const tcopy = translateCopy(language);
  const title = showTitle(program.title);
  const [day] = dayAndClock(program.startAt, language);
  const replayable = isReplayableAt(program, now);
  // 名字已经写在节目名里的，不再写一遍。
  const performer = title.includes(program.performer.normalize("NFKC")) ? "" : program.performer;
  const press = useLongPress((element) => {
    if (moments == null) return;
    const item = { ...program, part: null };
    const added = later.some((it) => laterKey(it) === laterKey(item));
    moments.openMenu(element, title, [
      ...(replayable ? [
        { icon: <SmallPlayIcon size={15} />, label: moments.copy.playFromStart, run: () => actions.onReplay(program) },
        { icon: <LaterIcon on={added} />, label: added ? moments.copy.laterRemove : moments.copy.laterProgram, run: () => moments.toggleLater(item) },
      ] : []),
      { icon: <ChevronRightIcon size={16} />, label: tcopy.programHome, run: () => actions.onOpenDetail({ ...program }) },
    ]);
  });
  return (
    <li className="chart-row stagger" style={{ "--i": Math.min(rank, 8) } as CSSProperties} {...press}>
      <div className="chart-line">
        <span className={`chart-n tnum ${rank <= 3 ? "top" : ""}`.trim()}>{rank}</span>
        <span className="chart-art">{program.imageUrl != null ? <img src={program.imageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" /> : null}</span>
        <button type="button" className="chart-open" data-press="row" aria-expanded={open} aria-label={copy.highlightsOf(title)} onClick={onToggle}>
          <span className="chart-t clamp2" lang="ja">{title}</span>
          {performer !== "" ? <span className="chart-m clip1" lang="ja">{performer}</span> : null}
          <span className="chart-m clip1 tnum">{stationName} · {day}</span>
        </button>
        {replayable ? (
          <RoundButton label={`${lcopy.playAction} ${title}`} onClick={() => actions.onReplay(program)}>
            <SmallPlayIcon />
          </RoundButton>
        ) : null}
      </div>
      <Reveal show={open}>
        <div className="chart-more">
          <Highlights translate={translate} auto={translate.auto("discover")} title={title} program={program} onPlayAt={(at) => actions.onReplay(program, at)} />
          <button type="button" className="text-link" onClick={() => actions.onOpenDetail({ ...program })}>{tcopy.programHome}</button>
        </div>
      </Reveal>
    </li>
  );
}

/** 「大家在回听」：一个地区过去 7 天回听最多的，没有图片，像目录一样的一列字；点名字看节目主页，▶ 从头听。 */
export function PopularList({ language, lcopy, programs, stationName, now, actions }: {
  language: LanguageCode;
  lcopy: LibraryCopy;
  programs: readonly PopularProgram[];
  stationName: (stationId: string) => string;
  now: number;
  actions: ChartActions;
}) {
  return (
    <ol className="chart-list">
      {programs.map((program, index) => {
        const title = showTitle(program.title);
        const performer = title.includes(program.performer.normalize("NFKC")) ? "" : program.performer;
        return (
          <li key={keyOf(program)} className="chart-row stagger" style={{ "--i": Math.min(index + 1, 8) } as CSSProperties}>
            <div className="chart-line plain">
              <span className={`chart-n tnum ${index < 3 ? "top" : ""}`.trim()}>{index + 1}</span>
              <button type="button" className="chart-open" data-press="row" onClick={() => actions.onOpenDetail({ ...program })}>
                <span className="chart-t clamp2" lang="ja">{title}</span>
                {performer !== "" ? <span className="chart-m clip1" lang="ja">{performer}</span> : null}
                <span className="chart-m clip1 tnum">{stationName(program.stationId)} · {dayLabel(program.startAt.slice(0, 8), language)}</span>
              </button>
              {isReplayableAt(program, now) ? (
                <RoundButton label={`${lcopy.playAction} ${title}`} onClick={() => actions.onReplay(program)}>
                  <SmallPlayIcon />
                </RoundButton>
              ) : null}
            </div>
          </li>
        );
      })}
    </ol>
  );
}
