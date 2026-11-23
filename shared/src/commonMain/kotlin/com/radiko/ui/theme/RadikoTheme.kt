package com.radiko.ui.theme

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.radiko.settings.AppThemeMode
import org.jetbrains.compose.resources.Font
import radiko_app.shared.generated.resources.Res
import radiko_app.shared.generated.resources.noto_sans_jp_bold
import radiko_app.shared.generated.resources.noto_sans_jp_medium
import radiko_app.shared.generated.resources.noto_sans_jp_regular

/**
 * 日本の伝統色（https://nipponcolors.com/）。界面上的颜色都取自这里，或由它们按比例混合、加透明度得到，不另造色值。
 * Web 端 webApp/src/styles.css 开头的变量是同一套颜色和角色。
 */
object NipponColors {
    /** 韓紅花：主题色，只表示「当前 / 选中 / 正在播」。 */
    val Karakurenai = Color(0xFFD0104C)
    val Gofun = Color(0xFFFFFFFB) // 胡粉
    val Shironeri = Color(0xFFFCFAF2) // 白練
    val Shironezumi = Color(0xFFBDC0BA) // 白鼠
    val Ginnezumi = Color(0xFF91989F) // 銀鼠
    val Nibi = Color(0xFF656765) // 鈍
    val Sumi = Color(0xFF1C1C1C) // 墨
    val Ro = Color(0xFF0C0C0C) // 呂
    val Ruri = Color(0xFF005CAF) // 瑠璃
    val Konjyo = Color(0xFF113285) // 紺青
    val Rurikon = Color(0xFF0B346E) // 瑠璃紺
    val Wasurenagusa = Color(0xFF7DB9DE) // 勿忘草
    val Suou = Color(0xFF8E354A) // 蘇芳
}

/** 两种模式通用的品牌色，主要给桌面端托盘这类不跟随主题的界面用。界面里请用 [radikoPalette]。 */
object RadikoColors {
    val PrimaryBlue = NipponColors.Ruri
    val AccentRed = NipponColors.Karakurenai
    val White = NipponColors.Gofun
    val DarkText = NipponColors.Sumi
    val TextSecondary = NipponColors.Nibi
}

/**
 * 界面配色角色。名字和 Web 端的 CSS 变量一一对应：
 * page=--page、surface=--surface、surfaceSunken=--surface-sunken、line=--line、ink=--ink……
 */
@Immutable
data class RadikoPalette(
    val isDark: Boolean,
    /** 页面底色。 */
    val page: Color,
    /** 卡片、面板。 */
    val surface: Color,
    /** 输入框、选择片、节目表的行等下沉一层的块。 */
    val surfaceSunken: Color,
    /** radikoPanelColor()：页面里等于 surfaceSunken，正在播放页里是舞台上的面板。 */
    val panel: Color,
    /** 分隔细线（墨 8%）。 */
    val line: Color,
    /** 卡片、控件的细框（墨 14%）。 */
    val lineStrong: Color,
    /** 带细框的东西悬停时的细框：瑠璃（深色是勿忘草）。 */
    val lineHover: Color,
    /** 卡片底边的节目进度（非当前台）。 */
    val progress: Color,
    /** 节目进度的底槽、开关关着时的圆点等最淡的一层（墨 6%）。 */
    val track: Color,
    /** 图标按钮的颜色（墨 80%），悬停变 [accent]。 */
    val icon: Color,
    /** 地图上收不到的县的轮廓。 */
    val mapEdge: Color,
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    val accent: Color,
    val onAccent: Color,
    /** 链接、地区标签等信息色。 */
    val info: Color,
    val infoSoft: Color,
    /** 台标、封面的衬底：台标按白底设计，两种模式都用胡粉。 */
    val plate: Color,
    /** 播放条和正在播放页的纯色舞台。 */
    val stage: Color,
    val onStage: Color,
    val onStage2: Color,
    val stageLine: Color,
    val stagePanel: Color,
    /** 回听舞台：颜色就是模式，蓝色舞台 = 直播，回听 = 韓紅花（深色模式用蘇芳）。见 [replayStage]。 */
    val replay: Color,
    val onReplay: Color,
    val scrim: Color,
    val shadow: Color,
)

/** 按 sRGB 通道线性混合，和 CSS 的 color-mix(in srgb, top fraction, base) 一致。 */
private fun mix(top: Color, fraction: Float, base: Color): Color = Color(
    red = base.red + (top.red - base.red) * fraction,
    green = base.green + (top.green - base.green) * fraction,
    blue = base.blue + (top.blue - base.blue) * fraction,
)

object RadikoPalettes {
    /**
     * 浅色（canvas「第四轮 · 颜色与交互」）：胡粉的纸，墨写字和画线；朱只做「现在 / 选中」的记号；
     * 藍 =「直播 / 开着」以及悬停时的细框。灰只留在次要文字上：surfaceSunken 只给加载中的骨架条，panel 和页面同色。
     */
    val Light = RadikoPalette(
        isDark = false,
        page = NipponColors.Gofun,
        surface = NipponColors.Gofun,
        surfaceSunken = mix(NipponColors.Sumi, 0.05f, NipponColors.Gofun),
        panel = NipponColors.Gofun,
        line = NipponColors.Sumi.copy(alpha = 0.08f),
        lineStrong = NipponColors.Sumi.copy(alpha = 0.14f),
        lineHover = NipponColors.Ruri,
        progress = NipponColors.Ruri.copy(alpha = 0.78f),
        track = NipponColors.Sumi.copy(alpha = 0.06f),
        icon = NipponColors.Sumi.copy(alpha = 0.80f),
        mapEdge = NipponColors.Sumi.copy(alpha = 0.22f),
        ink = NipponColors.Sumi,
        ink2 = NipponColors.Nibi,
        ink3 = NipponColors.Ginnezumi,
        accent = NipponColors.Karakurenai,
        onAccent = NipponColors.Gofun,
        info = NipponColors.Ruri,
        infoSoft = NipponColors.Ruri.copy(alpha = 0.09f),
        plate = NipponColors.Gofun,
        stage = NipponColors.Ruri,
        onStage = NipponColors.Gofun,
        onStage2 = NipponColors.Gofun.copy(alpha = 0.80f),
        stageLine = NipponColors.Gofun.copy(alpha = 0.16f),
        stagePanel = NipponColors.Gofun,
        replay = NipponColors.Karakurenai,
        onReplay = NipponColors.Gofun,
        scrim = NipponColors.Sumi.copy(alpha = 0.36f),
        shadow = NipponColors.Konjyo.copy(alpha = 0.10f),
    )

    /** 深色：墨底，细线用白練叠出来；悬停细框和进度是勿忘草，舞台是纯色瑠璃紺。 */
    val Dark = RadikoPalette(
        isDark = true,
        page = NipponColors.Sumi,
        surface = NipponColors.Sumi,
        surfaceSunken = mix(NipponColors.Gofun, 0.09f, NipponColors.Sumi),
        panel = NipponColors.Sumi,
        line = NipponColors.Shironeri.copy(alpha = 0.10f),
        lineStrong = NipponColors.Shironeri.copy(alpha = 0.18f),
        lineHover = NipponColors.Wasurenagusa,
        progress = NipponColors.Wasurenagusa,
        track = NipponColors.Shironeri.copy(alpha = 0.08f),
        icon = NipponColors.Shironeri.copy(alpha = 0.84f),
        mapEdge = NipponColors.Shironeri.copy(alpha = 0.24f),
        ink = NipponColors.Shironeri,
        ink2 = NipponColors.Shironezumi,
        ink3 = NipponColors.Ginnezumi,
        accent = NipponColors.Karakurenai,
        onAccent = NipponColors.Gofun,
        info = NipponColors.Wasurenagusa,
        infoSoft = NipponColors.Wasurenagusa.copy(alpha = 0.14f),
        plate = NipponColors.Gofun,
        stage = NipponColors.Rurikon,
        onStage = NipponColors.Gofun,
        onStage2 = NipponColors.Gofun.copy(alpha = 0.80f),
        stageLine = NipponColors.Gofun.copy(alpha = 0.16f),
        stagePanel = mix(NipponColors.Gofun, 0.07f, NipponColors.Rurikon),
        replay = NipponColors.Suou,
        onReplay = NipponColors.Gofun,
        scrim = NipponColors.Ro.copy(alpha = 0.58f),
        shadow = NipponColors.Ro.copy(alpha = 0.50f),
    )
}

/**
 * 正在播放页（蓝色舞台）里用的配色：面板换成舞台面板；
 * 深色模式下，面板、下沉层和细线都从瑠璃紺叠出来，不用外面墨色页面的中性灰。
 */
fun RadikoPalette.onStage(): RadikoPalette = if (isDark) {
    copy(
        surface = stagePanel,
        surfaceSunken = mix(NipponColors.Gofun, 0.12f, NipponColors.Rurikon),
        panel = stagePanel,
        line = NipponColors.Gofun.copy(alpha = 0.14f),
    )
} else {
    copy(panel = stagePanel)
}

/**
 * 回听时的播放页：舞台换成 [RadikoPalette.replay]（韓紅花 / 深色蘇芳），舞台上的字一律用胡粉白，
 * 次要文字透明度 0.94（0.8 在韓紅花上对比度不够）。舞台下方的页面部分仍用普通配色。
 */
fun RadikoPalette.replayStage(): RadikoPalette = copy(
    stage = replay,
    onStage = onReplay,
    onStage2 = onReplay.copy(alpha = 0.94f),
    stageLine = onReplay.copy(alpha = 0.16f),
    stagePanel = onReplay.copy(alpha = 0.16f),
)

val LocalRadikoPalette = staticCompositionLocalOf { RadikoPalettes.Light }

/** 当前配色。正在播放页里是 [onStage] 之后的版本。 */
@Composable
@ReadOnlyComposable
fun radikoPalette(): RadikoPalette = LocalRadikoPalette.current

@Composable
@ReadOnlyComposable
fun radikoPanelColor(): Color = radikoPalette().panel

@Composable
@ReadOnlyComposable
fun radikoPanelBorderColor(): Color = radikoPalette().line

@Composable
@ReadOnlyComposable
fun radikoPrimaryTextColor(): Color = radikoPalette().ink

/** 次要文字。[alpha] 低于 0.7 时视为「提示」级别，用更淡的 ink3。 */
@Composable
@ReadOnlyComposable
fun radikoSecondaryTextColor(alpha: Float = 0.72f): Color =
    if (alpha < 0.7f) radikoPalette().ink3 else radikoPalette().ink2

private fun RadikoPalette.toColorScheme() = if (isDark) {
    darkColorScheme(
        primary = info,
        onPrimary = NipponColors.Sumi,
        secondary = accent,
        onSecondary = onAccent,
        tertiary = stage,
        background = page,
        onBackground = ink,
        surface = surface,
        onSurface = ink,
        surfaceVariant = surfaceSunken,
        onSurfaceVariant = ink2,
        outline = lineStrong,
        outlineVariant = line,
        error = accent,
    )
} else {
    lightColorScheme(
        primary = info,
        onPrimary = onAccent,
        secondary = accent,
        onSecondary = onAccent,
        tertiary = stage,
        background = page,
        onBackground = ink,
        surface = surface,
        onSurface = ink,
        surfaceVariant = surfaceSunken,
        onSurfaceVariant = ink2,
        outline = lineStrong,
        outlineVariant = line,
        error = accent,
    )
}

private val RadikoShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadikoTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val useDarkTheme = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
    // Noto Sans JP，界面文案里它缺的简体字已经从 Noto Sans SC 按同样的字重补进这三个文件（tools/merge_noto_sans_sc.py），
    // 简体字不再退回系统字体、忽粗忽细。许可见 licenses/OFL-Noto-Sans.txt。
    val notoSansJP = FontFamily(
        Font(Res.font.noto_sans_jp_regular, FontWeight.Normal),
        Font(Res.font.noto_sans_jp_medium, FontWeight.Medium),
        Font(Res.font.noto_sans_jp_bold, FontWeight.Bold),
    )

    val radikoTypography = Typography(
        displayLarge = TextStyle(
            fontFamily = notoSansJP,
            fontWeight = FontWeight.Bold,
            fontSize = 57.sp,
            lineHeight = 64.sp,
            letterSpacing = (-0.25).sp,
        ),
        displayMedium = TextStyle(
            fontFamily = notoSansJP,
            fontWeight = FontWeight.Bold,
            fontSize = 45.sp,
            lineHeight = 52.sp,
            letterSpacing = 0.sp,
        ),
        displaySmall = TextStyle(
            fontFamily = notoSansJP,
            fontWeight = FontWeight.Bold,
            fontSize = 36.sp,
            lineHeight = 44.sp,
            letterSpacing = 0.sp,
        ),
        headlineLarge = TextStyle(
            fontFamily = notoSansJP,
            fontWeight = FontWeight.Bold,
            fontSize = 32.sp,
            lineHeight = 40.sp,
            letterSpacing = 0.15.sp,
        ),
        headlineMedium = TextStyle(
            fontFamily = notoSansJP,
            fontWeight = FontWeight.Bold,
            fontSize = 28.sp,
            lineHeight = 36.sp,
            letterSpacing = 0.15.sp,
        ),
        headlineSmall = TextStyle(
            fontFamily = notoSansJP,
            fontWeight = FontWeight.SemiBold,
            fontSize = 24.sp,
            lineHeight = 32.sp,
            letterSpacing = 0.3.sp,
        ),
        titleLarge = TextStyle(
            fontFamily = notoSansJP,
            fontWeight = FontWeight.SemiBold,
            fontSize = 22.sp,
            lineHeight = 28.sp,
            letterSpacing = 0.15.sp,
        ),
        titleMedium = TextStyle(
            fontFamily = notoSansJP,
            fontWeight = FontWeight.Medium,
            fontSize = 16.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.15.sp,
        ),
        titleSmall = TextStyle(
            fontFamily = notoSansJP,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.1.sp,
        ),
        bodyLarge = TextStyle(
            fontFamily = notoSansJP,
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp,
            lineHeight = 26.sp,
            letterSpacing = 0.15.sp,
        ),
        bodyMedium = TextStyle(
            fontFamily = notoSansJP,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 22.sp,
            letterSpacing = 0.15.sp,
        ),
        bodySmall = TextStyle(
            fontFamily = notoSansJP,
            fontWeight = FontWeight.Normal,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            letterSpacing = 0.2.sp,
        ),
        labelLarge = TextStyle(
            fontFamily = notoSansJP,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.4.sp,
        ),
        labelMedium = TextStyle(
            fontFamily = notoSansJP,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.5.sp,
        ),
        labelSmall = TextStyle(
            fontFamily = notoSansJP,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.5.sp,
        ),
    )

    val palette = if (useDarkTheme) RadikoPalettes.Dark else RadikoPalettes.Light
    CompositionLocalProvider(LocalRadikoPalette provides palette) {
        MaterialTheme(
            colorScheme = palette.toColorScheme(),
            typography = radikoTypography,
            shapes = RadikoShapes,
        ) {
            // 整个 App 不要 Material 默认的悬停 / 按下灰色块（clickable 的指示和 Material 组件的波纹都关掉）；
            // 需要悬停反馈的控件自己改字色或边框色。
            CompositionLocalProvider(
                LocalIndication provides NoIndication,
                LocalRippleConfiguration provides null,
                content = content,
            )
        }
    }
}

/** 什么也不画的点击指示：去掉悬停、按下时的灰色块。 */
private object NoIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = object : Modifier.Node() {}

    override fun hashCode(): Int = -1

    override fun equals(other: Any?): Boolean = other === this
}
