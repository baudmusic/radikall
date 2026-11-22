@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.radiko.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVURLAsset
import platform.Foundation.NSURL

/**
 * 回听暂时用 [RadioPlayer] 的默认实现占位：[playbackDateTime] 一直是 null、不发播完和失败事件。
 * 所以回听能放，但位置不会自己往前走（暂停后继续会回到上次 seek 的地方），播完也不会停在结尾。
 * 第 5 步再补：位置用 AVPlayerItem.currentDate()（来自 PROGRAM-DATE-TIME），
 * 播完用 AVPlayerItemDidPlayToEndTimeNotification，失败用 AVPlayerItemFailedToPlayToEndTimeNotification。
 */
class IOSAvRadioPlayer : RadioPlayer {
    private val playbackState = MutableStateFlow(false)
    override val isPlaying: StateFlow<Boolean> = playbackState

    private var player: AVPlayer? = null

    override suspend fun play(request: StreamPlaybackRequest) {
        stop()

        val url = NSURL(string = request.streamUrl)
            ?: error("Invalid stream URL: ${request.streamUrl}")
        val assetOptions = request.headers.takeIf { it.isNotEmpty() }?.let { headers ->
            mapOf<Any?, Any>("AVURLAssetHTTPHeaderFieldsKey" to headers)
        }
        val asset = if (assetOptions == null) {
            AVURLAsset(uRL = url)
        } else {
            AVURLAsset(uRL = url, options = assetOptions)
        }
        val item = AVPlayerItem(asset = asset)
        val avPlayer = AVPlayer(playerItem = item)
        avPlayer.automaticallyWaitsToMinimizeStalling = true
        avPlayer.play()

        player = avPlayer
        playbackState.value = true
    }

    override fun updateMetadata(station: com.radiko.station.Station, program: com.radiko.station.ProgramEntry?) {
        // Lock screen metadata and remote controls can be layered on once device signing is available.
    }

    override fun stop() {
        player?.pause()
        player?.replaceCurrentItemWithPlayerItem(null)
        player = null
        playbackState.value = false
    }
}
