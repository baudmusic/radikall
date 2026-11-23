package com.radiko.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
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
import com.radiko.ui.theme.NipponColors
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import org.jetbrains.compose.resources.painterResource
import radiko_app.shared.generated.resources.Res
import radiko_app.shared.generated.resources.logo

private data class DropdownOption<T>(
    val label: String,
    val value: T,
)

/** 设置的各节，按这个顺序排；左边目录也是这个顺序。 */
private enum class SettingsSectionId { Language, Region, Playback, Timer, Network, Appearance, Desktop, General, About }

/** 右边内容一栏最宽多少；左边目录多宽。 */
private val SettingsContentMaxWidth = 760.dp
private val SettingsSidebarWidth = 260.dp

/**
 * 设置。版式见 canvas「设置 · 桌面（左侧目录）」，和播放页、节目表同一套写法：
 * - 桌面宽屏（≥980dp）：左边固定目录（点了右边滚到那一节），右边每节一个标题和一句说明，下面一块面板，一行一项：左说明，右控件。
 * - 手机：顶栏是返回箭头加「设置」，各节从上往下排，样式相同；放不下的分段按钮换到说明下面一行。
 * - 只有一层框，不再卡里套卡；鼠标悬停只改控件自己的颜色，整行没有灰底。
 * - 2–5 个选项用分段按钮（选中是白底浮起）；开关自己画（关是中性灰，开是韓紅花）；下拉框是细边框方块。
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
    val sections = buildList {
        add(SettingsSectionId.Language to strings.languageSectionTitle)
        add(SettingsSectionId.Region to strings.regionSectionTitle)
        add(SettingsSectionId.Playback to strings.playbackSectionTitle)
        add(SettingsSectionId.Timer to strings.timerSectionTitle)
        if (!isDesktop) add(SettingsSectionId.Network to strings.networkSectionTitle)
        add(SettingsSectionId.Appearance to strings.appearanceSectionTitle)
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
                Column(modifier = contentModifier, verticalArrangement = Arrangement.spacedBy(40.dp)) {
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
                                    cacheClearMessage = strings.cacheClearMessage(PlatformRuntimeInfo.clearCaches())
                                },
                            )
                        }
                    }
                }
            }

            if (wide) {
                Row(modifier = Modifier.fillMaxSize()) {
                    SettingsSidebar(
                        title = strings.settingsTitle,
                        backLabel = strings.back,
                        onBack = onBack,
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
                                .widthIn(max = SettingsContentMaxWidth)
                                .fillMaxWidth()
                                .padding(start = 56.dp, end = 56.dp, top = 32.dp, bottom = 48.dp),
                        )
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    SettingsTopBar(title = strings.settingsTitle, backLabel = strings.back, onBack = onBack)
                    HorizontalDivider(thickness = 1.dp, color = palette.line)
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scroll)
                            .navigationBarsPadding(),
                    ) {
                        content(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp))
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
                            val modes = listOf(AppThemeMode.SYSTEM, AppThemeMode.LIGHT, AppThemeMode.DARK)
                            SettingsSegmented(
                                options = listOf(
                                    strings.followSystem to (settingsState.themeMode == AppThemeMode.SYSTEM),
                                    strings.lightTheme to (settingsState.themeMode == AppThemeMode.LIGHT),
                                    strings.darkTheme to (settingsState.themeMode == AppThemeMode.DARK),
                                ),
                                onSelect = { index -> settingsRepository.updateThemeMode(modes[index]) },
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
                listOf(
                    {
                        SettingsRow(
                            title = "",
                            subtitle = strings.aboutBody(PlatformRuntimeInfo.versionName),
                            leading = {
                                // logo.png 是透明底上的白色单色图：按正文颜色重新上色，浅色模式是墨色、深色模式是白練。
                                Image(
                                    painter = painterResource(Res.drawable.logo),
                                    contentDescription = null,
                                    colorFilter = ColorFilter.tint(palette.ink),
                                    modifier = Modifier.size(48.dp),
                                )
                            },
                        ) {}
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

/** 手机顶栏：返回箭头加「设置」，和节目表的顶栏一样。 */
@Composable
private fun SettingsTopBar(title: String, backLabel: String, onBack: () -> Unit) {
    val palette = radikoPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 24.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BackButton(label = backLabel, onClick = onBack)
        Text(title, style = playerTextStyle(17, FontWeight.SemiBold), color = palette.ink)
    }
}

@Composable
private fun BackButton(label: String, onClick: () -> Unit) {
    val palette = radikoPalette()
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(PlayerIcons.ChevronLeft, contentDescription = null, tint = palette.ink, modifier = Modifier.size(22.dp))
    }
}

/** 桌面左边的目录：返回 + 「设置」，下面每节一项，当前那一节浅底加粗。 */
@Composable
private fun SettingsSidebar(
    title: String,
    backLabel: String,
    onBack: () -> Unit,
    items: List<Pair<SettingsSectionId, String>>,
    current: SettingsSectionId,
    onSelect: (SettingsSectionId) -> Unit,
) {
    val palette = radikoPalette()
    Column(
        modifier = Modifier
            .width(SettingsSidebarWidth)
            .fillMaxHeight()
            .background(palette.surfaceSunken)
            .drawBehind {
                drawLine(
                    color = palette.line,
                    start = Offset(size.width - 0.5f, 0f),
                    end = Offset(size.width - 0.5f, size.height),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.height(52.dp).padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            BackButton(label = backLabel, onClick = onBack)
            Text(title, style = playerTextStyle(17, FontWeight.SemiBold), color = palette.ink)
        }
        items.forEach { (id, label) ->
            val interactionSource = remember { MutableInteractionSource() }
            val hovered by interactionSource.collectIsHoveredAsState()
            val selected = id == current
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) palette.ink.copy(alpha = 0.07f) else Color.Transparent)
                    .hoverable(interactionSource)
                    .clickable(interactionSource = interactionSource, indication = null, role = Role.Tab) { onSelect(id) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = label,
                    style = playerTextStyle(14, if (selected) FontWeight.SemiBold else FontWeight.Medium),
                    color = if (selected || hovered) palette.ink else palette.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 一节：标题（20）、一句说明，下面是面板。 */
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
        Column(modifier = Modifier.fillMaxWidth().padding(top = 14.dp), content = content)
    }
}

/** 一块面板：细边框、圆角 12，行与行之间一条细线。只有这一层框。 */
@Composable
private fun SettingsPanel(rows: List<@Composable () -> Unit>) {
    val palette = radikoPalette()
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.page, shape)
            .border(1.dp, palette.line, shape),
    ) {
        rows.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(thickness = 1.dp, color = palette.line)
            row()
        }
    }
}

/**
 * 一行一项：左边标题和说明，右边控件。没有悬停灰底。
 * [stacked]：手机上放不下的控件（分段按钮、长下拉框）换到说明下面一行，可以左右滑。
 */
@Composable
private fun SettingsRow(
    title: String,
    subtitle: String = "",
    stacked: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    control: @Composable () -> Unit,
) {
    val palette = radikoPalette()
    val copy: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (title.isNotBlank()) {
                Text(title, style = playerTextStyle(15, FontWeight.Medium), color = palette.ink)
            }
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = playerTextStyle(13, lineHeight = 1.55f), color = palette.ink2)
            }
        }
    }
    if (stacked) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            copy(Modifier.fillMaxWidth())
            Box(modifier = Modifier.horizontalScroll(rememberScrollState())) { control() }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            leading?.invoke()
            copy(Modifier.weight(1f))
            control()
        }
    }
}

/** 分段按钮：浅灰底槽里一排选项，选中的是白底浮起、字加粗。 */
@Composable
private fun SettingsSegmented(
    options: List<Pair<String, Boolean>>,
    onSelect: (Int) -> Unit,
) {
    val palette = radikoPalette()
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(palette.ink.copy(alpha = 0.07f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { index, (label, selected) ->
            val interactionSource = remember { MutableInteractionSource() }
            val hovered by interactionSource.collectIsHoveredAsState()
            val shape = RoundedCornerShape(7.dp)
            Box(
                modifier = Modifier
                    .height(30.dp)
                    .then(
                        if (selected) {
                            Modifier
                                .shadow(1.dp, shape)
                                .background(if (palette.isDark) palette.ink.copy(alpha = 0.16f) else palette.page, shape)
                                .border(1.dp, palette.line, shape)
                        } else {
                            Modifier
                        },
                    )
                    .clip(shape)
                    .hoverable(interactionSource)
                    .selectable(
                        selected = selected,
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.RadioButton,
                        onClick = { onSelect(index) },
                    )
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = playerTextStyle(13, if (selected) FontWeight.SemiBold else FontWeight.Medium),
                    color = if (selected || hovered) palette.ink else palette.ink2,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 开关：关是中性灰，开是韓紅花，白色圆钮；没有悬停光圈。 */
@Composable
private fun SettingsSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
) {
    val palette = radikoPalette()
    val track by animateColorAsState(
        targetValue = if (checked) palette.accent else palette.ink.copy(alpha = if (palette.isDark) 0.3f else 0.2f),
        label = "settings_switch_track",
    )
    val thumbOffset by animateDpAsState(targetValue = if (checked) 18.dp else 2.dp, label = "settings_switch_thumb")
    Box(
        modifier = Modifier
            .size(width = 40.dp, height = 24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(track)
            .toggleable(
                value = checked,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .semantics { contentDescription = label },
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset, y = 2.dp)
                .size(20.dp)
                .shadow(1.dp, CircleShape)
                .background(NipponColors.Gofun, CircleShape),
        )
    }
}

/** 细边框的小按钮（如「清除」）。 */
@Composable
private fun SettingsButton(text: String, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(shape)
            .border(1.dp, if (hovered) palette.lineHover else palette.lineStrong, shape)
            .hoverable(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = playerTextStyle(13, FontWeight.Medium), color = palette.ink)
    }
}

/** 下拉框：细边框方块，右边一个小箭头；点开是菜单。 */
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
    val shape = RoundedCornerShape(8.dp)
    Box {
        Row(
            modifier = Modifier
                .widthIn(min = minWidth)
                .height(36.dp)
                .clip(shape)
                .border(1.dp, if (hovered) palette.lineHover else palette.lineStrong, shape)
                .hoverable(interactionSource)
                .clickable(interactionSource = interactionSource, indication = null, role = Role.DropdownList) { expanded = true }
                .padding(start = 12.dp, end = 10.dp),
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
            containerColor = MaterialTheme.colorScheme.surface,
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
            .background(palette.surfaceSunken, RoundedCornerShape(8.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

/** 关于里的一块：标题、说明，后面跟着链接（打开浏览器）和小字。 */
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
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text = label, style = playerTextStyle(15, FontWeight.Medium), color = labelColor)
        Text(text = body, style = playerTextStyle(13, lineHeight = 1.7f), color = palette.ink2)
        if (links.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                links.forEach { (text, url) ->
                    TextAction(
                        text = text,
                        onClick = { openUrl(url) },
                        icon = PlayerIcons.ExternalLink,
                        height = 32.dp,
                    )
                }
            }
        }
        footnote?.let {
            Text(text = it, style = playerTextStyle(12, lineHeight = 1.6f), color = palette.ink2, modifier = Modifier.padding(top = 6.dp))
        }
    }
}
