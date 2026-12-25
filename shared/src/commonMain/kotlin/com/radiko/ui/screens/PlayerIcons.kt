package com.radiko.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

/*
 * 播放页和节目表用的小图标（24×24 视口，和 canvas 稿里的 SVG 一致）以及几处共用的文字样式。
 * 项目没有引入 material-icons，图标直接用 SVG path 拼 ImageVector。
 */

private fun strokeIcon(name: String, vararg paths: String, strokeWidth: Float = 2f): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        paths.forEach { path ->
            addPath(
                pathData = addPathNodes(path),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = strokeWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()

private fun fillIcon(name: String, vararg paths: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        paths.forEach { path -> addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black)) }
    }.build()

private const val HEART = "M12 20C7.4 16.5 4 13.3 4 9.5A4.3 4.3 0 0 1 8.3 5.1c1.5 0 2.9.8 3.7 2.1.8-1.3 2.2-2.1 3.7-2.1A4.3 4.3 0 0 1 20 9.5c0 3.8-3.4 7-8 10.5z"

@Immutable
internal object PlayerIcons {
    val ChevronDown = strokeIcon("ChevronDown", "M6 9l6 6 6-6")
    val ChevronUp = strokeIcon("ChevronUp", "M6 15l6-6 6 6")
    val ChevronLeft = strokeIcon("ChevronLeft", "M15 6l-6 6 6 6")
    val ChevronRight = strokeIcon("ChevronRight", "M9 6l6 6-6 6")
    val Close = strokeIcon("Close", "M6 6l12 12M18 6L6 18")
    // 第五轮：分区导航、提醒、收藏（和 canvas 稿里的 SVG 一致）
    /** 节目表：几行长短不一的线段。 */
    val Table = strokeIcon("Table", "M3.8 6.5h7.4M14.6 6.5h5.6M3.8 12h3.6M10.8 12h9.4M3.8 17.5h9.8M17 17.5h3.2", strokeWidth = 2f)
    val Radio = strokeIcon("Radio", "M12 10.2a1.8 1.8 0 1 1 0 3.6a1.8 1.8 0 0 1 0-3.6z", "M8.6 15.4a4.8 4.8 0 0 1 0-6.8M15.4 8.6a4.8 4.8 0 0 1 0 6.8", "M5.8 18.2a8.8 8.8 0 0 1 0-12.4M18.2 5.8a8.8 8.8 0 0 1 0 12.4", strokeWidth = 1.7f)
    val Person = strokeIcon("Person", "M12 4.6a3.6 3.6 0 1 1 0 7.2a3.6 3.6 0 0 1 0-7.2z", "M5 20.2c1.3-3.7 4-5.6 7-5.6s5.7 1.9 7 5.6", strokeWidth = 1.7f)
    val Bell = strokeIcon("Bell", "M6.5 16.5V11a5.5 5.5 0 0 1 11 0v5.5l1.5 2h-14z", "M10 20.5a2.2 2.2 0 0 0 4 0", strokeWidth = 1.7f)
    val BellFilled = fillIcon("BellFilled", "M6.5 16.5V11a5.5 5.5 0 0 1 11 0v5.5l1.5 2h-14z", "M9.6 20h4.8a2.4 2.4 0 0 1-4.8 0z")
    val Star = strokeIcon("Star", "M12 3.8l2.5 5.2 5.6.7-4.1 3.9 1 5.6-5-2.7-5 2.7 1-5.6-4.1-3.9 5.6-.7z", strokeWidth = 1.6f)
    val StarFilled = fillIcon("StarFilled", "M12 3.8l2.5 5.2 5.6.7-4.1 3.9 1 5.6-5-2.7-5 2.7 1-5.6-4.1-3.9 5.6-.7z")
    val Heart = strokeIcon("Heart", HEART, strokeWidth = 1.6f)
    val HeartFilled = fillIcon("HeartFilled", HEART)
    val Share = strokeIcon("Share", "M12 14.5V4M8.2 7.6L12 3.8l3.8 3.8M7 11H5.6a1 1 0 0 0-1 1v7.4a1 1 0 0 0 1 1h12.8a1 1 0 0 0 1-1V12a1 1 0 0 0-1-1H17", strokeWidth = 1.8f)
    val Later = strokeIcon("Later", "M4 6.5h16M4 12h9M4 17.5h7M17.5 13v7M14 16.5h7", strokeWidth = 1.9f)
    val LaterAdded = strokeIcon("LaterAdded", "M4 6.5h16M4 12h9M4 17.5h7M14 17l2.6 2.6L21 14.6", strokeWidth = 1.9f)
    val Copy = strokeIcon("Copy", "M10 8.5h8a1.5 1.5 0 0 1 1.5 1.5v8a1.5 1.5 0 0 1-1.5 1.5h-8a1.5 1.5 0 0 1-1.5-1.500v-8a1.5 1.5 0 0 1 1.5-1.5z", "M15.5 8.5V5.5a1 1 0 0 0-1-1h-9a1 1 0 0 0-1 1v9a1 1 0 0 0 1 1h3", strokeWidth = 1.8f)
    val Link = strokeIcon("Link", "M10 14a4 4 0 0 0 5.7 0l3-3A4 4 0 0 0 13 5.3l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3A4 4 0 0 0 11 18.7l1-1", strokeWidth = 1.9f)
    val Picture = strokeIcon("Picture", "M5.5 4.5h13a1.5 1.5 0 0 1 1.5 1.5v12a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18V6a1.5 1.5 0 0 1 1.5-1.5z", "M4.5 16.5L9 12l3.5 3.5L15 13l4.5 4.5", strokeWidth = 1.8f)
    val Check = strokeIcon("Check", "M5 12.5l4.5 4.5L19 7.5")
    /** 齿轮：墨色细线（Web 端 App.tsx 的 SettingsIcon 是同一个形状）。 */
    val Settings = strokeIcon("Settings", "M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2z", "M12 9a3 3 0 1 1 0 6a3 3 0 0 1 0-6z", strokeWidth = 1.6f)
    val Info = strokeIcon("Info", "M12 3a9 9 0 1 1 0 18a9 9 0 0 1 0-18z", "M12 11v6", "M12 7.5v.01")
    val Search = strokeIcon("Search", "M11 4.5a6.5 6.5 0 1 1 0 13a6.5 6.5 0 0 1 0-13z", "M16 16l4.5 4.5")
    val Clock = strokeIcon("Clock", "M12 4a8 8 0 1 1 0 16a8 8 0 0 1 0-16z", "M12 7.5V12l3 2", strokeWidth = 1.7f)
    val ExternalLink = strokeIcon(
        "ExternalLink",
        "M14 5h5v5M19 5l-8 8M18 14v4a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h4",
    )
    /** 放大字幕。 */
    val Expand = strokeIcon("Expand", "M14 5h5v5M19 5l-6 6M10 19H5v-5M5 19l6-6", strokeWidth = 1.8f)
    val More = fillIcon(
        "More",
        "M5.5 10.3a1.7 1.7 0 1 1 0 3.4a1.7 1.7 0 0 1 0-3.4z",
        "M12 10.3a1.7 1.7 0 1 1 0 3.4a1.7 1.7 0 0 1 0-3.4z",
        "M18.5 10.3a1.7 1.7 0 1 1 0 3.4a1.7 1.7 0 0 1 0-3.4z",
    )
    val MusicNote = strokeIcon(
        "MusicNote",
        "M9 18V5l12-2v13",
        "M9 18a3 3 0 1 1-6 0a3 3 0 1 1 6 0z",
        "M21 16a3 3 0 1 1-6 0a3 3 0 1 1 6 0z",
        strokeWidth = 1.8f,
    )
    val Rewind = strokeIcon("Rewind", "M4.5 12a7.5 7.5 0 1 0 2.2-5.3", "M4.5 3.5v3.7h3.7", strokeWidth = 1.6f)
    val Forward = strokeIcon("Forward", "M19.5 12a7.5 7.5 0 1 1-2.2-5.3", "M19.5 3.5v3.7h-3.7", strokeWidth = 1.6f)
    /** 从新到旧、从旧到新。 */
    val Sort = strokeIcon("Sort", "M8 5v14M4.5 15.5L8 19l3.5-3.5M16 19V5M12.5 8.5L16 5l3.5 3.5", strokeWidth = 1.9f)
    val StepNext = fillIcon("StepNext", "M5.5 5.5v13L15 12z", "M17.1 5.5h.4a1 1 0 0 1 1 1v11a1 1 0 0 1-1 1h-.4a1 1 0 0 1-1-1v-11a1 1 0 0 1 1-1z")
    val StepPrevious = fillIcon("StepPrevious", "M18.5 5.5v13L9 12z", "M6.9 5.5h-.4a1 1 0 0 0-1 1v11a1 1 0 0 0 1 1h.4a1 1 0 0 0 1-1v-11a1 1 0 0 0-1-1z")
    val Play = fillIcon("Play", "M8 5.2v13.6l11.2-6.8z")
    val Pause = fillIcon("Pause", "M7.2 5h2.6a1.2 1.2 0 0 1 1.2 1.2v11.6a1.2 1.2 0 0 1-1.2 1.2H7.2A1.2 1.2 0 0 1 6 17.8V6.2A1.2 1.2 0 0 1 7.2 5zM14.2 5h2.6a1.2 1.2 0 0 1 1.2 1.2v11.6a1.2 1.2 0 0 1-1.2 1.2h-2.6a1.2 1.2 0 0 1-1.2-1.2V6.2A1.2 1.2 0 0 1 14.2 5z")
    val Stop = fillIcon("Stop", "M7.5 5h9a2.5 2.5 0 0 1 2.5 2.5v9a2.5 2.5 0 0 1-2.5 2.5h-9A2.5 2.5 0 0 1 5 16.5v-9A2.5 2.5 0 0 1 7.5 5z")
}

/** 后退 15 秒 / 前进 30 秒：环形箭头里写秒数（SVG 里是 <text>，这里叠一层 Text）。 */
@Composable
internal fun SkipIcon(forward: Boolean, seconds: Int, tint: Color, size: Dp = 28.dp) {
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Icon(
            imageVector = if (forward) PlayerIcons.Forward else PlayerIcons.Rewind,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(size),
        )
        Text(
            text = seconds.toString(),
            color = tint,
            style = playerTextStyle(size = (size.value * 6.5f / 24f).sp, weight = FontWeight.SemiBold, lineHeight = 1f),
            modifier = Modifier.align(Alignment.Center),
        )
    }
}

/**
 * 稿子里的字号都是 px（=dp），行高按倍数给。字体沿用主题里的 Noto Sans JP，数字一律等宽（tnum）。
 */
@Composable
internal fun playerTextStyle(
    size: TextUnit,
    weight: FontWeight = FontWeight.Normal,
    lineHeight: Float = 1.45f,
    tabularNumbers: Boolean = true,
): TextStyle = MaterialTheme.typography.bodyMedium.merge(
    TextStyle(
        fontSize = size,
        fontWeight = weight,
        lineHeight = lineHeight.em,
        letterSpacing = 0.sp,
        fontFeatureSettings = if (tabularNumbers) "tnum" else null,
    ),
)

@Composable
internal fun playerTextStyle(size: Int, weight: FontWeight = FontWeight.Normal, lineHeight: Float = 1.45f): TextStyle =
    playerTextStyle(size.sp, weight, lineHeight)

/** 每隔 [intervalMillis] 走一格的「现在」，播放页的剩余时间、进度和节目表的状态都按它算。 */
@Composable
internal fun rememberNow(intervalMillis: Long = 10_000L): Instant =
    produceState(initialValue = Clock.System.now(), intervalMillis) {
        while (true) {
            delay(intervalMillis)
            value = Clock.System.now()
        }
    }.value
