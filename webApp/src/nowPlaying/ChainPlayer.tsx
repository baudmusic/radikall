import type { CSSProperties } from "react";
import { tokyoCompactTimestamp } from "../broadcastDay";
import { chainProgress, type Chain } from "../discover/chain";
import type { DiscoverCopy } from "../discover/copy";
import { talkMillis, type TopicTalk } from "../discover/topics";
import { useTopicTexts } from "../discover/useTopicText";
import { showTitle } from "../people/people";
import { ChevronRightIcon } from "../sections/icons";
import { SectionHead } from "../sections/MainTabs";
import { haptic } from "../touchMotion";
import type { LanguageCode } from "../types";
import { clockOf, dayLabel } from "./time";

/** 连着听一个话题时，播放页要的东西（canvas「连着听」）。 */
export interface PlayerChain {
  copy: DiscoverCopy;
  chain: Chain;
  stationName: (stationId: string) => string;
  /** 去第几档。 */
  onJump: (index: number) => void;
  /** 后退、前进几秒，能跨到上一档、下一档。 */
  onSkip: (seconds: number) => void;
  /** 留在这一档，不再接着换。 */
  onStay: () => void;
  onOpenTopic: () => void;
}

/** 顶栏：话题名（点了打开这个话题）和第几档；名字长时截掉，第几档一直看得见。 */
export function ChainHeading({ language, player }: { language: LanguageCode; player: PlayerChain }) {
  const { chain } = player;
  const text = useTopicTexts(language, [chain.topic]).topic(chain.topic);
  return (
    <button type="button" className="chain-heading" onClick={player.onOpenTopic}>
      <strong key={text.japanese ? "ja" : "to"} className={`clip1 ${text.japanese ? "" : "swap"}`.trim()} lang={text.japanese ? "ja" : undefined}>{text.title}</strong>
      <span className="tnum">{chain.index + 1} / {chain.items.length}</span>
    </button>
  );
}

/** 舞台上节目名上面那一行：「BAYFM78 · 12/22 周二 22:02」。 */
export function chainMeta(player: PlayerChain, language: LanguageCode): string {
  const talk = player.chain.items[player.chain.index];
  const stamp = tokyoCompactTimestamp(new Date(talk.parts[0].start));
  return `${player.stationName(talk.stationId)} · ${dayLabel(stamp.slice(0, 8), language)} ${clockOf(stamp)}`;
}

/** 进度条：一段是一档，长短就是聊了多久；点哪段去哪档。 */
export function ChainBar({ player, positionMillis }: { player: PlayerChain; positionMillis: number }) {
  const { copy, chain, onJump } = player;
  const { elapsed, total, restCount, restMillis } = chainProgress(chain, positionMillis);
  return (
    <div className="scrubber chain-bar">
      <div className="chain-segments">
        {chain.items.map((talk, index) => (
          <button
            key={talk.id}
            type="button"
            style={{ flexGrow: Math.round(talkMillis(talk) / 1000), "--done": index < chain.index ? 1 : index > chain.index ? 0 : (elapsed / Math.max(1, total)).toFixed(3) } as CSSProperties}
            aria-label={`${clockOf(tokyoCompactTimestamp(new Date(talk.parts[0].start)))} ${showTitle(talk.title)}`}
            aria-current={index === chain.index ? "true" : undefined}
            onClick={() => {
              haptic();
              onJump(index);
            }}
          >
            <i />
          </button>
        ))}
      </div>
      <div className="scrubber-labels tnum">
        <span>{copy.thisPart} {copy.clock(elapsed)} / {copy.clock(total)}</span>
        <span>{restCount > 0 ? copy.left(restCount, restMillis) : copy.last}</span>
      </div>
    </div>
  );
}

/** 「留在这一档」。 */
export function ChainStay({ player }: { player: PlayerChain }) {
  return (
    <button type="button" className="chain-stay" data-press="pill" onClick={() => { haptic(); player.onStay(); }}>
      <span className="clip1">{player.copy.stay}</span>
      <ChevronRightIcon size={16} />
    </button>
  );
}

/** 接下来：后面还有哪几档，点了直接去。 */
export function ChainQueue({ player }: { player: PlayerChain }) {
  const { copy, chain, stationName, onJump } = player;
  const rest: TopicTalk[] = chain.items.slice(chain.index + 1);
  if (rest.length === 0) return null;
  return (
    <section className="chain-queue">
      <SectionHead title={copy.next}><span className="section-sub">{copy.nextHint}</span></SectionHead>
      {rest.map((talk, offset) => (
        <button key={talk.id} type="button" data-press="row" onClick={() => { haptic(); onJump(chain.index + 1 + offset); }}>
          <span className="tnum">{clockOf(tokyoCompactTimestamp(new Date(talk.parts[0].start)))}</span>
          <span className="chain-queue-x">
            <strong className="clip1" lang="ja">{showTitle(talk.title)}</strong>
            <span className="clip1 tnum">{[stationName(talk.stationId), copy.length(talkMillis(talk)), talk.performer].filter(Boolean).join(" · ")}</span>
          </span>
        </button>
      ))}
    </section>
  );
}
