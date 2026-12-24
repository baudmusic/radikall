import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode, type RefObject } from "react";
import { isReplayableAt, programStatusAt } from "../broadcastDay";
import { chapterText } from "../chapters/useChapters";
import { useNearViewport } from "../hooks";
import { useImage } from "../images";
import { laterKey, useLibrary } from "../library";
import type { LibraryCopy } from "../libraryCopy";
import { useMoments } from "../moments";
import { playerCopy } from "../nowPlaying/copy";
import { Face } from "../people/Face";
import { fetchPersonById, peekPersonById, showTitle, type Person } from "../people/people";
import { fetchChannel, peekChannel, type Channel } from "../podcast/api";
import { ChannelRow, type PodcastActions } from "../podcast/Rows";
import type { DetailTarget } from "../program/week";
import { dayAndClock, RoundButton } from "../search/SearchView";
import type { PopularProgram } from "../search/understand";
import { ChevronRightIcon, LaterIcon, SmallPlayIcon } from "../sections/icons";
import { SectionHead } from "../sections/MainTabs";
import { useArrived } from "../sections/sheetMotion";
import { useLongPress } from "../sections/StationMenu";
import { translateCopy } from "../translate/copy";
import { TranslateButton } from "../translate/TranslateButton";
import { useTranslate, useWantTexts, type Translate } from "../translate/useTranslate";
import type { LanguageCode } from "../types";
import { fetchAiring, fetchShow, fetchSpecial, peekAiring, peekShow, peekSpecial, type Poster, type Show, type Special, type SpecialItem, type SpecialSection } from "./api";
import { postersCopy } from "./copy";

export interface SpecialActions {
  onReplay: (program: PopularProgram) => void;
  onOpenProgram: (target: DetailTarget) => void;
  onOpenPerson: (person: { name: string; imageUrl: string | null }) => void;
  podcasts: PodcastActions;
}

/** 标题、介绍合成一条去翻，和话题的写法一样。 */
const pair = (title: string, more: string) => `${title}｜${more === "" ? "-" : more}`;

/** 取一样东西：手上有就直接用；没有时取，取的时候是 undefined，出错是 "error"。 */
function useLoaded<T>(wanted: boolean, peek: () => T | undefined, load: () => Promise<T>, key: string): [T | undefined | "error", () => void] {
  const [state, setState] = useState<{ key: string; value: T | "error" } | null>(null);
  const [attempt, setAttempt] = useState(0);
  const known = peek();
  const latest = useRef(load);
  latest.current = load;
  const has = known !== undefined;
  useEffect(() => {
    if (!wanted || has) return;
    let cancelled = false;
    setState(null);
    latest.current().then(
      (value) => { if (!cancelled) setState({ key, value }); },
      () => { if (!cancelled) setState({ key, value: "error" }); },
    );
    return () => {
      cancelled = true;
    };
  }, [wanted, has, key, attempt]);
  return [known ?? (state?.key === key ? state.value : undefined), useCallback(() => setAttempt((value) => value + 1), [])];
}

/**
 * 一个特集：顶上是原色的海报，下面按官方分的小节列节目、播客和人。长方形的图是广播，正方形的是播客。
 * 每个节目滑到跟前才去问最近的一期：▶ 直接放，点名字进节目主页。
 */
export function SpecialPage({ language, lcopy, poster, areaId, stationName, now, actions }: {
  language: LanguageCode;
  lcopy: LibraryCopy;
  poster: Poster;
  areaId: string;
  stationName: (stationId: string) => string;
  now: number;
  actions: SpecialActions;
}) {
  const copy = postersCopy(language);
  const id = poster.link.id;
  const [loaded, retry] = useLoaded<Special | null>(true, () => peekSpecial(id), () => fetchSpecial(id), id);
  const special = loaded === "error" ? null : loaded;
  const arrived = useArrived(special != null);
  const translate = useTranslate(language);
  const auto = translate.auto("discover");
  const heads = useMemo(() => (special == null ? [] : [pair(special.title, special.description), ...special.sections.map((section) => pair(section.title, section.description))]), [special]);
  const notes = useMemo(() => (special == null ? [] : [...new Set(special.sections.flatMap((section) => section.items.flatMap((item) => ("note" in item && item.note !== "" ? [pair(item.note, "")] : []))))]), [special]);
  useWantTexts(translate, auto, "part", "", heads);
  useWantTexts(translate, auto, "part", special?.title ?? "", notes);
  const image = useImage(poster.imageUrl);
  const title = special?.title ?? poster.name;
  return (
    <article className="special">
      <div className="special-poster">
        {image.src != null ? <img src={image.src} alt="" referrerPolicy="no-referrer" onError={image.onError} /> : null}
      </div>
      <div className="special-head">
        <Bilingual translate={translate} auto={auto} title={title} more={special?.description ?? ""}>
          {(text, more, japanese) => (
            <div>
              <h2 lang={japanese ? "ja" : undefined}>{text}</h2>
              {more !== "" ? <p lang={japanese ? "ja" : undefined}>{more}</p> : null}
            </div>
          )}
        </Bilingual>
        <TranslateButton translate={translate} kind="discover" />
      </div>
      {loaded === null || loaded === "error" ? (
        <div className="special-missing appear">
          <p>{loaded === null ? copy.missing : copy.failed}</p>
          {loaded === "error" ? <button type="button" className="text-link" onClick={retry}>{copy.retry}</button> : null}
        </div>
      ) : null}
      {arrived ? special?.sections.map((section) => (
        <Section key={section.id} section={section} translate={translate} auto={auto}>
          <Items language={language} lcopy={lcopy} section={section} areaId={areaId} stationName={stationName} now={now} translate={translate} auto={auto} actions={actions} resting={copy.resting} />
        </Section>
      )) : null}
    </article>
  );
}

function Bilingual({ translate, auto, title, more, children }: { translate: Translate; auto: boolean; title: string; more: string; children: (title: string, more: string, japanese: boolean) => ReactNode }) {
  const text = auto ? chapterText(translate.text("part", pair(title, more))) : null;
  return <div key={text == null ? "ja" : "to"} className={text == null ? "special-text" : "special-text swap"}>{text == null ? children(title, more, true) : children(text.title, more === "" ? "" : text.summary || more, false)}</div>;
}

function Section({ section, translate, auto, children }: { section: SpecialSection; translate: Translate; auto: boolean; children: ReactNode }) {
  return (
    <section className="special-section appear">
      <Bilingual translate={translate} auto={auto} title={section.title} more={section.description}>
        {(title, more) => (
          <>
            <SectionHead title={title} />
            {more !== "" ? <p className="special-more">{more}</p> : null}
          </>
        )}
      </Bilingual>
      {children}
    </section>
  );
}

function Items({ section, actions, ...rest }: {
  language: LanguageCode;
  lcopy: LibraryCopy;
  section: SpecialSection;
  areaId: string;
  stationName: (stationId: string) => string;
  now: number;
  translate: Translate;
  auto: boolean;
  resting: string;
  actions: SpecialActions;
}) {
  const people = section.items.filter((item): item is Extract<SpecialItem, { kind: "person" }> => item.kind === "person");
  const rows = section.items.filter((item): item is Exclude<SpecialItem, { kind: "person" }> => item.kind !== "person");
  return (
    <>
      {rows.length > 0 ? (
        <ol className="chart-list">
          {rows.map((item, index) => (item.kind === "podcast"
            ? <PodcastItem key={`${item.kind}-${item.id}`} language={rest.language} item={item} index={index} now={rest.now} translate={rest.translate} auto={rest.auto} actions={actions.podcasts} />
            : <ShowItem key={`${item.kind}-${item.id}`} item={item} actions={actions} {...rest} />))}
        </ol>
      ) : null}
      {people.length > 0 ? <div className="special-people">{people.map((item) => <PersonItem key={item.id} item={item} onOpen={actions.onOpenPerson} />)}</div> : null}
    </>
  );
}

function Note({ note, translate, auto }: { note: string; translate: Translate; auto: boolean }) {
  if (note === "") return null;
  const text = auto ? chapterText(translate.text("part", pair(note, "")))?.title ?? null : null;
  return <p key={text == null ? "ja" : "to"} className={`special-note ${text == null ? "" : "swap"}`} lang={text == null ? "ja" : undefined}>{text ?? note}</p>;
}

function ShowItem({ language, lcopy, item, areaId, stationName, now, translate, auto, resting, actions }: {
  language: LanguageCode;
  lcopy: LibraryCopy;
  item: Extract<SpecialItem, { kind: "show" | "airing" }>;
  areaId: string;
  stationName: (stationId: string) => string;
  now: number;
  translate: Translate;
  auto: boolean;
  resting: string;
  actions: SpecialActions;
}) {
  const ref = useRef<HTMLLIElement>(null);
  const near = useSeen(ref);
  const [loaded] = useLoaded<Show | null>(
    near,
    () => (item.kind === "show" ? peekShow(item.id, areaId) : peekAiring(item.id)),
    () => (item.kind === "show" ? fetchShow(item.id, areaId) : fetchAiring(item.id)),
    `${item.kind}|${item.id}|${areaId}`,
  );
  const show = loaded === "error" ? null : loaded;
  const moments = useMoments();
  const { later } = useLibrary();
  const program = show?.program ?? null;
  const title = show == null ? "" : showTitle(show.title);
  const replayable = program != null && isReplayableAt({ ...program, timefreeAvailable: show?.timefreeAvailable }, now);
  const press = useLongPress((element) => {
    if (moments == null || program == null) return;
    const entry = { ...program, part: null };
    const added = later.some((it) => laterKey(it) === laterKey(entry));
    moments.openMenu(element, title, [
      ...(replayable ? [
        { icon: <SmallPlayIcon size={15} />, label: moments.copy.playFromStart, run: () => actions.onReplay(program) },
        { icon: <LaterIcon on={added} />, label: added ? moments.copy.laterRemove : moments.copy.laterProgram, run: () => moments.toggleLater(entry) },
      ] : []),
      { icon: <ChevronRightIcon size={16} />, label: translateCopy(language).programHome, run: () => actions.onOpenProgram({ ...program }) },
    ]);
  });
  // 找不到了的（停播、编号作废）不占地方。
  if (loaded === null || loaded === "error") return null;
  const pcopy = playerCopy(language);
  const when = program == null ? resting : `${stationName(program.stationId)} · ${dayAndClock(program.startAt, language)[0]}${programStatusAt(program, now) === "on-air" ? ` · ${pcopy.onAir}` : ""}`;
  const performer = program == null || title.includes(program.performer.normalize("NFKC")) ? "" : program.performer;
  return (
    <li ref={ref} className="chart-row special-row" {...press}>
      {show == null ? null : (
        <div className="chart-line special-line appear">
          <span className="chart-art">{show.imageUrl != null ? <Art url={show.imageUrl} /> : null}</span>
          <button type="button" className="chart-open" data-press="row" disabled={program == null} onClick={() => program != null && actions.onOpenProgram({ ...program })}>
            <span className="chart-t clamp2" lang="ja">{title}</span>
            {performer !== "" ? <span className="chart-m clip1" lang="ja">{performer}</span> : null}
            <span className="chart-m clip1 tnum">{when}</span>
          </button>
          {replayable && program != null ? (
            <RoundButton label={`${lcopy.playAction} ${title}`} onClick={() => actions.onReplay(program)}>
              <SmallPlayIcon />
            </RoundButton>
          ) : null}
        </div>
      )}
      {show == null ? null : <Note note={item.note} translate={translate} auto={auto} />}
    </li>
  );
}

function Art({ url }: { url: string }) {
  const image = useImage(url);
  return image.src == null ? null : <img src={image.src} alt="" loading="lazy" referrerPolicy="no-referrer" onError={image.onError} />;
}

function PodcastItem({ language, item, index, now, translate, auto, actions }: {
  language: LanguageCode;
  item: Extract<SpecialItem, { kind: "podcast" }>;
  index: number;
  now: number;
  translate: Translate;
  auto: boolean;
  actions: PodcastActions;
}) {
  const ref = useRef<HTMLDivElement>(null);
  const near = useSeen(ref);
  const [loaded] = useLoaded<Channel | null>(near, () => peekChannel(item.id), () => fetchChannel(item.id), item.id);
  if (loaded === null || loaded === "error") return null;
  return (
    <div ref={ref} className={`special-podcast ${loaded == null ? "special-row" : ""}`}>
      {loaded == null ? null : <ChannelRow language={language} channel={loaded} index={index} now={now} actions={actions} />}
      {loaded == null ? null : <Note note={item.note} translate={translate} auto={auto} />}
    </div>
  );
}

function PersonItem({ item, onOpen }: { item: Extract<SpecialItem, { kind: "person" }>; onOpen: (person: { name: string; imageUrl: string | null }) => void }) {
  const ref = useRef<HTMLButtonElement>(null);
  const near = useSeen(ref);
  const [loaded] = useLoaded<Person | null>(near, () => peekPersonById(item.id), () => fetchPersonById(item.id), item.id);
  if (loaded === null || loaded === "error") return null;
  const imageUrl = item.imageUrl ?? loaded?.imageUrl ?? null;
  return (
    <button ref={ref} type="button" className="special-person" data-press="pill" disabled={loaded == null} onClick={() => loaded != null && onOpen({ name: loaded.name, imageUrl })}>
      {loaded == null ? <span className="face" aria-hidden="true" /> : <Face name={loaded.name} imageUrl={imageUrl} className="appear" />}
      <span className="clip1" lang="ja">{loaded?.name ?? "\u00a0"}</span>
    </button>
  );
}

/** 滑到跟前过一次就一直算。 */
function useSeen(ref: RefObject<Element | null>): boolean {
  const near = useNearViewport(ref, "300px 0px");
  const seen = useRef(false);
  if (near) seen.current = true;
  return seen.current;
}
