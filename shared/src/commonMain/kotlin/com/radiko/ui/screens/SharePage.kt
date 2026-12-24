package com.radiko.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.compose.asPainter
import coil3.request.ImageRequest
import com.radiko.i18n.savedStrings
import com.radiko.platform.PlatformShare
import com.radiko.platform.drawable
import com.radiko.program.ProgramStatus
import com.radiko.program.broadcastDayKey
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.replayExpiresAt
import com.radiko.program.statusAt
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.share.officialLink
import com.radiko.share.shareLink
import com.radiko.station.StationRegistry
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.Clock
import org.jetbrains.compose.resources.painterResource
import radiko_app.shared.generated.resources.Res
import radiko_app.shared.generated.resources.logo3

private enum class ShareFrom { Now, About, Program }

private suspend fun loadPainter(context: PlatformContext, url: String?): Painter? = url?.let {
    withTimeoutOrNull(8_000) { SingletonImageLoader.get(context).execute(ImageRequest.Builder(context).data(it).drawable().build()).image?.asPainter(context) }
}

/** 分享面板（canvas「① 点播放页右上角的分享」）：先看到要发出去的那张图，选从哪里开始，复制链接或保存图片。 */
@Composable
internal fun SharePage(moment: Moment) {
    val copy = savedStrings()
    val palette = radikoPalette()
    val haptic = rememberTouchHaptic()
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val program = moment.program
    val about = moment.about
    val start = parseTokyoCompactTimestamp(program.startAt) ?: moment.at
    val end = parseTokyoCompactTimestamp(program.endAt) ?: (moment.at + 1.seconds)
    val options = buildList {
        if (about == null || abs((moment.at - about.start).inWholeMilliseconds) > 1_000) add(ShareFrom.Now)
        if (about != null) add(ShareFrom.About)
        if (abs((moment.at - start).inWholeMilliseconds) > 1_000) add(ShareFrom.Program)
    }
    var from by remember { mutableStateOf(if (about is MomentAbout.Song) ShareFrom.About else options.first()) }
    val at = when (from) {
        ShareFrom.Program -> start
        ShareFrom.About -> maxOf(start, about?.start ?: moment.at)
        ShareFrom.Now -> moment.at
    }
    val link = shareLink(program.stationId, at)
    val stamp = tokyoCompactTimestamp(at)
    val clock = calendarClock(stamp)
    val live = program.statusAt(Clock.System.now()) == ProgramStatus.OnAir
    val station = StationRegistry.getStation(program.stationId)?.name ?: program.stationId
    val (day) = dayAndClock(stamp)
    val date = "${stamp.take(4)}/$day"

    val context = LocalPlatformContext.current
    val measurer = rememberTextMeasurer()
    val font = MaterialTheme.typography.bodyMedium.fontFamily
    val logo = painterResource(Res.drawable.logo3)
    val scanText = copy.scanToListen
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(link, program.imageUrl, program.title, from) {
        val subject = about.takeIf { from != ShareFrom.Program }
        try {
            image = coroutineScope {
                val chapters = async {
                    // 分段只用来画图上那一条。
                    if (live) null else runCatching { RadikoAppGraph.contentRepository.chapters(program.stationId, program.startAt) }.onFailure { if (it is CancellationException) throw it }.getOrNull()
                }
                val picture = async { loadPainter(context, program.imageUrl) }
                val art = async {
                    when (subject) {
                        is MomentAbout.Song -> loadPainter(context, subject.song.imageUrl ?: RadikoAppGraph.songCovers.known(subject.song))
                        is MomentAbout.Part -> loadPainter(context, subject.imageUrl)
                        null -> null
                    }
                }
                val card = ShareCard(
                    link = link,
                    picture = picture.await(),
                    time = clock,
                    date = date,
                    stationName = station,
                    breaks = chapterBreaks(program, chapters.await()),
                    at = ((at - start) / (end - start)).toFloat(),
                    title = when (subject) {
                        is MomentAbout.Song -> subject.song.title
                        is MomentAbout.Part -> subject.title
                        null -> program.title
                    },
                    subtitle = when (subject) {
                        is MomentAbout.Song -> subject.song.artist
                        is MomentAbout.Part -> subject.who
                        null -> program.performer.orEmpty()
                    },
                    song = (subject as? MomentAbout.Song)?.song,
                    art = art.await(),
                    logo = logo,
                    scanText = scanText,
                    font = font,
                )
                withContext(Dispatchers.Default) { drawShareCard(card, measurer) }
            }
            failed = false
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.widthIn(max = 283.dp).fillMaxWidth().aspectRatio(0.75f).clip(RoundedCornerShape(10.dp)).background(Color(0xFFFFFFFB)).border(1.dp, palette.line, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            image?.let { Image(it, contentDescription = "$clock ${program.title}", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().appear()) }
            if (failed && image == null) Text(copy.imageFailed, style = playerTextStyle(13), color = Color(0xFF656765), textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
        }
    }
    if (options.size > 1) {
        Box(modifier = Modifier.fillMaxWidth().padding(top = 22.dp), contentAlignment = Alignment.Center) {
            SegmentedPills(
                options = options,
                selected = from,
                onSelect = {
                    haptic()
                    from = it
                },
                label = copy.startFrom,
                text = {
                    when (it) {
                        ShareFrom.Now -> copy.startNow
                        ShareFrom.About -> if (about is MomentAbout.Song) copy.startSong else copy.startPart
                        ShareFrom.Program -> copy.startProgram
                    }
                },
            )
        }
    }
    val until = replayExpiresAt(program.startAt)?.let { broadcastDayKey(tokyoCompactTimestamp(it)) }?.let { "${it.substring(4, 6).toInt()}/${it.substring(6, 8)}" }.orEmpty()
    Text(
        if (program.timefreeAvailable) copy.shareNote("$clock:${stamp.substring(12, 14)}", copy.until(until)) else copy.shareLiveNote,
        style = playerTextStyle(12, lineHeight = 1.5f),
        color = palette.ink2,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    )

    var done by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(done) {
        if (done == null) return@LaunchedEffect
        delay(1_800)
        done = null
    }
    fun copyLink(text: String) {
        haptic()
        clipboard.setText(AnnotatedString(text))
        done = text
    }
    Row(modifier = Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        WideButton(PlayerIcons.Link, if (done == link) copy.copied else copy.copyLink, primary = true, modifier = Modifier.weight(1f)) { copyLink(link) }
        WideButton(PlayerIcons.Picture, copy.saveImage, primary = false, enabled = image != null, modifier = Modifier.weight(1f)) {
            haptic()
            val picture = image ?: return@WideButton
            scope.launch {
                val png = withContext(Dispatchers.Default) { PlatformShare.png(picture) }
                runCatching { PlatformShare.saveImage(png, "radikall-${program.stationId}-$stamp.png") }
            }
        }
    }
    val official = officialLink(program.stationId, at)
    Box(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
        TextLink(if (done == official) copy.copied else copy.officialLink, height = 44.dp) { copyLink(official) }
    }
}

/** 卡片底部并排的大按钮。 */
@Composable
private fun WideButton(icon: ImageVector, text: String, primary: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = radikoPalette()
    val interaction = remember { MutableInteractionSource() }
    val scale = animatedPressScale(interaction, hoverScale = 1.01f, pressScale = 0.97f, enabled = enabled)
    val shape = RoundedCornerShape(23.dp)
    val ink = if (primary) palette.page else palette.ink
    Row(
        modifier = modifier
            .height(46.dp)
            .scaled(scale)
            .alpha(if (enabled) 1f else 0.45f)
            .then(if (primary) Modifier.background(palette.ink, shape) else Modifier.border(1.dp, palette.lineStrong, shape))
            .hoverIfSupported(interaction)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(17.dp))
        Text(text, style = playerTextStyle(15, FontWeight.SemiBold), color = ink, maxLines = 1)
    }
}
