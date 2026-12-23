package com.radiko.subtitles

/**
 * 开直播字幕时，播放器比最新的分片晚多少秒播。一段话要等到停顿才能送去转写，用标注过的 90 分钟广播按「每 5 秒来一个分片」模拟，
 * 从段首到能送出去一般 16–17 秒、最长约 21 秒，转写和翻译再要一两秒（12-22，spec 第 5 节）。平时播放器晚 15 秒。
 */
internal const val LIVE_DELAY_SEC = 30

/** 字幕引擎自己取的媒体列表要多长：网络卡一阵、从后台回来，要的音频也还在里面。 */
internal const val LIVE_LIST_SEC = 90
