import { useEffect, useState } from "react";
import { broadcastClock, broadcastDayKey, broadcastDayKeyAt, programStatusAt } from "../broadcastDay";
import { personKey, reminderId, useLibrary } from "../library";
import type { LibraryCopy } from "../libraryCopy";
import { useMoments } from "../moments";
import { dayLabel, monthDay } from "../nowPlaying/time";
import type { SavedCopy } from "../savedCopy";
import type { SearchHit } from "../search/understand";
import { BellIcon, SmallPlayIcon, StarIcon } from "../sections/icons";
import { SectionHead } from "../sections/MainTabs";
import { useArrived } from "../sections/sheetMotion";
import { weeklySlot } from "../program/week";
import { haptic } from "../touchMotion";
import { translateCopy } from "../translate/copy";
import { Excerpt } from "../translate/Excerpt";
import { TranslateButton } from "../translate/TranslateButton";
import { useTranslate } from "../translate/useTranslate";
import type { LanguageCode } from "../types";
import { Face } from "./Face";
import { fetchShows, findPerson, peekPerson, type Person, type PersonShow } from "./people";
import { PersonPodcasts } from "../podcast/PersonPodcasts";
import type { PodcastActions } from "../podcast/Rows";
import { Reveal } from "../Reveal";
import { useReady } from "../useReady";

const PERSON_MS = 900;
const NO_SHOWS: PersonShow[] = [];

export interface PersonActions {
  onToggleSaved: (person: Person) => void;
  onGuestAlerts: (person: Person, on: boolean) => void;
  onReplay: (hit: SearchHit) => void;
  onPlayLive: (stationId: string) => void;
  onRemind: (hit: SearchHit) => void;
  onOpenProgram: (hit: SearchHit) => void;
}

/**
 * 人物主页（canvas「② 人物主页」）：照片、读音、简介；收藏、做客时提醒；固定节目和做客分开，每档下面直接列日期，点了回听或设提醒。
 * 没有照片的不放头像，名字放大。
 */
export function PersonPage({
  language,
  copy,
  lcopy,
  name,
  imageUrl = null,
  stationName,
  preferredStations,
  reminderIds,
  now,
  podcasts,
  actions,
}: {
  language: LanguageCode;
  copy: SavedCopy;
  lcopy: LibraryCopy;
  name: string;
  /** 从头像点进来的，照片已经知道了。 */
  imageUrl?: string | null;
  stationName: (stationId: string) => string;
  preferredStations: Set<string>;
  reminderIds: Set<string>;
  now: number;
  /** 点播客时做的事。 */
  podcasts: PodcastActions;
  actions: PersonActions;
}) {
  const [person, setPerson] = useState<Person | null>(() => peekPerson(name) ?? null);
  const [shows, setShows] = useState<PersonShow[] | null>(null);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    let cancelled = false;
    findPerson(name).catch(() => null).then((found) => {
      if (!cancelled) setPerson(found ?? { id: null, name, kana: "", imageUrl: null, description: "" });
    });
    fetchShows(name, preferredStations).then(
      (found) => {
        if (!cancelled) setShows(found);
      },
      () => {
        if (!cancelled) setFailed(true);
      },
    );
    return () => {
      cancelled = true;
    };
    // 换了浏览的地区不重取，只影响联播的节目写哪个台。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [name]);

  const saved = useLibrary().people.find((item) => personKey(item) === personKey({ name })) ?? null;
  // 已经显示着的照片不再换成另一个网址的同一张。
  const shown = person == null ? { id: null, name, kana: "", imageUrl, description: "" } : { ...person, imageUrl: imageUrl ?? person.imageUrl };
  // 从头像点进来的，照片和名字马上就在；不知道有没有照片的等查到了再显示，名字不用先排一次大的、再挪到照片旁边。
  const known = useArrived(useReady(person != null, PERSON_MS));
  const listed = useArrived(shows != null);
  const ready = known || imageUrl != null;
  const regular = listed ? shows?.filter((show) => !show.guest) ?? [] : [];
  const guests = listed ? shows?.filter((show) => show.guest) ?? [] : [];
  const list = (items: PersonShow[]) => items.map((show) => (
    <ShowRow
      key={`${show.stationId}|${show.key}`}
      language={language}
      copy={copy}
      lcopy={lcopy}
      show={show}
      stationName={stationName(show.stationId)}
      reminderIds={reminderIds}
      now={now}
      actions={actions}
    />
  ));
  if (!ready) return <div className="person" />;
  return (
    <div className="person appear">
      <div className={`person-top ${shown.imageUrl == null ? "plain" : ""}`}>
        {shown.imageUrl != null ? <Face name={shown.name} imageUrl={shown.imageUrl} className="person-face" /> : null}
        <div className="person-x">
          <h2>{shown.name}</h2>
          {/* 读音还没到时先占着这一行，名字不往上挪。 */}
          {!known ? <p className="person-kana">{"\u00a0"}</p> : shown.kana !== "" ? <p className="person-kana appear" lang="ja">{shown.kana}</p> : null}
        </div>
      </div>
      <Reveal show={shown.description !== ""}>
        <Bio language={language} name={shown.name} text={shown.description} />
      </Reveal>
      <div className="detail-actions">
        <button
          type="button"
          className={`pill fav ${saved != null ? "on" : ""}`}
          data-press="pill"
          aria-pressed={saved != null}
          onClick={() => {
            haptic();
            actions.onToggleSaved(shown);
          }}
        >
          <StarIcon on={saved != null} size={16} />
          {saved != null ? copy.savedLabel : copy.saveLabel}
        </button>
        <button
          type="button"
          className={`pill bell ${saved?.guestAlerts ? "on" : ""}`}
          data-press="pill"
          aria-pressed={saved?.guestAlerts === true}
          onClick={() => {
            haptic();
            actions.onGuestAlerts(shown, !saved?.guestAlerts);
          }}
        >
          <BellIcon on={saved?.guestAlerts === true} size={15} />
          {copy.guestAlerts}
        </button>
      </div>
      {failed ? <p className="empty-line appear">{copy.personFailed}</p> : null}
      {listed && shows?.length === 0 ? <p className="empty-line appear">{copy.noShows}</p> : null}
      {regular.length > 0 ? (
        <section className="detail-section appear">
          <SectionHead title={copy.regularShows}>
            <span className="section-sub tnum">{copy.showCount(regular.length)}</span>
          </SectionHead>
          <ChipLegend copy={copy} />
          {list(regular)}
        </section>
      ) : null}
      {guests.length > 0 ? (
        <section className="detail-section appear">
          <SectionHead title={copy.guestShows}>
            <span className="section-sub">{copy.twoWeeks}</span>
          </SectionHead>
          {regular.length === 0 ? <ChipLegend copy={copy} /> : null}
          {list(guests)}
        </section>
      ) : null}
      {listed || failed ? <PersonPodcasts language={language} name={name} shows={shows ?? NO_SHOWS} now={now} actions={podcasts} /> : null}
    </div>
  );
}

function ChipLegend({ copy }: { copy: SavedCopy }) {
  return (
    <p className="chip-legend">
      <span><SmallPlayIcon size={11} />{copy.chipReplay}</span>
      <span className="up"><BellIcon on={false} size={13} />{copy.chipRemind}</span>
    </p>
  );
}

/** 一档节目：图、名字、哪个台什么时候播；下面一排日期。 */
function ShowRow({
  language,
  copy,
  lcopy,
  show,
  stationName,
  reminderIds,
  now,
  actions,
}: {
  language: LanguageCode;
  copy: SavedCopy;
  lcopy: LibraryCopy;
  show: PersonShow;
  stationName: string;
  reminderIds: Set<string>;
  now: number;
  actions: PersonActions;
}) {
  const statusOf = (hit: SearchHit) => programStatusAt(hit, now);
  const chips = show.airings.filter((hit) => statusOf(hit) !== "not-replayable");
  const ref = chips.find((hit) => statusOf(hit) === "upcoming") ?? show.airings[show.airings.length - 1];
  // 至少有两次在同一个钟点播，才说「每周几、几点」；每次时间都不一样的，下面的日期自己写着几点。
  const clockAt = (hit: SearchHit) => broadcastClock(hit.startAt);
  const regular = show.airings.filter((hit) => clockAt(hit) === clockAt(ref) && broadcastDayKey(hit.startAt) !== broadcastDayKey(ref.startAt)).length > 0;
  const slot = regular ? weeklySlot(lcopy, language, show.airings, ref) : null;
  const today = broadcastDayKeyAt(now);
  const label = (hit: SearchHit) => {
    const day = broadcastDayKey(hit.startAt);
    const date = day === today ? lcopy.today : monthDay(day);
    // 一天播几次的、还没播的，写上几点。
    const clock = statusOf(hit) === "upcoming" || chips.some((other) => other !== hit && broadcastDayKey(other.startAt) === day);
    return clock ? `${date} ${broadcastClock(hit.startAt, day)}` : date;
  };
  const day = broadcastDayKey(ref.startAt);
  const meta = [
    stationName,
    slot ?? (show.airings.every((hit) => broadcastDayKey(hit.startAt) === day) ? dayLabel(day, language) : null),
    show.guest ? copy.asGuest : null,
    show.airings.every((hit) => !hit.timefreeAvailable) ? copy.noReplay : null,
  ].filter(Boolean).join(" · ");
  return (
    <div className="show-row">
      <button type="button" className="row-open show-main" onClick={() => actions.onOpenProgram(ref)}>
        {show.imageUrl != null ? <img src={show.imageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" /> : null}
        <span className="show-x">
          <span className="show-t clip1">{show.title}</span>
          <span className="show-m clip1 tnum">{meta}</span>
        </span>
      </button>
      {chips.length > 0 ? (
        <div className="chips">
          {chips.map((hit) => {
            const status = statusOf(hit);
            const on = reminderIds.has(reminderId(hit));
            const text = label(hit);
            return (
              <button
                key={hit.startAt}
                type="button"
                className={`chip tnum ${status} ${on ? "on" : ""}`}
                data-press="pill"
                aria-label={[status === "upcoming" ? lcopy.remindOn(text) : status === "on-air" ? lcopy.listenLive : lcopy.replayOn(text), hit.guestName].filter(Boolean).join(" ")}
                aria-pressed={status === "upcoming" ? on : undefined}
                onClick={() => {
                  haptic();
                  if (status === "upcoming") actions.onRemind(hit);
                  else if (status === "on-air") actions.onPlayLive(hit.stationId);
                  else actions.onReplay(hit);
                }}
              >
                {status === "upcoming" ? <BellIcon on={on} size={14} /> : <SmallPlayIcon size={11} />}
                {status === "on-air" ? lcopy.onAirNowTag : text}
                {hit.guestName != null ? <span className="chip-guest clip1">{hit.guestName}</span> : null}
              </button>
            );
          })}
        </div>
      ) : null}
    </div>
  );
}

/** 简介折叠成三行，开着「译」时是译文。全文另开一页读。 */
function Bio({ language, name, text }: { language: LanguageCode; name: string; text: string }) {
  const translate = useTranslate(language);
  const moments = useMoments();
  const lines = text.split(/\n+/u).map((line) => line.trim()).filter(Boolean);
  const source = lines.join("\n");
  return (
    <div className="person-bio">
      <Excerpt translate={translate} kind="bio" context={name} lines={lines} />
      <TranslateButton translate={translate} kind="bio" />
      {moments != null && source.length > 60 ? (
        <button type="button" className="text-link" onClick={() => moments.openReader({ kind: "bio", title: name, meta: "", lines, links: [] })}>{translateCopy(language).readFull}</button>
      ) : null}
    </div>
  );
}
