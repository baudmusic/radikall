package com.radiko.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.radiko.i18n.savedStrings
import com.radiko.library.LaterItem
import com.radiko.search.PopularProgram
import com.radiko.translate.translateStrings
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph

internal fun PopularProgram.detailTarget() = DetailTarget(stationId, title, performer, startAt, endAt, imageUrl)
private fun PopularProgram.later() = LaterItem(stationId, title, performer, imageUrl, startAt, endAt)

/**
 * 一档节目一行：图、名字、出演者、台和时间，右边 ▶。特集页、按类型找节目共用，样子和飙升榜的行一样。
 * 长按（桌面右键）出菜单：从头听、稍后听、节目主页。[program] 为 null 是最近没有播出的，点不开。
 */
@Composable
internal fun ShowRow(
    title: String,
    performer: String,
    meta: String,
    imageUrl: String?,
    program: PopularProgram?,
    replayable: Boolean,
    onReplay: (PopularProgram) -> Unit,
    onOpen: (PopularProgram) -> Unit,
    modifier: Modifier = Modifier,
    art: Dp = 80.dp,
) {
    val palette = radikoPalette()
    val saved = savedStrings()
    val home = translateStrings().programHome
    val app = LocalAppActions.current
    val haptic = rememberTouchHaptic()
    val line: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(art, 50.dp).clip(RoundedCornerShape(6.dp)).border(1.dp, palette.line, RoundedCornerShape(6.dp))) {
                imageUrl?.let { AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Column(Modifier.weight(1f).quietClick(enabled = program != null) { program?.let(onOpen) }) {
                Text(title, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (performer.isNotEmpty()) Text(performer, style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(meta, style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (replayable && program != null) CircleActionButton(PlayerIcons.Play, "${saved.playFromStart} $title", onClick = {
                haptic()
                onReplay(program)
            }, iconSize = 14.dp)
        }
    }
    val menu = {
        if (program == null) emptyList() else listOfNotNull(
            RowMenuItem(PlayerIcons.Play, saved.playFromStart) { onReplay(program) }.takeIf { replayable },
            if (!replayable) null else program.later().let { item ->
                val added = RadikoAppGraph.libraryRepository.state.value.later.any { it.key == item.key }
                RowMenuItem(if (added) PlayerIcons.LaterAdded else PlayerIcons.Later, if (added) saved.laterRemove else saved.laterProgram) { app.toggleLater(item) }
            },
            RowMenuItem(PlayerIcons.ChevronRight, home) { onOpen(program) },
        )
    }
    Box(modifier.rowMenu(enabled = program != null, menu = menu, lift = line)) { line() }
}
