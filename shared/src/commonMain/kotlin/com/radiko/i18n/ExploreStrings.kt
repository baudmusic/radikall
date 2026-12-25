package com.radiko.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.radiko.settings.AppLanguage

/** 全部电台的节目表的文案（五种语言），和 Web 端 timetable/copy.ts 一致。 */
internal class TimetableStrings(private val language: AppLanguage) {
    private fun p(zhCN: String, zhTW: String, en: String, ja: String, ko: String) = language.pick(zhCN, zhTW, en, ja, ko)
    val gridLabel get() = p("全部电台的节目表", "全部電台的節目表", "Timetable of all stations", "全放送局の番組表", "전체 방송국 편성표")
    val dayline get() = p("跳到一天里的哪个时间", "跳到一天裡的哪個時間", "Jump to a time of day", "一日の中の時刻へ移動", "하루 중 시각으로 이동")
    val onlyFavorites get() = p("只看收藏的电台", "只看收藏的電台", "Saved stations only", "お気に入りの放送局だけ", "즐겨찾는 방송국만")
    val noFavorites get() = p("还没有收藏的电台。在播放页右上角点星星就能收藏。", "還沒有收藏的電台。在播放頁右上角點星星就能收藏。", "No saved stations yet. Tap the star on the player page to save one.", "お気に入りの放送局がまだありません。再生画面右上の星で追加できます。", "즐겨찾는 방송국이 없습니다. 재생 화면 오른쪽 위의 별을 눌러 추가하세요.")
    val showAll get() = p("看全部电台", "看全部電台", "Show all stations", "すべての放送局を表示", "전체 방송국 보기")
    val failed get() = p("没拿到这一天的节目表", "沒拿到這一天的節目表", "Couldn’t load this day", "この日の番組表を取得できませんでした", "이 날의 편성표를 불러오지 못했습니다")
    val retry get() = p("再试一次", "再試一次", "Try again", "もう一度", "다시 시도")
    val listenLive get() = p("听直播", "聽直播", "Listen live", "ライブで聴く", "생방송 듣기")
    val listeningLive get() = p("正在听", "正在聽", "Listening", "再生中", "듣는 중")
    val fromStart get() = p("从头听", "從頭聽", "From the start", "最初から", "처음부터")
    val replay get() = p("回听", "回聽", "Replay", "タイムフリー", "다시 듣기")
    val remind get() = p("提醒我", "提醒我", "Remind me", "お知らせ", "알림 받기")
    val reminded get() = p("已设提醒", "已設提醒", "Reminder set", "お知らせ設定済み", "알림 설정됨")
    val detail get() = p("详情", "詳情", "Details", "詳細", "상세")
    val close get() = p("收起", "收起", "Close", "閉じる", "닫기")
    val noReplay get() = p("radiko 不提供这一档的回听", "radiko 不提供這一檔的回聽", "Not available for replay", "タイムフリー対象外", "다시 듣기 미제공")
    val expired get() = p("已过回听期限", "已過回聽期限", "Replay has expired", "聴取期限が過ぎました", "다시 듣기 기간 만료")
    fun until(day: String) = p("能回听到 ${day} 早上 5 点", "能回聽到 ${day} 早上 5 點", "Replay until ${day}, 5 am", "${day} 朝5時まで聴けます", "${day} 오전 5시까지")
    val previous get() = p("这个台的上一档", "這個台的上一檔", "Previous on this station", "この局の前の番組", "이 방송국의 이전 프로그램")
    val next get() = p("这个台的下一档", "這個台的下一檔", "Next on this station", "この局の次の番組", "이 방송국의 다음 프로그램")
}

@Composable
internal fun timetableStrings(): TimetableStrings {
    val language = currentAppLanguage()
    return remember(language) { TimetableStrings(language) }
}

/** 首页的唱片架和特集页的文案，和 Web 端 posters/copy.ts 一致。 */
internal class PosterStrings(private val language: AppLanguage) {
    private fun p(zhCN: String, zhTW: String, en: String, ja: String, ko: String) = language.pick(zhCN, zhTW, en, ja, ko)
    val shelf get() = p("特集", "特集", "Features", "特集", "특집")
    fun pull(name: String) = p("抽出 ${name}", "抽出 ${name}", "Pull out ${name}", "${name} を引き出す", "${name} 꺼내기")
    fun open(name: String) = p("打开 ${name}", "打開 ${name}", "Open ${name}", "${name} を開く", "${name} 열기")
    val putBack get() = p("插回去", "插回去", "Put back", "棚に戻す", "다시 꽂기")
    val missing get() = p("这个特集已经撤下了", "這個特集已經撤下了", "This feature is no longer available", "この特集は公開を終了しました", "이 특집은 종료되었습니다")
    val failed get() = p("没拿到这个特集", "沒拿到這個特集", "Couldn’t load this feature", "特集を取得できませんでした", "특집을 불러오지 못했습니다")
    val retry get() = p("再试一次", "再試一次", "Try again", "もう一度", "다시 시도")
    val resting get() = p("最近没有播出", "最近沒有播出", "Not on air lately", "最近の放送はありません", "최근 방송 없음")
}

@Composable
internal fun posterStrings(): PosterStrings {
    val language = currentAppLanguage()
    return remember(language) { PosterStrings(language) }
}

/** 「按类型找节目」的文案，和 Web 端 genre/copy.ts 一致。 */
internal class GenreStrings(private val language: AppLanguage) {
    private fun p(zhCN: String, zhTW: String, en: String, ja: String, ko: String) = language.pick(zhCN, zhTW, en, ja, ko)
    val byType get() = p("按类型", "按類型", "By genre", "ジャンル", "장르별")
    val byHost get() = p("按主持人", "按主持人", "By host", "出演者", "진행자별")
    val week get() = p("最近 7 天", "最近 7 天", "Past 7 days", "過去7日間", "최근 7일")
    val all get() = p("全部", "全部", "All", "すべて", "전체")
    val close get() = p("收起", "收起", "Close", "閉じる", "접기")
    fun at(index: Int, count: Int) = p("第 ${index} 档，共 ${count} 档", "第 ${index} 檔，共 ${count} 檔", "${index} of ${count}", "${count}番組中 ${index}番目", "${count}개 중 ${index}번째")
    fun airings(count: Int) = p("共 ${count} 期", "共 ${count} 期", "${count} episodes", "全${count}回", "총 ${count}회")
    val none get() = p("这个地区最近 7 天没有这一类能回听的节目", "這個地區最近 7 天沒有這一類能回聽的節目", "Nothing of this kind to replay in this area from the past 7 days", "この地域では過去7日間に聴ける番組がありません", "이 지역에는 최근 7일간 다시 들을 수 있는 프로그램이 없습니다")
    val failed get() = p("没连上 radiko，节目没取到", "沒連上 radiko，節目沒取到", "Could not reach radiko", "radiko に接続できませんでした", "radiko에 연결하지 못했습니다")
    val retry get() = p("再试一次", "再試一次", "Try again", "再試行", "다시 시도")
}

@Composable
internal fun genreStrings(): GenreStrings {
    val language = currentAppLanguage()
    return remember(language) { GenreStrings(language) }
}
