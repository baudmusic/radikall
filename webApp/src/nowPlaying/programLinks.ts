import type { ProgramText } from "./programText";

export interface ProgramLink {
  label: string;
  url: string;
}

const MAX_LINKS = 6;

/** 节目详情里夹着的网址、投稿信箱、话题，收成几个按钮：节目网站、投稿、X 账号、#话题。 */
export function programLinks(program: ProgramText | null | undefined, labels: { website: string; contact: string }): ProgramLink[] {
  if (program == null) return [];
  const html = [program.description, program.info].filter((value): value is string => value != null).join("\n");
  const text = html.replace(/<[^>]+>/gu, " ").replace(/&amp;/gu, "&");
  const found: ProgramLink[] = [];
  const add = (label: string, url: string) => {
    const same = (link: ProgramLink) => link.url.replace(/\/$/u, "") === url.replace(/\/$/u, "") || link.label === label;
    if (!found.some(same)) found.push({ label, url });
  };
  if (program.url != null && /^https?:\/\//u.test(program.url)) add(labels.website, program.url);
  const urls = [
    ...[...html.matchAll(/href\s*=\s*["']([^"']+)["']/giu)].map((match) => match[1].replace(/&amp;/gu, "&").trim()),
    ...(text.match(/https?:\/\/[\w\-./?%&=~#:+,;@]+/gu) ?? []),
  ];
  for (const url of urls) {
    if (/^mailto:/iu.test(url)) {
      add(labels.contact, url);
      continue;
    }
    let parsed: URL;
    try {
      parsed = new URL(url);
    } catch {
      continue;
    }
    if (!/^https?:$/u.test(parsed.protocol)) continue;
    const host = parsed.hostname.replace(/^www\./u, "");
    const account = /^(?:x|twitter)\.com$/u.test(host) ? /^\/(?:#!\/)?@?(\w{1,15})\/?$/u.exec(parsed.pathname)?.[1] : null;
    if (account != null && !/^(?:home|search|hashtag|intent|share)$/iu.test(account)) add(`X @${account}`, `https://x.com/${account}`);
    else if (/form|mail|message|contact|request|otayori/iu.test(url)) add(labels.contact, url);
    else if (/^(?:x|twitter)\.com$/u.test(host)) continue;
    else add(host, url);
  }
  const mail = text.match(/[\w.+-]+@[\w-]+(?:\.[\w-]+)+/u)?.[0];
  if (mail != null) add(labels.contact, `mailto:${mail}`);
  for (const [, tag] of text.matchAll(/[#＃]([\p{L}\p{N}_ー]{2,40})/gu)) {
    if (!/^\d+$/u.test(tag)) add(`#${tag}`, `https://x.com/hashtag/${encodeURIComponent(tag)}`);
  }
  return found.slice(0, MAX_LINKS);
}
