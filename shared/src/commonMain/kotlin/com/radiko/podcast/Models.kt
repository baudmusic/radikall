package com.radiko.podcast

import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable

/** 一个播客。 */
data class Channel(
    val id: String,
    val title: String,
    /** 哪个台出的；不是电台出的是制作方的名字。 */
    val stationName: String,
    val imageUrl: String?,
    /** 列表里用的小图。 */
    val thumbUrl: String?,
    /** 介绍（HTML），用 programParagraphs 整理。 */
    val description: String,
    val episodeCount: Int,
    /** 最近一次更新；不知道时为 null。 */
    val updatedAt: Instant?,
    /** 这个台的台号；不是电台出的是别的编号。 */
    val stationId: String = "",
    /** 所属的节目（radiko 登记的编号），多半一个，没有时为空。 */
    val seasonIds: List<String> = emptyList(),
) {
    val ref: ChannelRef get() = ChannelRef(id, title, stationName, imageUrl)
}

/** 打开一个播客、收藏它要知道的几样。 */
data class ChannelRef(val id: String, val title: String, val stationName: String, val imageUrl: String?)

/** 一集。稍后听、收藏的播客里也整个存着，不用再问就能放。 */
@Serializable
data class Episode(
    val id: String,
    val channelId: String,
    val channelTitle: String,
    val stationName: String,
    /** radiko 上的原标题。 */
    val rawTitle: String,
    /** 整理过的标题、嘉宾，和标题里写的播出日。 */
    val title: EpisodeTitle,
    /** 这一集自己的图；没有时用频道的。 */
    val imageUrl: String?,
    /** 列表里用的小图。 */
    val thumbUrl: String?,
    /** 介绍（HTML）；null 是列表里没有带（太长），要用时重新问。 */
    val description: String?,
    val audioUrl: String,
    val durationSec: Int,
    /** 发布的时刻（毫秒）。 */
    val publishedAt: Long,
    /** 属于哪一天 yyyyMMdd（东京）：标题里写了播出日就用它，不然是发布的那天。 */
    val day: String,
    val hasTranscript: Boolean,
    val hasChapters: Boolean,
) {
    val channel: ChannelRef get() = ChannelRef(channelId, channelTitle, stationName, imageUrl)

    /** 标题里只有日期、节目名的一集。 */
    val isUntitled: Boolean get() = title.guest == null && title.text.isEmpty()
}

/** 搜到的播客和单集。 */
class PodcastHits(val channels: List<Channel>, val episodes: List<Episode>) {
    val size: Int get() = channels.size + episodes.size
}

/** 一类里的一页；[next] 是接着往后取要给的 id，没有了为 null。 */
class CategoryPage(val channels: List<Channel>, val next: String?)

/** radiko 的 19 个分类；接口认的是这几个英文名。 */
val PODCAST_CATEGORIES = listOf(
    "Comedy", "Society & Culture", "Arts", "News", "Music", "Health & Fitness", "Leisure", "Business", "Education", "Fiction",
    "TV & Film", "Sports", "True Crime", "Kids & Family", "Religion & Spirituality", "History", "Technology", "Science", "Government",
)
