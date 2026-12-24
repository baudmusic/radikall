package com.radiko.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.radiko.i18n.appStrings
import com.radiko.library.Reminder
import com.radiko.station.StationRegistry
import com.radiko.ui.theme.radikoPalette

/** 要设提醒的那一档；[existing] 是已经设过的提醒（再点铃铛时可以改或取消）。 */
data class ReminderDraft(
    val stationId: String,
    val title: String,
    val performer: String,
    val startAt: String,
    val endAt: String,
    val existing: Reminder? = null,
    /** 没设过提醒时「每周都提醒」默认开着（从收藏的节目点铃铛）。 */
    val defaultWeekly: Boolean = false,
)

/**
 * 开播提醒设置（canvas「开播提醒」）：从下面 0.46 秒推上来一张卡片，没有灰色遮罩；点卡片外面关掉。
 * 开播时 / 提前 5 分钟 / 提前 15 分钟；「每周都提醒」打开时同时加入收藏的节目（由调用方处理）。
 */
@Composable
internal fun BoxScope.ReminderSheet(
    draft: ReminderDraft?,
    onDismiss: () -> Unit,
    onSave: (Reminder) -> Unit,
    onRemove: (Reminder) -> Unit,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    var shown by remember { mutableStateOf(draft) }
    if (draft != null) shown = draft
    if (draft != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    AnimatedVisibility(
        visible = draft != null,
        enter = slideInVertically(RadikoMotion.sheetOpen()) { it },
        exit = slideOutVertically(RadikoMotion.sheetClose()) { it },
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        val current = shown ?: return@AnimatedVisibility
        var lead by remember(current) { mutableIntStateOf(current.existing?.leadMinutes ?: 5) }
        var weekly by remember(current) { mutableStateOf(current.existing?.weekly ?: current.defaultWeekly) }
        val shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .shadow(24.dp, shape, ambientColor = palette.shadow, spotColor = palette.shadow)
                .background(palette.page, shape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
        ) {
            Box(modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp).size(36.dp, 5.dp).background(palette.lineStrong, RoundedCornerShape(3.dp)))
            Text(strings.reminderSheetTitle, style = playerTextStyle(18, FontWeight.Bold), color = palette.ink)
            val (day, clock) = dayAndClock(current.startAt)
            Column(
                modifier = Modifier
                    .padding(top = 10.dp)
                    .fillMaxWidth()
                    .border(1.dp, palette.lineStrong, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Text(current.title, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${StationRegistry.getStation(current.stationId)?.name ?: current.stationId} · $day $clock",
                    style = playerTextStyle(12.5f.toSp()),
                    color = palette.ink2,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Column(modifier = Modifier.padding(top = 8.dp)) {
                listOf(0, 5, 15).forEach { minutes ->
                    OptionRow(
                        label = if (minutes == 0) strings.reminderAtStart else strings.reminderMinutesBefore(minutes),
                        selected = lead == minutes,
                        onClick = { lead = minutes },
                    )
                }
                Row(modifier = Modifier.fillMaxWidth().height(62.dp).clickable { weekly = !weekly }, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(strings.reminderWeekly, style = playerTextStyle(15), color = palette.ink)
                        Text(strings.reminderWeeklyHint, style = playerTextStyle(12), color = palette.ink2)
                    }
                    MiniSwitch(checked = weekly)
                }
            }
            Row(modifier = Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                current.existing?.let { existing ->
                    SheetButton(strings.reminderRemove, primary = false, modifier = Modifier.weight(1f)) { onRemove(existing) }
                }
                SheetButton(strings.doneAction, primary = true, modifier = Modifier.weight(1f)) {
                    onSave(Reminder(current.stationId, current.title, current.startAt, current.endAt, lead, weekly, current.performer))
                }
            }
        }
    }
}

private fun Float.toSp() = androidx.compose.ui.unit.TextUnit(this, androidx.compose.ui.unit.TextUnitType.Sp)

@Composable
private fun OptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = radikoPalette()
    val check by animateFloatAsState(if (selected) 1f else 0f, RadikoMotion.pop(), label = "option_check")
    Row(
        modifier = Modifier.fillMaxWidth().height(52.dp).clickable(onClick = onClick).bottomHairline(palette.line),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = playerTextStyle(15), color = palette.ink, modifier = Modifier.weight(1f))
        Icon(PlayerIcons.Check, contentDescription = null, tint = palette.info, modifier = Modifier.size(20.dp).alpha(check.coerceIn(0f, 1f)).scaled(0.6f + 0.4f * check))
    }
}

/** 和设置页一样的开关：开着是瑠璃底，圆点用弹簧滑过去。 */
@Composable
internal fun MiniSwitch(checked: Boolean) {
    val palette = radikoPalette()
    val off = palette.ink.copy(alpha = 0.55f)
    val track by animateColorAsState(if (checked) palette.info else Color.Transparent, RadikoMotion.color(), label = "mini_switch_track")
    val edge by animateColorAsState(if (checked) palette.info else off, RadikoMotion.color(), label = "mini_switch_edge")
    val knob by animateColorAsState(if (checked) palette.page else off, RadikoMotion.color(), label = "mini_switch_knob")
    val x by animateDpAsState(if (checked) 19.dp else 0.dp, RadikoMotion.knob(), label = "mini_switch_x")
    val scale by animateFloatAsState(if (checked) 1f else 0.72f, RadikoMotion.knob(), label = "mini_switch_scale")
    Box(
        modifier = Modifier.size(44.dp, 24.dp).background(track, RoundedCornerShape(12.dp)).border(1.5.dp, edge, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(modifier = Modifier.offset(x = 4.5.dp + x).size(16.dp).scaled(scale).background(knob, CircleShape))
    }
}

@Composable
private fun SheetButton(text: String, primary: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val scale = animatedPressScale(interaction, hoverScale = 1.02f, pressScale = 0.96f)
    Box(
        modifier = modifier
            .height(46.dp)
            .scaled(scale)
            .background(if (primary) palette.ink else Color.Transparent, RoundedCornerShape(23.dp))
            .border(1.dp, if (primary) palette.ink else palette.lineStrong, RoundedCornerShape(23.dp))
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = playerTextStyle(15, FontWeight.SemiBold), color = if (primary) palette.page else palette.ink)
    }
}
