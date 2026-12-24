package com.radiko.subtitles

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.radiko.i18n.currentAppLanguage
import com.radiko.settings.AppLanguage
import com.radiko.subtitles.engine.ProblemKind
import com.radiko.subtitles.engine.SubtitleProblem

/** 字幕的界面文字，和 Web 端 subtitles/copy.ts 一致。字幕本身只译成简体中文；界面有简中、繁中、英文，日文和韩文界面用英文。 */
internal class SubtitleStrings(private val language: AppLanguage) {
    private fun text(simplified: String, traditional: String, english: String): String = when (language) {
        AppLanguage.SIMPLIFIED_CHINESE -> simplified
        AppLanguage.TRADITIONAL_CHINESE -> traditional
        else -> english
    }

    val chinese: Boolean get() = language == AppLanguage.SIMPLIFIED_CHINESE || language == AppLanguage.TRADITIONAL_CHINESE

    // ───────────── 设置页 ─────────────

    val sectionTitle get() = text("字幕与翻译（Beta）", "字幕與翻譯（Beta）", "Subtitles & translation (Beta)")
    val sectionDescription get() = text(
        "把日语转写出来并翻译成中文。用你自己的硅基流动 API key，费用由你的账户支付：回听约 ¥0.3 / 小时（用 radiko 的官方逐字稿，只付翻译的钱；刚播完、稿子还没出来的约 ¥1），直播约 ¥1.3 / 小时；页面文字一档节目约 ¥0.01。",
        "把日語轉寫出來並翻譯成中文（簡體）。用你自己的硅基流動 API key，費用由你的帳戶支付：回聽約 ¥0.3 / 小時（用 radiko 的官方逐字稿，只付翻譯的錢；剛播完、稿子還沒出來的約 ¥1），直播約 ¥1.3 / 小時；頁面文字一檔節目約 ¥0.01。",
        "Transcribes Japanese and translates it into Simplified Chinese. Uses your own SiliconFlow API key and bills your account, about ¥0.3 per hour of replay (radiko's official transcript, so only translation is billed; about ¥1 right after a programme ends, before the transcript is out) or ¥1.3 per hour of live. Translating the text on the pages costs about ¥0.01 per programme.",
    )
    val switchTitle get() = text("字幕", "字幕", "Subtitles")
    val switchSubtitle get() = text(
        "回听（タイムフリー）时自动出现；听直播时在播放页里打开",
        "回聽（タイムフリー）時自動出現；聽直播時在播放頁裡打開",
        "Shown automatically in replay (time-free); for live, turn them on in the player",
    )
    val needKey get() = text(
        "没填 key 也能看回听的日文字幕（radiko 的官方逐字稿）；中文字幕和直播字幕要填 key",
        "沒填 key 也能看回聽的日文字幕（radiko 的官方逐字稿）；中文字幕和直播字幕要填 key",
        "Without a key you still get Japanese subtitles in replay (radiko's official transcript); Chinese and live subtitles need a key",
    )
    val keyTitle get() = text("硅基流动 key", "硅基流動 key", "SiliconFlow key")
    val keySubtitle get() = text(
        "国内站（siliconflow.cn）的 key。只存在这台设备上，不经过 Radikall 的服务器",
        "國內站（siliconflow.cn）的 key。只存在這台裝置上，不經過 Radikall 的伺服器",
        "A key from the China site (siliconflow.cn). Stored on this device only, never sent to Radikall's servers",
    )
    val keyPlaceholder get() = text("粘贴国内站的 key", "貼上國內站的 key", "Paste a siliconflow.cn key")
    val keyGet get() = text("获取 key", "取得 key", "Get a key")
    val keyReveal get() = text("显示", "顯示", "Show")
    val keyHide get() = text("隐藏", "隱藏", "Hide")
    val check get() = text("验证", "驗證", "Check")
    val checking get() = text("验证中…", "驗證中…", "Checking…")
    fun keyOk(ms: Long) = text("key 可用（$ms ms）", "key 可用（$ms ms）", "Key works ($ms ms)")
    val keyEmpty get() = text("先填 key", "先填 key", "Enter a key first")
    val keyInternational get() = text(
        "这是国际站的 key。国际站没有日语转写，请用国内站（siliconflow.cn）的 key",
        "這是國際站的 key。國際站沒有日語轉寫，請用國內站（siliconflow.cn）的 key",
        "This is an international-site key. The international site has no Japanese transcription; use a key from siliconflow.cn",
    )
    val keyInvalid get() = text("key 无效", "key 無效", "Invalid key")
    val keyMasked get() = text(
        "这是打码后的 key（里面有 * 或 …），不是完整的 key。请在控制台点复制按钮复制，不要长按选中文字",
        "這是打碼後的 key（裡面有 * 或 …），不是完整的 key。請在控制台點複製按鈕複製，不要長按選取文字",
        "This is a masked key (it contains * or …), not the full key. Use the copy button in the console instead of selecting the text",
    )
    val keyChars get() = text(
        "key 里混进了中文或其他字符，请重新复制",
        "key 裡混進了中文或其他字元，請重新複製",
        "The key contains Chinese or other stray characters; copy it again",
    )
    fun keyServer(status: Int, message: String) = text(
        "硅基流动返回 $status：${message.ifEmpty { "（没有说明）" }}",
        "硅基流動回傳 $status：${message.ifEmpty { "（沒有說明）" }}",
        "SiliconFlow returned $status: ${message.ifEmpty { "(no message)" }}",
    )
    fun keyShape(shape: KeyShape) = text(
        "发出去的 key 共 ${shape.length} 位，「${shape.head}」开头${if (shape.tail.isEmpty()) "" else "、「${shape.tail}」结尾"}，和控制台里那把对一下",
        "送出的 key 共 ${shape.length} 位，「${shape.head}」開頭${if (shape.tail.isEmpty()) "" else "、「${shape.tail}」結尾"}，和控制台裡那把對一下",
        "The key sent has ${shape.length} characters, starts with “${shape.head}”${if (shape.tail.isEmpty()) "" else " and ends with “${shape.tail}”"}; compare it with the one in the console",
    )
    val keyNetwork get() = text("连不上硅基流动（网络问题）", "連不上硅基流動（網路問題）", "Can't reach SiliconFlow (network problem)")

    val testTitle get() = text("测试", "測試", "Test")
    val testSubtitle get() = text(
        "用内置的 6 秒日语按现在的设置跑一遍转写和翻译，约 ¥0.003",
        "用內建的 6 秒日語按現在的設定跑一遍轉寫和翻譯，約 ¥0.003",
        "Runs a built-in 6-second Japanese clip through transcription and translation with your current settings, about ¥0.003",
    )
    val testRunning get() = text("测试中…", "測試中…", "Testing…")
    fun testJa(sec: String) = text("转写（$sec 秒）", "轉寫（$sec 秒）", "Transcription ($sec s)")
    fun testZh(first: String, total: String) =
        text("翻译（首字 $first 秒，全部 $total 秒）", "翻譯（首字 $first 秒，全部 $total 秒）", "Translation (first text $first s, done $total s)")
    val testAsrFailed get() = text("转写失败", "轉寫失敗", "Transcription failed")
    val testMtFailed get() = text("翻译失败", "翻譯失敗", "Translation failed")
    val testEmpty get() = text("转写结果是空的（模型可能不支持日语）", "轉寫結果是空的（模型可能不支援日語）", "The transcription came back empty (the model may not support Japanese)")
    fun testReason(kind: ProblemKind): String? = when (kind) {
        ProblemKind.Key -> text("key 无效或没有权限", "key 無效或沒有權限", "Invalid key or no access")
        ProblemKind.Balance -> text("账户余额不足", "帳戶餘額不足", "Account balance is too low")
        ProblemKind.Network -> text("连不上（网络问题）", "連不上（網路問題）", "Can't connect (network problem)")
        else -> null
    }

    val spendTitle get() = text("花了多少", "花了多少", "Spending")
    val spendSubtitle get() = text(
        "按硅基流动的公开价格在这台设备上估算，以控制台账单为准；别的设备上用的不算在内",
        "按硅基流動的公開價格在這台裝置上估算，以控制台帳單為準；其他裝置上用的不算在內",
        "Estimated on this device from SiliconFlow's published prices; your SiliconFlow bill is what counts. Use on other devices isn't included",
    )
    fun spendMonth(yuan: String) = text("这个月约 ¥$yuan", "這個月約 ¥$yuan", "About ¥$yuan this month")
    fun spendTotal(yuan: String, since: String) = text("累计约 ¥$yuan（$since 起）", "累計約 ¥$yuan（$since 起）", "About ¥$yuan in total since $since")
    fun spendDetail(minutes: String, tokens: String) =
        text("这个月：转写 $minutes 分钟 · 翻译 $tokens tokens", "這個月：轉寫 $minutes 分鐘 · 翻譯 $tokens tokens", "This month: $minutes min transcribed · $tokens tokens translated")
    fun spendCustom(minutes: String, tokens: String) = text(
        "自定义服务：转写 $minutes 分钟 · 翻译 $tokens tokens（不估算费用）",
        "自訂服務：轉寫 $minutes 分鐘 · 翻譯 $tokens tokens（不估算費用）",
        "Custom services: $minutes min transcribed · $tokens tokens translated (not estimated)",
    )
    val spendNone get() = text("还没用过字幕和翻译", "還沒用過字幕和翻譯", "No subtitles used yet")
    val spendBills get() = text("去硅基流动控制台看账单", "去硅基流動控制台看帳單", "See your bill in the SiliconFlow console")
    val spendReset get() = text("清零", "清零", "Reset")
    val spendResetConfirm get() = text("再点一次清零", "再點一次清零", "Tap again to reset")

    val modelsTitle get() = text("用到的模型", "用到的模型", "Models")
    val modelsSubtitle get() = text(
        "转写和翻译交给下面的服务，音乐识别在这台设备上运行",
        "轉寫和翻譯交給下面的服務，音樂辨識在這台裝置上執行",
        "Transcription and translation run on the services below; music detection runs on this device",
    )
    val asrName get() = text("转写", "轉寫", "Transcription")
    val mtName get() = text("翻译", "翻譯", "Translation")
    val musicName get() = text("音乐识别", "音樂辨識", "Music detection")
    val modelSiliconFlow get() = text("硅基流动国内站", "硅基流動國內站", "SiliconFlow (China site)")
    fun modelCustom(host: String) = text("自定义 · $host", "自訂 · $host", "Custom · $host")
    val modelLocal get() = text("Google，在这台设备上运行", "Google，在這台裝置上執行", "by Google, runs on this device")

    val advancedTitle get() = text("高级：自定义转写和翻译", "進階：自訂轉寫和翻譯", "Advanced: custom transcription and translation")
    val advancedSubtitle get() = text(
        "用别家的 OpenAI 兼容接口替换默认的硅基流动，转写和翻译可以分开换。注册不了硅基流动的海外用户可以填 Groq",
        "用別家的 OpenAI 相容介面取代預設的硅基流動，轉寫和翻譯可以分開換。註冊不了硅基流動的海外用戶可以填 Groq",
        "Use another OpenAI-compatible API instead of SiliconFlow, separately for transcription and translation. If you can't sign up for SiliconFlow, you can use Groq",
    )
    fun advancedInUse(which: String) = text("在用自定义：$which", "正在用自訂：$which", "Using custom: $which")
    val advancedShow get() = text("展开", "展開", "Show")
    val advancedHide get() = text("收起", "收起", "Hide")
    val advancedNote get() = text(
        "Base URL 和模型都填了才会替换，留空就用硅基流动。key 同样只存在这台设备上。自定义服务的费用 Radikall 不估算",
        "Base URL 和模型都填了才會取代，留空就用硅基流動。key 同樣只存在這台裝置上。自訂服務的費用 Radikall 不估算",
        "Takes effect once both the Base URL and the model are filled in; leave them empty to use SiliconFlow. Keys stay on this device. Radikall doesn't estimate costs for custom services",
    )
    val model get() = text("模型", "模型", "Model")
    val asrHint get() = text(
        "Groq：https://api.groq.com/openai/v1，模型 whisper-large-v3-turbo。免费档每小时只能转 30 分钟音频，绑卡后才够连续收听；大陆 IP 用不了",
        "Groq：https://api.groq.com/openai/v1，模型 whisper-large-v3-turbo。免費方案每小時只能轉 30 分鐘音訊，綁卡後才夠連續收聽；中國大陸 IP 用不了",
        "Groq: https://api.groq.com/openai/v1 with whisper-large-v3-turbo. The free tier only covers 30 minutes of audio per hour; add a card for continuous listening. Not reachable from mainland China",
    )
    val mtHint get() = text(
        "Groq：同一个 Base URL，模型如 qwen/qwen3.8-27b。翻译质量按硅基流动的 DeepSeek 调的，换模型效果可能不同",
        "Groq：同一個 Base URL，模型如 qwen/qwen3.8-27b。翻譯品質是按硅基流動的 DeepSeek 調的，換模型效果可能不同",
        "Groq: same Base URL, a model such as qwen/qwen3.8-27b. Translation was tuned on SiliconFlow's DeepSeek, so other models may do worse",
    )
    val endpointInUse get() = text("在用", "使用中", "In use")
    val endpointDefault get() = text("用硅基流动", "用硅基流動", "Using SiliconFlow")
    fun endpointOk(ms: Long) = text("连得上（$ms ms）", "連得上（$ms ms）", "Reachable ($ms ms)")
    fun endpointHttp(status: Int, message: String) = text(
        "返回 $status：${message.ifEmpty { "（没有说明）" }}",
        "回傳 $status：${message.ifEmpty { "（沒有說明）" }}",
        "Returned $status: ${message.ifEmpty { "(no message)" }}",
    )
    val endpointNetwork get() = text("连不上（网络问题）", "連不上（網路問題）", "Can't connect (network problem)")
    val endpointIncomplete get() = text("Base URL（http 开头）和模型都要填", "Base URL（http 開頭）和模型都要填", "Fill in both the Base URL (starting with http) and the model")
    val endpointClear get() = text("清空", "清空", "Clear")

    val keySaved get() = text("已填好", "已填好", "Saved")
    val keyChange get() = text("更换", "更換", "Change")
    val moreTitle get() = text("更多", "更多", "More")
    val moreSubtitle get() = text("测试、花费明细、用到的模型、自定义服务", "測試、花費明細、用到的模型、自訂服務", "Test, spending, models, custom services")
    val displayTitle get() = text("字幕显示", "字幕顯示", "Subtitle text")
    fun display(value: SubtitleDisplay) = when (value) {
        SubtitleDisplay.Ja -> text("日文", "日文", "Japanese")
        SubtitleDisplay.Zh -> text("中文", "中文", "Chinese")
        SubtitleDisplay.Both -> text("日文＋中文", "日文＋中文", "Both")
    }

    // ───────────── 播放页 ─────────────

    val options get() = text("字幕选项", "字幕選項", "Subtitle options")
    val expand get() = text("放大字幕", "放大字幕", "Enlarge subtitles")
    val collapse get() = text("回到播放页", "回到播放頁", "Back to the player")
    val textSize get() = text("字号", "字級", "Text")
    fun textSize(value: SubtitleTextSize) = when (value) {
        SubtitleTextSize.Small -> text("小", "小", "S")
        SubtitleTextSize.Medium -> text("中", "中", "M")
        SubtitleTextSize.Large -> text("大", "大", "L")
    }
    val closeDiagnostics get() = text("收起", "收起", "Close")
    val backToNow get() = text("回到现在", "回到現在", "Back to now")
    val preparing get() = text("第一句马上就来", "第一句馬上就來", "The first line is on its way")
    val idle get() = text("播放以后，字幕会出现在这里", "播放以後，字幕會出現在這裡", "Subtitles appear here once you press play")
    val addKey get() = text("填好 key，看中文字幕", "填好 key，看中文字幕", "Add a key for Chinese subtitles")
    val retry get() = text("重试", "重試", "Retry")
    val fromStart get() = text("从头听", "從頭聽", "From the start")
    val unknownSong get() = text("这段音乐没有登记歌名", "這段音樂沒有登記歌名", "No title listed for this music")

    val panelTitle get() = text("字幕", "字幕", "Subtitles")
    val close get() = text("关闭字幕", "關閉字幕", "Turn off")
    val diagnostics get() = text("诊断", "診斷", "Diagnostics")
    val copyReport get() = text("复制诊断报告", "複製診斷報告", "Copy report")
    val copied get() = text("已复制", "已複製", "Copied")
    val liveTitle get() = text("直播也能看中文字幕", "直播也能看中文字幕", "Chinese subtitles for live radio")
    val liveNote get() = text(
        "打开后声音会比现在再晚约 15 秒，每小时约 ¥1.3",
        "打開後聲音會比現在再晚約 15 秒，每小時約 ¥1.3",
        "Audio will play about 15 seconds later than now, about ¥1.3 per hour",
    )
    val liveOpen get() = text("打开直播字幕", "打開直播字幕", "Turn on live subtitles")
    fun translateProblem(reason: String) =
        text("翻译没跟上，先显示日文：$reason", "翻譯沒跟上，先顯示日文：$reason", "Translation is behind, showing Japanese for now: $reason")

    fun problem(problem: SubtitleProblem): String = when (problem.kind) {
        ProblemKind.NoKey -> text("这一期没有官方逐字稿，填好 key 才有字幕", "這一期沒有官方逐字稿，填好 key 才有字幕", "This episode has no official transcript, so subtitles need a key")
        ProblemKind.Key -> text("key 无效或没有权限，请在设置里检查", "key 無效或沒有權限，請在設定裡檢查", "Invalid key or no access; check it in Settings")
        ProblemKind.Balance -> text("账户余额不足", "帳戶餘額不足", "Account balance is too low")
        ProblemKind.Limit -> text("请求太频繁或额度用完了，稍后自动重试", "請求太頻繁或額度用完了，稍後自動重試", "Too many requests or quota used up; retrying")
        // 服务拒绝时把它的原话也带上（多半写着是模型名不对还是别的），其他几种一句话就说清了。
        ProblemKind.Rejected -> text("服务不接受请求，请检查设置里的模型", "服務不接受請求，請檢查設定裡的模型", "The service refused the request; check the model in Settings") + "（${problem.detail}）"
        ProblemKind.Network -> text("网络连不上，稍后自动重试", "網路連不上，稍後自動重試", "Can't connect; retrying")
        ProblemKind.Other -> text("服务出错了，稍后自动重试", "服務出錯了，稍後自動重試", "The service had an error; retrying")
    }
}

@Composable
internal fun subtitleStrings(): SubtitleStrings {
    val language = currentAppLanguage()
    return remember(language) { SubtitleStrings(language) }
}

/** 设置页「关于」里的字幕免责声明。关于有五种语言，这段也写五种（文字和 Web 端 copy.ts 的 DISCLAIMER 一样）。 */
internal class SubtitleDisclaimer(val title: String, val body: String, val note: String)

internal fun subtitleDisclaimer(language: AppLanguage): SubtitleDisclaimer = when (language) {
    AppLanguage.SIMPLIFIED_CHINESE -> SubtitleDisclaimer(
        title = "字幕（Beta）免责声明",
        body = "字幕由 AI 自动生成（语音识别加机器翻译），可能听错、漏句或误译，人名和专有名词尤其容易出错，只供收听时参考，不代表电台或出演者的原意。打开字幕后，正在收听的节目音频片段会从你的设备直接发送到你选择的服务（默认是硅基流动，或你在「高级」里填写的服务）进行转写和翻译，适用这些服务的条款和隐私政策；Radikall 的服务器不经手音频、文字和 key。",
        note = "费用由你自己的账户支付，设置页显示的金额是按公开价格估算的，以服务商的账单为准。Radikall 与硅基流动及其他服务商没有关联。节目内容的著作权归各电台和权利人所有，字幕只供个人收听和学习，请勿录制、转载或公开传播。",
    )
    AppLanguage.TRADITIONAL_CHINESE -> SubtitleDisclaimer(
        title = "字幕（Beta）免責聲明",
        body = "字幕由 AI 自動產生（語音辨識加機器翻譯），可能聽錯、漏句或誤譯，人名和專有名詞尤其容易出錯，只供收聽時參考，不代表電台或出演者的原意。打開字幕後，正在收聽的節目音訊片段會從你的裝置直接傳送到你選擇的服務（預設是硅基流動，或你在「進階」裡填寫的服務）進行轉寫和翻譯，適用這些服務的條款和隱私權政策；Radikall 的伺服器不經手音訊、文字和 key。",
        note = "費用由你自己的帳戶支付，設定頁顯示的金額是按公開價格估算的，以服務商的帳單為準。Radikall 與硅基流動及其他服務商沒有關聯。節目內容的著作權歸各電台和權利人所有，字幕只供個人收聽和學習，請勿錄製、轉載或公開傳播。",
    )
    AppLanguage.ENGLISH -> SubtitleDisclaimer(
        title = "Subtitles (Beta) disclaimer",
        body = "Subtitles are generated automatically by AI (speech recognition plus machine translation). They can mishear, skip or mistranslate lines, names and proper nouns especially, and are only a listening aid: they don't represent what the station or the performers meant. While subtitles are on, clips of the program you're listening to are sent from your device directly to the service you chose (SiliconFlow by default, or the one you set under Advanced) for transcription and translation, under that service's terms and privacy policy. Radikall's servers never handle the audio, the text or your keys.",
        note = "Costs are billed to your own account; the amounts shown in Settings are estimates from published prices, and the provider's bill is what counts. Radikall isn't affiliated with SiliconFlow or any other provider. Program content belongs to the stations and rights holders; subtitles are for personal listening and study only. Don't record, repost or share them publicly.",
    )
    AppLanguage.JAPANESE -> SubtitleDisclaimer(
        title = "字幕（ベータ）に関する免責事項",
        body = "字幕は AI（音声認識と機械翻訳）による自動生成です。聞き間違い・抜け・誤訳があり、特に人名や固有名詞は誤りやすいため、聴取の参考としてのみご利用ください。放送局や出演者の意図を表すものではありません。字幕をオンにすると、再生中の番組音声の一部がお使いの端末から選択したサービス（既定は SiliconFlow、または「Advanced」で指定したサービス）へ直接送信され、文字起こしと翻訳が行われます。送信には各サービスの利用規約とプライバシーポリシーが適用されます。Radikall のサーバーは音声・テキスト・キーを扱いません。",
        note = "費用はご自身のアカウントに請求されます。設定画面の金額は公開価格からの概算で、実際の請求はサービス提供者の明細に従います。Radikall は SiliconFlow ほか各サービス提供者とは関係ありません。番組の著作権は各放送局および権利者に帰属します。字幕は個人での聴取・学習目的に限り、録音・転載・公開はしないでください。",
    )
    AppLanguage.KOREAN -> SubtitleDisclaimer(
        title = "자막(베타) 면책 조항",
        body = "자막은 AI(음성 인식과 기계 번역)가 자동으로 생성합니다. 잘못 듣거나 문장을 빠뜨리거나 오역할 수 있고, 특히 인명과 고유명사가 틀리기 쉬우므로 청취 참고용으로만 사용하세요. 방송국이나 출연자의 의도를 나타내지 않습니다. 자막을 켜면 듣고 있는 프로그램 음성의 일부가 사용자의 기기에서 선택한 서비스(기본값은 SiliconFlow, 또는 'Advanced'에서 입력한 서비스)로 직접 전송되어 받아쓰기와 번역이 이루어지며, 해당 서비스의 약관과 개인정보 처리방침이 적용됩니다. Radikall 서버는 음성, 텍스트, 키를 다루지 않습니다.",
        note = "비용은 사용자 본인의 계정에 청구되며, 설정 화면의 금액은 공개 가격을 기준으로 한 추정치이고 실제 청구는 서비스 제공자의 내역을 따릅니다. Radikall은 SiliconFlow 및 기타 서비스 제공자와 관련이 없습니다. 프로그램 콘텐츠의 저작권은 각 방송국과 권리자에게 있으며, 자막은 개인 청취와 학습 용도로만 사용하고 녹음, 전재, 공개 배포하지 마세요.",
    )
}
