package com.radiko.podcast

import com.radiko.content.Chapter
import com.radiko.content.ChapterKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 例子都是 2026-12-24 radiko 上真实的标题和介绍。 */
class PodcastPeopleTest {
    private fun episode(title: String, description: String = "", channel: String = "番組") = Episode(
        "1", "ch", channel, "", title, episodeTitle(title, channel, "20261224"), null, null, description, "https://example.com/1.mp3", 1_800, 1, "20261224", hasTranscript = false, hasChapters = false,
    )

    @Test
    fun guestsAreToldApartFromMentions() {
        assertTrue(isGuestIn(episode("ゲスト：太田光（爆笑問題）"), "太田光"))
        assertTrue(isGuestIn(episode("秀島史香さんが登場！"), "秀島史香"))
        assertTrue(isGuestIn(episode("はな × 秀島史香"), "秀島史香"))
        assertTrue(isGuestIn(episode("竹内まりやさん Episode_1"), "竹内まりや"))
        assertTrue(isGuestIn(episode("2020年12月2日（水）コメンテーター佐々木俊尚"), "佐々木俊尚"))
        assertTrue(isGuestIn(episode("旅先で日常を体験！", "ラジオDJの秀島史香さんを迎えての好き蒐集！"), "秀島史香"))
        // 放了他的歌、聊他的专辑。
        assertFalse(isGuestIn(episode("今週のmoco「September/竹内まりや」", "竹内まりやさんの楽曲Septemberです"), "竹内まりや"))
        assertFalse(isGuestIn(episode("藤井風 NEW AL「Prema」今週金曜日リリース！"), "藤井風"))
        // 下周的预告；标题写明嘉宾是别人。
        assertFalse(isGuestIn(episode("vol.609 砂村栄力", "来週のゲストは、作家、朝井リョウさんです。"), "朝井リョウ"))
        assertFalse(isGuestIn(episode("#38 一生可愛がるわ ゲスト：ヤッホイ", "2026ゲストに伊集院光さん、グランジ"), "伊集院光"))
    }

    @Test
    fun longerNamesAreOtherPeople() {
        assertFalse(isGuestIn(episode("#8 人類学者 太田光海さんをゲストにお迎えして。"), "太田光"))
        assertFalse(isGuestIn(episode("太田光代を映画化しなさい ゲスト：TaiTan"), "太田光"))
        assertFalse(hostsChannel("永野由祐の５分だけでも", "", "永野"))
        assertFalse(hostsChannel("ROCK KIDS 802-Lisa Lit Fri", "", "LiSA"))
    }

    @Test
    fun hostsAreFoundInTheNameAndTheText() {
        assertTrue(hostsChannel("永野はミスターTBS", "", "永野"))
        assertTrue(hostsChannel("大竹紳士交遊録 - 大竹まことゴールデンラジオ！", "", "大竹まこと"))
        assertTrue(hostsChannel("みよちゃんの自転車でGO！", "<p>出演：三代澤康司・桂南天</p>", "三代澤康司"))
        assertFalse(hostsChannel("北海道民いまむかし", "『THE TIME,』(総合司会安住紳一郎アナ)の列島中継", "安住紳一郎"))
    }

    @Test
    fun namesAreReadFromTheChannel() {
        assertEquals("太田光と15人", writtenNames("太田光と15人のしゃべり手", "").first())
        assertTrue("太田光" in writtenNames("太田光と15人のしゃべり手", ""))
        assertEquals(listOf("まさやん", "田名網駿一", "スタッフ1号"), writtenNames("ポッドキャスト酒場", "出演：まさやん・田名網駿一・スタッフ1号").take(3))
        assertTrue("バービー" in writtenNames("はなさく生命 Presents バービーのI'm OK?", ""))
    }

    @Test
    fun guestsOfAnEpisodeComeFromTitleAndChapters() {
        fun part(guest: String?) = Chapter("p$guest", 0, 60_000, ChapterKind.Guest, "話", "", guest = guest)
        assertEquals(listOf("向井慧"), guestNames(episode("ゲスト：向井慧（パンサー）"), listOf(part("向井慧"), part(null))))
        assertEquals(listOf("シウマ"), guestNames(episode("#298 琉球風水志 シウマさん（中編）"), listOf(part("シウマ"), part("シウマさん"))))
        assertEquals(emptyList(), guestNames(episode("#132 久々の一人放送"), emptyList()))
    }
}
