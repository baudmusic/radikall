/**
 * 直播字幕要播放器往后退一点：一段话要等到停顿才能送去转写，用标注过的 90 分钟广播按「每 5 秒来一个分片」模拟，
 * 从段首到能送出去一般 16–17 秒、最长约 21 秒，转写和翻译再要一两秒（12-22，spec 第 5 节）。
 * 平时网页播放器落后最新的分片 12–15 秒，开直播字幕时落后 30 秒。
 *
 * 播放器和字幕引擎都用这几个数，引擎是另一个 chunk，所以单独放一个小文件。
 */

import type { StreamParams } from "../radiko/stream";

/** 开直播字幕时，播放器落后最新的分片多少秒。 */
export const LIVE_DELAY_SEC = 30;

/** 开直播字幕时媒体列表要多长：播放器退回去以后，网络卡一阵也还在窗口里。 */
export const LIVE_WINDOW_SEC = 90;

/**
 * 系统自带的 HLS（iPhone）用的窗口。radiko 每一份媒体列表里都写着 EXT-X-START:TIME-OFFSET=0（从窗口开头播），iPhone 认它，
 * 不认我们写在 master 里的，所以窗口多长就落后多少：给 90 秒时实测落后 82–85 秒（12-23）。这里多给一个分片，换来落后约 30 秒。
 */
const LIVE_NATIVE_WINDOW_SEC = LIVE_DELAY_SEC + 5;

/** 播放器要 master 时用的参数。hls.js 按 master 里的 EXT-X-START 从结尾往回 LIVE_DELAY_SEC 秒播（startBack）。 */
export function liveDelayParams(nativeHls: boolean): StreamParams {
  return nativeHls ? { seconds: LIVE_NATIVE_WINDOW_SEC } : { seconds: LIVE_WINDOW_SEC, startBack: LIVE_DELAY_SEC };
}
