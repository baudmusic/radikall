package com.radiko.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.radiko.i18n.appStrings
import com.radiko.ui.theme.radikoPalette

/**
 * Android 返回键在主页上的处理：开播提醒卡片开着时先关卡片；在「搜索」「我的」时先回到「电台」，再按才退出。
 * HomeScreen 每次重组都把当前能不能处理、怎么处理登记在这里；MainActivity 的 BackHandler 来调。
 */
object HomeBackNavigation {
    private val _canGoBack = kotlinx.coroutines.flow.MutableStateFlow(false)
    val canGoBack: kotlinx.coroutines.flow.StateFlow<Boolean> = _canGoBack
    private var onBack: () -> Unit = {}

    internal fun register(enabled: Boolean, action: () -> Unit) {
        _canGoBack.value = enabled
        onBack = action
    }

    fun goBack() = onBack()
}

/** 分区（canvas「第五轮 · 分区导航」「Radikall 节目表」）。 */
enum class MainTab { Radio, Table, Search, Mine }

/**
 * 手机底部的分区导航：页面底色，顶上一根墨 8% 细线；当前一格墨色加粗，下面一个韓紅花小点 0.32 秒滑过去。
 * 图标按下缩到 88% 回弹（触摸动效）。
 */
@Composable
internal fun RadikoTabBar(current: MainTab, onSelect: (MainTab) -> Unit, modifier: Modifier = Modifier) {
    val strings = appStrings()
    val palette = radikoPalette()
    val items = listOf(
        Triple(MainTab.Radio, PlayerIcons.Radio, strings.tabRadio),
        Triple(MainTab.Table, PlayerIcons.Table, strings.tabTable),
        Triple(MainTab.Search, PlayerIcons.Search, strings.tabSearch),
        Triple(MainTab.Mine, PlayerIcons.Person, strings.tabMine),
    )
    val dot by animateFloatAsState(
        targetValue = items.indexOfFirst { it.first == current }.toFloat(),
        animationSpec = tween(durationMillis = 320, easing = RadikoMotion.EaseSlide),
        label = "tab_dot",
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.page)
            .drawBehind { drawLine(palette.line, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx()) }
            .navigationBarsPadding(),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(56.dp)) {
            val cell = maxWidth / items.size
            Row(modifier = Modifier.fillMaxSize()) {
                items.forEach { (tab, icon, label) ->
                    TabItem(icon = icon, label = label, selected = tab == current, onClick = { onSelect(tab) }, modifier = Modifier.weight(1f))
                }
            }
            Box(
                modifier = Modifier
                    .offset { IntOffset((cell * (dot + 0.5f) - 2.dp).roundToPx(), 49.dp.roundToPx()) }
                    .size(4.dp)
                    .background(palette.accent, CircleShape),
            )
        }
    }
}

@Composable
private fun TabItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val scale = animatedPressScale(interaction, hoverScale = 1f, pressScale = 0.88f)
    val tint by animateColorAsState(if (selected) palette.ink else palette.ink.copy(alpha = 0.45f), RadikoMotion.color(), label = "tab_tint")
    Column(
        modifier = modifier
            .fillMaxSize()
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(top = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp).scaled(scale))
        Text(label, style = playerTextStyle(11, if (selected) FontWeight.SemiBold else FontWeight.Normal), color = tint, modifier = Modifier.padding(top = 2.dp))
    }
}

/** 桌面顶栏地区后面的文字导航：当前项前面一个韓紅花红点（和设置页目录一样），悬停变韓紅花。 */
@Composable
internal fun HeaderNav(current: MainTab?, onSelect: (MainTab) -> Unit, modifier: Modifier = Modifier) {
    val strings = appStrings()
    Row(modifier = modifier.padding(start = 26.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(MainTab.Radio to strings.tabRadio, MainTab.Table to strings.tabTable, MainTab.Search to strings.tabSearch, MainTab.Mine to strings.tabMine).forEach { (tab, label) ->
            NavItem(label = label, selected = tab == current, onClick = { onSelect(tab) })
        }
    }
}

@Composable
private fun NavItem(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val text = animatedHoverTint(interaction, rest = if (selected) palette.ink else palette.ink2)
    val dot by animateColorAsState(if (selected) palette.accent else Color.Transparent, RadikoMotion.color(), label = "nav_dot")
    Row(
        modifier = Modifier
            .height(38.dp)
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(modifier = Modifier.size(6.dp).background(dot, CircleShape))
        Text(label, style = playerTextStyle(15, if (selected) FontWeight.SemiBold else FontWeight.Normal), color = text)
    }
}

/** 小节标题：标题下一根墨色实线，左端一小段韓紅花（和设置页一样）；右边可以放说明或「全部 ›」。 */
@Composable
internal fun SectionHead(title: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    val palette = radikoPalette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                val y = size.height - 1.dp.toPx() / 2
                drawLine(palette.ink, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                drawLine(palette.accent, Offset(0f, size.height - 1.dp.toPx()), Offset(28.dp.toPx(), size.height - 1.dp.toPx()), strokeWidth = 3.dp.toPx())
            }
            .padding(bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = playerTextStyle(17, FontWeight.SemiBold), color = palette.ink, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** 右边的圆形细框按钮（▶、铃铛、✕）：按下缩到 88% 回弹；[filled] 时是瑠璃实心（提醒开着）。 */
@Composable
internal fun CircleActionButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    tint: Color = radikoPalette().ink,
    borderColor: Color = radikoPalette().lineStrong,
    filled: Boolean = false,
    size: Dp = 36.dp,
    iconSize: Dp = 16.dp,
) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val scale = animatedPressScale(interaction, hoverScale = 1.06f, pressScale = 0.9f)
    val background by animateColorAsState(if (filled) palette.info else Color.Transparent, RadikoMotion.color(), label = "circle_bg")
    val edge by animateColorAsState(if (filled) palette.info else borderColor, RadikoMotion.color(), label = "circle_edge")
    val iconTint by animateColorAsState(if (filled) palette.page else tint, RadikoMotion.color(), label = "circle_tint")
    Box(
        modifier = Modifier
            .size(size)
            .scaled(scale)
            .background(background, CircleShape)
            .border(1.dp, edge, CircleShape)
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = iconTint, modifier = Modifier.size(iconSize))
    }
}
