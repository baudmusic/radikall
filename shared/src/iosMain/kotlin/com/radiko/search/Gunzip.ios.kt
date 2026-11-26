package com.radiko.search

/** iOS 原生版已经不做了（iPhone 用网页版）；这里不解压，排行榜在 iOS 上拿不到也不影响别的。 */
internal actual fun gunzipIfNeeded(bytes: ByteArray): ByteArray = bytes
