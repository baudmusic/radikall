package com.radiko.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.radiko.settings.AppLanguage

/** 收藏的歌和人、时间点分享、稍后听的文案（五种语言），和 Web 端 savedCopy.ts 一致。 */
internal class SavedStrings(private val language: AppLanguage) {
    private fun p(zhCN: String, zhTW: String, en: String, ja: String, ko: String) = language.pick(zhCN, zhTW, en, ja, ko)

    fun all(count: Int) = p("全部 ${count}", "全部 ${count}", "All ${count}", "すべて ${count}", "전체 ${count}")
    val copied get() = p("已复制", "已複製", "Copied", "コピーしました", "복사됨")

    // ───────────── 歌 ─────────────

    val saveLabel get() = p("收藏", "收藏", "Save", "お気に入り", "즐겨찾기")
    val savedLabel get() = p("已收藏", "已收藏", "Saved", "お気に入り済み", "즐겨찾기됨")
    val songsTitle get() = p("收藏的歌", "收藏的歌", "Saved songs", "お気に入りの曲", "즐겨찾는 노래")
    fun saveSong(title: String) = p("收藏 ${title}", "收藏 ${title}", "Save ${title}", "${title} をお気に入りに追加", "${title} 즐겨찾기")
    fun openSong(title: String) = p("${title} 的歌曲卡", "${title} 的歌曲卡", "About ${title}", "${title} の詳細", "${title} 정보")
    val copySong get() = p("复制歌名", "複製歌名", "Copy title", "曲名をコピー", "곡명 복사")
    val copyList get() = p("复制歌单", "複製歌單", "Copy list", "リストをコピー", "목록 복사")
    fun songCount(count: Int) = p("${count} 首", "${count} 首", "${count} song${if (count == 1) "" else "s"}", "${count}曲", "${count}곡")
    val heardTitle get() = p("在广播里听到过", "在廣播裡聽到過", "Heard on the radio", "ラジオで聴いた", "라디오에서 들음")
    val heardHint get() = p("从这首歌开始听", "從這首歌開始聽", "Play from this song", "この曲から再生", "이 곡부터 듣기")
    fun playFromSong(at: String) = p("从 ${at} 开始听", "從 ${at} 開始聽", "Play from ${at}", "${at} から再生", "${at}부터 듣기")
    val replayEnded get() = p("已过回听期", "已過回聽期", "No longer available", "配信終了", "다시 듣기 종료")
    val fullVersion get() = p("去听完整版", "去聽完整版", "Listen in full", "フルで聴く", "전곡 듣기")
    val fullVersionHint get() = p("直接打开这首歌", "直接開啟這首歌", "Opens this song", "この曲を開きます", "이 곡을 엽니다")
    val serviceSearch get() = p("搜索结果", "搜尋結果", "Search results", "検索結果", "검색 결과")
    val serviceFinding get() = p("正在找", "正在找", "Looking", "検索中", "찾는 중")
    val serviceNone get() = p("没找到", "沒找到", "Not found", "見つかりません", "찾지 못함")
    val fromThisSong get() = p("从这首开始听", "從這首開始聽", "Play from here", "この曲から再生", "이 곡부터 듣기")
    val songCard get() = p("看这首歌", "看這首歌", "About this song", "この曲について", "이 곡 정보")

    // ───────────── 人 ─────────────

    val host get() = p("主持", "主持", "Host", "パーソナリティ", "진행")
    val guest get() = p("嘉宾", "來賓", "Guest", "ゲスト", "게스트")
    val peopleTitle get() = p("收藏的人", "收藏的人", "Saved people", "お気に入りの人", "즐겨찾는 사람")
    val personRow get() = p("人物", "人物", "Person", "出演者", "인물")
    val regularShows get() = p("固定节目", "固定節目", "Regular shows", "レギュラー番組", "고정 프로그램")
    fun showCount(count: Int) = p("${count} 档", "${count} 檔", "${count} show${if (count == 1) "" else "s"}", "${count}番組", "${count}개")
    val guestShows get() = p("做客", "作客", "Guest spots", "ゲスト出演", "게스트 출연")
    val twoWeeks get() = p("前后一周", "前後一週", "This week and last", "前後1週間", "앞뒤 1주")
    val chipReplay get() = p("点日期回听", "點日期回聽", "Tap a date to replay", "日付をタップで再生", "날짜를 눌러 다시 듣기")
    val chipRemind get() = p("还没播，点了到时提醒", "還沒播，點了到時提醒", "Not aired yet: tap for a reminder", "放送前：タップでお知らせ", "방송 전: 눌러서 알림")
    val noReplay get() = p("不能回听", "不能回聽", "No replay", "タイムフリー対象外", "다시 듣기 불가")
    val asGuest get() = p("作为嘉宾", "作為來賓", "as a guest", "ゲスト出演", "게스트로 출연")
    val guestAlerts get() = p("做客时提醒我", "作客時提醒我", "Alert me to guest spots", "ゲスト出演をお知らせ", "게스트 출연 알림")
    val noShows get() = p("前后一周没有找到出演的节目", "前後一週沒有找到出演的節目", "No shows found this week or last", "前後1週間の出演は見つかりませんでした", "앞뒤 1주간 출연을 찾지 못했습니다")
    val personFailed get() = p("没有取到，稍后再试", "沒有取到，稍後再試", "Could not load. Try again later.", "読み込めませんでした", "불러오지 못했습니다")
    val less get() = p("收起", "收起", "Show less", "閉じる", "접기")

    // ───────────── 分享 ─────────────

    val share get() = p("分享", "分享", "Share", "共有", "공유")
    val shareMoment get() = p("分享这一刻", "分享這一刻", "Share this moment", "この瞬間を共有", "이 순간 공유")
    val sharePart get() = p("分享这一段", "分享這一段", "Share this part", "このパートを共有", "이 부분 공유")
    val shareSong get() = p("分享这首歌", "分享這首歌", "Share this song", "この曲を共有", "이 곡 공유")
    val startFrom get() = p("从哪里开始", "從哪裡開始", "Start from", "開始位置", "시작 위치")
    val startNow get() = p("这一刻", "這一刻", "This moment", "この瞬間", "이 순간")
    val startSong get() = p("这首歌开头", "這首歌開頭", "Song start", "曲の頭", "곡 처음")
    val startPart get() = p("这一段开头", "這一段開頭", "Part start", "パートの頭", "이 부분 처음")
    val startProgram get() = p("节目开头", "節目開頭", "Program start", "番組の頭", "프로그램 처음")
    fun shareNote(time: String, until: String) = p("朋友打开就从 ${time} 开始听，${until}前有效", "朋友開啟就從 ${time} 開始聽，${until}前有效", "Opens at ${time}. Works until ${until}", "${time} から再生されます（${until} まで）", "${time}부터 재생됩니다 (${until}까지)")
    val shareLiveNote get() = p("这档节目不能回听，朋友打开的是直播", "這檔節目不能回聽，朋友開啟的是直播", "This program has no replay. The link opens the live stream.", "この番組はタイムフリー対象外です。リンクはライブを開きます", "다시 들을 수 없는 프로그램이라 링크는 라이브로 열립니다")
    /** 「12/28 清晨 5 点」 */
    fun until(day: String) = p("${day} 清晨 5 点", "${day} 清晨 5 點", "5:00 on ${day}", "${day} 午前5時", "${day} 오전 5시")
    val copyLink get() = p("复制链接", "複製連結", "Copy link", "リンクをコピー", "링크 복사")
    val saveImage get() = p("保存图片", "儲存圖片", "Save image", "画像を保存", "이미지 저장")
    val imageFailed get() = p("图片没做出来，链接照样能用", "圖片沒做出來，連結照樣能用", "The image failed. The link still works.", "画像を作れませんでした。リンクは使えます", "이미지를 만들지 못했습니다. 링크는 사용할 수 있습니다")
    val officialLink get() = p("朋友在日本？复制 radiko 官方链接", "朋友在日本？複製 radiko 官方連結", "Friend in Japan? Copy the radiko link", "radiko 公式リンクをコピー", "친구가 일본에 있나요? radiko 공식 링크 복사")
    val scanToListen get() = p("扫码，从这一刻开始听", "掃碼，從這一刻開始聽", "Scan to listen from here", "読み取って、ここから聴く", "스캔하면 여기부터 재생")

    // ───────────── 稍后听 ─────────────

    val laterTitle get() = p("稍后听", "稍後聽", "Listen later", "あとで聴く", "나중에 듣기")
    val noLaterYet get() = p(
        "在节目主页、播客主页里展开一期，点「稍后听」；也可以长按时间轴里的一段",
        "在節目主頁、Podcast 主頁裡展開一期，點「稍後聽」；也可以長按時間軸裡的一段",
        "Open an episode on a program or podcast page and tap Later, or hold a part of the timeline",
        "番組やポッドキャストのページで各回を開いて「あとで聴く」、またはタイムラインを長押し",
        "프로그램이나 팟캐스트 페이지에서 회차를 펼쳐 「나중에」를 누르거나 타임라인을 길게 누르세요",
    )
    val goSee get() = p("去看", "去看", "View", "見る", "보기")
    val laterAdd get() = p("稍后听", "稍後聽", "Later", "あとで聴く", "나중에")
    val laterAdded get() = p("已加入", "已加入", "Added", "追加済み", "추가됨")
    fun laterAddLabel(what: String) = p("${what} 加到稍后听", "${what} 加到稍後聽", "Listen to ${what} later", "${what} をあとで聴く", "${what} 나중에 듣기")
    val laterPart get() = p("这一段稍后听", "這一段稍後聽", "Listen to this part later", "このパートをあとで聴く", "이 부분 나중에 듣기")
    val laterProgram get() = p("整档稍后听", "整檔稍後聽", "Listen to the program later", "番組をあとで聴く", "프로그램 나중에 듣기")
    val addedToLater get() = p("已加到稍后听", "已加到稍後聽", "Added to Listen later", "あとで聴くに追加しました", "나중에 듣기에 추가됨")
    val removedFromLater get() = p("已移出稍后听", "已移出稍後聽", "Removed from Listen later", "あとで聴くから外しました", "나중에 듣기에서 삭제됨")
    val laterRemove get() = p("移出稍后听", "移出稍後聽", "Remove from Later", "あとで聴くから外す", "나중에 듣기에서 삭제")
    fun laterSummary(count: Int, length: String) = p("${count} 档 · 共 ${length}", "${count} 檔 · 共 ${length}", "${count} · ${length}", "${count}件・${length}", "${count}개 · ${length}")
    val autoNext get() = p("听完接着播下一档", "聽完接著播下一檔", "Play the next one after", "続けて次を再生", "이어서 다음 재생")
    val notAiredYet get() = p("还没播", "還沒播", "Not aired yet", "放送前", "방송 전")
    fun readyWhen(at: String) = p("${at} 播完就能听", "${at} 播完就能聽", "Ready after ${at}", "${at} の放送後に聴けます", "${at} 방송 후 재생 가능")
    val laterFoot get() = p(
        "方块是还能回听几天，播客不会过期。听完的自动移走，到期的自动消失。",
        "方塊是還能回聽幾天，Podcast 不會過期。聽完的自動移走，到期的自動消失。",
        "Squares show the days left; podcasts have no time limit. Finished and expired items disappear on their own.",
        "四角は残り日数です。ポッドキャストに期限はありません。聴き終えたものと期限切れは自動で消えます。",
        "네모는 남은 날수입니다. 팟캐스트는 기한이 없습니다. 다 들은 것과 만료된 것은 자동으로 사라집니다.",
    )
    fun daysLeft(days: Int) = p("还有 ${days} 天", "還有 ${days} 天", "${days} days left", "あと${days}日", "${days}일 남음")
    val expiresTomorrow get() = p("明早 5 点到期", "明早 5 點到期", "Expires tomorrow 5 a.m.", "明朝5時まで", "내일 오전 5시까지")
    val expiresToday get() = p("今早 5 点到期", "今早 5 點到期", "Expires today 5 a.m.", "今朝5時まで", "오늘 오전 5시까지")
    fun partOf(length: String, program: String) = p("${length}片段 · ${program}", "${length}片段 · ${program}", "${length} part · ${program}", "${length}のパート・${program}", "${length} 구간 · ${program}")
    val upNext get() = p("接下来", "接下來", "Up next", "次に再生", "다음 재생")
    fun laterRemaining(count: Int) = p("稍后听还有 ${count} 档", "稍後聽還有 ${count} 檔", "${count} in Listen later", "あとで聴く 残り${count}件", "나중에 듣기 ${count}개")
    fun startsIn(seconds: Int) = p("${seconds} 秒后播放", "${seconds} 秒後播放", "Starts in ${seconds} s", "${seconds}秒後に再生", "${seconds}초 후 재생")
    val stayHere get() = p("先停在这", "先停在這", "Not now", "ここで止める", "여기서 멈추기")
    val playNow get() = p("现在就播", "現在就播", "Play now", "今すぐ再生", "지금 재생")
    val finished get() = p("听完了，已移出稍后听", "聽完了，已移出稍後聽", "Finished and removed from Later", "聴き終えたので外しました", "다 들어서 목록에서 뺐습니다")
    val putBack get() = p("放回去", "放回去", "Put back", "戻す", "되돌리기")
    val playFromHere get() = p("从这里听", "從這裡聽", "Play from here", "ここから再生", "여기부터 듣기")
    val playFromStart get() = p("从头听", "從頭聽", "Play from the start", "最初から再生", "처음부터 듣기")

    fun hoursMinutes(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> p("$m 分钟", "$m 分鐘", "$m min", "${m}分", "${m}분")
            m == 0 -> p("$h 小时", "$h 小時", "$h h", "${h}時間", "${h}시간")
            else -> p("$h 小时 $m 分", "$h 小時 $m 分", "$h h $m min", "${h}時間${m}分", "${h}시간 ${m}분")
        }
    }
}

@Composable
internal fun savedStrings(): SavedStrings {
    val language = currentAppLanguage()
    return remember(language) { SavedStrings(language) }
}
