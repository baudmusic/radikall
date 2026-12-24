package com.radiko.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.radiko.discover.Chain
import com.radiko.discover.TopicTalk
import com.radiko.discover.chainProgress
import com.radiko.i18n.discoverStrings
import com.radiko.people.showTitle
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.ui.theme.radikoPalette
import kotlin.math.roundToInt
import kotlinx.datetime.Instant

/*
 * 连着听一个话题时，播放页要的东西（canvas「连着听」）：顶栏的话题名、一段一档的进度条、「留在这一档」、接下来。
 * Web 端是 nowPlaying/ChainPlayer.tsx。
 */

private fun clockOf(talk: TopicTalk): String = calendarClock(tokyoCompactTimestamp(Instant.fromEpochMilliseconds(talk.parts[0].start)))

/** 顶栏：话题名（点了打开这个话题）和第几档；名字长时截掉，第几档一直看得见。 */
@Composable
internal fun ChainHeading(chain: Chain, colors: HeroColors, onOpenTopic: () -> Unit, modifier: Modifier = Modifier) {
    val topics = remember(chain.topic) { listOf(chain.topic) }
    val text = rememberTopicTexts(topics).topic(chain.topic)
    Row(modifier = modifier.quietClick(onClick = onOpenTopic), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text.title, style = playerTextStyle(15, FontWeight.SemiBold), color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).fadeInOnChange(text.japanese))
        Text("${chain.index + 1} / ${chain.items.size}", style = playerTextStyle(15), color = colors.ink2, maxLines = 1)
    }
}

/** 舞台上节目名上面那一行：「BAYFM78 · 12/22 周二 22:02」。 */
@Composable
internal fun chainMeta(chain: Chain): String {
    val stamp = tokyoCompactTimestamp(Instant.fromEpochMilliseconds(chain.talk.parts[0].start))
    return "${stationNameOf(chain.talk.stationId)} · ${dayLabel(stamp.take(8))} ${calendarClock(stamp)}"
}

/** 进度条：一段是一档，长短就是聊了多久；点哪段去哪档。 */
@Composable
internal fun ChainBar(chain: Chain, position: Long, colors: HeroColors, onJump: (Int) -> Unit, modifier: Modifier = Modifier) {
    val copy = discoverStrings()
    val haptic = rememberTouchHaptic()
    val now = chainProgress(chain, position)
    Column(modifier = modifier.fillMaxWidth()) {
        Layout(
            content = {
                chain.items.forEachIndexed { index, talk ->
                    val done by animateFloatAsState(
                        when {
                            index < chain.index -> 1f
                            index > chain.index -> 0f
                            else -> now.elapsed.toFloat() / now.total.coerceAtLeast(1)
                        },
                        tween(400, easing = LinearEasing),
                        label = "chain_done",
                    )
                    val interaction = remember { MutableInteractionSource() }
                    val grow = animatedPressScale(interaction, hoverScale = 1.8f, pressScale = 1.4f)
                    Box(
                        Modifier
                            .hoverIfSupported(interaction)
                            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                                haptic()
                                onJump(index)
                            }
                            .semantics {
                                contentDescription = "${clockOf(talk)} ${showTitle(talk.title)}"
                                selected = index == chain.index
                            }
                            .drawBehind {
                                // 手机上按下是缩小的那套，细条不跟着缩。
                                val tall = 4.dp.toPx() * grow.value.coerceAtLeast(1f)
                                val top = size.height / 2 - tall / 2
                                val corner = CornerRadius(1.dp.toPx())
                                drawRoundRect(colors.trackAvailable, Offset(0f, top), Size(size.width, tall), corner)
                                if (done > 0f) drawRoundRect(colors.ink, Offset(0f, top), Size(size.width * done, tall), corner)
                            },
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { measurables, constraints ->
            val gap = 2.dp.roundToPx()
            val height = 36.dp.roundToPx()
            val least = 3.dp.toPx()
            val room = (constraints.maxWidth - gap * (measurables.size - 1)).toFloat()
            val all = chain.items.sumOf { it.millis }.coerceAtLeast(1)
            // 太短的也留 3dp，少掉的从长的里按比例扣。
            val raw = chain.items.map { maxOf(least, room * it.millis / all) }
            val scale = room / raw.sum()
            layout(constraints.maxWidth, height) {
                var x = 0f
                measurables.forEachIndexed { index, measurable ->
                    val width = raw[index] * scale
                    val left = x.roundToInt()
                    measurable.measure(Constraints.fixed(((x + width).roundToInt() - left).coerceAtLeast(1), height)).place(left, 0)
                    x += width + gap
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${copy.thisPart} ${copy.clock(now.elapsed)} / ${copy.clock(now.total)}", style = playerTextStyle(12), color = colors.ink2, maxLines = 1)
            Text(if (now.restCount > 0) copy.left(now.restCount, now.restMillis) else copy.last, style = playerTextStyle(12), color = colors.ink2, maxLines = 1)
        }
    }
}

/** 「留在这一档，接着听整期」。 */
@Composable
internal fun ChainStay(onStay: () -> Unit, modifier: Modifier = Modifier) {
    val palette = radikoPalette()
    val haptic = rememberTouchHaptic()
    val interaction = remember { MutableInteractionSource() }
    val ink = animatedHoverTint(interaction, rest = palette.ink, hover = palette.info)
    val frame = animatedFrame(interaction, restColor = palette.lineStrong, hoverScale = 1f, pressScale = 0.98f)
    val shape = RoundedCornerShape(22.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .scaled(frame)
            .border(1.dp, frame.border, shape)
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                haptic()
                onStay()
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(discoverStrings().stay, style = playerTextStyle(14, FontWeight.Medium), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Icon(PlayerIcons.ChevronRight, contentDescription = null, tint = ink, modifier = Modifier.size(16.dp))
    }
}

/** 接下来：后面还有哪几档，点了直接去。 */
@Composable
internal fun ChainQueue(chain: Chain, onJump: (Int) -> Unit, modifier: Modifier = Modifier) {
    val copy = discoverStrings()
    val palette = radikoPalette()
    val haptic = rememberTouchHaptic()
    val rest = chain.items.drop(chain.index + 1)
    if (rest.isEmpty()) return
    Column(modifier = modifier.fillMaxWidth()) {
        SectionHead(copy.next) { Text(copy.nextHint, style = playerTextStyle(12), color = palette.ink2) }
        // 换到下一档时，留下来的几行往上滑一格。
        MotionColumn(
            rest.mapIndexed { offset, talk ->
                key(talk.id) { MotionRow(talk.id) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .bottomHairline(palette.line)
                            .quietClick {
                                haptic()
                                onJump(chain.index + 1 + offset)
                            }
                            .padding(vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(clockOf(talk), style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.width(40.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(showTitle(talk.title), style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOf(stationNameOf(talk.stationId), copy.length(talk.millis), talk.performer).filter { it.isNotEmpty() }.joinToString(" · "),
                                style = playerTextStyle(12, lineHeight = 1.5f),
                                color = palette.ink2,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } }
            },
        )
    }
}
