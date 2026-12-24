package com.radiko.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import com.radiko.ui.components.LocalWindowChrome
import com.radiko.ui.components.WindowControls
import com.radiko.ui.components.windowDragArea
import kotlin.math.roundToInt
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.radiko.i18n.AppStrings
import com.radiko.i18n.appStrings
import com.radiko.platform.PlatformEnvironment
import com.radiko.platform.PlatformRuntimeInfo
import com.radiko.platform.PlatformType
import com.radiko.platform.openUrl
import com.radiko.settings.AppLanguage
import com.radiko.settings.AppSettings
import com.radiko.settings.AppThemeMode
import com.radiko.settings.AudioFocusBehavior
import com.radiko.settings.CloseButtonMode
import com.radiko.settings.StartupAreaMode
import com.radiko.station.StationRegistry
import com.radiko.subtitles.subtitleDisclaimer
import com.radiko.subtitles.subtitleStrings
import com.radiko.subtitles.subtitlesSupported
import com.radiko.ui.theme.NipponColors
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock

private data class DropdownOption<T>(
    val label: String,
    val value: T,
)

/** 打开设置时直接到哪一节：打开前写好，设置页看过就清掉。 */
internal object SettingsJump {
    var toSubtitles = false
}

/** 设置的各节，按这个顺序排；左边目录也是这个顺序。 */
private enum class SettingsSectionId { Language, Region, Playback, Timer, Network, Appearance, Subtitles, Desktop, General, About }

/** 右边内容一栏最宽多少；左边目录多宽；目录每项多高（红点按这个高度滑）。 */
private val SettingsContentMaxWidth = 760.dp
private val SettingsSidebarWidth = 232.dp
private val SettingsNavItemHeight = 38.dp

/** 手机上放到标题下面一行的控件：分段按钮占满一行、各格等宽。 */
private val LocalStackedControl = compositionLocalOf { false }

/**
 * 设置。版式见 canvas「设置 · 墨朱藍」：
 * - 顶上一行是返回 + 「设置」；桌面上这一行就是窗口顶栏（行尾窗口按钮，整行能拖动窗口）。
 * - 桌面宽屏（≥980dp）：左边目录没有底色，选中是墨色加粗 + 一个滑过去的红点；点了右边滚到那一节。
 * - 每节一个标题和一句说明，下面先一根墨色实线，行与行之间墨 8% 细线，没有卡片框。
 * - 红只做记号（目录红点、分段选中的细框、主题选中的框）；蓝是打开的开关、链接和提示。没有灰底。
 * - 手机：各节从上往下排；分段按钮放到标题下面占满一行。
 * - 「网络与流量」只在手机上出现，「桌面行为」只在电脑上出现。
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val settingsRepository = remember { RadikoAppGraph.settingsRepository }
    val playerViewModel = remember { RadikoAppGraph.playerViewModel }
    val settingsState by settingsRepository.state.collectAsState()
    val playerState by playerViewModel.state.collectAsState()
    val strings = appStrings()
    val palette = radikoPalette()
    var cacheClearMessage by remember { mutableStateOf<String?>(null) }
    val nowMillis by produceState(
        initialValue = Clock.System.now().toEpochMilliseconds(),
        key1 = playerState.sleepTimerEndsAtMillis,
    ) {
        value = Clock.System.now().toEpochMilliseconds()
        while (playerState.sleepTimerEndsAtMillis != null) {
            delay(1_000L)
            value = Clock.System.now().toEpochMilliseconds()
        }
    }
    val sleepTimerMinutesLeft = playerState.sleepTimerEndsAtMillis?.let { endsAt ->
        (((endsAt - nowMillis).coerceAtLeast(0L)) + 59_999L) / 60_000L
    }
    val alarmStationOptions = remember(settingsState.language) {
        StationRegistry.allStations
            .filterNot { it.eventOnly }
            .distinctBy { it.id }
            .sortedWith(compareBy({ it.id }, { it.name }))
            .map { station ->
                DropdownOption(
                    label = "${station.id} · ${station.name}",
                    value = station.id,
                )
            }
    }

    LaunchedEffect(cacheClearMessage) {
        if (cacheClearMessage != null) {
            delay(2_400L)
            cacheClearMessage = null
        }
    }

    val isDesktop = PlatformEnvironment.platformType == PlatformType.DESKTOP
    val subtitleCopy = subtitleStrings()
    val sections = buildList {
        add(SettingsSectionId.Language to strings.languageSectionTitle)
        add(SettingsSectionId.Region to strings.regionSectionTitle)
        add(SettingsSectionId.Playback to strings.playbackSectionTitle)
        add(SettingsSectionId.Timer to strings.timerSectionTitle)
        if (!isDesktop) add(SettingsSectionId.Network to strings.networkSectionTitle)
        add(SettingsSectionId.Appearance to strings.appearanceSectionTitle)
        if (subtitlesSupported) add(SettingsSectionId.Subtitles to subtitleCopy.sectionTitle)
        if (isDesktop) add(SettingsSectionId.Desktop to strings.desktopSectionTitle)
        add(SettingsSectionId.General to strings.generalSectionTitle)
        add(SettingsSectionId.About to strings.aboutTitle)
    }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    // 每一节在内容里的纵向位置：点目录时滚过去，滚动时决定目录高亮哪一节。
    val sectionOffsets = remember { mutableStateMapOf<SettingsSectionId, Int>() }
    // 点了目录：一直高亮点的那一节（最后几节太短，滚不到顶上），直到用户自己再滚动（滚动位置变了）。
    var pinnedSection by remember { mutableStateOf<Pair<SettingsSectionId, Int>?>(null) }
    // 从页面上的「译」、「填好 key」过来：直接滚到字幕那一节。
    LaunchedEffect(Unit) {
        if (!SettingsJump.toSubtitles) return@LaunchedEffect
        SettingsJump.toSubtitles = false
        val at = snapshotFlow { sectionOffsets[SettingsSectionId.Subtitles] }.filterNotNull().first()
        pinnedSection = SettingsSectionId.Subtitles to -1
        scroll.scrollTo(at)
        pinnedSection = SettingsSectionId.Subtitles to scroll.value
    }
    val currentSection = pinnedSection
        ?.takeIf { (_, at) -> at < 0 || at == scroll.value }
        ?.first
        ?: sections
            .lastOrNull { (id, _) -> (sectionOffsets[id] ?: Int.MAX_VALUE) <= scroll.value + 48 }
            ?.first
        ?: sections.first().first

    Surface(
        modifier = modifier.fillMaxSize(),
        color = palette.page,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            val wide = maxWidth >= WideLayoutBreakpoint
            val content: @Composable (Modifier) -> Unit = { contentModifier ->
                Column(modifier = contentModifier, verticalArrangement = Arrangement.spacedBy(if (wide) 48.dp else 44.dp)) {
                    cacheClearMessage?.let { SettingsBanner(it) }
                    sections.forEach { (id, title) ->
                        Box(modifier = Modifier.onPlaced { sectionOffsets[id] = it.positionInParent().y.toInt() }) {
                            SettingsSectionBlock(
                                id = id,
                                title = title,
                                stacked = !wide,
                                strings = strings,
                                settingsState = settingsState,
                                sleepTimerMinutesLeft = sleepTimerMinutesLeft,
                                sleepTimerOff = playerState.sleepTimerEndsAtMillis == null,
                                alarmStationOptions = alarmStationOptions,
                                onSetSleepTimer = playerViewModel::setSleepTimer,
                                onClearCache = {
                                    RadikoAppGraph.textTranslator.clear()
                                    cacheClearMessage = strings.cacheClearMessage(PlatformRuntimeInfo.clearCaches())
                                },
                                onShowTourAgain = {
                                    RadikoAppGraph.tourController.restart()
                                    onBack()
                                },
                            )
                        }
                    }
                }
            }

            Column(modifier = Modifier.fillMaxSize()) {
                SettingsHeader(title = strings.settingsTitle, backLabel = strings.back, onBack = onBack, wide = wide)
                if (wide) {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        SettingsSidebar(
                            items = sections,
                            current = currentSection,
                            onSelect = { id ->
                                scope.launch {
                                    pinnedSection = id to -1
                                    scroll.animateScrollTo(sectionOffsets[id] ?: 0)
                                    pinnedSection = id to scroll.value
                                }
                            },
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .verticalScroll(scroll),
                        ) {
                            content(
                                Modifier
                                    .widthIn(max = SettingsContentMaxWidth + 120.dp)
                                    .fillMaxWidth()
                                    .padding(start = 64.dp, end = 56.dp, top = 16.dp, bottom = 48.dp),
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(scroll)
                            .navigationBarsPadding(),
                    ) {
                        content(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 40.dp))
                    }
                }
            }
        }
    }
}

/** 一节：标题、说明和一块面板。 */
@Composable
private fun SettingsSectionBlock(
    id: SettingsSectionId,
    title: String,
    stacked: Boolean,
    strings: AppStrings,
    settingsState: AppSettings,
    sleepTimerMinutesLeft: Long?,
    sleepTimerOff: Boolean,
    alarmStationOptions: List<DropdownOption<String>>,
    onSetSleepTimer: (Int?) -> Unit,
    onClearCache: () -> Unit,
    /** 关于里的「再看一遍新版导览」：导览从头来，回到主页。 */
    onShowTourAgain: () -> Unit,
) {
    val settingsRepository = remember { RadikoAppGraph.settingsRepository }
    val palette = radikoPalette()
    when (id) {
        SettingsSectionId.Language -> SettingsSection(title, strings.languageSectionDescription) {
            SettingsPanel(
                listOf {
                    SettingsRow(title = strings.interfaceLanguage, stacked = stacked) {
                        SettingsSegmented(
                            options = AppLanguage.entries.map { language ->
                                nativeLanguageName(language) to (settingsState.language == language)
                            },
                            onSelect = { index -> settingsRepository.updateLanguage(AppLanguage.entries[index]) },
                        )
                    }
                },
            )
        }

        SettingsSectionId.Region -> SettingsSection(title, strings.regionSectionDescription) {
            val rows = buildList<@Composable () -> Unit> {
                add {
                    SettingsRow(title = strings.startupAreaTitle, subtitle = strings.startupAreaSubtitle, stacked = stacked) {
                        SettingsSegmented(
                            options = listOf(
                                strings.rememberLastArea to (settingsState.startupAreaMode == StartupAreaMode.REMEMBER_LAST),
                                strings.fixedArea to (settingsState.startupAreaMode == StartupAreaMode.FIXED),
                            ),
                            onSelect = { index ->
                                settingsRepository.updateStartupAreaMode(
                                    if (index == 0) StartupAreaMode.REMEMBER_LAST else StartupAreaMode.FIXED,
                                )
                            },
                        )
                    }
                }
                if (settingsState.startupAreaMode == StartupAreaMode.FIXED) {
                    add {
                        SettingsRow(title = strings.fixedStartupAreaTitle) {
                            AreaSelector(
                                currentAreaId = settingsState.fixedAreaId,
                                onAreaSelected = settingsRepository::updateFixedAreaId,
                                outlined = true,
                            )
                        }
                    }
                }
            }
            SettingsPanel(rows)
        }

        SettingsSectionId.Playback -> SettingsSection(title, strings.playbackSectionDescription) {
            SettingsPanel(
                listOf(
                    {
                        SettingsRow(title = strings.autoPlayTitle, subtitle = strings.autoPlaySubtitle) {
                            SettingsSwitch(
                                checked = settingsState.autoPlayOnLaunch,
                                onCheckedChange = settingsRepository::updateAutoPlayOnLaunch,
                                label = strings.autoPlayTitle,
                            )
                        }
                    },
                    {
                        SettingsRow(title = strings.backgroundPlaybackTitle, subtitle = strings.backgroundPlaybackSubtitle) {
                            SettingsSwitch(
                                checked = settingsState.backgroundPlaybackEnabled,
                                onCheckedChange = settingsRepository::updateBackgroundPlayback,
                                label = strings.backgroundPlaybackTitle,
                            )
                        }
                    },
                    {
                        SettingsRow(title = strings.audioFocusTitle, subtitle = strings.audioFocusSubtitle, stacked = stacked) {
                            SettingsSegmented(
                                options = listOf(
                                    strings.duckAudio to (settingsState.audioFocusBehavior == AudioFocusBehavior.DUCK),
                                    strings.pausePlayback to (settingsState.audioFocusBehavior == AudioFocusBehavior.PAUSE),
                                ),
                                onSelect = { index ->
                                    settingsRepository.updateAudioFocusBehavior(
                                        if (index == 0) AudioFocusBehavior.DUCK else AudioFocusBehavior.PAUSE,
                                    )
                                },
                            )
                        }
                    },
                ),
            )
        }

        SettingsSectionId.Timer -> SettingsSection(title, strings.timerSectionDescription) {
            val sleepChoices = listOf(15, 30, 60, 90)
            val hourOptions = remember { (0..23).map { DropdownOption(it.toString().padStart(2, '0'), it) } }
            val minuteOptions = remember { (0..59).map { DropdownOption(it.toString().padStart(2, '0'), it) } }
            val rows = buildList<@Composable () -> Unit> {
                add {
                    SettingsRow(
                        title = strings.sleepTimerTitle,
                        subtitle = strings.sleepTimerSubtitle(sleepTimerMinutesLeft),
                        stacked = stacked,
                    ) {
                        SettingsSegmented(
                            options = sleepChoices.map { minutes ->
                                strings.sleepTimerOption(minutes) to (sleepTimerMinutesLeft?.toInt() == minutes)
                            } + (strings.sleepTimerOff to sleepTimerOff),
                            onSelect = { index -> onSetSleepTimer(sleepChoices.getOrNull(index)) },
                        )
                    }
                }
                add {
                    SettingsRow(title = strings.alarmEnabledTitle, subtitle = strings.alarmEnabledSubtitle) {
                        SettingsSwitch(
                            checked = settingsState.alarmEnabled,
                            onCheckedChange = settingsRepository::updateAlarmEnabled,
                            label = strings.alarmEnabledTitle,
                        )
                    }
                }
                if (settingsState.alarmEnabled) {
                    add {
                        SettingsRow(title = strings.alarmTimeTitle) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SettingsSelect(
                                    valueLabel = settingsState.alarmHour.toString().padStart(2, '0'),
                                    options = hourOptions,
                                    onSelect = { hour -> settingsRepository.updateAlarmTime(hour, settingsState.alarmMinute) },
                                    minWidth = 76.dp,
                                )
                                Text(":", style = playerTextStyle(14), color = palette.ink2)
                                SettingsSelect(
                                    valueLabel = settingsState.alarmMinute.toString().padStart(2, '0'),
                                    options = minuteOptions,
                                    onSelect = { minute -> settingsRepository.updateAlarmTime(settingsState.alarmHour, minute) },
                                    minWidth = 76.dp,
                                )
                            }
                        }
                    }
                    add {
                        SettingsRow(
                            title = strings.alarmStationTitle,
                            subtitle = if (PlatformEnvironment.platformType == PlatformType.DESKTOP) strings.alarmDesktopHint else "",
                            hint = PlatformEnvironment.platformType == PlatformType.DESKTOP,
                            stacked = stacked,
                        ) {
                            SettingsSelect(
                                valueLabel = alarmStationOptions.firstOrNull { it.value == settingsState.alarmStationId }?.label
                                    ?: settingsState.alarmStationId,
                                options = alarmStationOptions,
                                onSelect = settingsRepository::updateAlarmStation,
                                minWidth = 220.dp,
                            )
                        }
                    }
                }
            }
            SettingsPanel(rows)
        }

        SettingsSectionId.Network -> SettingsSection(title, strings.networkSectionDescription) {
            SettingsPanel(
                listOf(
                    {
                        SettingsRow(title = strings.wifiOnlyTitle, subtitle = strings.wifiOnlySubtitle) {
                            SettingsSwitch(
                                checked = settingsState.wifiOnlyPlayback,
                                onCheckedChange = settingsRepository::updateWifiOnlyPlayback,
                                label = strings.wifiOnlyTitle,
                            )
                        }
                    },
                    {
                        SettingsRow(title = strings.mobileDataConfirmTitle, subtitle = strings.mobileDataConfirmSubtitle) {
                            SettingsSwitch(
                                checked = settingsState.confirmMobileDataPlayback,
                                onCheckedChange = settingsRepository::updateConfirmMobileDataPlayback,
                                label = strings.mobileDataConfirmTitle,
                            )
                        }
                    },
                ),
            )
        }

        SettingsSectionId.Appearance -> SettingsSection(title, strings.appearanceSectionDescription) {
            SettingsPanel(
                listOf(
                    {
                        SettingsRow(title = strings.themeModeTitle, subtitle = strings.themeModeSubtitle, stacked = stacked) {
                            ThemePicker(
                                current = settingsState.themeMode,
                                options = listOf(
                                    AppThemeMode.SYSTEM to strings.followSystem,
                                    AppThemeMode.LIGHT to strings.lightTheme,
                                    AppThemeMode.DARK to strings.darkTheme,
                                ),
                                onSelect = settingsRepository::updateThemeMode,
                            )
                        }
                    },
                    {
                        SettingsRow(title = strings.drivingModeTitle, subtitle = strings.drivingModeSubtitle) {
                            SettingsSwitch(
                                checked = settingsState.drivingModeEnabled,
                                onCheckedChange = settingsRepository::updateDrivingModeEnabled,
                                label = strings.drivingModeTitle,
                            )
                        }
                    },
                ),
            )
        }

        SettingsSectionId.Subtitles -> {
            val copy = subtitleStrings()
            val subtitles by remember { RadikoAppGraph.subtitleSettings }.state.collectAsState()
            SettingsSection(title, copy.sectionDescription) { SettingsPanel(subtitleSettingsRows(copy, subtitles, stacked, settingsState.language)) }
        }

        SettingsSectionId.Desktop -> SettingsSection(title, strings.desktopSectionDescription) {
            SettingsPanel(
                listOf {
                    SettingsRow(title = strings.closeButtonBehaviorTitle, subtitle = strings.closeButtonBehaviorSubtitle, stacked = stacked) {
                        SettingsSegmented(
                            options = listOf(
                                strings.minimizeToTray to (settingsState.closeButtonMode != CloseButtonMode.EXIT),
                                strings.exitApp to (settingsState.closeButtonMode == CloseButtonMode.EXIT),
                            ),
                            onSelect = { index ->
                                settingsRepository.updateCloseButtonMode(
                                    if (index == 0) CloseButtonMode.MINIMIZE_TO_TRAY else CloseButtonMode.EXIT,
                                )
                            },
                        )
                    }
                },
            )
        }

        SettingsSectionId.General -> SettingsSection(title, strings.generalSectionDescription) {
            SettingsPanel(
                listOf {
                    SettingsRow(title = strings.clearCacheTitle, subtitle = strings.clearCacheSubtitle) {
                        SettingsButton(text = strings.clearAction, onClick = onClearCache)
                    }
                },
            )
        }

        SettingsSectionId.About -> SettingsSection(title, "") {
            SettingsPanel(
                listOfNotNull<@Composable () -> Unit>(
                    {
                        // 最上面是开发者的个人标志（五个方块，跟着正文颜色走）和版本号。
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                        ) {
                            PersonalLogo(width = if (stacked) 140.dp else 160.dp, color = palette.ink)
                            Text(
                                text = strings.aboutBody(PlatformRuntimeInfo.versionName),
                                style = playerTextStyle(13),
                                color = palette.ink2,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = strings.tourShowAgain,
                                style = playerTextStyle(14, FontWeight.Medium),
                                color = palette.info,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(role = Role.Button, onClick = onShowTourAgain)
                                    .padding(horizontal = 4.dp, vertical = 8.dp),
                            )
                        }
                    },
                    {
                        AboutBlock(
                            label = strings.aboutOpenSourceLabel,
                            body = strings.aboutOpenSourceBody,
                            labelColor = palette.accent,
                            links = listOf(
                                strings.aboutRepoLabel to strings.aboutRepoUrl,
                                strings.aboutCheckUpdate to strings.aboutCheckUpdateUrl,
                            ),
                        )
                    },
                    {
                        AboutBlock(
                            label = strings.aboutSiteLabel,
                            body = strings.aboutSiteBody,
                            links = listOf("baudstudio.com" to strings.aboutSiteUrl),
                        )
                    },
                    {
                        AboutBlock(
                            label = strings.aboutCreditsLabel,
                            body = strings.aboutCreditsBody,
                            links = listOf("jackyzy823/rajiko" to strings.aboutCreditsUrl),
                        )
                    },
                    {
                        AboutBlock(
                            label = strings.aboutDisclaimerLabel,
                            body = strings.aboutDisclaimerBody,
                            labelColor = palette.info,
                            footnote = strings.aboutFontNotice,
                        )
                    },
                    if (!subtitlesSupported) null else {
                        {
                            val disclaimer = subtitleDisclaimer(settingsState.language)
                            AboutBlock(label = disclaimer.title, body = disclaimer.body, labelColor = palette.info, footnote = disclaimer.note)
                        }
                    },
                ),
            )
        }
    }
}

/** 语言写各语言自己的名字，不写「英语、日语、韩语」。 */
private fun nativeLanguageName(language: AppLanguage): String = when (language) {
    AppLanguage.SIMPLIFIED_CHINESE -> "简体中文"
    AppLanguage.TRADITIONAL_CHINESE -> "繁體中文"
    AppLanguage.ENGLISH -> "English"
    AppLanguage.JAPANESE -> "日本語"
    AppLanguage.KOREAN -> "한국어"
}

/**
 * 顶上一行：返回 + 「设置」。桌面上这一行就是窗口顶栏：行尾是窗口按钮，整行能拖动窗口。
 */
@Composable
private fun SettingsHeader(title: String, backLabel: String, onBack: () -> Unit, wide: Boolean) {
    val palette = radikoPalette()
    val chrome = LocalWindowChrome.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .windowDragArea(chrome)
            .height(if (wide) 72.dp else 56.dp)
            .padding(start = if (wide) 20.dp else 6.dp, end = if (chrome != null) 8.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeaderIconButton(icon = PlayerIcons.ChevronLeft, contentDescription = backLabel, onClick = onBack)
        Text(
            text = title,
            style = playerTextStyle(18, FontWeight.SemiBold),
            color = palette.ink,
            modifier = Modifier.padding(start = if (wide) 8.dp else 4.dp),
        )
        Spacer(modifier = Modifier.weight(1f))
        WindowControls()
    }
}

/** 桌面左边的目录：没有底色；选中 = 墨色加粗 + 左边一个红点，换节时红点 0.42 秒滑过去；悬停字变韓紅花。 */
@Composable
private fun SettingsSidebar(
    items: List<Pair<SettingsSectionId, String>>,
    current: SettingsSectionId,
    onSelect: (SettingsSectionId) -> Unit,
) {
    val palette = radikoPalette()
    val index = items.indexOfFirst { it.first == current }.coerceAtLeast(0)
    val dotOffset by animateDpAsState(
        targetValue = SettingsNavItemHeight * index,
        animationSpec = RadikoMotion.slide(),
        label = "settings_nav_dot",
    )
    Box(
        modifier = Modifier
            .width(SettingsSidebarWidth)
            .fillMaxHeight()
            .padding(start = 32.dp, top = 16.dp),
    ) {
        Box(
            modifier = Modifier
                .offset(y = dotOffset + (SettingsNavItemHeight - 6.dp) / 2)
                .size(6.dp)
                .background(palette.accent, CircleShape),
        )
        Column {
            items.forEach { (id, label) ->
                val interactionSource = remember { MutableInteractionSource() }
                val selected = id == current
                val color = animatedHoverTint(interactionSource, rest = if (selected) palette.ink else palette.ink2)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(SettingsNavItemHeight)
                        .hoverIfSupported(interactionSource)
                        .clickable(interactionSource = interactionSource, indication = null, role = Role.Tab) { onSelect(id) }
                        .padding(start = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = label,
                        style = playerTextStyle(14, if (selected) FontWeight.SemiBold else FontWeight.Medium),
                        color = color,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 一节：标题（20）、一句说明，下面是这一节的各行。 */
@Composable
private fun SettingsSection(
    title: String,
    description: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = radikoPalette()
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(title, style = playerTextStyle(20, FontWeight.SemiBold), color = palette.ink)
        if (description.isNotBlank()) {
            Text(
                text = description,
                style = playerTextStyle(13, lineHeight = 1.6f),
                color = palette.ink2,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Column(modifier = Modifier.fillMaxWidth().padding(top = 16.dp), content = content)
    }
}

/** 一节的各行：先一根墨色实线，行与行之间墨 8% 细线——像印刷品里的表格，没有卡片框。 */
@Composable
private fun SettingsPanel(rows: List<@Composable () -> Unit>) {
    val palette = radikoPalette()
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = 1.dp, color = palette.ink)
        rows.forEach { row ->
            row()
            HorizontalDivider(thickness = 1.dp, color = palette.line)
        }
    }
}

/**
 * 一行一项：左边标题和说明，右边控件。没有悬停灰底。
 * [stacked]：手机上放不下的控件换到说明下面一行（分段按钮占满一行）。[hint]：说明前面放一个瑠璃色的 ⓘ。
 */
@Composable
internal fun SettingsRow(
    title: String,
    subtitle: String = "",
    stacked: Boolean = false,
    hint: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    control: @Composable () -> Unit,
) {
    val palette = radikoPalette()
    val copy: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (title.isNotBlank()) {
                Text(title, style = playerTextStyle(15, FontWeight.Medium), color = palette.ink)
            }
            if (subtitle.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (hint) {
                        Icon(
                            imageVector = PlayerIcons.Info,
                            contentDescription = null,
                            tint = palette.info,
                            modifier = Modifier.padding(top = 3.dp).size(14.dp),
                        )
                    }
                    Text(subtitle, style = playerTextStyle(13, lineHeight = 1.55f), color = palette.ink2)
                }
            }
        }
    }
    if (stacked) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            copy(Modifier.fillMaxWidth())
            CompositionLocalProvider(LocalStackedControl provides true) {
                Box(modifier = Modifier.fillMaxWidth()) { control() }
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 68.dp)
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            leading?.invoke()
            copy(Modifier.weight(1f))
            control()
        }
    }
}

/**
 * 分段按钮：细边框胶囊，各格等宽；选中的那一格是韓紅花细框，换选项时细框 0.42 秒滑过去（iOS 分段控件的做法），
 * 字是墨色加粗。手机上放在标题下面时占满一行。
 */
@Composable
internal fun SettingsSegmented(
    options: List<Pair<String, Boolean>>,
    onSelect: (Int) -> Unit,
) {
    val palette = radikoPalette()
    val fill = LocalStackedControl.current
    val haptic = rememberTouchHaptic()
    val selectedIndex = options.indexOfFirst { it.second }
    val indicator by animateFloatAsState(
        targetValue = selectedIndex.coerceAtLeast(0).toFloat(),
        animationSpec = RadikoMotion.slide(),
        label = "settings_segment",
    )
    Layout(
        modifier = Modifier
            .then(if (fill) Modifier.fillMaxWidth() else Modifier)
            .border(1.dp, palette.lineStrong, RoundedCornerShape(19.dp))
            .padding(3.dp)
            .selectableGroup(),
        content = {
            Box(
                modifier = Modifier.border(
                    width = 1.dp,
                    color = if (selectedIndex >= 0) palette.accent else Color.Transparent,
                    shape = RoundedCornerShape(15.dp),
                ),
            )
            options.forEachIndexed { index, (label, selected) ->
                SegmentCell(label = label, selected = selected, compact = fill, onClick = {
                    if (!selected) haptic()
                    onSelect(index)
                })
            }
        },
    ) { measurables, constraints ->
        val cellHeight = 30.dp.roundToPx()
        val cells = measurables.drop(1)
        val natural = cells.maxOf { it.maxIntrinsicWidth(cellHeight) }
        val cellWidth = if (fill && constraints.hasBoundedWidth) constraints.maxWidth / cells.size else natural
        val placeables = cells.map { it.measure(Constraints.fixed(cellWidth, cellHeight)) }
        val ring = measurables.first().measure(Constraints.fixed(cellWidth, cellHeight))
        layout(cellWidth * cells.size, cellHeight) {
            ring.place((indicator * cellWidth).roundToInt(), 0)
            placeables.forEachIndexed { index, placeable -> placeable.place(index * cellWidth, 0) }
        }
    }
}

@Composable
private fun SegmentCell(label: String, selected: Boolean, compact: Boolean, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interactionSource = remember { MutableInteractionSource() }
    val color = animatedHoverTint(interactionSource, rest = if (selected) palette.ink else palette.ink2, hover = palette.ink)
    Box(
        modifier = Modifier
            .hoverIfSupported(interactionSource)
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = if (compact) 6.dp else 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = playerTextStyle(13, if (selected) FontWeight.SemiBold else FontWeight.Medium),
            color = color,
            maxLines = 1,
        )
    }
}

/**
 * 开关：关 = 细边框空心 + 小圆点；开 = 瑠璃实心 + 白圆点。圆点用弹簧滑过去，到位时只回弹一点点；按住时圆点先缩一下。
 */
@Composable
internal fun SettingsSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
) {
    val palette = radikoPalette()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val haptic = rememberTouchHaptic()
    val off = palette.ink.copy(alpha = 0.55f)
    val track by animateColorAsState(if (checked) palette.info else Color.Transparent, RadikoMotion.color(), label = "switch_track")
    val edge by animateColorAsState(if (checked) palette.info else off, RadikoMotion.color(), label = "switch_edge")
    val knobColor by animateColorAsState(if (checked) palette.page else off, RadikoMotion.color(), label = "switch_knob")
    val knobX by animateDpAsState(if (checked) 19.dp else 0.dp, RadikoMotion.knob(), label = "switch_knob_x")
    val knobScale by animateFloatAsState(
        targetValue = when {
            pressed && checked -> 0.9f
            pressed -> 0.6f
            checked -> 1f
            else -> 0.72f
        },
        animationSpec = RadikoMotion.knob(),
        label = "switch_knob_scale",
    )
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .size(width = 44.dp, height = 24.dp)
            .clip(shape)
            .background(track)
            .border(1.5.dp, edge, shape)
            .toggleable(
                value = checked,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Switch,
                onValueChange = {
                    haptic()
                    onCheckedChange(it)
                },
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = 4.5.dp + knobX)
                .size(16.dp)
                .scaled(knobScale)
                .background(knobColor, CircleShape),
        )
    }
}

/** 细边框胶囊小按钮（如「清除」）：悬停细框和字渐变成瑠璃。 */
@Composable
internal fun SettingsButton(text: String, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val edge by animateColorAsState(if (hovered) palette.lineHover else palette.lineStrong, RadikoMotion.color(), label = "button_edge")
    val ink by animateColorAsState(if (hovered) palette.lineHover else palette.ink, RadikoMotion.color(), label = "button_ink")
    val shape = RoundedCornerShape(17.dp)
    Box(
        modifier = Modifier
            .height(34.dp)
            .border(1.dp, edge, shape)
            .hoverIfSupported(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = playerTextStyle(13, FontWeight.Medium), color = ink)
    }
}

/** 下拉框：细边框方块，右边一个小箭头；悬停细框变瑠璃；点开是菜单。 */
@Composable
private fun <T> SettingsSelect(
    valueLabel: String,
    options: List<DropdownOption<T>>,
    onSelect: (T) -> Unit,
    minWidth: Dp = 150.dp,
) {
    val palette = radikoPalette()
    var expanded by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val edge by animateColorAsState(
        targetValue = if (hovered || expanded) palette.lineHover else palette.lineStrong,
        animationSpec = RadikoMotion.color(),
        label = "select_edge",
    )
    val shape = RoundedCornerShape(8.dp)
    Box {
        Row(
            modifier = Modifier
                .widthIn(min = minWidth)
                .height(36.dp)
                .border(1.dp, edge, shape)
                .hoverIfSupported(interactionSource)
                .clickable(interactionSource = interactionSource, indication = null, role = Role.DropdownList) { expanded = true }
                .padding(start = 14.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        ) {
            Text(
                text = valueLabel,
                style = playerTextStyle(14),
                color = palette.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(PlayerIcons.ChevronDown, contentDescription = null, tint = palette.ink2, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 360.dp),
            shape = RoundedCornerShape(12.dp),
            containerColor = palette.page,
            border = androidx.compose.foundation.BorderStroke(1.dp, palette.lineStrong),
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = option.label,
                            color = palette.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(option.value)
                    },
                )
            }
        }
    }
}

@Composable
private fun SettingsBanner(message: String) {
    val palette = radikoPalette()
    Text(
        text = message,
        style = playerTextStyle(14),
        color = palette.info,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.info, RoundedCornerShape(8.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

/** 主题：三张小预览图（里面是直播时的蓝色舞台）。悬停细框变瑠璃并放大到 103%，选中是韓紅花框。 */
@Composable
private fun ThemePicker(
    current: AppThemeMode,
    options: List<Pair<AppThemeMode, String>>,
    onSelect: (AppThemeMode) -> Unit,
) {
    val compact = LocalStackedControl.current
    Row(
        modifier = Modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp),
    ) {
        options.forEach { (mode, label) ->
            ThemeOption(mode = mode, label = label, selected = mode == current, compact = compact) { onSelect(mode) }
        }
    }
}

@Composable
private fun ThemeOption(mode: AppThemeMode, label: String, selected: Boolean, compact: Boolean, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interactionSource = remember { MutableInteractionSource() }
    val frame = animatedFrame(
        interactionSource = interactionSource,
        restColor = palette.lineStrong,
        selectedColor = if (selected) palette.accent else null,
        hoverScale = 1.03f,
        pressScale = 0.97f,
    )
    val textColor = animatedHoverTint(interactionSource, rest = if (selected) palette.ink else palette.ink2, hover = palette.ink)
    val shape = RoundedCornerShape(9.dp)
    Column(
        modifier = Modifier
            .hoverIfSupported(interactionSource)
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Canvas(
            modifier = Modifier
                .size(width = if (compact) 104.dp else 116.dp, height = if (compact) 66.dp else 72.dp)
                .scaled(frame)
                .clip(shape)
                .frameBorder(if (selected) 2.dp else 1.dp, frame, shape),
        ) {
            when (mode) {
                AppThemeMode.LIGHT -> drawThemeHalf(dark = false)
                AppThemeMode.DARK -> drawThemeHalf(dark = true)
                AppThemeMode.SYSTEM -> {
                    drawThemeHalf(dark = false)
                    val split = Path().apply {
                        moveTo(size.width, 0f)
                        lineTo(size.width, size.height)
                        lineTo(0f, size.height)
                        close()
                    }
                    clipPath(split) { drawThemeHalf(dark = true) }
                }
            }
        }
        Text(label, style = playerTextStyle(13, if (selected) FontWeight.SemiBold else FontWeight.Medium), color = textColor)
    }
}

/** 主题小图的一半：页面底色、左边一块舞台、右边几行字。颜色是那个主题本身的，不跟当前主题走。 */
private fun DrawScope.drawThemeHalf(dark: Boolean) {
    drawRect(if (dark) NipponColors.Sumi else NipponColors.Gofun)
    val stage = if (dark) NipponColors.Rurikon else NipponColors.Ruri
    val line = if (dark) NipponColors.Shironeri.copy(alpha = 0.2f) else NipponColors.Sumi.copy(alpha = 0.16f)
    val pad = 10.dp.toPx()
    val stageWidth = size.width * 0.33f
    drawRoundRect(
        color = stage,
        topLeft = Offset(pad, pad),
        size = Size(stageWidth, size.height - pad * 2),
        cornerRadius = CornerRadius(5.dp.toPx()),
    )
    val x = pad + stageWidth + 8.dp.toPx()
    listOf(0.20f to 0.40f, 0.37f to 0.31f, 0.54f to 0.36f, 0.71f to 0.24f).forEach { (top, width) ->
        drawRoundRect(
            color = line,
            topLeft = Offset(x, size.height * top),
            size = Size(size.width * width, 5.dp.toPx()),
            cornerRadius = CornerRadius(3.dp.toPx()),
        )
    }
}

/** 开发者的个人标志：五个方块（和 logo.png 同一个图形），颜色跟着正文走。 */
@Composable
private fun PersonalLogo(width: Dp, color: Color) {
    Canvas(modifier = Modifier.size(width = width, height = width * (260f / 1080f))) {
        val unit = size.width / 1080f
        listOf(0f to 260f, 302f to 66f, 410f to 65f, 517f to 260f, 820f to 260f).forEach { (x, w) ->
            drawRect(color = color, topLeft = Offset(x * unit, 0f), size = Size(w * unit, size.height))
        }
    }
}

/** 关于里的一块：标题、说明，后面跟着链接（瑠璃色下划线，打开浏览器）和小字。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AboutBlock(
    label: String,
    body: String,
    labelColor: Color = radikoPalette().ink,
    links: List<Pair<String, String>> = emptyList(),
    footnote: String? = null,
) {
    val palette = radikoPalette()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text = label, style = playerTextStyle(15, FontWeight.Medium), color = labelColor)
        Text(text = body, style = playerTextStyle(13, lineHeight = 1.7f), color = palette.ink2)
        if (links.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                links.forEach { (text, url) -> AboutLink(text = text, url = url) }
            }
        }
        footnote?.let {
            Text(text = it, style = playerTextStyle(12, lineHeight = 1.6f), color = palette.ink2, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

/** 链接：瑠璃色字 + 淡下划线，悬停时下划线变实。 */
@Composable
private fun AboutLink(text: String, url: String) {
    val palette = radikoPalette()
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val underline by animateColorAsState(
        targetValue = if (hovered) palette.info else palette.info.copy(alpha = 0.35f),
        animationSpec = RadikoMotion.color(),
        label = "about_link_underline",
    )
    Row(
        modifier = Modifier
            .height(32.dp)
            .hoverIfSupported(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, role = Role.Button) { openUrl(url) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = text,
            style = playerTextStyle(14, FontWeight.Medium),
            color = palette.info,
            modifier = Modifier.drawBehind {
                val y = size.height - 1.dp.toPx()
                drawLine(underline, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            },
        )
        Icon(PlayerIcons.ExternalLink, contentDescription = null, tint = palette.info, modifier = Modifier.size(13.dp))
    }
}
