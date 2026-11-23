package com.radiko.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.radiko.i18n.appStrings
import com.radiko.station.ALL_AREAS_ID
import com.radiko.station.PrefectureData
import com.radiko.ui.theme.radikoPalette

private val AreaSelectorMenuMaxHeight = 460.dp

/**
 * 鍦板尯閫夋嫨鍣ㄣ€傞椤甸《鏍忛噷鏄枃瀛楁寜閽€屼笢浜?鈻俱€嶏紙鎮仠 0.24 绉掓笎鍙樻垚闊撶磪鑺憋紝涓嶅啀鏄孩鑹茶兌鍥婏級锛? * [outlined] 鏄缃〉閲岀殑鏍峰瓙锛氬拰鍏朵粬涓嬫媺妗嗕竴鏍风殑缁嗚竟妗嗘柟鍧楋紝鎮仠缁嗘鍙樼憼鐠冦€? * 鑿滃崟閲屾瘡涓湴鍖烘槸涓€涓粏妗嗗皬鎸夐挳锛堝拰鎾斁椤电殑鍦板尯鎸夐挳涓€鏍凤級锛氭偓鍋滅粏妗嗗彉鐟犵拑骞剁暐鏀惧ぇ锛屽綋鍓嶅湴鍖烘槸闊撶磪鑺辩粏妗嗐€? */
@Composable
fun AreaSelector(
    currentAreaId: String,
    onAreaSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** 鍦ㄨ彍鍗曢《閮ㄦ彁渚涖€屽叏鍥姐€嶏紙[ALL_AREAS_ID]锛夈€傚彧鐢ㄤ簬娴忚锛岃缃噷閫夊浐瀹氬湴鍖烘椂涓嶆彁渚涖€?*/
    includeAllAreas: Boolean = false,
    outlined: Boolean = false,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    var expanded by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val active = hovered || expanded
    val textColor by animateColorAsState(
        targetValue = if (!outlined && active) palette.accent else palette.ink,
        animationSpec = RadikoMotion.color(),
        label = "area_selector_text",
    )
    val chevronColor by animateColorAsState(
        targetValue = if (!outlined && active) palette.accent else palette.ink2,
        animationSpec = RadikoMotion.color(),
        label = "area_selector_chevron",
    )
    val borderColor by animateColorAsState(
        targetValue = if (active) palette.lineHover else palette.lineStrong,
        animationSpec = RadikoMotion.color(),
        label = "area_selector_border",
    )
    val chevronTurn by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = RadikoMotion.scale(),
        label = "area_selector_chevron_turn",
    )
    val shape = RoundedCornerShape(8.dp)

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .hoverIfSupported(interactionSource)
                .then(if (outlined) Modifier.border(1.dp, borderColor, shape) else Modifier)
                .clickable(interactionSource = interactionSource, indication = null, onClick = { expanded = true })
                .heightIn(min = if (outlined) 36.dp else 40.dp)
                .then(if (outlined) Modifier.widthIn(min = 160.dp).padding(start = 14.dp, end = 10.dp) else Modifier),
            horizontalArrangement = if (outlined) Arrangement.SpaceBetween else Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = strings.areaLabel(currentAreaId),
                style = playerTextStyle(if (outlined) 14 else 15, FontWeight.Medium),
                color = textColor,
            )
            Icon(
                imageVector = PlayerIcons.ChevronDown,
                contentDescription = null,
                tint = chevronColor,
                modifier = Modifier
                    .padding(start = if (outlined) 10.dp else 0.dp)
                    .size(14.dp)
                    .rotate(chevronTurn),
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = AreaSelectorMenuMaxHeight),
            shape = RoundedCornerShape(16.dp),
            containerColor = palette.page,
            shadowElevation = 8.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, palette.lineStrong),
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 380.dp)
                    .heightIn(max = AreaSelectorMenuMaxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (includeAllAreas) {
                    AreaMenuGroup(title = null) {
                        AreaMenuButton(
                            text = strings.allAreas,
                            selected = currentAreaId == ALL_AREAS_ID,
                            onClick = {
                                expanded = false
                                onAreaSelected(ALL_AREAS_ID)
                            },
                        )
                    }
                    HorizontalDivider(color = palette.line)
                }
                PrefectureData.regions.forEachIndexed { index, region ->
                    if (index > 0) {
                        HorizontalDivider(color = palette.line)
                    }
                    AreaMenuGroup(title = strings.regionName(region.id, region.name)) {
                        PrefectureData.prefecturesForRegion(region.id).forEach { prefecture ->
                            AreaMenuButton(
                                text = strings.prefectureName(prefecture.id, prefecture.name),
                                selected = prefecture.id == currentAreaId,
                                onClick = {
                                    expanded = false
                                    onAreaSelected(prefecture.id)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AreaMenuGroup(title: String?, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (title != null) {
            Text(text = title, style = playerTextStyle(12, FontWeight.Medium), color = radikoPalette().ink2)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
        }
    }
}

/** 鑿滃崟閲岀殑鍦板尯锛氱粏妗嗗皬鎸夐挳锛涙偓鍋滅粏妗嗗彉鐟犵拑骞舵斁澶у埌 104%锛屽綋鍓嶅湴鍖烘槸闊撶磪鑺卞弻绾挎銆佸瓧鍔犵矖銆?*/
@Composable
private fun AreaMenuButton(text: String, selected: Boolean, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interactionSource = remember { MutableInteractionSource() }
    val frame = animatedFrame(
        interactionSource = interactionSource,
        restColor = palette.lineStrong,
        selectedColor = if (selected) palette.accent else null,
        hoverScale = 1.04f,
        pressScale = 0.94f,
    )
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .scaled(frame.scale)
            .border(if (selected) 2.dp else 1.dp, frame.border, shape)
            .hoverIfSupported(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .heightIn(min = 36.dp)
            .widthIn(min = 80.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = playerTextStyle(14, if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = palette.ink,
            maxLines = 1,
        )
    }
}
