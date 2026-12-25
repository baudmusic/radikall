package com.radiko.genre

import com.radiko.settings.AppLanguage

/**
 * 面板上印的字：什么节目、谁在说。radiko 给每档节目标的两套类型（节目表里的 <genre>），意思相近的并在一起。
 * 顺序和每段的长短按 [usual] 排：东京 2026-12 的一周里各有多少档。写死在这里，面板就像印好的，数据到了也不会挪动。
 * Web 端是 genre/genres.ts，改一边要一起改。
 */
enum class GenreAxis {
    Type, Host;

    val other: GenreAxis get() = if (this == Type) Host else Type
}

class Genre internal constructor(
    val id: String,
    /** radiko 的编号。 */
    val codes: List<String>,
    val usual: Int,
    /** 简中、繁中、英、日、韩。 */
    private val names: List<String>,
    /** 面板上地方小，印短一点的。 */
    private val shorts: List<String> = names,
) {
    fun name(language: AppLanguage) = names[language.column]
    fun short(language: AppLanguage) = shorts[language.column]
}

private val AppLanguage.column: Int
    get() = when (this) {
        AppLanguage.SIMPLIFIED_CHINESE -> 0
        AppLanguage.TRADITIONAL_CHINESE -> 1
        AppLanguage.JAPANESE -> 3
        AppLanguage.KOREAN -> 4
        else -> 2
    }

object Genres {
    /** 官方没标类型的也不能丢。 */
    const val OTHER = "other"

    private val types = listOf(
        Genre("talk", listOf("P007"), 356, listOf("聊天", "聊天", "Talk", "トーク", "토크")),
        Genre("music", listOf("P005"), 312, listOf("音乐", "音樂", "Music", "音楽", "음악")),
        Genre("variety", listOf("P006"), 137, listOf("综艺", "綜藝", "Variety", "バラエティ", "버라이어티")),
        Genre("info", listOf("P003"), 70, listOf("资讯", "資訊", "Info", "情報", "정보")),
        Genre("news", listOf("P001"), 47, listOf("新闻", "新聞", "News", "ニュース・天気・交通", "뉴스"), listOf("新闻", "新聞", "News", "ニュース", "뉴스")),
        Genre("anime", listOf("P008"), 38, listOf("动漫", "動漫", "Anime", "アニラジ", "애니")),
        Genre("culture", listOf("P015", "P012"), 37, listOf("知识", "知識", "Learning", "教養・趣味", "교양"), listOf("知识", "知識", "Learning", "教養", "교양")),
        Genre("life", listOf("P021"), 26, listOf("生活", "生活", "Lifestyle", "ライフスタイル", "라이프스타일"), listOf("生活", "生活", "Life", "暮らし", "생활")),
        Genre("money", listOf("P013", "P020"), 21, listOf("经济", "經濟", "Business", "経済・投資", "경제"), listOf("经济", "經濟", "Business", "経済", "경제")),
        Genre("shopping", listOf("P018"), 21, listOf("购物", "購物", "Shopping", "ショッピング", "쇼핑"), listOf("购物", "購物", "Shopping", "通販", "쇼핑")),
        Genre("sports", listOf("P002"), 19, listOf("体育", "體育", "Sports", "スポーツ", "스포츠")),
        Genre("racing", listOf("P019"), 16, listOf("赛马赛艇", "賽馬賽艇", "Racing", "公営競技", "경마·경정"), listOf("赛马", "賽馬", "Racing", "競馬など", "경마")),
        Genre("drama", listOf("P004"), 11, listOf("广播剧", "廣播劇", "Drama", "ドラマ", "드라마")),
        Genre("faith", listOf("P016"), 7, listOf("宗教", "宗教", "Religion", "宗教", "종교")),
        Genre("health", listOf("P017", "P010", "P011"), 6, listOf("健康", "健康", "Health", "健康・医療・福祉", "건강"), listOf("健康", "健康", "Health", "健康", "건강")),
        Genre("documentary", listOf("P009"), 3, listOf("纪实", "紀實", "Documentary", "ドキュメンタリー", "다큐멘터리"), listOf("纪实", "紀實", "Docs", "記録", "다큐")),
        Genre("rakugo", listOf("P014"), 2, listOf("落语", "落語", "Rakugo", "落語", "라쿠고")),
        Genre("film", listOf("P022"), 2, listOf("电影", "電影", "Film", "映画", "영화")),
        Genre(OTHER, listOf(), 261, listOf("其它", "其他", "Other", "その他", "기타")),
    )

    private val hosts = listOf(
        Genre("musician", listOf("C004"), 200, listOf("音乐人", "音樂人", "Musicians", "ミュージシャン", "뮤지션"), listOf("音乐人", "音樂人", "Musicians", "音楽家", "뮤지션")),
        Genre("talent", listOf("C010"), 128, listOf("艺人", "藝人", "TV personalities", "タレント", "방송인"), listOf("艺人", "藝人", "TV stars", "タレント", "방송인")),
        Genre("dj", listOf("C015"), 126, listOf("电台 DJ", "電台 DJ", "Radio DJs", "ラジオDJ", "라디오 DJ"), listOf("电台 DJ", "電台 DJ", "DJs", "DJ", "DJ")),
        Genre("announcer", listOf("C001"), 112, listOf("播音员", "播音員", "Announcers", "アナウンサー", "아나운서"), listOf("播音员", "播音員", "Announcers", "アナ", "아나운서")),
        Genre("intellectual", listOf("C012"), 96, listOf("文化人", "文化人", "Experts", "文化人", "문화인")),
        Genre("comedian", listOf("C009"), 93, listOf("搞笑艺人", "搞笑藝人", "Comedians", "芸人", "개그맨")),
        Genre("idol-f", listOf("C008"), 50, listOf("女偶像", "女偶像", "Female idols", "女性アイドル", "여성 아이돌"), listOf("女偶像", "女偶像", "Idols (f)", "女性アイドル", "여성 아이돌")),
        Genre("idol-m", listOf("C007"), 42, listOf("男偶像", "男偶像", "Male idols", "男性アイドル", "남성 아이돌"), listOf("男偶像", "男偶像", "Idols (m)", "男性アイドル", "남성 아이돌")),
        Genre("actor", listOf("C002"), 36, listOf("男演员", "男演員", "Actors", "俳優", "배우")),
        Genre("critic", listOf("C014"), 35, listOf("评论家", "評論家", "Critics", "評論家", "평론가")),
        Genre("voice-f", listOf("C006"), 34, listOf("女声优", "女聲優", "Voice actresses", "女性声優", "여성 성우"), listOf("女声优", "女聲優", "Voices (f)", "女性声優", "여성 성우")),
        Genre("voice-m", listOf("C005"), 26, listOf("男声优", "男聲優", "Voice actors", "男性声優", "남성 성우"), listOf("男声优", "男聲優", "Voices (m)", "男性声優", "남성 성우")),
        Genre("actress", listOf("C003"), 26, listOf("女演员", "女演員", "Actresses", "女優", "여배우")),
        Genre("athlete", listOf("C013"), 12, listOf("运动员", "運動員", "Athletes", "アスリート", "운동선수")),
        Genre("politician", listOf("C011"), 3, listOf("政治家", "政治家", "Politicians", "政治家", "정치인")),
    )

    fun of(axis: GenreAxis): List<Genre> = if (axis == GenreAxis.Type) types else hosts
    fun of(axis: GenreAxis, id: String): Genre = of(axis).let { list -> list.firstOrNull { it.id == id } ?: list.first() }

    private val typeOf = types.flatMap { genre -> genre.codes.map { it to genre.id } }.toMap()
    private val hostOf = hosts.flatMap { genre -> genre.codes.map { it to genre.id } }.toMap()

    fun type(code: String): String = typeOf[code] ?: OTHER
    /** 没标主持人类型的为 null（只在「全部」里出现）。 */
    fun host(code: String): String? = hostOf[code]
}
