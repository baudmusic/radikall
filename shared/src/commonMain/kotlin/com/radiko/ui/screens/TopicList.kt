package com.radiko.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.radiko.discover.ChainNow
import com.radiko.discover.Topic
import com.radiko.discover.TopicDay
import com.radiko.i18n.DiscoverStrings
import com.radiko.i18n.discoverStrings
import com.radiko.subtitles.TranslateKind
import com.radiko.translate.TextFormat
import com.radiko.ui.theme.radikoPalette
import kotlin.time.TimeSource

/** 话题的标题和介绍；[japanese]：还是日文（没开自动翻译、译文还没到）。 */
internal class TopicText(val title: String, val description: String, val japanese: Boolean)

private val Topic.source: String get() = "$title｜${description.ifEmpty { "-" }}"
private fun saidSource(said: String) = "$said｜-"

/** 话题的标题、介绍，和每一段在说什么的译文；没开自动翻译时就是日文。 */
@Stable
internal class TopicTexts(val translate: Translate) {
    private val auto: Boolean get() = translate.auto(TranslateKind.Discover)

    fun topic(topic: Topic): TopicText {
        val text = if (auto) chapterText(translate.text(TextFormat.Part, topic.source)) else null
        return if (text == null) TopicText(topic.title, topic.description, true) else TopicText(text.title, text.summary.ifEmpty { topic.description }, false)
    }

    /** 那一段在说什么，和还是不是日文。 */
    fun said(value: String): Pair<String, Boolean> {
        val text = if (auto) chapterText(translate.text(TextFormat.Part, saidSource(value))) else null
        return if (text == null) value to true else text.title to false
    }
}

/** [topics] 的标题、介绍要翻；[talksOf] 那个话题的每一段也要翻。 */
@Composable
internal fun rememberTopicTexts(topics: List<Topic>, talksOf: Topic? = null): TopicTexts {
    val translate = rememberTranslate()
    val auto = translate.auto(TranslateKind.Discover)
    val sources = remember(topics) { topics.map { it.source } }
    val said = remember(talksOf) { talksOf?.talks.orEmpty().mapNotNull { talk -> talk.said?.let(::saidSource) }.distinct() }
    WantTexts(translate, auto, TextFormat.Part, "", sources)
    WantTexts(translate, auto, TextFormat.Part, talksOf?.title.orEmpty(), said)
    return remember(translate) { TopicTexts(translate) }
}

private fun factsOf(topic: Topic, copy: DiscoverStrings): String = listOfNotNull(
    "${copy.talking(topic.talks.size)} · ${copy.length(topic.millis)}".takeIf { topic.talks.isNotEmpty() },
    copy.inNews(topic.news.size).takeIf { topic.news.isNotEmpty() },
).joinToString(" · ")

/**
 * 今日话题的列表（canvas「发现页」）：每个话题一行标题、一行多少档在聊，下面是一天的谱；桌面上谱放在右边，十个话题对着同一条时间轴。
 * 点标题打开话题，点 ▶ 从第一档开始连着听。Web 端是 discover/TopicList.tsx。
 */
@Composable
internal fun TopicList(
    day: TopicDay,
    topics: List<Topic>,
    wide: Boolean,
    now: ChainNow?,
    /** 还有能回听的才有 ▶。 */
    canPlay: (Topic) -> Boolean,
    onOpen: (Topic) -> Unit,
    onPlay: (Topic) -> Unit,
    modifier: Modifier = Modifier,
) {
    val copy = discoverStrings()
    val palette = radikoPalette()
    val texts = rememberTopicTexts(topics)
    val shownAt = remember { TimeSource.Monotonic.markNow() }
    val haptic = rememberTouchHaptic()
    Column(modifier = modifier.fillMaxWidth()) {
        if (wide) {
            Row(modifier = Modifier.padding(top = 9.dp)) {
                Spacer(Modifier.weight(0.38f))
                Spacer(Modifier.width(WIDE_GAP))
                DayAxis(Modifier.weight(0.62f))
                Spacer(Modifier.width(WIDE_GAP + 36.dp))
            }
        } else {
            DayAxis(Modifier.padding(top = 9.dp))
        }
        topics.forEachIndexed { index, topic ->
            val text = texts.topic(topic)
            val current = now?.takeIf { it.topicId == topic.id }
            val title: @Composable (Modifier) -> Unit = { titleModifier ->
                Column(modifier = titleModifier.quietClick { onOpen(topic) }) {
                    Text(text.title, style = playerTextStyle(16, FontWeight.SemiBold, 1.44f), color = palette.ink, modifier = Modifier.fadeInOnChange(text.japanese))
                    Text(factsOf(topic, copy), style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2)
                }
            }
            val play: @Composable () -> Unit = {
                Box(Modifier.size(36.dp)) {
                    if (canPlay(topic)) {
                        CircleActionButton(
                            icon = if (current?.playing == true) PlayerIcons.Pause else PlayerIcons.Play,
                            contentDescription = if (current?.playing == true) copy.pause else copy.playAllOf(text.title),
                            onClick = {
                                haptic()
                                onPlay(topic)
                            },
                            tint = if (current != null) palette.accent else palette.ink,
                            borderColor = if (current != null) palette.accent else palette.lineStrong,
                            iconSize = 14.dp,
                        )
                    }
                }
            }
            val strip: @Composable (Modifier) -> Unit = { DayStrip(topic, day.dayKey, it, active = current?.talkId) }
            val enter = Modifier.staggeredEnter(index, shownAt)
            if (wide) {
                Row(modifier = enter.padding(vertical = 13.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(WIDE_GAP)) {
                    title(Modifier.weight(0.38f))
                    strip(Modifier.weight(0.62f))
                    play()
                }
            } else {
                Column(modifier = enter.padding(top = 13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        title(Modifier.weight(1f))
                        play()
                    }
                    strip(Modifier)
                }
            }
        }
    }
}

private val WIDE_GAP = 28.dp
