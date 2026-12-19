// 列出东京几个台最近 7 天能回听的节目，挑素材用。
// 用法：node find-programs.mjs [关键词…]
const stations = ["TBS", "QRR", "LFR", "FMT", "FMJ", "INT", "JOAK"];
const words = process.argv.slice(2);
const now = Date.now();

for (const station of stations) {
  const xml = await (await fetch(`https://api.radiko.jp/program/v3/weekly/${station}.xml`)).text();
  for (const m of xml.matchAll(/<prog [^>]*?ft="(\d{14})" to="(\d{14})"[^>]*?>([\s\S]*?)<\/prog>/g)) {
    const [, ft, to, body] = m;
    const title = body.match(/<title>([\s\S]*?)<\/title>/)?.[1] ?? "";
    const pfm = body.match(/<pfm>([\s\S]*?)<\/pfm>/)?.[1] ?? "";
    const tsNg = body.match(/<ts_in_ng>(\d)<\/ts_in_ng>/)?.[1] ?? "?";
    const endMs = Date.parse(`${to.slice(0, 4)}-${to.slice(4, 6)}-${to.slice(6, 8)}T${to.slice(8, 10)}:${to.slice(10, 12)}:00+09:00`);
    const startMs = Date.parse(`${ft.slice(0, 4)}-${ft.slice(4, 6)}-${ft.slice(6, 8)}T${ft.slice(8, 10)}:${ft.slice(10, 12)}:00+09:00`);
    if (endMs > now || now - startMs > 6.5 * 86400_000) continue;
    const text = `${title} ${pfm}`;
    if (words.length > 0 && !words.some((w) => text.includes(w))) continue;
    console.log(`${station}\t${ft}\t${to}\tng=${tsNg}\t${title}\t${pfm.slice(0, 40)}`);
  }
}
