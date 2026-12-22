package com.radiko.subtitles.engine

/**
 * 解一串 AAC 帧，左右平均成单声道。只给找停顿和音乐识别用，送转写的是原始 AAC。
 * 用 JAAD（纯 Java）解 AAC-LC 那一层：radiko 是 24 kHz，高频重建（SBR）不解，5 分钟音频桌面上约 0.4 s。
 * JAAD 解不了用了噪声替代（PNS）的流，会变成静音；radiko 的流没有用
 * （12-22 抽了 23 个台各一分钟，逐秒和 ffmpeg 比，电平都差不到 1.5 dB）。
 */
internal expect fun decodeAac(config: AacConfig, frames: List<AacFrame>): Pcm
