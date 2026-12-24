import { foldText } from "../search/understand";
import type { Channel } from "./api";

/** 比名字时不算的字：播客、台名前缀、括号里的说明、标点。 */
const plain = (title: string): string =>
  foldText(title.normalize("NFKC").replace(/podcast|ポッドキャスト|番外編|【[^】]*】|\([^)]*\)/giu, "")).replace(/[^\p{L}\p{N}]+/gu, "");

function pairs(text: string): Set<string> {
  const letters = [...text];
  return new Set(letters.slice(1).map((letter, index) => letters[index] + letter));
}

/** 播客和节目是同一档：名字一个包着另一个，或者大半一样（「ナインティナインの…」和「ナインティナイン岡村隆史の…」）。不是的多半是节目里的一个小环节。 */
export function isSameShow(channelTitle: string, programTitle: string): boolean {
  const channel = plain(channelTitle);
  const program = plain(programTitle);
  if (channel === "" || program === "") return false;
  if (channel.includes(program) || program.includes(channel)) return true;
  const wanted = pairs(program);
  const found = pairs(channel);
  return wanted.size >= 6 && [...wanted].filter((pair) => found.has(pair)).length / wanted.size >= 0.75;
}

/** 「大竹紳士交遊録 - 大竹まことゴールデンラジオ！」在这档节目下面只写「大竹紳士交遊録」。 */
export function segmentTitle(channel: Channel, programTitle: string): string {
  const program = plain(programTitle);
  const parts = channel.title.split(/\s*[-–—−｜|~〜～]\s*/u).filter((part) => part !== "");
  const own = parts.filter((part) => {
    const name = plain(part);
    return name !== "" && name !== program && !(program.length >= 4 && name.includes(program));
  });
  return own.length > 0 && own.length < parts.length ? own.join(" ") : channel.title;
}
