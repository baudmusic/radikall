package com.radiko.subtitles.engine

/** 没有原生 iOS 版（苹果用户用网页版），字幕也就不会开到这里。 */
internal actual fun decodeAac(config: AacConfig, frames: List<AacFrame>): Pcm = throw UnsupportedOperationException("Subtitles are not available on iOS")
