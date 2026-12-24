package com.radiko.player

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import java.net.URI
import java.net.ServerSocket
import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * 给 VLC 用的本地 HLS 代理：VLC 没法给请求加 radiko 的认证头，所以 master 播放列表经这里转发。
 *
 * - URL 里带 `.m3u8` 的（master）会改写里面的地址，让下一级的 medialist 也走代理；
 * - 其它（medialist、分片）原样转发。medialist 里的分片地址不改写，VLC 直接去 smartstream 拉分片，分片不需要请求头。
 * - 上游的状态码原样带回去（以前一律回 200，会话失效后的 404 在 VLC 看来是一份坏掉的列表）。
 * - 只有回听的第一个分片例外：拖到它中间时经代理剪掉开头（[trimmedUrl]），声音才从松手的地方响起。
 * - 每份经过这里的播放列表（master 和 medialist）都先交给 [onPlaylist]，VLC 拿到的是它返回的那份：
 *   播放器用它读出 `EXT-X-PROGRAM-DATE-TIME`，开直播字幕时还要去掉最新的几个分片（见 [oldestSegments]）。
 */
class LocalHlsProxy(
    private val httpClient: HttpClient,
    private val getHeaders: () -> Map<String, String>,
    private val onPlaylist: (url: String, text: String) -> String = { _, text -> text },
    /** 剪过开头的分片（见 [trimmedUrl]）交出去之前告诉播放器：实际剪掉了多长。 */
    private val onTrimmed: (url: String, skipped: Duration) -> Unit = { _, _ -> },
) {
    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    var port: Int = 0
        private set

    fun start() {
        if (server != null) {
            return
        }

        val bindPort = findAvailablePort()
        port = bindPort

        server = embeddedServer(CIO, host = "127.0.0.1", port = bindPort) {
            routing {
                get("/segment.aac") {
                    val url = URLDecoder.decode(call.request.queryParameters["url"].orEmpty(), "UTF-8")
                    val skip = (call.request.queryParameters["skip"]?.toLongOrNull() ?: 0L).milliseconds
                    // 分片不需要认证头，也就不带。
                    val response = httpClient.get(url)
                    val bytes: ByteArray = response.body()
                    val trimmed = trimPackedAac(bytes, skip)
                    onTrimmed(url, trimmed?.skipped ?: Duration.ZERO)
                    call.respondBytes(bytes = trimmed?.bytes ?: bytes, contentType = ContentType("audio", "aac"), status = response.status)
                }
                get("/stream") {
                    val rawUrl = call.request.queryParameters["url"]
                        ?: return@get call.respondText(
                            text = "Missing url parameter",
                            contentType = ContentType.Text.Plain,
                        )
                    val decodedUrl = URLDecoder.decode(rawUrl, "UTF-8")

                    val response = httpClient.get(decodedUrl) {
                        getHeaders().forEach { (name, value) -> header(name, value) }
                    }
                    val contentType = response.contentType()

                    if (decodedUrl.contains(".m3u8")) {
                        val playlist = onPlaylist(decodedUrl, response.bodyAsText())
                        val rewritten = rewritePlaylist(playlist = playlist, currentUrl = decodedUrl)
                        call.respondText(
                            text = rewritten,
                            contentType = ContentType.parse("application/vnd.apple.mpegurl"),
                            status = response.status,
                        )
                    } else if (contentType != null && contentType.isHlsPlaylist()) {
                        val playlist = onPlaylist(decodedUrl, response.bodyAsText())
                        call.respondText(
                            text = playlist,
                            contentType = contentType,
                            status = response.status,
                        )
                    } else {
                        call.respondBytes(
                            bytes = response.body(),
                            contentType = contentType ?: ContentType.Application.OctetStream,
                            status = response.status,
                        )
                    }
                }
            }
        }.start(wait = false)
    }

    fun proxiedUrl(realUrl: String): String {
        start()
        val encoded = URLEncoder.encode(realUrl, "UTF-8")
        return "http://127.0.0.1:$port/stream?url=$encoded"
    }

    /** 这个分片经代理拿，开头剪掉 [skip]。 */
    fun trimmedUrl(realUrl: String, skip: Duration): String =
        "http://127.0.0.1:$port/segment.aac?skip=${skip.inWholeMilliseconds}&url=${URLEncoder.encode(realUrl, "UTF-8")}"

    fun stop() {
        server?.stop(1000, 2000)
        server = null
        port = 0
    }

    private fun rewritePlaylist(playlist: String, currentUrl: String): String {
        val currentUri = URI(currentUrl)
        return playlist.lines().joinToString("\n") { line ->
            val trimmed = line.trim()
            if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
                proxiedUrl(currentUri.resolve(trimmed).toString())
            } else {
                line
            }
        }
    }

    private fun findAvailablePort(): Int = ServerSocket(0).use { socket ->
        socket.reuseAddress = true
        socket.localPort
    }
}

/** radiko 的 medialist 回的是 `application/x-mpegURL`。 */
private fun ContentType.isHlsPlaylist(): Boolean =
    contentSubtype.equals("x-mpegurl", ignoreCase = true) ||
        contentSubtype.equals("vnd.apple.mpegurl", ignoreCase = true)
