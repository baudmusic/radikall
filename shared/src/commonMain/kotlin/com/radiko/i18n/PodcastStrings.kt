package com.radiko.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.radiko.settings.AppLanguage

/** 播客的文案（五种语言），和 Web 端 podcast/copy.ts 一致。 */
internal class PodcastStrings(private val language: AppLanguage) {
    private fun p(zhCN: String, zhTW: String, en: String, ja: String, ko: String) = language.pick(zhCN, zhTW, en, ja, ko)

    /** 列表里没听过的新的一集前面。 */
    val fresh get() = p("新", "新", "New", "新着", "새 글")
    val podcast get() = p("播客", "Podcast", "Podcast", "ポッドキャスト", "팟캐스트")
    fun episodes(count: Int) = p("${count} 集", "${count} 集", if (count == 1) "1 episode" else "${count} episodes", "${count}本", "${count}개")
    val everyEpisode get() = p("每一集", "每一集", "Episodes", "エピソード", "에피소드")
    val newestFirst get() = p("从新到旧", "從新到舊", "Newest first", "新しい順", "최신순")
    val oldestFirst get() = p("从旧到新", "從舊到新", "Oldest first", "古い順", "오래된순")
    fun minutes(count: Int) = p("${count} 分", "${count} 分", "${count} min", "${count}分", "${count}분")
    fun left(count: Int) = p("还剩 ${count} 分", "還剩 ${count} 分", "${count} min left", "残り${count}分", "${count}분 남음")
    val finished get() = p("听完了", "聽完了", "Played", "再生済み", "다 들음")
    fun guest(name: String) = p("嘉宾 ${name}", "來賓 ${name}", "Guest: ${name}", "ゲスト ${name}", "게스트 ${name}")
    fun untitled(day: String) = p("${day} 那一集", "${day} 那一集", "Episode of ${day}", "${day}の回", "${day} 방송분")
    val share get() = p("分享", "分享", "Share", "共有", "공유")
    val linkCopied get() = p("链接已复制", "已複製連結", "Link copied", "リンクをコピーしました", "링크를 복사했습니다")
    val loadFailed get() = p("没能取到这个播客", "無法取得這個 Podcast", "Couldn’t load this podcast", "このポッドキャストを読み込めませんでした", "이 팟캐스트를 불러오지 못했습니다")
    val retry get() = p("重试", "重試", "Try again", "再試行", "다시 시도")
    val loading get() = p("加载中", "載入中", "Loading", "読み込み中", "불러오는 중")
    fun allParts(count: Int) = p("全部 ${count} 段", "全部 ${count} 段", "All ${count} parts", "全${count}パート", "전체 ${count}개 구간")
    val fewerParts get() = p("收起", "收起", "Show less", "閉じる", "접기")
    fun older(count: Int) = p("更早的 ${count} 集", "更早的 ${count} 集", "${count} older episodes", "以前の${count}本", "이전 에피소드 ${count}개")
    fun loadingOlder(got: Int, total: Int) = p("正在取更早的 · ${got} / ${total}", "正在取更早的 · ${got} / ${total}", "Loading older episodes · ${got} / ${total}", "以前の回を読み込み中 · ${got} / ${total}", "이전 에피소드 불러오는 중 · ${got} / ${total}")
    val olderFailed get() = p("更早的没能取到", "更早的無法取得", "Couldn’t load older episodes", "以前の回を読み込めませんでした", "이전 에피소드를 불러오지 못했습니다")
    fun notFound(total: Int, missing: Int) = p("一共 ${total} 集，有 ${missing} 集没找到，可能已经下架。", "一共 ${total} 集，有 ${missing} 集沒找到，可能已經下架。", "${missing} of ${total} episodes weren’t found. They may be gone.", "全${total}本のうち${missing}本は見つかりませんでした。配信が終了した可能性があります。", "전체 ${total}개 중 ${missing}개를 찾지 못했습니다. 내려갔을 수 있습니다.")
    val allYears get() = p("全部", "全部", "All", "すべて", "전체")
    fun play(title: String) = p("播放 ${title}", "播放 ${title}", "Play ${title}", "${title}を再生", "${title} 재생")
    val pause get() = p("暂停", "暫停", "Pause", "一時停止", "일시정지")
    val resume get() = p("播放", "播放", "Play", "再生", "재생")
    val back15 get() = p("后退 15 秒", "倒退 15 秒", "Back 15 seconds", "15秒戻る", "15초 뒤로")
    val forward30 get() = p("前进 30 秒", "快轉 30 秒", "Forward 30 seconds", "30秒進む", "30초 앞으로")
    val previous get() = p("上一集", "上一集", "Previous episode", "前のエピソード", "이전 에피소드")
    val next get() = p("下一集", "下一集", "Next episode", "次のエピソード", "다음 에피소드")
    val speed get() = p("播放速度", "播放速度", "Playback speed", "再生速度", "재생 속도")
    val progress get() = p("播放进度", "播放進度", "Playback position", "再生位置", "재생 위치")
    val timeline get() = p("这一集的时间轴", "這一集的時間軸", "In this episode", "この回のタイムライン", "이 에피소드의 타임라인")
    fun parts(count: Int) = p("${count} 段", "${count} 段", if (count == 1) "1 part" else "${count} parts", "${count}パート", "${count}개 구간")
    fun playFrom(time: String) = p("从 ${time} 开始听", "從 ${time} 開始聽", "Play from ${time}", "${time}から聴く", "${time}부터 듣기")
    val upNext get() = p("听完接着放", "聽完接著播", "Up next", "次に再生", "이어서 재생")
    val autoNext get() = p("自动接着放", "自動接著播", "Plays automatically", "続けて再生", "자동으로 이어서 재생")
    val stopAfter get() = p("放完就停", "播完就停", "Stops after this one", "この回で停止", "이 에피소드 후 정지")
    val about get() = p("关于这一集", "關於這一集", "About this episode", "この回について", "이 에피소드 소개")
    val networkError get() = p("网络断了，点播放再试一次", "網路斷了，按播放再試一次", "Connection lost. Press play to try again", "通信が切れました。再生を押すともう一度試します", "연결이 끊겼습니다. 재생을 눌러 다시 시도하세요")
    val goneError get() = p("这一集已经下架了", "這一集已經下架了", "This episode is no longer available", "この回は配信が終了しています", "이 에피소드는 더 이상 제공되지 않습니다")
    val collapse get() = p("收起", "收起", "Close", "閉じる", "접기")
    val on get() = p("开着", "開著", "On", "オン", "켜짐")
    val unsave get() = p("移出收藏", "移出收藏", "Remove from favorites", "お気に入りから外す", "즐겨찾기에서 삭제")
    val alerts get() = p("新的一集提醒", "新一集提醒", "New episode alerts", "新しい回を通知", "새 에피소드 알림")
    val alertsNote get() = p("有新的一集时告诉你。App 开着的时候才会查", "有新的一集時告訴你。App 開著的時候才會查", "You’ll be told about new episodes while the app is open", "新しいエピソードをお知らせします。アプリを開いている間だけ確認します", "새 에피소드가 나오면 알려 드립니다. 앱이 열려 있을 때만 확인합니다")
    val updates get() = p("播客更新", "Podcast 更新", "New podcast episodes", "ポッドキャストの新着", "팟캐스트 새 소식")
    val savedTitle get() = p("收藏的播客", "收藏的 Podcast", "Favorite podcasts", "お気に入りのポッドキャスト", "즐겨찾는 팟캐스트")
    val hasNew get() = p("有新的一集", "有新的一集", "New episode", "新しい回あり", "새 에피소드 있음")
    val neverExpires get() = p("不会过期", "不會過期", "No time limit", "期限なし", "기한 없음")
    val dismissNew get() = p("不听这一集", "不聽這一集", "Skip this episode", "この回は聴かない", "이 에피소드 건너뛰기")
    val dismissed get() = p("已从更新里拿掉", "已從更新裡拿掉", "Removed from new episodes", "新着から外しました", "새 소식에서 뺐습니다")
    val forget get() = p("从继续收听里拿掉", "從繼續收聽裡拿掉", "Remove from Continue listening", "「続きから聴く」から外す", "이어 듣기에서 삭제")
    val forgotten get() = p("已从继续收听里拿掉", "已從繼續收聽裡拿掉", "Removed from Continue listening", "「続きから聴く」から外しました", "이어 듣기에서 삭제했습니다")
    val latestEpisode get() = p("播放最新一集", "播放最新一集", "Play the latest episode", "最新回を再生", "최신 에피소드 재생")
    val podcastHome get() = p("播客主页", "Podcast 主頁", "Podcast page", "ポッドキャストのページ", "팟캐스트 페이지")
    val laterEpisode get() = p("这一集稍后听", "這一集稍後聽", "Listen to this episode later", "この回をあとで聴く", "이 에피소드 나중에 듣기")
    val fewer get() = p("收起", "收起", "Show less", "閉じる", "접기")
    fun unheard(count: Int) = p("${count} 集没听", "${count} 集沒聽", "${count} unplayed", "未再生${count}本", "안 들은 에피소드 ${count}개")
    fun newEpisode(title: String) = p("有新的一集：${title}", "有新的一集：${title}", "New episode: ${title}", "新しい回：${title}", "새 에피소드: ${title}")
    val radio get() = p("广播", "廣播", "Radio", "ラジオ", "라디오")
    val today get() = p("今天", "今天", "today", "今日", "오늘")
    val yesterday get() = p("昨天", "昨天", "yesterday", "昨日", "어제")
    val charts get() = p("榜单", "排行榜", "Charts", "ランキング", "차트")
    val channelChart get() = p("频道榜", "頻道榜", "Shows", "番組", "채널")
    val episodeChart get() = p("单集榜", "單集榜", "Episodes", "エピソード", "에피소드")
    val chartHint get() = p("radiko 上听得最多的", "radiko 上最多人聽的", "Most played on radiko", "radikoの人気順", "radiko 인기순")
    val newestUpdated get() = p("刚更新的在前面", "剛更新的在前面", "Recently updated first", "更新が新しい順", "최근 업데이트순")
    val categories get() = p("分类", "分類", "Categories", "カテゴリー", "카테고리")
    val chartFailed get() = p("没能取到，检查一下网络", "無法取得，請檢查網路", "Couldn’t load. Check your connection", "読み込めませんでした。通信状況をご確認ください", "불러오지 못했습니다. 연결을 확인하세요")
    val earlier get() = p("再早的，听播客", "更早的，聽 Podcast", "Earlier shows, as a podcast", "それより前はポッドキャストで", "그 이전은 팟캐스트로")
    val guestLabel get() = p("嘉宾", "來賓", "Guests", "ゲスト", "게스트")
    val radioShow get() = p("广播节目", "廣播節目", "Radio show", "ラジオ番組", "라디오 프로그램")

    /** 一个人做客的播客。 */
    val guestSpots get() = p("做客的播客", "作客的 Podcast", "Guest episodes", "ゲスト出演の回", "게스트로 나온 에피소드")

    /** 3 个（播客） */
    fun shows(count: Int) = p("${count} 个", "${count} 個", if (count == 1) "1 show" else "${count} shows", "${count}番組", "${count}개")
    val asPodcast get() = p("也有播客", "也有 Podcast", "Also a podcast", "ポッドキャストでも", "팟캐스트로도")
    val noExpiry get() = p("不会过期，歌一般会剪掉", "不會過期，歌一般會剪掉", "No time limit; songs are usually cut", "期限なし。曲は省かれることがほとんど", "기한 없음, 노래는 대개 빠짐")
    val segments get() = p("按环节剪开，不会过期", "按單元剪開，不會過期", "Split by segment, no time limit", "コーナーごと、期限なし", "코너별, 기한 없음")
    val segment get() = p("不会过期", "不會過期", "No time limit", "期限なし", "기한 없음")
    fun updated(day: String) = p(if (day.lastOrNull()?.isDigit() == true) "${day} 更新" else "${day}更新", if (day.lastOrNull()?.isDigit() == true) "${day} 更新" else "${day}更新", day, "${day}更新", "${day} 업데이트")
    fun all(count: Int) = p("全部 ${count}", "全部 ${count}", "All ${count}", "すべて（${count}）", "전체 ${count}")
    val moreShows get() = p("再看 20 个", "再看 20 個", "Show 20 more", "さらに20件", "20개 더 보기")
    fun playLatest(title: String) = p("播放 ${title} 的最新一集", "播放 ${title} 的最新一集", "Play the latest episode of ${title}", "${title}の最新回を再生", "${title} 최신 에피소드 재생")
    fun wholeShow(length: String) = p("整期 ${length}", "整集 ${length}", "${length} each", "1回 ${length}", "1회 ${length}")

    /** 和 PODCAST_CATEGORIES 一一对应。 */
    val categoryNames: List<String> get() = p(
        "喜剧|社会文化|艺术|新闻|音乐|健康|休闲|商业|教育|小说|影视|体育|真实案件|亲子|宗教|历史|科技|科学|行政",
        "喜劇|社會文化|藝術|新聞|音樂|健康|休閒|商業|教育|小說|影視|體育|真實案件|親子|宗教|歷史|科技|科學|行政",
        "Comedy|Society|Arts|News|Music|Health|Leisure|Business|Education|Fiction|TV & film|Sports|True crime|Family|Religion|History|Technology|Science|Government",
        "お笑い|社会・文化|アート|ニュース|音楽|健康|レジャー|ビジネス|教育|小説|テレビ・映画|スポーツ|事件・犯罪|キッズ・家族|宗教|歴史|テクノロジー|科学|行政",
        "코미디|사회·문화|예술|뉴스|음악|건강|여가|비즈니스|교육|소설|TV·영화|스포츠|실화·범죄|가족|종교|역사|기술|과학|행정",
    ).split('|')
}

@Composable
internal fun podcastStrings(): PodcastStrings {
    val language = currentAppLanguage()
    return remember(language) { PodcastStrings(language) }
}

/** 任务栏上的两个按钮：上一集、下一集。 */
fun episodeStepLabels(language: AppLanguage): Pair<String, String> = PodcastStrings(language).run { previous to next }
