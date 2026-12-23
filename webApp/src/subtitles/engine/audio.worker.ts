/** 音频里费时间的计算在后台线程做，不占页面（audioWork.ts）。 */
import { toMono16k } from "./audio";
import type { AudioJob } from "./audioWork";
import { detectOnsets } from "./onsets";

const ctx = self as unknown as {
  postMessage(message: unknown, transfer?: Transferable[]): void;
  onmessage: ((event: MessageEvent<{ id: number; job: AudioJob }>) => void) | null;
};

ctx.onmessage = (event) => {
  const { id, job } = event.data;
  void (async () => {
    try {
      if (job.kind === "mono") {
        const result = toMono16k(job.channels, job.rate);
        ctx.postMessage({ id, result }, [result.pcm.buffer]);
      } else {
        ctx.postMessage({ id, result: await detectOnsets(job.pcm, 0, Infinity, job.originMs) });
      }
    } catch (error) {
      ctx.postMessage({ id, error: String(error) });
    }
  })();
};
