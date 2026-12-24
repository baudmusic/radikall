package com.radiko.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.radiko.settings.AppLanguage
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** 发现页、今日话题、连着听、飙升榜的文案（五种语言），和 Web 端 discover/copy.ts 一致。 */
internal class DiscoverStrings(private val language: AppLanguage) {
    private fun p(zhCN: String, zhTW: String, en: String, ja: String, ko: String) = language.pick(zhCN, zhTW, en, ja, ko)
    private fun plural(count: Int) = if (count == 1) "" else "s"

    /** 不到一分钟写秒，否则写整分钟。 */
    fun length(millis: Long): String = if (millis < 60_000) seconds((millis / 1000.0).roundToInt().coerceAtLeast(1)) else minutes((millis / 60_000.0).roundToInt())
    fun programsAndLength(count: Int, millis: Long) = "${programs(count)} · ${length(millis)}"
    fun clock(millis: Long): String = (millis / 1000.0).roundToLong().coerceAtLeast(0).let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }

    val topicsTitle get() = p("今日话题", "今日話題", "Today's topics", "今日の話題", "오늘의 화제")
    val playAll get() = p("连着听", "連著聽", "Play in a row", "続けて聴く", "이어서 듣기")
    val pause get() = p("暂停", "暫停", "Pause", "一時停止", "일시정지")
    val newsNote get() = p("不算在连着听里", "不算在連著聽裡", "Not included in the queue", "続けて聴くには含みません", "이어서 듣기에는 미포함")
    val onlyNews get() = p("这个话题只在新闻里播到，没有节目在聊", "這個話題只在新聞裡播到，沒有節目在聊", "This topic only came up in news bulletins", "ニュースのみで、番組での話題はありません", "뉴스에서만 다룬 화제입니다")
    val thisPart get() = p("这一段", "這一段", "This part", "このパート", "이 구간")
    val last get() = p("最后一档", "最後一檔", "Last one", "最後の番組", "마지막 프로그램")
    val stay get() = p("留在这一档，接着听整期", "留在這一檔，接著聽整期", "Stay with this program", "この番組をそのまま聴く", "이 프로그램 계속 듣기")
    val next get() = p("接下来", "接下來", "Up next", "このあと", "다음")
    val nextHint get() = p("从早到晚", "從早到晚", "In broadcast order", "放送順", "방송 순서대로")
    val previousProgram get() = p("上一档", "上一檔", "Previous program", "前の番組", "이전 프로그램")
    val nextProgram get() = p("下一档", "下一檔", "Next program", "次の番組", "다음 프로그램")
    val finished get() = p("这个话题听完了", "這個話題聽完了", "That was the last program on this topic", "この話題は以上です", "이 화제를 모두 들었습니다")
    val skipped get() = p("这一档放不了，先听下一档", "這一檔放不了，先聽下一檔", "This program would not play. Skipping to the next one", "再生できないため次の番組へ進みます", "재생할 수 없어 다음 프로그램으로 넘어갑니다")
    val trendTitle get() = p("飙升榜", "飆升榜", "Trending", "急上昇", "급상승")
    fun topicCount(count: Int) = p("${count} 个话题", "${count} 個話題", "${count} topics", "${count}の話題", "화제 ${count}개")
    fun talking(count: Int) = p("${count} 档节目在聊", "${count} 檔節目在聊", "${count} program${plural(count)} talking", "${count}番組で話題", "프로그램 ${count}개에서 이야기")
    fun inNews(count: Int) = p("新闻播了 ${count} 次", "新聞播了 ${count} 次", "${count} news mention${plural(count)}", "ニュース${count}回", "뉴스 ${count}회")
    fun playAllOf(topic: String) = p("连着听 ${topic}", "連著聽 ${topic}", "Play in a row: ${topic}", "続けて聴く：${topic}", "이어서 듣기: ${topic}")
    fun playFrom(program: String) = p("从 ${program} 开始连着听", "從 ${program} 開始連著聽", "Play in a row from ${program}", "${program} から続けて聴く", "${program}부터 이어서 듣기")
    fun afterMidnight(day: String) = p("过了零点 · ${day}", "過了零點 · ${day}", "After midnight · ${day}", "深夜0時すぎ・${day}", "자정 이후 · ${day}")
    fun newsFold(count: Int) = p("新闻里也播了 ${count} 次", "新聞裡也播了 ${count} 次", "Also in ${count} news bulletin${plural(count)}", "ニュースでも${count}回", "뉴스에서도 ${count}회")
    fun left(count: Int, millis: Long) = p("后面还有 ${count} 档 · ${length(millis)}", "後面還有 ${count} 檔 · ${length(millis)}", "${count} more · ${length(millis)}", "残り${count}番組・${length(millis)}", "${count}개 남음 · ${length(millis)}")
    fun highlightsOf(program: String) = p("${program} 的看点", "${program} 的看點", "Highlights of ${program}", "${program} の聴きどころ", "${program} 하이라이트")
    private fun minutes(count: Int) = p("${count} 分钟", "${count} 分鐘", "${count} min", "${count}分", "${count}분")
    private fun seconds(count: Int) = p("${count} 秒", "${count} 秒", "${count} s", "${count}秒", "${count}초")
    fun programs(count: Int) = p("${count} 档节目", "${count} 檔節目", "${count} program${plural(count)}", "${count}番組", "프로그램 ${count}개")
    /** 一天的谱：早上 5 点、12 点、18 点、24 点、第二天 5 点。 */
    val axis: List<String> get() = p("早上 5 点|12 点|18 点|24 点|5 点", "早上 5 點|12 點|18 點|24 點|5 點", "5 am|Noon|6 pm|Midnight|5 am", "朝5時|12時|18時|24時|5時", "오전 5시|12시|18시|24시|5시").split("|")
}

@Composable
internal fun discoverStrings(): DiscoverStrings {
    val language = currentAppLanguage()
    return remember(language) { DiscoverStrings(language) }
}
