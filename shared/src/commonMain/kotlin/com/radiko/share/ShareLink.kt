package com.radiko.share

import com.radiko.program.tokyoCompactTimestamp
import io.ktor.http.encodeURLParameter
import kotlinx.datetime.Instant

/** 网页版的地址：朋友不用装 App，打开链接就从那一刻开始听。 */
private const val WEB = "https://radikall-web.baudmusic.workers.dev"

/** 「哪个台、哪一刻」：打开就从那里开始回听。网页版 share/link.ts 认这两个参数。 */
internal fun shareLink(stationId: String, at: Instant): String = "$WEB/?s=${stationId.encodeURLParameter()}&t=${tokyoCompactTimestamp(at)}"

/** radiko 官方的分享链接，在日本才打得开。 */
internal fun officialLink(stationId: String, at: Instant): String = "https://radiko.jp/share/?sid=${stationId.encodeURLParameter()}&t=${tokyoCompactTimestamp(at)}"
