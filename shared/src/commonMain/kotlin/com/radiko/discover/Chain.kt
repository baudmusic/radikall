package com.radiko.discover

import com.radiko.program.isReplayableAt
import com.radiko.station.ProgramEntry
import kotlinx.datetime.Instant

/*
 * 连着听：一个话题里能回听的那几档，从早到晚一段接一段放，自动换台。
 * 一段放到结尾就接下一段（ChainPlayer）；自己拖到别处、改放别的、点「留在这一档」就不再接着换。
 * 和 Web 端 discover/chain.ts 是同一套规则，改一边要一起改。
 */

data class Chain(
    val topic: Topic,
    /** 哪一天的广播。 */
    val dayKey: String,
    /** 话题是哪个地区的。 */
    val areaId: String,
    val items: List<TopicTalk>,
    val index: Int,
    /** 这一档里的第几段。 */
    val part: Int,
) {
    val talk: TopicTalk get() = items[index]
    val span: TopicPart get() = talk.parts[part]
    val hasNext: Boolean get() = index < items.lastIndex
}

/** 能放的：还在回听期、radiko 没标记不能回听、这个台我们有。 */
internal fun playableTalks(topic: Topic, now: Instant, known: (stationId: String) -> Boolean): List<TopicTalk> =
    topic.talks.filter { known(it.stationId) && it.toProgram().isReplayableAt(now) }

internal fun TopicTalk.toProgram() = ProgramEntry(
    stationId = stationId,
    title = title,
    description = "",
    performer = performer.ifEmpty { null },
    startAt = startAt,
    endAt = endAt,
    info = null,
    imageUrl = imageUrl,
    url = null,
    timefreeAvailable = timefreeAvailable,
)

/** 正在放的是不是这一档。 */
internal fun TopicTalk.plays(program: ProgramEntry?): Boolean = program != null && program.stationId == stationId && program.startAt == startAt

/** 播到这一档的第几毫秒（几段加起来算），和后面还剩多少。 */
internal class ChainProgress(val elapsed: Long, val total: Long, val restCount: Int, val restMillis: Long)

internal fun chainProgress(chain: Chain, position: Long): ChainProgress {
    val total = chain.talk.millis
    val before = chain.talk.parts.take(chain.part).sumOf { it.length }
    val elapsed = before + (position - chain.span.start).coerceAtLeast(0).coerceAtMost(chain.span.length)
    val rest = chain.items.drop(chain.index + 1)
    return ChainProgress(elapsed, total, rest.size, total - elapsed + rest.sumOf { it.millis })
}

/** 整个话题当成一条连续的时间线：全长多少，现在在第几毫秒。锁屏上的进度条、跨节目的快进快退都按它算。 */
internal class ChainTimeline(val position: Long, val duration: Long)

internal fun chainTimeline(chain: Chain, position: Long): ChainTimeline {
    val now = chainProgress(chain, position)
    val before = chain.items.take(chain.index).sumOf { it.millis }
    return ChainTimeline(before + now.elapsed, before + now.elapsed + now.restMillis)
}

/** 时间线上的第 [offset] 毫秒是哪一档、哪一段、那一刻的真实时间；过了结尾为 null。 */
internal class ChainPoint(val index: Int, val part: Int, val at: Long)

internal fun chainPoint(chain: Chain, offset: Long): ChainPoint? {
    var left = offset.coerceAtLeast(0)
    chain.items.forEachIndexed { index, item ->
        item.parts.forEachIndexed { part, span ->
            if (left < span.length) return ChainPoint(index, part, span.start + left)
            left -= span.length
        }
    }
    return null
}

/** 从第一段的开头往前拖一点点、或者刚好放过了结尾：还算在这一段里。 */
private const val BEFORE_MS = 20_000L
private const val AFTER_MS = 15_000L

/** 播到某一刻时该怎么办。 */
internal sealed interface ChainStep {
    /** 还在这一段里，还剩 [left] 毫秒。 */
    data class Playing(val left: Long) : ChainStep

    /** 该换下一段了。 */
    data object Next : ChainStep

    /** 在字幕上点到了同一档的另一段。 */
    data class Part(val part: Int) : ChainStep

    /** 用户自己去了别处，不再连着听。 */
    data object Away : ChainStep
}

internal fun chainStep(chain: Chain, position: Long): ChainStep {
    val span = chain.span
    if (position >= span.start - BEFORE_MS && position < span.end) return ChainStep.Playing(span.end - position)
    val other = chain.talk.parts.indexOfFirst { position >= it.start - 1_000 && position < it.end }
    if (other >= 0) return ChainStep.Part(other)
    return if (position >= span.end && position < span.end + AFTER_MS) ChainStep.Next else ChainStep.Away
}
