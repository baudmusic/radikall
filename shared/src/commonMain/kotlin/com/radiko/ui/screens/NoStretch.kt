package com.radiko.ui.screens

import androidx.compose.runtime.Composable

/**
 * 里面的列表滚到头时不做安卓的拉伸效果。往下拉能收起的页面都要包上：
 * 拉伸没退干净时（甩到顶上以后约半秒），手指的位移不管往哪边都先被它吃掉，传不到「往下拉收起」那里，
 * 接连快滑几下全都没反应（12-24 用户手机录屏：5 秒里滑了二十下才收起来）。
 */
@Composable
internal expect fun NoStretch(content: @Composable () -> Unit)
