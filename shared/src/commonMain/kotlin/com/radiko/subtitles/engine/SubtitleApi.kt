package com.radiko.subtitles.engine

import com.radiko.subtitles.KeyShape
import com.radiko.subtitles.Provider
import com.radiko.subtitles.SF_BASE
import com.radiko.subtitles.SF_INTL_BASE
import com.radiko.subtitles.normalizeKey
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.readUTF8Line
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** 服务回了错误码（[status]），或者根本没连上（[network]）。 */
internal class ApiError(val status: Int, message: String, val network: Boolean = false) : Exception(message)

internal class AsrResult(val text: String, val ms: Long)

/** 接口返回的 tokens 用量。[cached] 是输入里缓存命中的部分。 */
internal class ChatUsage(val input: Int, val cached: Int, val output: Int)

internal class ChatResult(val content: String, val firstTextMs: Long?, val totalMs: Long, val usage: ChatUsage?)

internal sealed interface KeyCheck {
    class Ok(val ms: Long) : KeyCheck
    class Failed(val reason: Reason, val status: Int? = null, val detail: String? = null) : KeyCheck

    enum class Reason { Empty, Masked, StrayCharacters, International, Invalid, Network, Http }
}

/**
 * 转写和翻译的请求（spec 第 2 节）。默认硅基流动国内站；「高级：自定义」填了别家就按 OpenAI 兼容接口发。
 * 从设备直接发到服务商，key 只在本机，不经过 Radikall 的服务器。
 */
internal class SubtitleApi(client: HttpClient) {
    /** 和 App 共用连接，只多装一个超时插件：桌面的 CIO 引擎默认整个请求 15 s 就断，转写冷启动会超。 */
    private val http = client.config { install(HttpTimeout) }

    suspend fun transcribe(provider: Provider, m4a: ByteArray): AsrResult {
        val started = TimeSource.Monotonic.markNow()
        val text = send(
            what = "转写",
            build = {
                method = HttpMethod.Post
                url("${provider.baseUrl}/audio/transcriptions")
                authorize(provider)
                timeout {
                    connectTimeoutMillis = 10_000
                    requestTimeoutMillis = 60_000
                    socketTimeoutMillis = 60_000
                }
                setBody(
                    MultiPartFormDataContent(
                        // 名字自己带上引号：ktor 默认写成 name=file，硅基流动见到没引号的直接回 500（12-22 实测）。
                        formData {
                            append(
                                "\"file\"",
                                m4a,
                                Headers.build {
                                    append(HttpHeaders.ContentType, "audio/mp4")
                                    append(HttpHeaders.ContentDisposition, "filename=\"chunk.m4a\"")
                                },
                            )
                            append("\"model\"", provider.model)
                            append("\"language\"", "ja")
                        },
                    ),
                )
            },
            read = { parse(it.bodyAsText())?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty() },
        )
        return AsrResult(text.trim(), started.elapsedNow().inWholeMilliseconds)
    }

    /** 流式 chat。[onText] 每收到一段就回调一次（参数是到目前为止的全部输出）。 */
    suspend fun chat(
        provider: Provider,
        prompt: String,
        maxTokens: Int,
        tries: Int = 3,
        temperature: Double = 0.3,
        onText: suspend (String) -> Unit,
    ): ChatResult {
        val started = TimeSource.Monotonic.markNow()
        val body = buildJsonObject {
            put("model", provider.model)
            putJsonArray("messages") {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", prompt)
                })
            }
            put("temperature", temperature)
            put("max_tokens", maxTokens)
            put("stream", true)
            // 别家的接口只发 OpenAI 的标准参数：enable_thinking 是硅基流动的，有的服务见到不认识的参数会回 400。
            // 硅基流动上不带它，DeepSeek 默认先思考，首字从 0.3 s 变成 3 s（12-20 实测）。
            if (provider.isSiliconFlow) {
                putJsonObject("stream_options") { put("include_usage", true) }
                put("enable_thinking", false)
            }
        }.toString()
        return send(
            what = "翻译",
            tries = tries,
            build = {
                method = HttpMethod.Post
                url("${provider.baseUrl}/chat/completions")
                authorize(provider)
                contentType(ContentType.Application.Json)
                timeout {
                    connectTimeoutMillis = 10_000
                    requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                    socketTimeoutMillis = 30_000
                }
                setBody(body)
            },
            read = { readStream(it, started, onText) },
        )
    }

    private suspend fun readStream(response: HttpResponse, started: TimeMark, onText: suspend (String) -> Unit): ChatResult {
        val channel = response.bodyAsChannel()
        val content = StringBuilder()
        var firstTextMs: Long? = null
        var usage: ChatUsage? = null
        while (true) {
            val line = (channel.readUTF8Line() ?: break).trim()
            if (!line.startsWith("data:")) continue
            val event = parse(line.removePrefix("data:").trim()) as? JsonObject ?: continue
            val delta = event["choices"].asArray()?.firstOrNull()?.asObject()?.get("delta").asObject()?.get("content").asText()
            if (!delta.isNullOrEmpty()) {
                if (firstTextMs == null) firstTextMs = started.elapsedNow().inWholeMilliseconds
                content.append(delta)
                onText(content.toString())
            }
            event["usage"].asObject()?.let { counts ->
                fun count(name: String) = counts[name].let { it as? kotlinx.serialization.json.JsonPrimitive }?.intOrNull ?: 0
                usage = ChatUsage(input = count("prompt_tokens"), cached = count("prompt_cache_hit_tokens"), output = count("completion_tokens"))
            }
        }
        return ChatResult(content.toString(), firstTextMs, started.elapsedNow().inWholeMilliseconds, usage)
    }

    /**
     * 校验 key（spec 第 8 节）：先请求国内站 /v1/models；401 / 403 时再用同一把 key 请求一次国际站，只用来判断、不切换。
     * 先在本地挡掉打码的 key 和带中文的 key；服务器拒绝时把状态码和原话带回去，设置页原样显示。
     */
    suspend fun checkKey(raw: String): KeyCheck {
        val key = normalizeKey(raw)
        if (key.isEmpty()) return KeyCheck.Failed(KeyCheck.Reason.Empty)
        val shape = KeyShape(key)
        if (shape.masked) return KeyCheck.Failed(KeyCheck.Reason.Masked)
        if (shape.nonAscii) return KeyCheck.Failed(KeyCheck.Reason.StrayCharacters)
        val china = probe("$SF_BASE/models?type=text", key)
        if (china !is KeyCheck.Failed || (china.status != 401 && china.status != 403)) return china
        // 国际站连不上（国内网络常见）就只按国内站的结果算。
        if (probe("$SF_INTL_BASE/models?type=text", key) is KeyCheck.Ok) return KeyCheck.Failed(KeyCheck.Reason.International)
        return KeyCheck.Failed(KeyCheck.Reason.Invalid, china.status, china.detail)
    }

    /** 「高级：自定义」的验证：请求那一家的 /models（OpenAI 兼容接口都有），只看能不能连上、key 认不认。 */
    suspend fun checkEndpoint(provider: Provider): KeyCheck = probe("${provider.baseUrl}/models", provider.apiKey)

    private suspend fun probe(address: String, key: String): KeyCheck {
        val started = TimeSource.Monotonic.markNow()
        return try {
            send(
                what = "验证",
                tries = 1,
                build = {
                    url(address)
                    if (key.isNotEmpty()) header(HttpHeaders.Authorization, "Bearer $key")
                    timeout {
                        connectTimeoutMillis = 10_000
                        requestTimeoutMillis = 20_000
                    }
                },
                read = { it.bodyAsText() },
            )
            KeyCheck.Ok(started.elapsedNow().inWholeMilliseconds)
        } catch (error: ApiError) {
            if (error.network) KeyCheck.Failed(KeyCheck.Reason.Network, detail = error.message)
            else KeyCheck.Failed(KeyCheck.Reason.Http, error.status, error.message?.substringAfter('：'))
        }
    }

    private fun HttpRequestBuilder.authorize(provider: Provider) {
        // 带中文的 key 放不进请求头，发送时才报错，会被当成断网一直重试：在这里直接说是 key 的问题。
        // 手机上用中文输入法打字、没点「验证」就打开字幕时会碰到（12-23 安卓真机）。
        if (KeyShape(provider.apiKey).nonAscii) throw ApiError(401, "key 里混进了中文或其他字符")
        if (provider.apiKey.isNotEmpty()) header(HttpHeaders.Authorization, "Bearer ${provider.apiKey}")
    }

    private sealed interface Attempt<out T> {
        class Done<T>(val value: T) : Attempt<T>
        class Retry(val waitMs: Long) : Attempt<Nothing>
    }

    /**
     * 发一个请求。连不上（断网、切到后台被系统掐断）、429、5xx 都重试，按 retry-after 等，最多 [tries] 次；
     * 让等得太久的 429 直接交给调用方（界面上能提示，过一会再试）。开始读正文以后断了不在这里重试。
     */
    private suspend fun <T> send(
        what: String,
        tries: Int = 3,
        build: HttpRequestBuilder.() -> Unit,
        read: suspend (HttpResponse) -> T,
    ): T {
        var attempt = 1
        while (true) {
            var reading = false
            val outcome = try {
                http.prepareRequest(build).execute { response ->
                    val status = response.status.value
                    if (response.status.isSuccess()) {
                        reading = true
                        return@execute Attempt.Done(read(response))
                    }
                    val retryAfter = response.headers[HttpHeaders.RetryAfter]?.toDoubleOrNull()
                    if (attempt < tries && (status == 429 || status >= 500) && (retryAfter ?: 0.0) <= MAX_RETRY_AFTER_S) {
                        Attempt.Retry(if (retryAfter != null && retryAfter > 0) (retryAfter * 1000).toLong() + 250 else 1000L * attempt)
                    } else {
                        throw ApiError(status, "$what HTTP $status：${errorText(response)}")
                    }
                }
            } catch (error: ApiError) {
                throw error
            } catch (error: Throwable) {
                // 自己被取消了（关字幕、换节目）就往外抛；ktor 的超时有时也包成 CancellationException，那种当断网。
                currentCoroutineContext().ensureActive()
                if (error !is Exception) throw error
                if (reading || attempt >= tries) throw ApiError(0, "$what：网络错误（${describe(error)}）", network = true)
                Attempt.Retry(1000L * attempt)
            }
            when (outcome) {
                is Attempt.Done -> return outcome.value
                is Attempt.Retry -> delay(outcome.waitMs)
            }
            attempt++
        }
    }

    private suspend fun errorText(response: HttpResponse): String {
        val text = try {
            response.bodyAsText()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            ""
        }
        val body = parse(text).asObject()
        return body?.get("message").asText() ?: body?.get("error").asObject()?.get("message").asText() ?: text.take(200)
    }

    private companion object {
        /** 限流让等的时间超过这么久就不在这里干等。 */
        const val MAX_RETRY_AFTER_S = 20.0

        val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): JsonElement? = runCatching { json.parseToJsonElement(text) }.getOrNull()

        fun describe(error: Exception): String = error.message?.takeIf { it.isNotBlank() } ?: (error::class.simpleName ?: "未知")

        /** 硅基流动的接口（默认组合，或者自定义里填的也是硅基流动）：可以带它专有的 enable_thinking 等参数。 */
        val Provider.isSiliconFlow: Boolean
            get() = !custom || Regex("^https://api\\.siliconflow\\.(cn|com)/").containsMatchIn("$baseUrl/")
    }
}

private fun JsonElement?.asObject(): JsonObject? = this as? JsonObject
private fun JsonElement?.asArray() = this as? kotlinx.serialization.json.JsonArray
private fun JsonElement?.asText(): String? = (this as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
