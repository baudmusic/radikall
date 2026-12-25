package com.radiko.program

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AreaDayTest {
    private val xml = """<radiko><stations><station id="TBS"><name>TBS</name><progs><date>20261224</date>
        <prog id="2" ft="20261224063000" to="20261224070000" ftl="0630" tol="0700" dur="1800"><title>朝の
            ニュース</title><ts_in_ng>2</ts_in_ng><pfm>-</pfm><img>https://radiko.jp/a.png</img></prog>
        <prog id="1" ft="20261224043000" to="20261224063000" ftl="0430" tol="0630" dur="7200"><title>A &amp; B</title><ts_in_ng>0</ts_in_ng><pfm>山田　太郎</pfm><img></img>
            <genre><personality id="C010"><name>タレント</name></personality><program id="P007"><name>トーク</name></program></genre></prog>
        <prog id="3" ft="20261225040000" to="20261225060000" ftl="2800" tol="3000" dur="7200"><title>放送休止</title><ts_in_ng>0</ts_in_ng><pfm></pfm></prog>
        </progs></station><station id="EMPTY"><name>なし</name><progs></progs></station></stations></radiko>"""

    @Test
    fun programsAreSortedAndCutAtFive() {
        val day = parseAreaDay(xml, "20261224")
        assertEquals(setOf("TBS"), day.keys)
        val (first, second, third) = day.getValue("TBS")
        // 前一天 4:30 开始的，从 5 点算起；最后一档过了第二天 5 点的部分不画。
        assertEquals(listOf(0 to 90, 90 to 120, 1380 to 1440), listOf(first, second, third).map { it.from to it.to })
        assertEquals("A & B", first.entry.title)
        assertEquals("朝の ニュース", second.entry.title)
        assertEquals("TBS@20261224043000", first.key)
    }

    @Test
    fun rightsBreaksAndGenresAreRead() {
        val (first, second, third) = parseAreaDay(xml, "20261224").getValue("TBS")
        assertEquals("P007" to "C010", first.typeCode to first.hostCode)
        assertEquals("" to "", second.typeCode to second.hostCode)
        assertEquals(listOf(true, false), listOf(first, second).map { it.entry.timefreeAvailable })
        assertNull(second.entry.performer)
        assertNull(first.entry.imageUrl)
        assertTrue(third.offAir)
    }

    @Test
    fun anythingElseIsAnEmptyDay() {
        assertEquals(emptyMap(), parseAreaDay("<html>error</html>", "20261224"))
    }
}
