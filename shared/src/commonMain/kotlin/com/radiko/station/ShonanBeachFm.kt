package com.radiko.station

const val SHONAN_BEACH_FM_ID = "SHONAN-BEACH-FM"

/** 湘南ビーチFM（78.9MHz，逗子・葉山）。不是 radiko 的台，只放进特供版（见 StationRegistry）。 */
val shonanBeachFm = Station(
    id = SHONAN_BEACH_FM_ID,
    name = "湘南ビーチFM",
    areaIds = listOf("JP14"),
    liveUrl = "https://shonanbeachfm.out.airtime.pro/shonanbeachfm_a",
    customLogoUrl = "https://www.beachfm.co.jp/wp-content/themes/welcart_basic-voll-beachfm/img/common/sp_logo.png",
)
