package com.radiko.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.radiko.content.ChapterKind
import com.radiko.settings.AppLanguage
import com.radiko.station.ALL_AREAS_ID
import com.radiko.station.PrefectureData
import com.radiko.station.StationCoverage
import com.radiko.station.StationSection
import com.radiko.station.StationSectionKind
import kotlinx.datetime.DayOfWeek

object AppLocalizer {
    private val cache = mutableMapOf<AppLanguage, AppStrings>()

    fun strings(language: AppLanguage): AppStrings = cache.getOrPut(language) {
        AppStrings(language)
    }

    fun resolveLanguageTag(languageTag: String?): AppLanguage {
        val normalized = languageTag.orEmpty().lowercase()
        return when {
            normalized.startsWith("zh-hant") ||
                normalized.contains("-tw") ||
                normalized.contains("-hk") ||
                normalized.contains("-mo") -> AppLanguage.TRADITIONAL_CHINESE
            normalized.startsWith("zh") -> AppLanguage.SIMPLIFIED_CHINESE
            normalized.startsWith("ja") -> AppLanguage.JAPANESE
            normalized.startsWith("ko") -> AppLanguage.KOREAN
            normalized.startsWith("en") -> AppLanguage.ENGLISH
            else -> AppLanguage.ENGLISH
        }
    }
}

private val LocalAppStrings = staticCompositionLocalOf {
    AppLocalizer.strings(AppLanguage.ENGLISH)
}
private val LocalAppLanguage = staticCompositionLocalOf { AppLanguage.ENGLISH }

@Composable
fun ProvideAppLocalization(
    language: AppLanguage,
    content: @Composable () -> Unit,
) {
    val strings = remember(language) { AppLocalizer.strings(language) }
    CompositionLocalProvider(
        LocalAppLanguage provides language,
        LocalAppStrings provides strings,
        content = content,
    )
}

@Composable
fun appStrings(): AppStrings = LocalAppStrings.current

@Composable
fun currentAppLanguage(): AppLanguage = LocalAppLanguage.current

/** 五种语言里挑一种。 */
internal fun AppLanguage.pick(simplifiedChinese: String, traditionalChinese: String, english: String, japanese: String, korean: String): String = when (this) {
    AppLanguage.SIMPLIFIED_CHINESE -> simplifiedChinese
    AppLanguage.TRADITIONAL_CHINESE -> traditionalChinese
    AppLanguage.ENGLISH -> english
    AppLanguage.JAPANESE -> japanese
    AppLanguage.KOREAN -> korean
}

private data class LocalizedText(
    val simplifiedChinese: String,
    val traditionalChinese: String,
    val english: String,
    val japanese: String,
    val korean: String,
) {
    fun value(language: AppLanguage): String = when (language) {
        AppLanguage.SIMPLIFIED_CHINESE -> simplifiedChinese
        AppLanguage.TRADITIONAL_CHINESE -> traditionalChinese
        AppLanguage.ENGLISH -> english
        AppLanguage.JAPANESE -> japanese
        AppLanguage.KOREAN -> korean
    }

    fun allValues(): List<String> = listOf(simplifiedChinese, traditionalChinese, english, japanese, korean)
}

class AppStrings internal constructor(
    private val language: AppLanguage,
) {
    val settingsTitle: String get() = text("设置", "設定", "Settings", "設定", "설정")
    val back: String get() = text("返回", "返回", "Back", "戻る", "뒤로")
    val interfaceLanguage: String get() = text("界面语言", "介面語言", "Interface language", "表示言語", "표시 언어")
    val clearAction: String get() = text("清除", "清除", "Clear", "削除", "지우기")
    val settingsSubtitle: String get() = text(
        "这里可以控制地区、播放、闹钟、网络、主题和系统行为。",
        "這裡可以控制地區、播放、鬧鐘、網路、主題和系統行為。",
        "Control region, playback, alarms, network, theme, and system behavior here.",
        "地域、再生、アラーム、ネットワーク、テーマ、システム動作をここで調整できます。",
        "여기에서 지역, 재생, 알람, 네트워크, 테마, 시스템 동작을 조정할 수 있습니다.",
    )
    val languageSectionTitle: String get() = text("语言", "語言", "Language", "言語", "언어")
    val languageSectionDescription: String get() = text(
        "立即切换应用界面语言。",
        "立即切換應用介面語言。",
        "Switch the app language immediately.",
        "アプリの表示言語をすぐに切り替えます。",
        "앱 표시 언어를 바로 전환합니다.",
    )
    val regionSectionTitle: String get() = text("地域与解锁", "地域與解鎖", "Region & Unlock", "地域と解放", "지역 및 해제")
    val regionSectionDescription: String get() = text(
        "控制启动时默认加载的地区。",
        "控制啟動時預設載入的地區。",
        "Control which area loads on startup.",
        "起動時に読み込む地域を設定します。",
        "시작 시 기본으로 불러올 지역을 설정합니다.",
    )
    val playbackSectionTitle: String get() = text("播放与音频设置", "播放與音訊設定", "Playback & Audio", "再生と音声設定", "재생 및 오디오 설정")
    val playbackSectionDescription: String get() = text(
        "控制启动自动播放、后台播放和音频焦点行为。",
        "控制啟動自動播放、背景播放和音訊焦點行為。",
        "Control auto-play, background playback, and audio focus behavior.",
        "起動時の自動再生、バックグラウンド再生、音声フォーカス動作を設定します。",
        "자동 재생, 백그라운드 재생, 오디오 포커스 동작을 설정합니다.",
    )
    val timerSectionTitle: String get() = text("定时与闹铃", "定時與鬧鈴", "Timers & Alarm", "タイマーとアラーム", "타이머 및 알람")
    val timerSectionDescription: String get() = text(
        "睡眠定时器和每日电台闹钟。",
        "睡眠定時器與每日電台鬧鐘。",
        "Sleep timer and daily station alarm.",
        "スリープタイマーと毎日のラジオアラームです。",
        "취침 타이머와 매일 라디오 알람입니다.",
    )
    val networkSectionTitle: String get() = text("网络与流量", "網路與流量", "Network & Data", "ネットワークと通信量", "네트워크 및 데이터")
    val networkSectionDescription: String get() = text(
        "限制移动网络播放，并在需要时提醒确认。",
        "限制行動網路播放，並在需要時提醒確認。",
        "Restrict cellular playback and prompt when needed.",
        "モバイル通信での再生制限や確認を設定します。",
        "모바일 데이터 재생 제한과 확인 알림을 설정합니다.",
    )
    val appearanceSectionTitle: String get() = text("外观与交互", "外觀與互動", "Appearance & Interaction", "外観と操作", "외관 및 상호작용")
    val appearanceSectionDescription: String get() = text(
        "主题模式和驾驶模式。",
        "主題模式與駕駛模式。",
        "Theme mode and driving mode.",
        "テーマモードとドライブモードです。",
        "테마 모드와 드라이빙 모드입니다.",
    )
    val desktopSectionTitle: String get() = text("桌面行为", "桌面行為", "Desktop Behavior", "デスクトップ動作", "데스크톱 동작")
    val desktopSectionDescription: String get() = text(
        "决定点击关闭按钮时如何处理桌面窗口。",
        "決定點擊關閉按鈕時如何處理桌面視窗。",
        "Choose what happens when the desktop close button is clicked.",
        "デスクトップで閉じるボタンを押した時の動作を設定します。",
        "데스크톱에서 닫기 버튼을 눌렀을 때의 동작을 설정합니다.",
    )
    val generalSectionTitle: String get() = text("系统常规", "系統常規", "General", "一般", "일반")
    val generalSectionDescription: String get() = text(
        "缓存清理、版本号与开源许可。",
        "快取清理、版本號與開源授權。",
        "Cache cleanup, version, and open-source notices.",
        "キャッシュ削除、バージョン、オープンソース表記です。",
        "캐시 정리, 버전, 오픈소스 고지입니다.",
    )

    val searchStationsPlaceholder: String get() = text(
        "搜索电台、台号或地区...",
        "搜尋電台、台號或地區...",
        "Search stations, IDs or areas...",
        "放送局・局ID・地域で検索...",
        "방송국, 코드 또는 지역 검색...",
    )
    val allAreas: String get() = text("全国", "全國", "All Japan", "全国", "전국")

    /** 首页桌面宽屏「东京」后面的「15 个电台」。 */
    fun stationCount(count: Int): String =
        text("$count 个电台", "$count 個電台", if (count == 1) "1 station" else "$count stations", "$count 局", "방송국 ${count}곳")
    val nationwideSection: String get() = text("全国播出", "全國播出", "Nationwide", "全国放送", "전국 방송")
    val otherAreasSection: String get() = text("其他地区", "其他地區", "Other areas", "他の地域", "다른 지역")
    val serviceAreasLabel: String get() = text("可收听地区", "可收聽地區", "Available in", "聴取可能エリア", "청취 가능 지역")

    /** 卡片上的「播到几点」：[endAt] 是东京时间 yyyyMMddHHmmss。 */
    fun untilTime(endAt: String): String {
        val time = if (endAt.length >= 12) "${endAt.substring(8, 10)}:${endAt.substring(10, 12)}" else endAt
        return text("～$time", "～$time", "until $time", "〜$time", "~$time")
    }
    val noStationsFound: String get() = text("没有找到电台", "沒有找到電台", "No stations found", "放送局が見つかりません", "방송국을 찾을 수 없습니다")
    val mobileDataPromptTitle: String get() = text("使用移动网络播放？", "使用行動網路播放？", "Play on mobile data?", "モバイル回線で再生しますか？", "모바일 데이터로 재생할까요?")
    val continuePlayback: String get() = text("继续播放", "繼續播放", "Continue", "再生を続ける", "계속 재생")
    val dontAskAgain: String get() = text("不再提示", "不再提示", "Don't ask again", "今後は確認しない", "다시 묻지 않기")
    val updateAvailableTitle: String get() = text("发现新版本", "發現新版本", "New version", "新しいバージョン", "새 버전")
    fun updateCurrentVersion(version: String): String =
        text("当前 $version", "目前 $version", "Current $version", "現在 $version", "현재 $version")
    val updateWhatsNew: String get() = text("更新内容", "更新內容", "What's new", "更新内容", "업데이트 내용")
    val updateDownload: String get() = text("下载更新", "下載更新", "Download", "ダウンロード", "다운로드")
    val updateLater: String get() = text("暂不更新", "暫不更新", "Not now", "あとで", "나중에")
    val updateReleaseNotesLink: String get() = text(
        "查看更新说明",
        "查看更新說明",
        "Read the release notes",
        "リリースノートを見る",
        "릴리스 노트 보기",
    )
    val cancel: String get() = text("取消", "取消", "Cancel", "キャンセル", "취소")
    val wifiOnlyPlaybackError: String get() = text(
        "当前设置为仅限 Wi-Fi 播放，请连接 Wi-Fi 后再试。",
        "目前設定為僅限 Wi-Fi 播放，請連接 Wi-Fi 後再試。",
        "Playback is limited to Wi-Fi right now. Please connect to Wi-Fi and try again.",
        "現在は Wi-Fi のみ再生に設定されています。Wi-Fi に接続してからお試しください。",
        "현재 Wi-Fi에서만 재생하도록 설정되어 있습니다. Wi-Fi에 연결한 뒤 다시 시도해 주세요.",
    )
    val genericPlaybackError: String get() = text(
        "无法开始播放",
        "無法開始播放",
        "Unable to start playback",
        "再生を開始できません",
        "재생을 시작할 수 없습니다",
    )
    val playbackConnectionLost: String get() = text(
        "网络连接中断，已停止播放",
        "網路連線中斷，已停止播放",
        "Connection lost. Playback stopped.",
        "接続が切れたため再生を停止しました",
        "연결이 끊겨 재생을 중지했습니다",
    )
    val unknownStationFallback: String get() = text("未知电台", "未知電台", "Unknown station", "不明な放送局", "알 수 없는 방송국")

    val playerBarIdleTitle: String get() = text(
        "选择一个电台开始播放",
        "選擇一個電台開始播放",
        "Select a station to start playback",
        "放送局を選んで再生を始めましょう",
        "방송국을 선택해 재생을 시작하세요",
    )
    val playerBarIdleSubtitle: String get() = text(
        "开始播放后，这里会显示当前节目标题",
        "開始播放後，這裡會顯示目前節目標題",
        "The current program title will appear here once playback starts",
        "再生が始まると、ここに現在の番組タイトルが表示されます",
        "재생이 시작되면 현재 프로그램 제목이 여기에 표시됩니다",
    )
    val loading: String get() = text("加载中...", "載入中...", "Loading...", "読み込み中...", "불러오는 중...")
    val play: String get() = text("播放", "播放", "Play", "再生", "재생")
    val stop: String get() = text("停止", "停止", "Stop", "停止", "정지")
    val pause: String get() = text("暂停", "暫停", "Pause", "一時停止", "일시정지")

    val nowPlayingTitle: String get() = text("正在播放", "正在播放", "Now Playing", "再生中", "지금 재생 중")
    val performerLabel: String get() = text("主持 / 表演者", "主持 / 表演者", "Performer", "出演者", "진행 / 출연")
    val onAirLabel: String get() = text("播出时间", "播出時間", "On Air", "放送時間", "방송 시간")
    val programTitleUnavailable: String get() = text("暂无节目信息", "暫無節目資訊", "Program title unavailable", "番組情報がありません", "프로그램 정보가 없습니다")
    val currentOnAirSongTitle: String get() = text("当前播出歌曲", "目前播出歌曲", "Current On-Air Song", "現在オンエア中の曲", "현재 방송 중인 곡")
    val currentOnAirSongUnavailable: String get() = text(
        "当前没有可用的歌曲信息。",
        "目前沒有可用的歌曲資訊。",
        "Current on-air song is unavailable.",
        "現在のオンエア曲情報はありません。",
        "현재 방송 중인 곡 정보가 없습니다.",
    )
    val onAirHistoryTitle: String get() = text("播出历史", "播出歷史", "On-Air History", "オンエア履歴", "방송 이력")
    val currentProgramSongsDescription: String get() = text(
        "当前节目中播出的歌曲",
        "目前節目中播出的歌曲",
        "Songs played in the current program",
        "現在の番組内で流れた曲",
        "현재 프로그램에서 재생된 곡",
    )
    val recentStationSongsDescription: String get() = text(
        "这个电台最近播过的歌曲",
        "這個電台最近播過的歌曲",
        "Recent songs from this station",
        "この放送局の最近の楽曲",
        "이 방송국의 최근 재생 곡",
    )
    val currentProgramLabel: String get() = text("当前节目", "目前節目", "Current Program", "現在の番組", "현재 프로그램")
    val fullStationLabel: String get() = text("整个电台", "整個電台", "Full Station", "放送局全体", "전체 방송국")
    val noSongsForCurrentProgram: String get() = text(
        "当前节目里还没有找到歌曲记录。",
        "目前節目裡還沒有找到歌曲紀錄。",
        "No songs found for the current program.",
        "現在の番組では曲履歴が見つかりません。",
        "현재 프로그램의 곡 기록이 없습니다.",
    )
    val noRecentStationSongs: String get() = text(
        "这个电台最近还没有歌曲记录。",
        "這個電台最近還沒有歌曲紀錄。",
        "No recent station songs found.",
        "この放送局の最近の曲履歴が見つかりません。",
        "이 방송국의 최근 곡 기록이 없습니다.",
    )
    val showMore: String get() = text("展开更多", "展開更多", "Show More", "もっと見る", "더 보기")
    val collapse: String get() = text("收起", "收起", "Collapse", "折りたたむ", "접기")

    val programDetailsTitle: String get() = text("节目介绍", "節目介紹", "Program Details", "番組詳細", "프로그램 소개")
    val noProgramDetails: String get() = text(
        "暂无节目介绍。",
        "暫無節目介紹。",
        "No program details available.",
        "番組詳細はありません。",
        "프로그램 소개가 없습니다.",
    )
    val programWebsiteTitle: String get() = text("节目官网", "節目官網", "Program Website", "番組サイト", "프로그램 웹사이트")
    val openWebsite: String get() = text("打开网站", "開啟網站", "Open Website", "サイトを開く", "웹사이트 열기")
    val weeklyScheduleTitle: String get() = text("周节目表", "週節目表", "Weekly Schedule", "週間番組表", "주간 편성표")
    val noScheduleAvailable: String get() = text(
        "当天没有节目表。",
        "當天沒有節目表。",
        "No schedule available for this day.",
        "この日の番組表はありません。",
        "이 날짜의 편성표가 없습니다.",
    )

    // ---- 播放页（直播 / 回听）
    val collapsePlayer: String get() = text("收起播放页", "收起播放頁", "Close player", "プレーヤーを閉じる", "플레이어 닫기")
    val liveLabel: String get() = text("直播", "直播", "Live", "ライブ", "라이브")
    val replayLabel: String get() = text("回听", "回聽", "Replay", "タイムフリー", "다시 듣기")
    val backToLive: String get() = text("回到直播", "回到直播", "Back to live", "ライブに戻る", "라이브로 돌아가기")
    val programProgress: String get() = text("节目进度", "節目進度", "Program progress", "番組の進行", "프로그램 진행")
    val rewind15: String get() = text("后退 15 秒", "後退 15 秒", "Back 15 seconds", "15 秒戻る", "15초 뒤로")
    val forward30: String get() = text("前进 30 秒", "前進 30 秒", "Forward 30 seconds", "30 秒進む", "30초 앞으로")

    /** 「还剩 22 分钟」「还剩 1 小时 5 分钟」。 */
    fun timeLeft(minutes: Long): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0L -> text("还剩 $m 分钟", "還剩 $m 分鐘", "$m min left", "残り $m 分", "${m}분 남음")
            m == 0L -> text("还剩 $h 小时", "還剩 $h 小時", "$h h left", "残り $h 時間", "${h}시간 남음")
            else -> text("还剩 $h 小时 $m 分钟", "還剩 $h 小時 $m 分鐘", "$h h $m min left", "残り $h 時間 $m 分", "${h}시간 ${m}분 남음")
        }
    }

    /** 「22 分钟后开始」「4 小时 22 分钟后开始」。 */
    fun startsIn(minutes: Long): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0L -> text("$m 分钟后开始", "$m 分鐘後開始", "Starts in $m min", "$m 分後に開始", "${m}분 후 시작")
            m == 0L -> text("$h 小时后开始", "$h 小時後開始", "Starts in $h h", "$h 時間後に開始", "${h}시간 후 시작")
            else -> text("$h 小时 $m 分钟后开始", "$h 小時 $m 分鐘後開始", "Starts in $h h $m min", "$h 時間 $m 分後に開始", "${h}시간 ${m}분 후 시작")
        }
    }

    /** 歌曲接口只给开始时间：最近一首写成「14:34 播出」。 */
    fun songAiredAt(time: String): String = text("$time 播出", "$time 播出", "aired $time", "$time オンエア", "$time 방송")

    /** 歌曲接口只给开始时间：「14:14 起」。 */
    fun songFrom(time: String): String = text("$time 起", "$time 起", "from $time", "$time〜", "${time}부터")
    /** 播出日志里正在回听的那一档旁边的小标签。 */
    val replayingBadge: String get() = text("回听中", "回聽中", "Replaying", "再生中", "다시 듣는 중")

    /** 拖动进度条时气泡里的「比直播晚 22 分钟」。 */
    fun behindLive(minutes: Long): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0L -> text("比直播晚 $m 分钟", "比直播晚 $m 分鐘", "$m min behind live", "ライブより $m 分遅れ", "라이브보다 ${m}분 늦음")
            m == 0L -> text("比直播晚 $h 小时", "比直播晚 $h 小時", "$h h behind live", "ライブより $h 時間遅れ", "라이브보다 ${h}시간 늦음")
            else -> text("比直播晚 $h 小时 $m 分钟", "比直播晚 $h 小時 $m 分鐘", "$h h $m min behind live", "ライブより $h 時間 $m 分遅れ", "라이브보다 ${h}시간 ${m}분 늦음")
        }
    }

    fun playFromSong(time: String): String =
        text("从 $time 这首开始听", "從 $time 這首開始聽", "Play from the $time song", "$time の曲から聴く", "$time 곡부터 듣기")

    /** 日志里已经播完、可以回听的节目右边的 ▶。 */
    fun playProgram(title: String): String =
        text("从头回听「$title」", "從頭回聽「$title」", "Replay “$title” from the start", "「$title」を最初から聴く", "「$title」 처음부터 다시 듣기")

    val aboutProgramTitle: String get() = text("关于本节目", "關於本節目", "About this program", "この番組について", "프로그램 소개")
    val readMore: String get() = text("展开全文", "展開全文", "Read more", "続きを読む", "더 보기")
    val programWebsite: String get() = text("节目网站", "節目網站", "Program website", "番組サイト", "프로그램 사이트")
    val broadcastLogTitle: String get() = text("播出日志", "播出日誌", "On-air log", "オンエアログ", "방송 기록")

    /** 「9 首歌」。 */
    fun songCount(count: Int): String = text("$count 首歌", "$count 首歌", if (count == 1) "1 song" else "$count songs", "$count 曲", "${count}곡")

    // 节目时间轴（回听、有官方章节时），和 Web 端 nowPlaying/copy.ts 一致。
    val timelineTitle: String get() = text("节目时间轴", "節目時間軸", "Timeline", "番組タイムライン", "방송 타임라인")
    val timelineFilter: String get() = text("只看", "只看", "Show only", "絞り込み", "보기")
    val filterTalk: String get() = text("谈话", "談話", "Talk", "トーク", "토크")
    val filterSongs: String get() = text("歌曲", "歌曲", "Songs", "曲", "노래")
    fun partKind(kind: ChapterKind): String = when (kind) {
        ChapterKind.Talk, ChapterKind.Music -> text("谈话", "談話", "Talk", "トーク", "토크")
        ChapterKind.Guest -> text("嘉宾", "來賓", "Guest", "ゲスト", "게스트")
        ChapterKind.Feature -> text("栏目", "單元", "Feature", "コーナー", "코너")
        ChapterKind.News -> text("新闻和天气", "新聞和天氣", "News and weather", "ニュース・天気", "뉴스와 날씨")
        ChapterKind.Traffic -> text("路况", "路況", "Traffic", "交通情報", "교통 정보")
        ChapterKind.Other -> text("其他", "其他", "Other", "その他", "기타")
    }
    fun playFromPart(time: String): String = text("从 $time 这段开始听", "從 $time 這段開始聽", "Listen from the part at $time", "$time から聴く", "${time}부터 듣기")
    val chaptersSoon: String get() = text(
        "谈话章节通常在播完几小时后出现",
        "談話章節通常在播完幾小時後出現",
        "Talk chapters usually appear a few hours after the programme ends",
        "トークのチャプターは放送終了の数時間後に表示されます",
        "토크 챕터는 보통 방송이 끝나고 몇 시간 뒤에 나타납니다",
    )
    val timelineTab: String get() = text("时间轴", "時間軸", "Timeline", "タイムライン", "타임라인")
    val subtitlesTab: String get() = text("字幕", "字幕", "Subtitles", "字幕", "자막")
    fun talkCount(count: Int): String = text("$count 段谈话", "$count 段談話", if (count == 1) "1 talk" else "$count talks", "トーク $count", "토크 $count")
    val noTalk: String get() = text("这一档没有谈话章节", "這一檔沒有談話章節", "No talk chapters for this program", "この番組にトークのチャプターはありません", "이 프로그램에는 토크 챕터가 없습니다")
    /** 「12 分钟」「1 小时 5 分钟」。 */
    fun duration(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> text("$m 分钟", "$m 分鐘", "$m min", "${m}分", "${m}분")
            m == 0 -> text("$h 小时", "$h 小時", "$h h", "${h}時間", "${h}시간")
            else -> text("$h 小时 $m 分钟", "$h 小時 $m 分鐘", "$h h $m min", "${h}時間${m}分", "${h}시간 ${m}분")
        }
    }

    /** 播放页底部的入口：「完整节目表 · 今天共 18 个节目」。 */
    fun fullScheduleEntry(todayCount: Int): String = if (todayCount > 0) {
        text(
            "完整节目表 · 今天共 $todayCount 个节目",
            "完整節目表 · 今天共 $todayCount 個節目",
            "Full schedule · $todayCount programs today",
            "番組表 · 今日は $todayCount 番組",
            "전체 편성표 · 오늘 ${todayCount}개 프로그램",
        )
    } else {
        text("完整节目表", "完整節目表", "Full schedule", "番組表", "전체 편성표")
    }

    // ---- 可收听地区
    val serviceAreaTitle: String get() = text("可收听地区", "可收聽地區", "Listening area", "聴取可能エリア", "청취 가능 지역")
    val areasListenable: String get() = text("个地区可收听", "個地區可收聽", "prefectures", "都道府県で聴取可能", "개 지역에서 청취 가능")
    val areasNationwide: String get() = text(
        "个都道府县，全国可收听",
        "個都道府縣，全國可收聽",
        "prefectures — all of Japan",
        "都道府県、全国で聴取可能",
        "개 도도부현, 전국 청취 가능",
    )
    val mapLegendCurrent: String get() = text("当前", "目前", "Current", "現在", "현재")
    val mapLegendAvailable: String get() = text("可收听", "可收聽", "Available", "聴取可", "청취 가능")
    val mapLegendUnavailable: String get() = text("收不到", "收不到", "Not available", "エリア外", "청취 불가")
    val nationwideAreaHint: String get() = text(
        "全国都能收听，点「全国」打开全国电台总表",
        "全國都能收聽，點「全國」打開全國電台總表",
        "Available everywhere. Tap “All Japan” to browse every station.",
        "全国で聴けます。「全国」で全国の放送局一覧を開きます",
        "전국에서 들을 수 있습니다. ‘전국’을 누르면 전체 방송국 목록이 열립니다",
    )
    val mapFootnote: String get() = text(
        "地图只用来看覆盖范围；点按钮切换到那个地区浏览电台。",
        "地圖只用來看覆蓋範圍；點按鈕切換到那個地區瀏覽電台。",
        "The map shows coverage only. Tap a button to browse stations in that area.",
        "地図は聴取範囲の目安です。ボタンでその地域の放送局一覧に切り替えます。",
        "지도는 청취 범위만 보여 줍니다. 버튼을 누르면 그 지역의 방송국을 봅니다.",
    )
    val okinawaInsetLabel: String get() = text("冲绳", "沖繩", "Okinawa", "沖縄", "오키나와")
    fun serviceAreaMapDescription(areaNames: List<String>): String {
        val names = areaNames.joinToString(if (language == AppLanguage.ENGLISH) ", " else "、")
        return text("可收听地区地图：$names", "可收聽地區地圖：$names", "Listening area map: $names", "聴取可能エリアの地図：$names", "청취 가능 지역 지도: $names")
    }

    // ---- 完整节目表
    val scheduleTitle: String get() = text("节目表", "節目表", "Schedule", "番組表", "편성표")
    val backToPlayer: String get() = text("返回播放页", "返回播放頁", "Back to player", "プレーヤーに戻る", "플레이어로 돌아가기")
    val jumpToNow: String get() = text("回到现在", "回到現在", "Now", "現在へ", "지금으로")
    val todayLabel: String get() = text("今天", "今天", "Today", "今日", "오늘")
    val scheduleDateTabs: String get() = text("日期", "日期", "Dates", "日付", "날짜")
    val dayPartMorning: String get() = text("早上", "早上", "Morning", "朝", "아침")
    val dayPartDaytime: String get() = text("白天", "白天", "Daytime", "昼", "낮")
    val dayPartEvening: String get() = text("晚上", "晚上", "Evening", "夜", "저녁")
    val dayPartLateNight: String get() = text("深夜", "深夜", "Late night", "深夜", "심야")
    val lateNightNote: String get() = text("即次日凌晨 0–5 点", "即次日凌晨 0–5 點", "0–5 a.m. the next day", "翌日 0〜5 時", "다음 날 0~5시")
    val offAir: String get() = text("停播", "停播", "Off air", "放送休止", "방송 휴지")
    val replayAvailable: String get() = text("可回听", "可回聽", "Replay available", "タイムフリーで聴ける", "다시 듣기 가능")
    val replayUnavailable: String get() = text("不可回听", "不可回聽", "No replay", "タイムフリー対象外", "다시 듣기 불가")
    val replayUnavailableLegend: String get() = text(
        "不可回听（radiko 标记）",
        "不可回聽（radiko 標記）",
        "No replay (marked by radiko)",
        "タイムフリー対象外（radiko の指定）",
        "다시 듣기 불가 (radiko 지정)",
    )
    val onAirNow: String get() = text("正在播", "正在播", "On air", "放送中", "방송 중")
    val upcomingLegend: String get() = text("未播出", "未播出", "Upcoming", "放送前", "방송 전")
    fun onAirTimeLeft(minutes: Long): String = "$onAirNow · ${timeLeft(minutes)}"
    val oldestReplayDayHint: String get() = text(
        "这是还能回听的最早一天，明天 05:00 以后就过期了",
        "這是還能回聽的最早一天，明天 05:00 以後就過期了",
        "This is the oldest day you can still replay. It expires after 05:00 tomorrow.",
        "タイムフリーで聴ける最も古い日です。明日 05:00 に期限が切れます",
        "다시 들을 수 있는 가장 오래된 날입니다. 내일 05:00 이후 만료됩니다",
    )
    fun oldestReplayDayExpires(date: String): String = text(
        "最早的 $date 明天 05:00 后过期",
        "最早的 $date 明天 05:00 後過期",
        "$date expires after 05:00 tomorrow",
        "最も古い $date は明日 05:00 に期限切れ",
        "가장 오래된 날($date)은 내일 05:00 이후 만료",
    )
    val pastWeekAndToday: String get() = text("过去 7 天和今天", "過去 7 天和今天", "past 7 days and today", "過去 7 日間と今日", "지난 7일과 오늘")
    val earlierDays: String get() = text("更早", "更早", "Earlier", "前へ", "이전")
    val laterDays: String get() = text("之后几天", "之後幾天", "Later", "次へ", "이후")
    val programDetailLabel: String get() = text("节目详情", "節目詳情", "Program details", "番組詳細", "프로그램 정보")
    val closeDetail: String get() = text("关闭详情", "關閉詳情", "Close details", "詳細を閉じる", "정보 닫기")

    /** 「11/22 周日」。 */
    fun monthDayWeekday(month: Int, day: Int, dayOfWeek: DayOfWeek): String = when (language) {
        AppLanguage.ENGLISH -> "${weekdayShort(dayOfWeek)} $month/$day"
        AppLanguage.JAPANESE -> "$month/$day(${weekdayShort(dayOfWeek)})"
        AppLanguage.KOREAN -> "$month/$day (${weekdayShort(dayOfWeek)})"
        else -> "$month/$day ${weekdayShort(dayOfWeek)}"
    }

    /** 「今天 11/22 周日」。 */
    fun todayWithDate(month: Int, day: Int, dayOfWeek: DayOfWeek): String = when (language) {
        AppLanguage.ENGLISH -> "Today · ${monthDayWeekday(month, day, dayOfWeek)}"
        else -> "$todayLabel ${monthDayWeekday(month, day, dayOfWeek)}"
    }

    val rememberLastArea: String get() = text("记忆上次地区", "記住上次地區", "Remember last area", "前回の地域を使う", "지난 지역 기억")
    val fixedArea: String get() = text("固定地区", "固定地區", "Fixed area", "固定の地域", "고정 지역")
    val startupAreaTitle: String get() = text("启动时默认加载区", "啟動時預設載入區", "Startup area", "起動時の地域", "시작 시 지역")
    val startupAreaSubtitle: String get() = text(
        "记住上次选择，或者每次启动固定为某个地区。",
        "記住上次選擇，或每次啟動固定為某個地區。",
        "Remember the last area, or always start in a fixed area.",
        "前回の地域を使うか、毎回固定の地域で起動します。",
        "지난 지역을 기억하거나 항상 지정한 지역으로 시작합니다.",
    )
    val fixedStartupAreaTitle: String get() = text("固定启动地区", "固定啟動地區", "Fixed startup area", "固定起動地域", "고정 시작 지역")

    val autoPlayTitle: String get() = text("启动时自动播放", "啟動時自動播放", "Auto-play on launch", "起動時に自動再生", "시작 시 자동 재생")
    val autoPlaySubtitle: String get() = text(
        "打开 App 后自动播放上次收听的电台。",
        "開啟 App 後自動播放上次收聽的電台。",
        "Automatically play the last station after launch.",
        "アプリ起動後に前回聴いた放送局を自動再生します。",
        "앱 실행 후 마지막으로 들은 방송국을 자동 재생합니다.",
    )
    val backgroundPlaybackTitle: String get() = text("后台继续播放", "背景繼續播放", "Background playback", "バックグラウンド再生", "백그라운드 재생")
    val backgroundPlaybackSubtitle: String get() = text(
        "关闭到后台后继续保持播放。",
        "切到背景後繼續保持播放。",
        "Keep playing when the app goes to the background.",
        "バックグラウンドに移っても再生を続けます。",
        "앱이 백그라운드로 가도 계속 재생합니다.",
    )
    val audioFocusTitle: String get() = text("音频焦点策略", "音訊焦點策略", "Audio focus behavior", "音声フォーカス動作", "오디오 포커스 동작")
    val audioFocusSubtitle: String get() = text(
        "收到微信、LINE 等通知打断时，是降低音量还是暂停播放。",
        "收到微信、LINE 等通知打斷時，是降低音量還是暫停播放。",
        "Choose whether to duck audio or pause when notifications interrupt playback.",
        "通知などで音声フォーカスが奪われた時に、音量を下げるか一時停止するかを選びます。",
        "알림 등으로 오디오 포커스가 끊길 때 볼륨을 낮출지 일시정지할지 선택합니다.",
    )
    val duckAudio: String get() = text("降低音量", "降低音量", "Duck audio", "音量を下げる", "볼륨 낮추기")
    val pausePlayback: String get() = text("暂停播放", "暫停播放", "Pause playback", "一時停止", "일시정지")

    val sleepTimerTitle: String get() = text("睡眠定时器", "睡眠定時器", "Sleep timer", "スリープタイマー", "수면 타이머")
    val sleepTimerOff: String get() = text("关闭", "關閉", "Off", "オフ", "끄기")
    val alarmClockTitle: String get() = text("电台闹钟", "電台鬧鐘", "Station alarm", "ラジオアラーム", "라디오 알람")
    val alarmEnabledTitle: String get() = text("启用闹钟", "啟用鬧鐘", "Enable alarm", "アラームを有効にする", "알람 사용")
    val alarmEnabledSubtitle: String get() = text(
        "每天在设定时间自动开始播放指定电台。",
        "每天在設定時間自動開始播放指定電台。",
        "Start playing the selected station automatically at the chosen time every day.",
        "設定した時刻に毎日指定した放送局の再生を始めます。",
        "설정한 시간에 매일 지정한 방송국 재생을 시작합니다.",
    )
    val alarmTimeTitle: String get() = text("闹钟时间", "鬧鐘時間", "Alarm time", "アラーム時刻", "알람 시간")
    val alarmStationTitle: String get() = text("闹钟电台", "鬧鐘電台", "Alarm station", "アラーム放送局", "알람 방송국")
    val alarmDesktopHint: String get() = text(
        "桌面端闹钟在应用保持运行或缩小到托盘时生效。",
        "桌面端鬧鐘在應用保持執行或縮小到系統匣時生效。",
        "On desktop, the alarm works while the app remains running or minimized to the tray.",
        "デスクトップ版のアラームは、アプリが起動中またはトレイ常駐中に動作します。",
        "데스크톱 알람은 앱이 실행 중이거나 트레이에 최소화되어 있을 때 동작합니다.",
    )

    val wifiOnlyTitle: String get() = text("仅限 Wi-Fi 播放", "僅限 Wi-Fi 播放", "Wi-Fi only playback", "Wi-Fi のみ再生", "Wi-Fi 전용 재생")
    val wifiOnlySubtitle: String get() = text(
        "防止在移动网络环境下直接开始播放。",
        "防止在行動網路環境下直接開始播放。",
        "Prevent playback from starting over mobile data.",
        "モバイル回線での再生開始を防ぎます。",
        "모바일 데이터에서 바로 재생이 시작되는 것을 막습니다.",
    )
    val mobileDataConfirmTitle: String get() = text("移动网络播放提醒", "行動網路播放提醒", "Mobile data playback confirmation", "モバイル回線での確認", "모바일 데이터 재생 확인")
    val mobileDataConfirmSubtitle: String get() = text(
        "在非 Wi-Fi 环境下点击播放时先弹出确认。",
        "在非 Wi-Fi 環境下點擊播放時先跳出確認。",
        "Ask for confirmation before playing on mobile data.",
        "Wi-Fi 以外で再生する前に確認します。",
        "Wi-Fi가 아닐 때 재생 전에 확인합니다.",
    )

    val themeModeTitle: String get() = text("主题模式", "主題模式", "Theme mode", "テーマモード", "테마 모드")
    val themeModeSubtitle: String get() = text(
        "浅色、深色或跟随系统。",
        "淺色、深色或跟隨系統。",
        "Light, dark, or follow the system.",
        "ライト、ダーク、またはシステムに追従します。",
        "라이트, 다크, 또는 시스템 설정을 따릅니다.",
    )
    val followSystem: String get() = text("跟随系统", "跟隨系統", "Follow system", "システムに合わせる", "시스템 설정 따르기")
    val lightTheme: String get() = text("浅色", "淺色", "Light", "ライト", "라이트")
    val darkTheme: String get() = text("深色", "深色", "Dark", "ダーク", "다크")
    val drivingModeTitle: String get() = text("驾驶模式", "駕駛模式", "Driving mode", "ドライブモード", "드라이빙 모드")
    val drivingModeSubtitle: String get() = text(
        "隐藏搜索、放大按钮并简化首页布局。",
        "隱藏搜尋、放大按鈕並簡化首頁版面。",
        "Hide search, enlarge controls, and simplify the home layout.",
        "検索を隠し、ボタンを大きくしてホーム画面を簡素化します。",
        "검색을 숨기고 버튼을 키워 홈 화면을 단순화합니다.",
    )

    val closeButtonBehaviorTitle: String get() = text("点击关闭按钮时", "點擊關閉按鈕時", "When clicking the close button", "閉じるボタンを押した時", "닫기 버튼을 눌렀을 때")
    val closeButtonBehaviorSubtitle: String get() = text(
        "选择最小化到托盘，或直接退出应用。",
        "選擇縮小到系統匣，或直接退出應用。",
        "Choose whether to minimize to the tray or exit the app.",
        "トレイへ最小化するか、アプリを終了するかを選びます。",
        "트레이로 최소화할지 바로 종료할지 선택합니다.",
    )
    val minimizeToTray: String get() = text("最小化到托盘", "最小化到系統匣", "Minimize to tray", "トレイに最小化", "트레이로 최소화")
    val exitApp: String get() = text("直接关闭应用", "直接關閉應用", "Exit app", "アプリを終了", "앱 종료")

    val clearCacheTitle: String get() = text("清除缓存", "清除快取", "Clear cache", "キャッシュを削除", "캐시 삭제")
    val clearCacheSubtitle: String get() = text(
        "清理电台 Logo、节目封面等缓存文件。",
        "清理電台 Logo、節目封面等快取檔案。",
        "Clear cached station logos, artwork, and related files.",
        "放送局ロゴや番組画像などのキャッシュを削除します。",
        "방송국 로고와 프로그램 이미지 등의 캐시 파일을 정리합니다.",
    )
    val aboutTitle: String get() = text("关于 / 开源许可", "關於 / 開源授權", "About / Open-source notices", "このアプリについて / オープンソース表記", "정보 / 오픈소스 고지")

    val trayPlaybackControl: String get() = text("系统托盘播放控制", "系統匣播放控制", "Tray Playback Controls", "システムトレイ再生コントロール", "트레이 재생 제어")
    val trayStopped: String get() = text("已停止", "已停止", "Stopped", "停止中", "정지됨")
    val trayOpenApp: String get() = text("打开 Radikall", "打開 Radikall", "Open Radikall", "Radikall を開く", "Radikall 열기")
    val trayQuit: String get() = text("退出", "退出", "Quit", "終了", "종료")
    val close: String get() = text("关闭", "關閉", "Close", "閉じる", "닫기")
    val currentlyNotPlaying: String get() = text("当前未播放", "目前未播放", "Not currently playing", "現在は未再生", "현재 재생 중이 아님")
    val nowPlayingStatus: String get() = text("正在播放", "正在播放", "Now playing", "再生中", "재생 중")
    val noProgramPlaying: String get() = text(
        "还没有正在播放的节目",
        "還沒有正在播放的節目",
        "No program is playing yet",
        "まだ再生中の番組はありません",
        "아직 재생 중인 프로그램이 없습니다",
    )
    val chooseStation: String get() = text("选择电台", "選擇電台", "Choose station", "放送局を選ぶ", "방송국 선택")
    val previousStation: String get() = text("上一个电台", "上一個電台", "Previous station", "前の放送局", "이전 방송국")
    val nextStation: String get() = text("下一个电台", "下一個電台", "Next station", "次の放送局", "다음 방송국")
    val trayIconLabel: String get() = text("托盘", "系統匣", "Tray", "トレイ", "트레이")
    val minimizeToTrayPromptTitle: String get() = text(
        "是否缩小到系统托盘？",
        "是否縮小到系統匣？",
        "Minimize to the system tray?",
        "システムトレイに最小化しますか？",
        "시스템 트레이로 최소화할까요?",
    )
    val minimizeToTrayPromptBody: String get() = text(
        "缩小后会继续播放，你可以从托盘里恢复窗口或控制播放。",
        "縮小後會繼續播放，你可以從系統匣恢復視窗或控制播放。",
        "Playback will continue after minimizing, and you can restore the window or control playback from the tray.",
        "最小化後も再生は続き、トレイからウィンドウの復元や再生操作ができます。",
        "최소화 후에도 재생은 계속되며, 트레이에서 창 복원과 재생 제어를 할 수 있습니다.",
    )
    val doNotShowAgain: String get() = text("下次不再显示", "下次不再顯示", "Don't show again", "次回から表示しない", "다음부터 표시하지 않기")
    val yes: String get() = text("是", "是", "Yes", "はい", "예")
    val no: String get() = text("否", "否", "No", "いいえ", "아니오")

    fun mobileDataPromptBody(stationName: String): String = when (language) {
        AppLanguage.SIMPLIFIED_CHINESE -> "当前不是 Wi-Fi 环境。继续播放 $stationName 可能会产生流量费用。"
        AppLanguage.TRADITIONAL_CHINESE -> "目前不是 Wi-Fi 環境。繼續播放 $stationName 可能會產生流量費用。"
        AppLanguage.ENGLISH -> "You are not on Wi-Fi. Continuing with $stationName may use mobile data."
        AppLanguage.JAPANESE -> "現在は Wi-Fi 環境ではありません。$stationName を再生すると通信量が発生する場合があります。"
        AppLanguage.KOREAN -> "현재 Wi-Fi 환경이 아닙니다. $stationName 재생을 계속하면 데이터 요금이 발생할 수 있습니다."
    }

    fun sleepTimerSubtitle(minutesLeft: Long?): String = when {
        minutesLeft == null -> text(
            "15 / 30 / 60 / 90 分钟后自动停止播放。",
            "15 / 30 / 60 / 90 分鐘後自動停止播放。",
            "Stop playback automatically after 15, 30, 60, or 90 minutes.",
            "15 / 30 / 60 / 90 分後に自動で再生を停止します。",
            "15 / 30 / 60 / 90분 후 자동으로 재생을 멈춥니다.",
        )
        else -> when (language) {
            AppLanguage.SIMPLIFIED_CHINESE -> "已开启，约 $minutesLeft 分钟后自动停止播放。"
            AppLanguage.TRADITIONAL_CHINESE -> "已開啟，約 $minutesLeft 分鐘後自動停止播放。"
            AppLanguage.ENGLISH -> "Enabled. Playback will stop in about $minutesLeft minutes."
            AppLanguage.JAPANESE -> "有効です。約 $minutesLeft 分後に再生を停止します。"
            AppLanguage.KOREAN -> "활성화됨. 약 ${minutesLeft}분 후 재생이 중지됩니다."
        }
    }

    fun sleepTimerOption(minutes: Int): String = when (language) {
        AppLanguage.SIMPLIFIED_CHINESE -> "$minutes 分钟"
        AppLanguage.TRADITIONAL_CHINESE -> "$minutes 分鐘"
        AppLanguage.ENGLISH -> "$minutes min"
        AppLanguage.JAPANESE -> "$minutes 分"
        AppLanguage.KOREAN -> "${minutes}분"
    }

    fun alarmTimeValue(hour: Int, minute: Int): String = when (language) {
        AppLanguage.SIMPLIFIED_CHINESE,
        AppLanguage.TRADITIONAL_CHINESE,
        AppLanguage.JAPANESE,
        AppLanguage.KOREAN -> "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
        AppLanguage.ENGLISH -> "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
    }


    fun aboutBody(version: String): String = when (language) {
        AppLanguage.SIMPLIFIED_CHINESE -> "版本 $version"
        AppLanguage.TRADITIONAL_CHINESE -> "版本 $version"
        AppLanguage.ENGLISH -> "Version $version"
        AppLanguage.JAPANESE -> "バージョン $version"
        AppLanguage.KOREAN -> "버전 $version"
    }


     val aboutOpenSourceLabel: String get() = text(
        "完全开源免费",
        "完全開源免費",
        "Free and Open Source",
        "完全無料・オープンソース",
        "완전 무료 오픈소스",
    )
val aboutOpenSourceBody: String get() = text(
    "Radikall 完全开源且永久免费。任何以此应用收费的行为均为欺诈，请认准原仓库。",
    "Radikall 完全開源且永久免費。任何以此應用收費的行為均為欺詐，請認準原倉庫。",
    "Radikall is completely free and open source. Any paid version of this app is fraudulent. Always download from the official repository.",
    "Radikall は完全無料かつオープンソースです。有料で販売されているものはすべて偽物です。必ず公式リポジトリからダウンロードしてください。",
    "Radikall은 완전히 무료이며 오픈소스입니다. 유료로 판매되는 버전은 모두 사기입니다. 반드시 공식 저장소에서 다운로드하세요.",
)
val aboutRepoLabel: String get() = text("原始仓库", "原始倉庫", "Source Repository", "ソースリポジトリ", "소스 저장소")
val aboutRepoUrl: String get() = "https://github.com/baudmusic/radikall"
val aboutSiteLabel: String get() = text(
    "关注开发者",
    "關注開發者",
    "Follow the Developer",
    "開発者をフォロー",
    "개발자 팔로우",
)
val aboutSiteBody: String get() = text(
    "如果你喜欢这个应用，欢迎访问 baudstudio.com 并关注我的社交账号。我的本职是一名 Acapella 博主，谢谢你的支持。",
    "如果你喜歡這個應用，歡迎訪問 baudstudio.com 並關注我的社交帳號。我的本職是一名 Acapella 博主，謝謝你的支持。",
    "If you enjoy this app, please visit baudstudio.com and follow my social accounts. I'm primarily an Acapella content creator. Thank you for your support.",
    "このアプリが気に入ったら、baudstudio.com にアクセスして SNS をフォローしてください。本業はアカペラ系クリエイターです。応援ありがとうございます。",
    "이 앱이 마음에 드셨다면 baudstudio.com을 방문하고 SNS를 팔로우해 주세요. 본업은 아카펠라 크리에이터입니다. 응원해 주셔서 감사합니다.",
)
val aboutSiteUrl: String get() = "https://baudstudio.com"
val aboutCheckUpdate: String get() = text("检查更新", "檢查更新", "Check for Updates", "アップデートを確認", "업데이트 확인")
val aboutCheckUpdateUrl: String get() = "https://github.com/baudmusic/radikall/releases/latest"
val aboutFontNotice: String get() = text(
    "界面使用 Noto Sans JP 字体，并补入了 Noto Sans SC 的简体字；两者均遵循 SIL Open Font License 1.1（OFL）授权。",
    "介面使用 Noto Sans JP 字體，並補入了 Noto Sans SC 的簡體字；兩者均遵循 SIL Open Font License 1.1（OFL）授權。",
    "The interface uses the Noto Sans JP font, with Simplified Chinese characters added from Noto Sans SC. Both are licensed under the SIL Open Font License 1.1 (OFL).",
    "UI には Noto Sans JP フォントを使用し、簡体字は Noto Sans SC から補っています。いずれも SIL Open Font License 1.1（OFL）に従います。",
    "인터페이스에는 Noto Sans JP 글꼴을 사용하며, 간체자는 Noto Sans SC에서 보충했습니다. 두 글꼴 모두 SIL Open Font License 1.1(OFL)을 따릅니다.",
)
val aboutDisclaimerLabel: String get() = text("免责声明", "免責聲明", "Disclaimer", "免責事項", "면책 조항")
val aboutDisclaimerBody: String get() = text(
    "Radikall 是非官方第三方客户端，与 Radiko Co., Ltd. 及其广播合作伙伴无任何关联。本应用仅供个人学习与技术研究使用，不得用于商业目的。使用者须自行承担相关法律责任。",
    "Radikall 是非官方第三方客戶端，與 Radiko Co., Ltd. 及其廣播合作夥伴無任何關聯。本應用僅供個人學習與技術研究使用，不得用於商業目的。使用者須自行承擔相關法律責任。",
    "Radikall is an unofficial third-party client, unaffiliated with Radiko Co., Ltd. or its broadcasting partners. For personal and educational use only. Commercial use is not permitted. Users assume all legal responsibility.",
    "Radikall は非公式のサードパーティクライアントであり、Radiko Co., Ltd. およびその放送パートナーとは一切関係ありません。個人利用および技術研究目的のみ。商用利用は禁止です。利用者は一切の法的責任を負います。",
    "Radikall은 비공식 서드파티 클라이언트이며 Radiko Co., Ltd. 및 방송 파트너와 무관합니다. 개인 학습 및 기술 연구 목적으로만 사용 가능합니다. 상업적 사용은 금지됩니다. 이용자는 모든 법적 책임을 집니다.",
)
val aboutCreditsLabel: String get() = text("致谢", "致謝", "Credits", "クレジット", "크레딧")
val aboutCreditsBody: String get() = text(
    "本项目得益于 jackyzy823/rajiko 项目的思路与逆向工程工作。",
    "本專案得益於 jackyzy823/rajiko 專案的思路與逆向工程工作。",
    "This project builds on the ideas and reverse-engineering work of jackyzy823/rajiko.",
    "このプロジェクトは jackyzy823/rajiko の取り組みとリバースエンジニアリングの成果に基づいています。",
    "이 프로젝트는 jackyzy823/rajiko의 아이디어와 리버스 엔지니어링 작업을 기반으로 합니다.",
)
val aboutCreditsUrl: String get() = "https://github.com/jackyzy823/rajiko"

    fun cacheClearMessage(cleared: Boolean): String = when {
        cleared -> text(
            "已清理当前平台的缓存目录。",
            "已清理目前平台的快取目錄。",
            "Cleared the cache directory for this platform.",
            "このプラットフォームのキャッシュディレクトリを削除しました。",
            "현재 플랫폼의 캐시 디렉터리를 정리했습니다.",
        )
        else -> text(
            "当前没有可清理的独立缓存目录，或缓存已经为空。",
            "目前沒有可清理的獨立快取目錄，或快取已經是空的。",
            "No separate cache directory is available to clear, or it is already empty.",
            "削除できる独立キャッシュディレクトリがないか、すでに空です。",
            "정리할 별도 캐시 디렉터리가 없거나 이미 비어 있습니다.",
        )
    }

    fun languageName(value: AppLanguage): String = when (value) {
        AppLanguage.SIMPLIFIED_CHINESE -> text("简体中文", "簡體中文", "Simplified Chinese", "簡体字中国語", "중국어 간체")
        AppLanguage.TRADITIONAL_CHINESE -> text("繁體中文", "繁體中文", "Traditional Chinese", "繁体字中国語", "중국어 번체")
        AppLanguage.ENGLISH -> text("英语", "英語", "English", "英語", "영어")
        AppLanguage.JAPANESE -> text("日语", "日語", "Japanese", "日本語", "일본어")
        AppLanguage.KOREAN -> text("韩语", "韓語", "Korean", "韓国語", "한국어")
    }

    fun regionName(regionId: String, fallback: String): String =
        regionTranslations[regionId]?.value(language) ?: fallback

    fun prefectureName(areaId: String, fallback: String): String =
        prefectureTranslations[areaId]?.value(language) ?: fallback

    /** 地区选择器里显示的名字；[ALL_AREAS_ID] 显示为「全国」。 */
    fun areaLabel(areaId: String): String = if (areaId == ALL_AREAS_ID) {
        allAreas
    } else {
        prefectureName(areaId, PrefectureData.prefecture(areaId)?.name ?: areaId)
    }

    fun coverageLabel(coverage: StationCoverage): String = when (coverage) {
        StationCoverage.Nationwide -> allAreas
        is StationCoverage.Prefecture -> areaLabel(coverage.areaId)
        is StationCoverage.Region -> regionName(
            coverage.regionId,
            PrefectureData.regions.find { it.id == coverage.regionId }?.name ?: coverage.regionId,
        )
    }

    /** 首页分组标题；普通单地区列表没有标题，返回 null。 */
    fun stationSectionTitle(section: StationSection): String? = when (section.kind) {
        StationSectionKind.AREA -> null
        StationSectionKind.CURRENT_AREA -> areaLabel(section.groupId.orEmpty())
        StationSectionKind.OTHER_AREAS -> otherAreasSection
        StationSectionKind.NATIONWIDE -> nationwideSection
        StationSectionKind.REGION -> coverageLabel(StationCoverage.Region(section.groupId.orEmpty()))
    }

    fun weekdayShort(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
        DayOfWeek.MONDAY -> text("周一", "週一", "Mon", "月", "월")
        DayOfWeek.TUESDAY -> text("周二", "週二", "Tue", "火", "화")
        DayOfWeek.WEDNESDAY -> text("周三", "週三", "Wed", "水", "수")
        DayOfWeek.THURSDAY -> text("周四", "週四", "Thu", "木", "목")
        DayOfWeek.FRIDAY -> text("周五", "週五", "Fri", "金", "금")
        DayOfWeek.SATURDAY -> text("周六", "週六", "Sat", "土", "토")
        DayOfWeek.SUNDAY -> text("周日", "週日", "Sun", "日", "일")
        else -> dayOfWeek.name.take(3)
    }

    // ===== 第五轮：分区导航、节目搜索、我的、开播提醒 =====
    val tabRadio: String get() = text("电台", "電台", "Stations", "放送局", "방송국")
    val tabTable: String get() = text("节目表", "節目表", "Timetable", "番組表", "편성표")
    val tabSearch: String get() = text("发现", "發現", "Discover", "見つける", "둘러보기")
    val tabMine: String get() = text("我的", "我的", "Library", "マイ", "보관함")
    val searchProgramsPlaceholder: String get() = text("搜索节目、播客、主持人", "搜尋節目、Podcast、主持人", "Search programs, podcasts, hosts", "番組・ポッドキャスト・出演者を検索", "프로그램, 팟캐스트, 진행자 검색")
    val recentSearches: String get() = text("最近搜索", "最近搜尋", "Recent searches", "最近の検索", "최근 검색")
    val popularTitle: String get() = text("大家在回听", "大家在回聽", "Popular replays", "みんなが聴いている", "많이 듣는 다시 듣기")
    fun popularSubtitle(area: String): String = text("$area · 过去 7 天", "$area · 過去 7 天", "$area · past 7 days", "$area・過去7日間", "$area · 최근 7일")
    val searchSectionNow: String get() = text("正在播", "正在播", "On air now", "放送中", "방송 중")
    val searchSectionUpcoming: String get() = text("将播出", "即將播出", "Coming up", "これから", "방송 예정")
    val searchSectionPast: String get() = text("可以回听", "可以回聽", "Replay", "タイムフリー", "다시 듣기")
    val searchSectionStations: String get() = text("电台", "電台", "Stations", "放送局", "방송국")
    val searchUpcomingHint: String get() = text("点铃铛设开播提醒", "點鈴鐺設開播提醒", "Tap the bell for a reminder", "ベルで放送開始をお知らせ", "종을 눌러 알림 설정")
    val searchPastHint: String get() = text("点 ▶ 从头听", "點 ▶ 從頭聽", "Tap ▶ to play from the start", "▶ で最初から再生", "▶ 처음부터 듣기")
    val filterAll: String get() = text("全部", "全部", "All", "すべて", "전체")
    val filterPast: String get() = text("可回听", "可回聽", "Replay", "タイムフリー", "다시 듣기")
    val filterUpcoming: String get() = text("将播出", "即將播出", "Upcoming", "これから", "예정")
    fun searchCount(area: String, count: Int): String = text("$area · 共 $count 档", "$area · 共 $count 檔", "$area · $count programs", "$area・${count}件", "$area · ${count}개")
    val searchedAsPrefix: String get() = text("按 ", "按 ", "Showing results for ", "", "")
    val searchedAsSuffix: String get() = text(" 搜索", " 搜尋", "", " で検索", " (으)로 검색")
    fun searchOriginalInstead(query: String): String = text("仍搜「$query」", "仍搜「$query」", "Search “$query” instead", "「$query」で検索", "‘$query’ 그대로 검색")
    val bestMatch: String get() = text("最佳匹配", "最佳匹配", "Top match", "ベストマッチ", "최적 결과")
    fun aliasExplanation(alias: String): String = text("「$alias」是这档节目的通称", "「$alias」是這檔節目的通稱", "“$alias” is this program's nickname", "「$alias」はこの番組の通称", "‘$alias’은(는) 이 프로그램의 약칭")
    fun replayOn(date: String): String = text("回听 $date", "回聽 $date", "Replay $date", "$date を聴く", "$date 다시 듣기")
    fun remindOn(date: String): String = text("提醒 $date", "提醒 $date", "Remind $date", "$date にお知らせ", "$date 알림")
    val favoriteAction: String get() = text("收藏", "收藏", "Save", "お気に入り", "즐겨찾기")
    val favoritedLabel: String get() = text("已收藏", "已收藏", "Saved", "お気に入り済み", "즐겨찾기됨")
    fun mentionsOnly(count: Int, key: String): String = text(
        "另有 $count 档节目只在介绍里提到「$key」", "另有 $count 檔節目只在介紹裡提到「$key」",
        "$count more only mention “$key” in their description", "ほかに紹介文で「$key」に触れている番組 ${count}件", "설명에만 ‘$key’이(가) 나오는 프로그램 ${count}개",
    )
    fun noSearchResults(query: String): String = text("没有找到「$query」", "沒有找到「$query」", "No results for “$query”", "「$query」は見つかりませんでした", "‘$query’ 검색 결과 없음")
    fun alsoOnStations(total: Int): String = text("等 $total 台", "等 $total 台", "+${total - 1} stations", "ほか${total - 1}局", "외 ${total - 1}개 방송국")
    val onAirNowTag: String get() = text("直播中", "直播中", "Live", "放送中", "방송 중")
    val notReplayable: String get() = text("不能回听", "不能回聽", "Not available", "タイムフリー対象外", "다시 듣기 불가")
    val continueListening: String get() = text("继续收听", "繼續收聽", "Continue listening", "続きから聴く", "이어 듣기")
    val favoriteStationsTitle: String get() = text("收藏的电台", "收藏的電台", "Saved stations", "お気に入りの放送局", "즐겨찾는 방송국")
    val favoriteStationsHint: String get() = text("点一下就开始听", "點一下就開始聽", "Tap to listen", "タップで再生", "탭하면 재생")
    val favoriteProgramsTitle: String get() = text("收藏的节目", "收藏的節目", "Saved programs", "お気に入りの番組", "즐겨찾는 프로그램")
    val favoriteProgramsHint: String get() = text("铃铛：每周开播提醒", "鈴鐺：每週開播提醒", "Bell: remind me weekly", "ベル：毎週お知らせ", "종: 매주 알림")
    val upcomingRemindersTitle: String get() = text("即将提醒", "即將提醒", "Reminders", "お知らせ予定", "예정된 알림")
    val replayTag: String get() = text("回听", "回聽", "Replay", "タイムフリー", "다시 듣기")
    val addAction: String get() = text("添加", "新增", "Add", "追加", "추가")
    fun listenedFor(minutes: Long): String = text("听了 $minutes 分钟", "聽了 $minutes 分鐘", "Listened $minutes min", "${minutes}分聴取", "${minutes}분 들음")
    fun remainingShort(minutes: Long): String {
        val h = minutes / 60
        val m = minutes % 60
        return if (h > 0) text("还剩 $h 小时 $m 分", "還剩 $h 小時 $m 分", "${h}h ${m}m left", "残り${h}時間${m}分", "${h}시간 ${m}분 남음")
        else text("还剩 $m 分", "還剩 $m 分", "${m}m left", "残り${m}分", "${m}분 남음")
    }
    fun weeklyAt(day: String, time: String): String = text("每$day $time", "每$day $time", "Every $day $time", "毎週${day}曜 $time", "매주 ${day}요일 $time")
    fun nextOn(label: String): String = text("下次 $label", "下次 $label", "Next $label", "次回 $label", "다음 $label")
    val tonight: String get() = text("今晚", "今晚", "Tonight", "今夜", "오늘 밤")
    val noHistoryYet: String get() = text("还没有收听记录", "還沒有收聽記錄", "Nothing here yet", "まだ聴取履歴がありません", "아직 들은 기록이 없습니다")
    val noFavoriteStationsYet: String get() = text("在播放页顶栏点 ☆ 收藏电台", "在播放頁頂欄點 ☆ 收藏電台", "Tap ☆ on the player to save a station", "再生画面の ☆ で放送局を追加", "재생 화면의 ☆로 방송국 추가")
    val noFavoriteProgramsYet: String get() = text("在播放页「关于本节目」里点 ☆ 收藏节目", "在播放頁「關於本節目」裡點 ☆ 收藏節目", "Tap ☆ under “About” to save a program", "「番組について」の ☆ で番組を追加", "‘프로그램 소개’의 ☆로 프로그램 추가")
    val noRemindersYet: String get() = text("在搜索或节目表里点铃铛设提醒", "在搜尋或節目表裡點鈴鐺設提醒", "Tap a bell in search or the schedule", "検索や番組表のベルで設定", "검색이나 편성표의 종을 눌러 설정")
    val reminderSheetTitle: String get() = text("开播提醒", "開播提醒", "Reminder", "放送開始のお知らせ", "방송 시작 알림")
    val reminderAtStart: String get() = text("开播时", "開播時", "When it starts", "開始時", "시작할 때")
    fun reminderMinutesBefore(minutes: Int): String = text("提前 $minutes 分钟", "提前 $minutes 分鐘", "$minutes min before", "${minutes}分前", "${minutes}분 전")
    val reminderWeekly: String get() = text("每周都提醒", "每週都提醒", "Every week", "毎週お知らせ", "매주 알림")
    val reminderWeeklyHint: String get() = text("每周这个时候播出时都提醒你，并加入收藏的节目", "每週這個時候播出時都提醒你，並加入收藏的節目", "Remind me each week and save the program", "毎週この時間にお知らせし、お気に入りに追加", "매주 알려 주고 즐겨찾기에 추가")
    val reminderRemove: String get() = text("取消提醒", "取消提醒", "Remove reminder", "お知らせを解除", "알림 해제")
    val doneAction: String get() = text("完成", "完成", "Done", "完了", "완료")
    val reminderOnce: String get() = text("只提醒这一次", "只提醒這一次", "Just this once", "今回だけ", "이번만")
    val reminderWeeklyShort: String get() = text("每周", "每週", "Weekly", "毎週", "매주")
    fun reminderNotificationTitle(title: String): String = text("「$title」快开始了", "「$title」快開始了", "“$title” is about to start", "「$title」がまもなく始まります", "‘$title’ 곧 시작")
    fun reminderNotificationBody(station: String, time: String): String = text("$station · $time 开播，点这里收听", "$station · $time 開播，點這裡收聽", "$station · starts at $time. Tap to listen.", "$station・${time}開始。タップで再生", "$station · $time 시작. 탭하여 듣기")
    val reminderChannelName: String get() = text("开播提醒", "開播提醒", "Program reminders", "放送開始のお知らせ", "방송 시작 알림")
    val favoriteStationAction: String get() = text("收藏这个台", "收藏這個台", "Save station", "放送局をお気に入りに追加", "방송국 즐겨찾기")
    val unfavoriteStationAction: String get() = text("取消收藏这个台", "取消收藏這個台", "Remove saved station", "お気に入りから外す", "즐겨찾기 해제")
    val favoriteProgramAction: String get() = text("收藏这档节目", "收藏這檔節目", "Save this program", "この番組をお気に入りに", "이 프로그램 즐겨찾기")
    val favoriteProgramDone: String get() = text("已收藏这档节目", "已收藏這檔節目", "Program saved", "お気に入りに追加済み", "즐겨찾기됨")
    val remindAction: String get() = text("提醒", "提醒", "Remind", "お知らせ", "알림")
    fun showAllStations(count: Int): String = text("全部 $count 个电台", "全部 $count 個電台", "All $count stations", "全${count}局", "전체 ${count}개 방송국")
    val showFewerStations: String get() = text("收起", "收起", "Show fewer", "閉じる", "접기")
    fun moreAirings(count: Int): String = text("还有 $count 次播出", "還有 $count 次播出", if (count > 1) "$count more airings" else "1 more airing", "ほか${count}回の放送", "다른 방송 ${count}회")
    val hideAirings: String get() = text("收起", "收起", "Hide", "閉じる", "접기")
    val recentStationsTitle: String get() = text("最近听过的台", "最近聽過的台", "Recently played", "最近聴いた放送局", "최근 들은 방송국")
    val recentStationsHint: String get() = text("点一下接着听直播", "點一下接著聽直播", "Tap to listen live", "タップでライブを再生", "탭하면 라이브 재생")
    val continueListeningEmpty: String get() = text(
        "回听过的节目会在这里，从上次停下的地方接着听",
        "回聽過的節目會在這裡，從上次停下的地方接著聽",
        "Replays you start show up here, ready to pick up where you left off",
        "タイムフリーで聴いた番組は、ここから続きを再生できます",
        "다시 듣기한 프로그램을 여기서 이어 들을 수 있어요",
    )

    // ───── 第六轮：节目详情、收藏管理（和 webApp/src/libraryCopy.ts 同一套字）─────
    val programDetailTitle: String get() = text("节目详情", "節目詳情", "Program details", "番組の詳細", "프로그램 정보")
    val backAction: String get() = text("返回", "返回", "Back", "戻る", "뒤로")
    val removedFromHistory: String get() = text("已从继续收听里拿掉", "已從繼續收聽裡拿掉", "Removed from Continue listening", "「続きから聴く」から外しました", "이어 듣기에서 삭제했습니다")
    val removeAction: String get() = text("删除", "刪除", "Remove", "削除", "삭제")
    val closeAction: String get() = text("关闭", "關閉", "Close", "閉じる", "닫기")
    val listenLive: String get() = text("收听直播", "收聽直播", "Listen live", "ライブで聴く", "라이브 듣기")
    val weeklyReminderOn: String get() = text("每周提醒", "每週提醒", "Weekly reminder", "毎週お知らせ", "매주 알림")
    val recentAirings: String get() = text("最近的播出", "最近的播出", "Recent airings", "最近の放送", "최근 방송")
    val recentAiringsHint: String get() = text("过去 7 天的都能回听", "過去 7 天的都能回聽", "Replay anything from the past 7 days", "過去7日間はタイムフリーで", "최근 7일은 다시 듣기 가능")
    val upcomingTag: String get() = text("将播出", "即將播出", "Upcoming", "放送予定", "방송 예정")
    val noAiringsFound: String get() = text("这一周没有找到这档节目的播出", "這一週沒有找到這檔節目的播出", "No airings found this week", "今週の放送は見つかりませんでした", "이번 주 방송을 찾지 못했습니다")
    fun weekdayRange(from: String, to: String): String = text("${from}至$to", "${from}至$to", "$from–$to", "$from〜${to}曜", "$from~${to}요일")
    fun weekdayList(days: List<String>): String = text(days.joinToString("、"), days.joinToString("、"), days.joinToString(", "), days.joinToString("・") + "曜", days.joinToString("·") + "요일")
    val editAction: String get() = text("编辑", "編輯", "Edit", "編集", "편집")
    val removeFromFavorites: String get() = text("移出收藏", "移出收藏", "Remove", "お気に入りから外す", "즐겨찾기에서 삭제")
    fun removedFavorite(name: String): String = text("已取消收藏 $name", "已取消收藏 $name", "Removed $name", "$name をお気に入りから外しました", "$name 즐겨찾기 해제됨")
    val undoAction: String get() = text("撤销", "復原", "Undo", "元に戻す", "실행 취소")
    val unfavoriteAction: String get() = text("取消收藏", "取消收藏", "Remove from saved", "お気に入りから外す", "즐겨찾기 해제")
    val favoriteStationMenu: String get() = text("收藏这个台", "收藏這個台", "Save station", "お気に入りに追加", "즐겨찾기 추가")
    val listenAction: String get() = text("开始收听", "開始收聽", "Listen", "聴く", "듣기")
    fun nowOnAirRange(range: String): String = text("正在播 · $range", "正在播 · $range", "On air · $range", "放送中・$range", "방송 중 · $range")
    val favoriteStationsHintTouch: String get() = text("点一下就开始听 · 长按看在播什么", "點一下就開始聽 · 長按看在播什麼", "Tap to listen · hold to see what's on", "タップで再生・長押しで番組を見る", "탭하면 재생 · 길게 눌러 방송 보기")
    val favoriteStationsHintMouse: String get() = text("点一下就开始听 · 右键看在播什么", "點一下就開始聽 · 右鍵看在播什麼", "Click to listen · right-click to see what's on", "クリックで再生・右クリックで番組を見る", "클릭하면 재생 · 우클릭으로 방송 보기")
    val favoriteProgramsTapHint: String get() = text("点一行看节目详情", "點一行看節目詳情", "Tap for details", "タップで詳細", "탭하면 상세 정보")
    val removeHint: String get() = text("点 ✕ 移出", "點 ✕ 移出", "Tap ✕ to remove", "✕ で外す", "✕로 삭제")

    // ───── 第七轮：新版导览（和 webApp/src/tour/tourCopy.ts 同一套字）─────
    val tourWelcomeTitle: String get() = text("新版的秘密", "新版的秘密", "What’s new", "新しくなったところ", "새로워진 점")
    val tourWelcomeSubtitle: String get() = text("四件事，看完就会用。", "四件事，看完就會用。", "Four things, and you’re set.", "この4つで、もう使いこなせます。", "이 네 가지만 알면 돼요.")
    val tourLiveTitle: String get() = text("蓝色是直播，红色是回听", "藍色是直播，紅色是回聽", "Blue is live, red is replay", "青はライブ、赤はタイムフリー", "파란색은 생방송, 빨간색은 다시 듣기")
    val tourLiveBody: String get() = text(
        "在播放页按住进度条往回拖，松手就从那一刻开始听。过去 7 天的节目都能回听。",
        "在播放頁按住進度條往回拖，放手就從那一刻開始聽。過去 7 天的節目都能回聽。",
        "On the player, hold the progress bar and drag back; let go to listen from that moment. The past 7 days are all there.",
        "再生画面でシークバーを押さえたまま左へ。指を離すと、その時点から聴けます。過去7日間の番組が聴けます。",
        "재생 화면에서 진행 바를 누른 채 뒤로 끌고, 손을 떼면 그 순간부터 들어요. 지난 7일 방송을 모두 들을 수 있어요.",
    )
    val tourSongTitle: String get() = text("从这首歌开始听", "從這首歌開始聽", "Start from a song", "曲の頭から聴く", "이 곡부터 듣기")
    val tourSongBody: String get() = text(
        "播出日志里每首歌右边都有 ▶，点一下直接跳过去。",
        "播出日誌裡每首歌右邊都有 ▶，點一下直接跳過去。",
        "Every song in the log has a ▶. Tap it to jump right there.",
        "放送ログの曲の右にある ▶ で、その曲から再生します。",
        "방송 기록의 곡마다 오른쪽에 ▶가 있어요. 누르면 바로 그 곡으로 가요.",
    )
    val tourSearchTitle: String get() = text("用中文也能搜", "用中文也能搜", "Search in your own words", "日本語以外でも検索", "한국어로도 검색")
    val tourSearchBody: String get() = text(
        "简体、繁体、罗马字、韩文都行，会换成日文写法再找。",
        "簡體、繁體、羅馬字、韓文都行，會換成日文寫法再找。",
        "Chinese, romaji, Korean or English: we turn it into Japanese before searching.",
        "中国語・ローマ字・韓国語でも、日本語の表記に直して探します。",
        "중국어, 로마자, 한국어 모두 일본어 표기로 바꿔서 찾아요.",
    )
    val tourLibraryTitle: String get() = text("收藏和开播提醒", "收藏和開播提醒", "Saves and reminders", "お気に入りと放送通知", "즐겨찾기와 방송 알림")
    val tourLibraryBody: String get() = text(
        "☆ 收藏电台和节目，铃铛在开播前提醒你，都在「我的」里。",
        "☆ 收藏電台和節目，鈴鐺在開播前提醒你，都在「我的」裡。",
        "☆ saves stations and programs, and the bell reminds you before they start. Both live in Library.",
        "☆ で放送局や番組を保存、ベルで放送開始をお知らせ。どちらも「マイ」にあります。",
        "☆로 방송국과 프로그램을 저장하고, 종으로 방송 시작 전에 알려 드려요. 모두 ‘보관함’에 있어요.",
    )
    val tourStart: String get() = text("开始收听", "開始收聽", "Start listening", "聴きはじめる", "듣기 시작")
    val tourAgainNote: String get() = text(
        "以后在「设置 › 关于」里还能再看一遍",
        "以後在「設定 › 關於」裡還能再看一遍",
        "You can see this again in Settings › About",
        "「設定 › 情報」からもう一度見られます",
        "‘설정 › 정보’에서 다시 볼 수 있어요",
    )
    val tourDemoLive: String get() = text("直播", "直播", "Live", "ライブ", "생방송")
    val tourDemoReplay: String get() = text("回听", "回聽", "Replay", "タイムフリー", "다시 듣기")
    val tourGotIt: String get() = text("知道了", "知道了", "Got it", "OK", "알겠어요")
    val tourScrubTitle: String get() = text("按住进度条，往回拖", "按住進度條，往回拖", "Hold the bar and drag back", "シークバーを押さえて左へ", "진행 바를 누른 채 뒤로")
    val tourScrubBodyTouch: String get() = text(
        "手指可以离开进度条，在整个屏幕上左右滑。气泡会告诉你那一刻在放什么，松手就从那里开始回听。",
        "手指可以離開進度條，在整個螢幕上左右滑。氣泡會告訴你那一刻在放什麼，放手就從那裡開始回聽。",
        "Your finger can leave the bar and slide anywhere on the screen. The bubble shows what was playing; let go to replay from there.",
        "指はシークバーから外れても、画面のどこでも左右に動かせます。吹き出しにその時の曲が出て、離すとそこから再生します。",
        "손가락이 진행 바를 벗어나도 화면 어디서든 좌우로 움직일 수 있어요. 말풍선에 그때 나온 곡이 보이고, 손을 떼면 거기서부터 들어요.",
    )
    val tourScrubBodyMouse: String get() = text(
        "拖的时候鼠标可以离开进度条。气泡会告诉你那一刻在放什么，松开就从那里开始回听。",
        "拖的時候滑鼠可以離開進度條。氣泡會告訴你那一刻在放什麼，放開就從那裡開始回聽。",
        "While dragging, the pointer can leave the bar. The bubble shows what was playing; release to replay from there.",
        "ドラッグ中はポインタがシークバーから外れても大丈夫。吹き出しにその時の曲が出て、離すとそこから再生します。",
        "끄는 동안 포인터가 진행 바를 벗어나도 괜찮아요. 말풍선에 그때 나온 곡이 보이고, 놓으면 거기서부터 들어요.",
    )
    val tourReplayTitle: String get() = text("红色就是回听", "紅色就是回聽", "Red means replay", "赤はタイムフリー", "빨간색은 다시 듣기")
    val tourReplayBody: String get() = text(
        "现在听的是已经播过的内容。点「回到直播」随时回来，把圆点拖回最右边也一样。",
        "現在聽的是已經播過的內容。點「回到直播」隨時回來，把圓點拖回最右邊也一樣。",
        "You’re listening to something that already aired. Tap “Back to live” any time, or drag the dot all the way right.",
        "いま聴いているのは放送済みの部分です。「ライブに戻る」か、つまみを右端まで動かすとライブに戻ります。",
        "지금은 이미 방송된 부분을 듣고 있어요. ‘라이브로 돌아가기’를 누르거나 점을 맨 오른쪽까지 끌면 돌아가요.",
    )
    val tourLogTitle: String get() = text("从这首歌开始听", "從這首歌開始聽", "Start from this song", "この曲から聴く", "이 곡부터 듣기")
    val tourLogBody: String get() = text(
        "点歌名右边的 ▶，直接跳到这首歌开始的地方回听，马上就播。",
        "點歌名右邊的 ▶，直接跳到這首歌開始的地方回聽，馬上就播。",
        "Tap ▶ next to a song to jump to where it starts and play right away.",
        "曲名の右の ▶ で、その曲の始まりからすぐに再生します。",
        "곡 이름 오른쪽 ▶를 누르면 그 곡이 시작하는 곳부터 바로 재생해요.",
    )
    val tourLogProgramTitle: String get() = text("从这一档开头听", "從這一檔開頭聽", "Replay from the start", "番組の頭から聴く", "프로그램 처음부터 듣기")
    val tourLogProgramBody: String get() = text(
        "点节目右边的 ▶，从这一档的开头回听，马上就播。放过的歌旁边也有 ▶，能从那首歌开始听。",
        "點節目右邊的 ▶，從這一檔的開頭回聽，馬上就播。播過的歌旁邊也有 ▶，能從那首歌開始聽。",
        "Tap ▶ next to a program to replay it from the start, right away. Songs that have aired have a ▶ too, to start from that song.",
        "番組の右の ▶ で、その番組の最初からすぐに再生します。流れた曲の横の ▶ なら、その曲から聴けます。",
        "프로그램 오른쪽 ▶를 누르면 그 프로그램을 처음부터 바로 다시 들어요. 방송된 곡 옆의 ▶로는 그 곡부터 들을 수 있어요.",
    )
    val tourHoldTitleTouch: String get() = text("长按台标格子", "長按台標格子", "Press and hold a station", "放送局を長押し", "방송국을 길게 누르기")
    val tourHoldTitleMouse: String get() = text("右键台标格子", "右鍵台標格子", "Right-click a station", "放送局を右クリック", "방송국을 우클릭")
    val tourHoldBody: String get() = text(
        "看现在在播什么、开始收听，或者取消收藏。搜索结果里的电台格子也一样。",
        "看現在在播什麼、開始收聽，或者取消收藏。搜尋結果裡的電台格子也一樣。",
        "See what’s on, start listening, or remove it from saved. Station tiles in search work the same way.",
        "いま放送中の番組を見たり、再生したり、お気に入りから外したりできます。検索結果の放送局も同じです。",
        "지금 방송 중인 프로그램을 보거나, 듣거나, 즐겨찾기에서 뺄 수 있어요. 검색 결과의 방송국도 같아요.",
    )
    val tourSearchHintTitle: String get() = text("用中文也能搜", "用中文也能搜", "Search in your own words", "日本語以外でも検索できます", "한국어로도 검색할 수 있어요")
    val tourSearchHintBody: String get() = text(
        "简体、繁体、罗马字、韩文都行，会换成日文写法再找。点一个试试：",
        "簡體、繁體、羅馬字、韓文都行，會換成日文寫法再找。點一個試試：",
        "Chinese, romaji, Korean or English all work; we turn them into Japanese first. Try one:",
        "中国語・ローマ字・韓国語でも、日本語の表記に直して探します。試してみる：",
        "중국어, 로마자, 한국어 모두 일본어 표기로 바꿔서 찾아요. 눌러 보세요:",
    )
    val tourSearchExamples: List<String> get() = listOf("山下达郎", "sunday songbook", "安住绅一郎")
    val tourCloseHint: String get() = text("关闭提示", "關閉提示", "Close tip", "ヒントを閉じる", "도움말 닫기")
    val tourShowAgain: String get() = text("再看一遍新版导览", "再看一遍新版導覽", "Show the tour again", "使い方をもう一度見る", "둘러보기 다시 보기")

    private fun text(
        simplifiedChinese: String,
        traditionalChinese: String,
        english: String,
        japanese: String,
        korean: String,
    ): String = LocalizedText(
        simplifiedChinese = simplifiedChinese,
        traditionalChinese = traditionalChinese,
        english = english,
        japanese = japanese,
        korean = korean,
    ).value(language)
}

/** 都道府县在全部 5 种语言里的名字，供电台搜索匹配。 */
internal fun prefectureNamesInAllLanguages(areaId: String): List<String> =
    prefectureTranslations[areaId]?.allValues().orEmpty()

/** 大区在全部 5 种语言里的名字，供电台搜索匹配。 */
internal fun regionNamesInAllLanguages(regionId: String): List<String> =
    regionTranslations[regionId]?.allValues().orEmpty()

// 下面两张表会被 webApp/scripts/generate-worker-data.mjs 按原格式解析，改格式前先看那个脚本。
private val regionTranslations = mapOf(
    "hokkaido-tohoku" to LocalizedText("北海道・东北", "北海道・東北", "Hokkaido / Tohoku", "北海道・東北", "홋카이도 / 도호쿠"),
    "kanto" to LocalizedText("关东", "關東", "Kanto", "関東", "간토"),
    "hokuriku-koushinetsu" to LocalizedText("北陆・甲信越", "北陸・甲信越", "Hokuriku / Koshinetsu", "北陸・甲信越", "호쿠리쿠 / 고신에쓰"),
    "chubu" to LocalizedText("中部", "中部", "Chubu", "中部", "주부"),
    "kinki" to LocalizedText("近畿", "近畿", "Kinki", "近畿", "긴키"),
    "chugoku-shikoku" to LocalizedText("中国・四国", "中國・四國", "Chugoku / Shikoku", "中国・四国", "주고쿠 / 시코쿠"),
    "kyushu" to LocalizedText("九州・冲绳", "九州・沖繩", "Kyushu / Okinawa", "九州・沖縄", "규슈 / 오키나와"),
)

private val prefectureTranslations = mapOf(
    "JP1" to LocalizedText("北海道", "北海道", "Hokkaido", "北海道", "홋카이도"),
    "JP2" to LocalizedText("青森", "青森", "Aomori", "青森", "아오모리"),
    "JP3" to LocalizedText("岩手", "岩手", "Iwate", "岩手", "이와테"),
    "JP4" to LocalizedText("宫城", "宮城", "Miyagi", "宮城", "미야기"),
    "JP5" to LocalizedText("秋田", "秋田", "Akita", "秋田", "아키타"),
    "JP6" to LocalizedText("山形", "山形", "Yamagata", "山形", "야마가타"),
    "JP7" to LocalizedText("福岛", "福島", "Fukushima", "福島", "후쿠시마"),
    "JP8" to LocalizedText("茨城", "茨城", "Ibaraki", "茨城", "이바라키"),
    "JP9" to LocalizedText("栃木", "栃木", "Tochigi", "栃木", "도치기"),
    "JP10" to LocalizedText("群马", "群馬", "Gunma", "群馬", "군마"),
    "JP11" to LocalizedText("埼玉", "埼玉", "Saitama", "埼玉", "사이타마"),
    "JP12" to LocalizedText("千叶", "千葉", "Chiba", "千葉", "지바"),
    "JP13" to LocalizedText("东京", "東京", "Tokyo", "東京", "도쿄"),
    "JP14" to LocalizedText("神奈川", "神奈川", "Kanagawa", "神奈川", "가나가와"),
    "JP15" to LocalizedText("新潟", "新潟", "Niigata", "新潟", "니가타"),
    "JP16" to LocalizedText("富山", "富山", "Toyama", "富山", "도야마"),
    "JP17" to LocalizedText("石川", "石川", "Ishikawa", "石川", "이시카와"),
    "JP18" to LocalizedText("福井", "福井", "Fukui", "福井", "후쿠이"),
    "JP19" to LocalizedText("山梨", "山梨", "Yamanashi", "山梨", "야마나시"),
    "JP20" to LocalizedText("长野", "長野", "Nagano", "長野", "나가노"),
    "JP21" to LocalizedText("岐阜", "岐阜", "Gifu", "岐阜", "기후"),
    "JP22" to LocalizedText("静冈", "靜岡", "Shizuoka", "静岡", "시즈오카"),
    "JP23" to LocalizedText("爱知", "愛知", "Aichi", "愛知", "아이치"),
    "JP24" to LocalizedText("三重", "三重", "Mie", "三重", "미에"),
    "JP25" to LocalizedText("滋贺", "滋賀", "Shiga", "滋賀", "시가"),
    "JP26" to LocalizedText("京都", "京都", "Kyoto", "京都", "교토"),
    "JP27" to LocalizedText("大阪", "大阪", "Osaka", "大阪", "오사카"),
    "JP28" to LocalizedText("兵库", "兵庫", "Hyogo", "兵庫", "효고"),
    "JP29" to LocalizedText("奈良", "奈良", "Nara", "奈良", "나라"),
    "JP30" to LocalizedText("和歌山", "和歌山", "Wakayama", "和歌山", "와카야마"),
    "JP31" to LocalizedText("鸟取", "鳥取", "Tottori", "鳥取", "돗토리"),
    "JP32" to LocalizedText("岛根", "島根", "Shimane", "島根", "시마네"),
    "JP33" to LocalizedText("冈山", "岡山", "Okayama", "岡山", "오카야마"),
    "JP34" to LocalizedText("广岛", "廣島", "Hiroshima", "広島", "히로시마"),
    "JP35" to LocalizedText("山口", "山口", "Yamaguchi", "山口", "야마구치"),
    "JP36" to LocalizedText("德岛", "德島", "Tokushima", "徳島", "도쿠시마"),
    "JP37" to LocalizedText("香川", "香川", "Kagawa", "香川", "가가와"),
    "JP38" to LocalizedText("爱媛", "愛媛", "Ehime", "愛媛", "에히메"),
    "JP39" to LocalizedText("高知", "高知", "Kochi", "高知", "고치"),
    "JP40" to LocalizedText("福冈", "福岡", "Fukuoka", "福岡", "후쿠오카"),
    "JP41" to LocalizedText("佐贺", "佐賀", "Saga", "佐賀", "사가"),
    "JP42" to LocalizedText("长崎", "長崎", "Nagasaki", "長崎", "나가사키"),
    "JP43" to LocalizedText("熊本", "熊本", "Kumamoto", "熊本", "구마모토"),
    "JP44" to LocalizedText("大分", "大分", "Oita", "大分", "오이타"),
    "JP45" to LocalizedText("宫崎", "宮崎", "Miyazaki", "宮崎", "미야자키"),
    "JP46" to LocalizedText("鹿儿岛", "鹿兒島", "Kagoshima", "鹿児島", "가고시마"),
    "JP47" to LocalizedText("冲绳", "沖繩", "Okinawa", "沖縄", "오키나와"),
)
