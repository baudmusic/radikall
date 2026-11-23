package com.radiko.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.radiko.ui.theme.NipponColors
import com.radiko.ui.theme.radikoPalette

/** 解析一次就够了：几十条路径，坐标系是 [JapanMapData.WIDTH] × [JapanMapData.HEIGHT]。 */
private val prefecturePaths: List<Pair<String, Path>> by lazy {
    JapanMapData.prefectures.map { (areaId, d) -> areaId to PathParser().parsePathString(d).toPath() }
}

private val northernTerritoriesPath: Path by lazy {
    PathParser().parsePathString(JapanMapData.NORTHERN_TERRITORIES).toPath()
}

/**
 * 可收听地区地图：47 个都道府县的真实轮廓（Natural Earth，简化过）。
 * - [currentAreaId] 填韓紅花，[availableAreaIds] 里的填勿忘草，其他填很浅的底色；都道府县之间用页面底色描边隔开。
 * - 冲绳放在右下角的虚线小框里（坐标已经在数据里挪好、放大过）。
 * - 北方四岛只画虚线轮廓，不填色，也不算进任何地区。
 *
 * 地图只用来看覆盖范围，不能点；切换地区交给下面的 RegionAreaButtons。
 */
@Composable
fun ServiceAreaMap(
    availableAreaIds: Set<String>,
    currentAreaId: String?,
    modifier: Modifier = Modifier,
    okinawaLabel: String = "",
    contentDescription: String? = null,
) {
    val palette = radikoPalette()
    val currentFill = palette.accent
    val availableFill = NipponColors.Wasurenagusa
    // 收不到的县只画墨色轮廓，不再铺浅蓝底（canvas「播放页 · 第四轮规则」）。
    val unavailableEdge = palette.mapEdge
    val border = palette.page
    val outline = palette.ink2
    val insetLine = palette.lineStrong
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontSize = 11.sp, color = palette.ink2)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(JapanMapData.WIDTH / JapanMapData.HEIGHT)
            .semantics { if (contentDescription != null) this.contentDescription = contentDescription },
    ) {
        val scale = size.width / JapanMapData.WIDTH
        withTransform({ scale(scale, scale, pivot = Offset.Zero) }) {
            prefecturePaths.forEach { (areaId, path) ->
                val fill: Color? = when {
                    areaId == currentAreaId && areaId in availableAreaIds -> currentFill
                    areaId in availableAreaIds -> availableFill
                    else -> null
                }
                if (fill == null) {
                    drawPath(path, unavailableEdge, style = Stroke(width = 1.1f, join = StrokeJoin.Round))
                } else {
                    drawPath(path, fill)
                    drawPath(path, border, style = Stroke(width = 1.6f, join = StrokeJoin.Round))
                }
            }
            drawPath(
                path = northernTerritoriesPath,
                color = outline,
                style = Stroke(
                    width = 1.4f,
                    join = StrokeJoin.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 3f)),
                ),
            )
            drawRoundRect(
                color = insetLine,
                topLeft = Offset(JapanMapData.OKINAWA_INSET_X, JapanMapData.OKINAWA_INSET_Y),
                size = Size(JapanMapData.OKINAWA_INSET_WIDTH, JapanMapData.OKINAWA_INSET_HEIGHT),
                cornerRadius = CornerRadius(8f),
                style = Stroke(width = 1f / scale.coerceAtLeast(0.01f), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f))),
            )
        }
        if (okinawaLabel.isNotBlank()) {
            val layout = textMeasurer.measure(okinawaLabel, labelStyle)
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(
                    JapanMapData.OKINAWA_INSET_X * scale,
                    JapanMapData.OKINAWA_INSET_Y * scale - layout.size.height - 2.dp.toPx(),
                ),
            )
        }
    }
}
