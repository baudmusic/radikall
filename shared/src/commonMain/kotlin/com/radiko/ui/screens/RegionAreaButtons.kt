package com.radiko.ui.screens

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.radiko.i18n.appStrings
import com.radiko.station.ALL_AREAS_ID
import com.radiko.station.PrefectureData
import com.radiko.station.Station
import com.radiko.station.StationCatalog
import com.radiko.ui.map.ServiceAreaMap
import com.radiko.ui.theme.NipponColors
import com.radiko.ui.theme.radikoPalette

/**
 * 「可收听地区」整块：标题、地图（左上角叠着数量和图例）、按地方分组的按钮、说明。
 * 当前地区优先用正在浏览的地区，不在这个台的范围里时用实际认证的地区。
 *
 * @param sideBySide 宽屏方案 C 里放在日志下面：上面一条细线，左边地图（340 宽），
 * 右边标题、数量和图例、按钮、说明，整块横着排。
 */
@Composable
internal fun ServiceAreaSection(
    station: Station,
    browsingAreaId: String,
    playbackAreaId: String?,
    onSelectArea: (String) -> Unit,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
    sideBySide: Boolean = false,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val nationwide = StationCatalog.isNationwide(station)
    val areaIds = StationCatalog.sortedAreaIds(station)
    val currentAreaId = browsingAreaId.takeIf { it in station.areaIds } ?: playbackAreaId?.takeIf { it in station.areaIds }

    val map: @Composable () -> Unit = {
        ServiceAreaMap(
            availableAreaIds = station.areaIds.toSet(),
            currentAreaId = currentAreaId,
            okinawaLabel = strings.okinawaInsetLabel,
            contentDescription = strings.serviceAreaMapDescription(
                if (nationwide) listOf(strings.allAreas) else areaIds.map(strings::areaLabel),
            ),
        )
    }
    val count = if (nationwide) PrefectureData.allPrefectures.size else areaIds.size
    val countText = if (nationwide) strings.areasNationwide else strings.areasListenable

    if (sideBySide) {
        Column(modifier = modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 1.dp, color = palette.line)
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(modifier = Modifier.width(340.dp)) { map() }
                Column(modifier = Modifier.weight(1f)) {
                    Text(strings.serviceAreaTitle, style = playerTextStyle(17, FontWeight.SemiBold), color = palette.ink)
                    MapOverlay(count = count, countText = countText, wide = wide, modifier = Modifier.padding(top = 12.dp))
                    RegionAreaButtons(
                        station = station,
                        currentAreaId = currentAreaId ?: browsingAreaId,
                        onSelectArea = onSelectArea,
                        wide = wide,
                    )
                    Text(
                        text = strings.mapFootnote,
                        style = playerTextStyle(12),
                        color = palette.ink2,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        }
        return
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(strings.serviceAreaTitle, style = playerTextStyle(17, FontWeight.SemiBold), color = palette.ink)
        Box(modifier = Modifier.fillMaxWidth().padding(top = if (wide) 12.dp else 14.dp)) {
            map()
            MapOverlay(count = count, countText = countText, wide = wide, modifier = Modifier.fillMaxWidth(0.62f))
        }
        RegionAreaButtons(
            station = station,
            currentAreaId = currentAreaId ?: browsingAreaId,
            onSelectArea = onSelectArea,
            wide = wide,
        )
        Text(
            text = strings.mapFootnote,
            style = playerTextStyle(12),
            color = palette.ink2,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

/** 「7 个地区可收听」和三种颜色的图例：平时叠在地图左上角，方案 C 里放在地图右边。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MapOverlay(count: Int, countText: String, wide: Boolean, modifier: Modifier = Modifier) {
    val strings = appStrings()
    val palette = radikoPalette()
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(count.toString(), style = playerTextStyle(if (wide) 26 else 30, FontWeight.SemiBold, lineHeight = 1f), color = palette.ink)
            Text(countText, style = playerTextStyle(if (wide) 12 else 13), color = palette.ink2)
        }
        FlowRow(
            modifier = Modifier.padding(top = if (wide) 8.dp else 10.dp),
            horizontalArrangement = Arrangement.spacedBy(if (wide) 10.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            LegendItem(palette.accent, strings.mapLegendCurrent, wide)
            LegendItem(NipponColors.Wasurenagusa, strings.mapLegendAvailable, wide)
            LegendItem(palette.mapEdge, strings.mapLegendUnavailable, wide, outlined = true)
        }
    }
}

@Composable
private fun LegendItem(color: Color, label: String, wide: Boolean, outlined: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (wide) 4.dp else 5.dp)) {
        Box(
            Modifier
                .size(if (wide) 9.dp else 10.dp)
                .then(
                    if (outlined) {
                        Modifier.border(1.dp, color, RoundedCornerShape(2.dp))
                    } else {
                        Modifier.background(color, RoundedCornerShape(2.dp))
                    },
                ),
        )
        Text(label, style = playerTextStyle(if (wide) 11 else 12), color = radikoPalette().ink2)
    }
}

/**
 * 地图下方按地方分组的按钮，点了切换到那个地区浏览电台。
 * 全国台只有一个「全国」按钮，点了打开全国电台总表。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RegionAreaButtons(
    station: Station,
    currentAreaId: String,
    onSelectArea: (String) -> Unit,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val groups: List<Pair<String?, List<String>>> = if (StationCatalog.isNationwide(station)) {
        listOf(strings.nationwideAreaHint to listOf(ALL_AREAS_ID))
    } else {
        val areaIds = StationCatalog.sortedAreaIds(station)
        PrefectureData.regions.mapNotNull { region ->
            val inRegion = PrefectureData.prefecturesForRegion(region.id).map { it.id }.toSet()
            areaIds.filter { it in inRegion }
                .takeIf { it.isNotEmpty() }
                ?.let { strings.regionName(region.id, region.name) to it }
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        groups.forEach { (name, ids) ->
            Column(modifier = Modifier.padding(top = if (wide) 14.dp else 16.dp)) {
                name?.let {
                    Text(it, style = playerTextStyle(12), color = palette.ink2, modifier = Modifier.padding(bottom = 8.dp))
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(if (wide) 6.dp else 8.dp),
                    verticalArrangement = Arrangement.spacedBy(if (wide) 6.dp else 8.dp),
                ) {
                    ids.forEach { areaId ->
                        AreaButton(
                            label = strings.areaLabel(areaId),
                            selected = areaId == currentAreaId,
                            onClick = { onSelectArea(areaId) },
                            wide = wide,
                        )
                    }
                }
            }
        }
    }
}

/** 地区按钮：细框；悬停细框渐变成瑠璃并放大到 104%；当前地区是韓紅花双线框（不再是红色实心）。 */
@Composable
private fun AreaButton(label: String, selected: Boolean, onClick: () -> Unit, wide: Boolean) {
    val palette = radikoPalette()
    val shape = RoundedCornerShape(8.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val frame = animatedFrame(
        interactionSource = interactionSource,
        restColor = palette.lineStrong,
        selectedColor = if (selected) palette.accent else null,
        hoverScale = 1.04f,
        pressScale = 0.94f,
    )
    Box(
        modifier = Modifier
            .height(if (wide) 34.dp else 36.dp)
            .scaled(frame.scale)
            .border(if (selected) 2.dp else 1.dp, frame.border, shape)
            .hoverIfSupported(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = if (wide) 11.dp else 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = playerTextStyle(if (wide) 13 else 14, if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = palette.ink,
        )
    }
}
