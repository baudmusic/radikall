package com.radiko.ui.screens

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.radiko.ui.theme.radikoPalette

/**
 * 首页的搜索框：细边框胶囊，没有底色（canvas「顶栏 · 每个页面只有一行」）。
 * 悬停、输入时细框 0.24 秒渐变成瑠璃。桌面放在顶栏右边；手机点放大镜后在顶栏下面展开一整行。
 */
@Composable
internal fun StationSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    height: Dp = 38.dp,
    autoFocus: Boolean = false,
    /** 回车（键盘上的「搜索」）：节目搜索用它记进最近搜索。 */
    onSubmit: (() -> Unit)? = null,
    /** 清空按钮的无障碍说明。 */
    clearLabel: String? = null,
    /** 点进来、离开时调用：最近搜索只在点进来时出现。 */
    onFocusChange: ((Boolean) -> Unit)? = null,
) {
    val palette = radikoPalette()
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val hovered by interactionSource.collectIsHoveredAsState()
    val borderColor by animateColorAsState(
        targetValue = if (focused || hovered) palette.lineHover else palette.lineStrong,
        animationSpec = RadikoMotion.color(),
        label = "search_border",
    )
    val focusRequester = remember { FocusRequester() }
    if (autoFocus) {
        LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
    }
    val latestFocusChange by rememberUpdatedState(onFocusChange)
    LaunchedEffect(focused) { latestFocusChange?.invoke(focused) }
    val shape = RoundedCornerShape(50)
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = if (onSubmit != null) ImeAction.Search else ImeAction.Default),
        keyboardActions = KeyboardActions(onSearch = { onSubmit?.invoke() }),
        textStyle = playerTextStyle(14).copy(color = palette.ink),
        cursorBrush = SolidColor(palette.info),
        interactionSource = interactionSource,
        modifier = modifier
            .hoverIfSupported(interactionSource)
            .focusRequester(focusRequester),
        decorationBox = { field ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height)
                    .border(1.dp, borderColor, shape)
                    .padding(start = 14.dp, end = if (query.isEmpty()) 16.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(PlayerIcons.Search, contentDescription = null, tint = palette.ink3, modifier = Modifier.size(16.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(placeholder, style = playerTextStyle(14), color = palette.ink3, maxLines = 1)
                    }
                    field()
                }
                // 有字时右边一个 ✕：一下清空，焦点留在框里接着输入。
                if (query.isNotEmpty()) {
                    val clearInteraction = remember { MutableInteractionSource() }
                    val tint = animatedHoverTint(clearInteraction, rest = palette.ink2)
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .hoverIfSupported(clearInteraction)
                            .clickable(interactionSource = clearInteraction, indication = null) {
                                onQueryChange("")
                                runCatching { focusRequester.requestFocus() }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(PlayerIcons.Close, contentDescription = clearLabel, tint = tint, modifier = Modifier.size(14.dp))
                    }
                }
            }
        },
    )
}
