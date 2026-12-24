package com.radiko.translate

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.radiko.i18n.currentAppLanguage
import com.radiko.i18n.pick
import com.radiko.settings.AppLanguage
import com.radiko.subtitles.TranslateKind
import com.radiko.subtitles.engine.ProblemKind

/** 就地翻译的文案（五种语言），和 Web 端 translate/copy.ts 一致。 */
internal class TranslateStrings(private val language: AppLanguage) {
    private fun p(zhCN: String, zhTW: String, en: String, ja: String, ko: String) = language.pick(zhCN, zhTW, en, ja, ko)

    fun kind(kind: TranslateKind): String = when (kind) {
        TranslateKind.Timeline -> p("时间轴摘要", "時間軸摘要", "Timeline", "タイムライン", "타임라인")
        TranslateKind.About -> p("节目详情", "節目詳情", "Program details", "番組情報", "프로그램 정보")
        TranslateKind.Bio -> p("人物简介", "人物簡介", "Bios", "プロフィール", "인물 소개")
        TranslateKind.Discover -> p("话题和看点", "話題和看點", "Topics and highlights", "話題と聴きどころ", "화제와 하이라이트")
        TranslateKind.Episode -> p("每一期的介绍", "每一期的介紹", "Episodes", "各回の紹介", "회차 소개")
    }

    private fun problem(problem: ProblemKind): String = when (problem) {
        ProblemKind.NoKey -> needKey
        ProblemKind.Key -> p("key 无效，请在设置里检查", "key 無效，請在設定裡檢查", "the key does not work. Check it in Settings", "キーが無効です", "키가 유효하지 않습니다")
        ProblemKind.Balance -> p("账户余额不足", "帳戶餘額不足", "your account is out of credit", "残高不足です", "계정 잔액이 부족합니다")
        ProblemKind.Limit -> p("请求太频繁，过一会再试", "請求太頻繁，過一會再試", "too many requests. Try again shortly", "リクエストが多すぎます", "요청이 너무 많습니다")
        ProblemKind.Rejected -> p("服务不接受请求，请检查设置里的模型", "服務不接受請求，請檢查設定裡的模型", "the service rejected the request. Check the model in Settings", "リクエストが拒否されました", "요청이 거부되었습니다")
        ProblemKind.Network -> p("网络连不上", "網路連不上", "could not connect", "接続できません", "연결할 수 없습니다")
        ProblemKind.Other -> p("服务出错了，过一会再试", "服務出錯了，過一會再試", "the service had an error. Try again shortly", "サービスエラーです", "서비스 오류입니다")
    }

    /** 圆按钮里的字。 */
    val badge get() = p("译", "譯", "EN", "訳", "역")
    fun autoLabel(kind: TranslateKind) = kind(kind).let { p("自动翻译$it", "自動翻譯$it", "Translate automatically: $it", "${it}を自動翻訳", "$it 자동 번역") }
    fun autoOn(kind: TranslateKind) = kind(kind).let { p("$it：以后自动翻译", "$it：以後自動翻譯", "$it: now translated automatically", "$it：自動翻訳オン", "$it: 자동 번역 켜짐") }
    fun autoOff(kind: TranslateKind) = kind(kind).let { p("$it：以后显示日文", "$it：以後顯示日文", "$it: now shown in Japanese", "$it：自動翻訳オフ", "$it: 일본어로 표시") }
    val needKey get() = p("填好 key 就能翻译", "填好 key 就能翻譯", "Add a key to translate", "キーを入力すると翻訳できます", "키를 입력하면 번역할 수 있습니다")
    fun failed(kind: ProblemKind) = problem(kind).let { p("没翻成：$it", "沒翻成：$it", "Not translated: $it", "翻訳できませんでした：$it", "번역하지 못했습니다: $it") }
    val translate get() = p("翻译", "翻譯", "Translate", "翻訳", "번역")
    val translating get() = p("翻译中…", "翻譯中…", "Translating…", "翻訳中…", "번역 중…")
    val original get() = p("原文", "原文", "Original", "原文", "원문")
    val translated get() = p("译文", "譯文", "Translation", "訳文", "번역문")

    val readFull get() = p("读全文", "讀全文", "Read in full", "全文を読む", "전체 읽기")
    val textLanguage get() = p("译文还是原文", "譯文還是原文", "Translation or original", "訳文と原文", "번역문 또는 원문")

    // ───────────── 节目主页 ─────────────

    val programHome get() = p("节目主页", "節目主頁", "Program page", "番組ページ", "프로그램 페이지")
    val officialSite get() = p("官网", "官網", "Website", "公式サイト", "공식 사이트")
    val contact get() = p("投稿", "投稿", "Contact", "投稿フォーム", "사연 보내기")
    val remindEvery get() = p("每期提醒", "每期提醒", "Remind me", "毎回お知らせ", "매회 알림")
    val episodes get() = p("每一期", "每一期", "Episodes", "放送回", "회차")
    val episodesHint get() = p("过去 7 天的能回听", "過去 7 天的能回聽", "Past 7 days can be replayed", "過去7日間はタイムフリーで", "최근 7일은 다시 듣기 가능")
    val notYet get() = p("还没播", "還沒播", "Coming up", "放送予定", "방송 예정")
    val recentSongs get() = p("最近放过的歌", "最近放過的歌", "Recently played songs", "最近かかった曲", "최근 나온 노래")
    fun remindAt(at: String) = p("$at 播出时提醒我", "$at 播出時提醒我", "Remind me on $at", "$at の放送をお知らせ", "$at 방송 알림")
    fun playFrom(time: String, what: String) = p("从 $time 开始听 $what", "從 $time 開始聽 $what", "Play from $time: $what", "$time から再生：$what", "${time}부터 듣기: $what")
    val peopleTitle get() = p("人物", "人物", "People", "出演者", "인물")

    // ───────────── 设置 ─────────────

    val autoTitle get() = p("自动翻译", "自動翻譯", "Translate automatically", "自動翻訳", "자동 번역")
    val autoHint get() = p("和页面上的「译」是同一个开关", "和頁面上的「譯」是同一個開關", "Same switches as the round EN buttons on the pages", "", "화면의 ‘역’ 버튼과 같은 스위치입니다")
}

@Composable
internal fun translateStrings(): TranslateStrings {
    val language = currentAppLanguage()
    return remember(language) { TranslateStrings(language) }
}
