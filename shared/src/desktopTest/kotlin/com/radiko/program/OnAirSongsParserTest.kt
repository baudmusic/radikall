package com.radiko.program

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OnAirSongsParserTest {
    // 按 api.radiko.jp/music/api/v1/noas/{station}/latest 的真实结构裁剪；故意不按时间排序，验证会从新到旧排。
    private val json = """
        {
          "data": [
            {
              "title": "W1000",
              "artist_name": "TOHJI， SKRILLEX &amp; MECHATOK",
              "displayed_start_time": "2026-11-22T13:15:00+09:00",
              "music": { "image": { "large": "https://example.com/large.jpg", "small": "https://example.com/small.jpg" } }
            },
            {
              "title": "ｕｍｂｒｅｌｌａ　（Ａｌｂｕｍ　Ｖｅｒｓｉｏｎ）",
              "artist": { "name": "Ｍｒｓ．　ＧＲＥＥＮ　ＡＰＰＬＥ" },
              "displayed_start_time": "2026-11-22T14:34:00+09:00"
            },
            {
              "title": "花束",
              "artist_name": "サンボマスターとアイナ　ジ　エンド",
              "displayed_start_time": "2026-11-22T13:40:00+09:00",
              "music": { "image": { "medium": "https://example.com/medium.jpg" } }
            },
            { "title": "no stamp", "artist_name": "skipped" }
          ]
        }
    """.trimIndent()

    @Test
    fun parsesSongsNewestFirst() {
        val songs = parseOnAirSongs(json)

        assertEquals(
            listOf("2026-11-22T14:34:00+09:00", "2026-11-22T13:40:00+09:00", "2026-11-22T13:15:00+09:00"),
            songs.map { it.stampDate },
        )
        assertNull(songs[0].imageUrl)
        assertEquals("https://example.com/medium.jpg", songs[1].imageUrl)
        assertEquals("https://example.com/large.jpg", songs[2].imageUrl)
    }

    @Test
    fun decodesEntitiesAndNarrowsFullwidthText() {
        val songs = parseOnAirSongs(json)

        assertEquals("TOHJI, SKRILLEX & MECHATOK", songs[2].artist)
        assertEquals("umbrella (Album Version)", songs[0].title)
        assertEquals("Mrs. GREEN APPLE", songs[0].artist)
        assertEquals("サンボマスターとアイナ　ジ　エンド", songs[1].artist)
    }

    @Test
    fun returnsEmptyListWithoutData() {
        assertEquals(emptyList(), parseOnAirSongs("""{"status":"ok"}"""))
    }
}
