package com.radiko.subtitles.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive

/*
 * 音乐识别（YAMNet）：每 0.975 s 音频一个窗口，给出「说话」和「音乐」的分数，唱歌和纯音乐的段不送转写。
 *
 * Web 端用 MediaPipe；桌面没有现成的 MediaPipe / TFLite，这里直接读同一个 yamnet.tflite（composeResources/files/subtitles/），
 * 自己算。模型是全整数量化的 MobileNet v1：一层 3×3 卷积、13 对（逐通道 3×3 + 1×1），再平均、全连接，结构简单，
 * 不用给两个平台各带一套原生库。按量化后的整数格子取整，分数和 MediaPipe 1.1.1 几乎一样（YamnetTest 和标注片段对照过）。
 */

/** 一个窗口的分数。[t] 是窗口开始的秒数（相对这次分类的音频开头）。 */
internal class YamnetWindow(val t: Double, val speech: Float, val music: Float)

/** 一次分类的窗口长度（采样数，16 kHz）。 */
private const val WINDOW_SAMPLES = 15600
private const val WINDOW_SEC = WINDOW_SAMPLES / 16000.0

/** Speech、Child speech、Conversation、Narration、Shout、Yell、Laughter（取最大的）。 */
private val SPEECH_CLASSES = intArrayOf(0, 1, 2, 3, 6, 9, 13)
private const val MUSIC_CLASS = 132

private const val FRAMES = 96
private const val FFT_SIZE = 512
private const val SPECTRUM = FFT_SIZE / 2 + 1
private const val MEL_BINS = 64

internal class Yamnet(model: ByteArray) {
    private class Mel(val from: Int, val weights: FloatArray)

    /** 一层卷积。[weights] 按「输入通道或核位置 × 输出通道」排，乘加都是整行的，编译器能向量化。 */
    private class Layer(
        val pointwise: Boolean,
        val stride: Int,
        val inChannels: Int,
        val outChannels: Int,
        val weights: FloatArray,
        val bias: FloatArray,
        /** 累加值 → 输出格子的倍率（每个输出通道一个）。 */
        val scale: FloatArray,
        /** 输出的上限（ReLU6 的 6 对应的格子）。 */
        val limit: Float,
    )

    private val hann: FloatArray
    private val mels: List<Mel>
    private val melOffset: FloatArray
    private val inputScale: Float
    private val inputZero: Int
    private val layers: List<Layer>
    private val meanScale: Float

    // 全连接只算用得到的那几类。
    private val classes = SPEECH_CLASSES + MUSIC_CLASS
    private val classWeights: Array<FloatArray>
    private val classBias: FloatArray
    private val classScale: Float
    private val logitScale: Float
    private val logitZero: Int

    init {
        val graph = TfliteModel(model)
        val ops = graph.operators
        fun op(code: Int) = ops.first { it.code == code }

        hann = graph.floats(op(OP_MUL).inputs[1])
        val dense = op(OP_FULLY_CONNECTED)
        val melWeights = graph.floats(dense.inputs[1])
        mels = List(MEL_BINS) { bin ->
            val row = FloatArray(SPECTRUM) { melWeights[bin * SPECTRUM + it] }
            val from = row.indexOfFirst { it != 0f }.coerceAtLeast(0)
            val to = row.indexOfLast { it != 0f }
            Mel(from, if (to < from) FloatArray(0) else row.copyOfRange(from, to + 1))
        }
        melOffset = graph.floats(dense.inputs[2])
        val quantized = graph.tensor(op(OP_QUANTIZE).outputs[0])
        inputScale = quantized.scales[0]
        inputZero = quantized.zeroPoint

        layers = ops.filter { it.code == OP_CONV || it.code == OP_DEPTHWISE }.map { layer(graph, it) }

        val mean = op(OP_MEAN)
        meanScale = graph.tensor(mean.inputs[0]).scales[0] / graph.tensor(mean.outputs[0]).scales[0]
        val last = ops.last { it.code == OP_FULLY_CONNECTED }
        val weight = graph.tensor(last.inputs[1])
        val rows = graph.bytes(last.inputs[1])
        val width = weight.shape[1]
        classWeights = Array(classes.size) { i -> FloatArray(width) { rows[classes[i] * width + it].toFloat() } }
        val biases = graph.ints(last.inputs[2])
        classBias = FloatArray(classes.size) { biases[classes[it]].toFloat() }
        val logits = graph.tensor(last.outputs[0])
        classScale = graph.tensor(last.inputs[0]).scales[0] * weight.scales[0] / logits.scales[0]
        logitScale = logits.scales[0]
        logitZero = logits.zeroPoint
    }

    private fun layer(graph: TfliteModel, op: TfliteModel.Operator): Layer {
        val input = graph.tensor(op.inputs[0])
        val filter = graph.tensor(op.inputs[1])
        val output = graph.tensor(op.outputs[0])
        val raw = graph.bytes(op.inputs[1])
        val depthwise = op.code == OP_DEPTHWISE
        val outChannels = output.shape[3]
        val inChannels = input.shape[3]
        val pointwise = !depthwise && filter.shape[1] == 1
        val weights = when {
            depthwise -> FloatArray(raw.size) { raw[it].toFloat() }
            // [输出, 高, 宽, 输入] → [核位置 × 输入, 输出]
            else -> {
                val perOutput = raw.size / outChannels
                FloatArray(raw.size).also { rows ->
                    for (o in 0 until outChannels) for (i in 0 until perOutput) rows[i * outChannels + o] = raw[o * perOutput + i].toFloat()
                }
            }
        }
        val bias = graph.ints(op.inputs[2])
        return Layer(
            pointwise = pointwise,
            stride = op.stride,
            inChannels = inChannels,
            outChannels = outChannels,
            weights = weights,
            bias = FloatArray(outChannels) { bias[it].toFloat() },
            scale = FloatArray(outChannels) { input.scales[0] * filter.scales[if (filter.scales.size == 1) 0 else it] / output.scales[0] },
            limit = min(255f, (6f / output.scales[0]).roundToInt().toFloat()),
        )
    }

    /** 分类一段 16 kHz 单声道音频；最后不满一个窗口的部分补零。窗口之间没有关系，分给几个后台线程一起算。 */
    suspend fun classify(pcm: FloatArray): List<YamnetWindow> = coroutineScope {
        val count = (pcm.size + WINDOW_SAMPLES - 1) / WINDOW_SAMPLES
        val share = (count + WORKERS - 1) / WORKERS
        (0 until count).chunked(max(1, share)).map { part ->
            async(Dispatchers.Default) {
                val workspace = Workspace()
                part.map { index ->
                    ensureActive()
                    window(index, scores(pcm, index * WINDOW_SAMPLES, workspace))
                }
            }
        }.awaitAll().flatten()
    }

    private fun window(index: Int, scores: FloatArray): YamnetWindow {
        var speech = 0f
        for (i in SPEECH_CLASSES.indices) speech = max(speech, scores[i])
        return YamnetWindow(t = index * WINDOW_SEC, speech = speech, music = scores[classes.size - 1])
    }

    private class Workspace {
        val re = FloatArray(FFT_SIZE)
        val im = FloatArray(FFT_SIZE)
        val magnitude = FloatArray(SPECTRUM)
    }

    private fun scores(pcm: FloatArray, start: Int, work: Workspace): FloatArray {
        var x = features(pcm, start, work)
        var height = FRAMES
        var width = MEL_BINS
        for (layer in layers) {
            val outHeight = (height + layer.stride - 1) / layer.stride
            val outWidth = (width + layer.stride - 1) / layer.stride
            x = if (layer.pointwise) pointwise(layer, x, height * width) else spatial(layer, x, height, width, outHeight, outWidth)
            height = outHeight
            width = outWidth
        }
        val channels = layers.last().outChannels
        val pixels = height * width
        val mean = FloatArray(channels)
        for (p in 0 until pixels) for (c in 0 until channels) mean[c] += x[p * channels + c]
        for (c in 0 until channels) mean[c] = quantize(mean[c] / pixels * meanScale, 255f)
        return FloatArray(classes.size) { i ->
            val weights = classWeights[i]
            var sum = classBias[i].toDouble()
            for (c in 0 until channels) sum += weights[c] * mean[c]
            val logit = ((sum * classScale).roundToInt() + logitZero).coerceIn(-128, 127)
            val probability = 1.0 / (1.0 + exp(-(logit - logitZero) * logitScale.toDouble()))
            (probability * 256).roundToInt().coerceIn(0, 255) / 256f
        }
    }

    /** 取整到输出格子；负的归零（ReLU），超过上限的截断（ReLU6）。 */
    private fun quantize(value: Float, limit: Float): Float {
        if (value <= 0f) return 0f
        return min(limit, (value + 0.5f).toInt().toFloat())
    }

    /** 对数 mel 频谱：25 ms 一帧、10 ms 一步，64 个 mel 频带，量化到模型输入的格子（减掉零点）。 */
    private fun features(pcm: FloatArray, start: Int, work: Workspace): FloatArray {
        val out = FloatArray(FRAMES * MEL_BINS)
        for (frame in 0 until FRAMES) {
            val base = start + frame * 160
            for (i in 0 until FFT_SIZE) {
                val at = base + i
                work.re[i] = if (i < hann.size && at < pcm.size) pcm[at] * hann[i] else 0f
                work.im[i] = 0f
            }
            fft(work.re, work.im)
            for (k in 0 until SPECTRUM) work.magnitude[k] = sqrt(work.re[k] * work.re[k] + work.im[k] * work.im[k])
            for (bin in 0 until MEL_BINS) {
                val mel = mels[bin]
                var sum = melOffset[bin]
                for (k in mel.weights.indices) sum += mel.weights[k] * work.magnitude[mel.from + k]
                val q = (ln(sum) / inputScale).roundToInt() + inputZero
                out[frame * MEL_BINS + bin] = (q.coerceIn(-128, 127) - inputZero).toFloat()
            }
        }
        return out
    }

    /**
     * 1×1 卷积，计算量的 95%。大的层权重有 4 MB，一个像素一个像素地扫，时间都花在反复从内存读权重上：
     * 所以几个像素一起算，每次只碰 4 行权重（都在缓存里）。
     */
    private fun pointwise(layer: Layer, x: FloatArray, pixels: Int): FloatArray {
        val outChannels = layer.outChannels
        val inChannels = layer.inChannels
        val out = FloatArray(pixels * outChannels)
        val accs = Array(min(PIXEL_BLOCK, pixels)) { FloatArray(outChannels) }
        var first = 0
        while (first < pixels) {
            val count = min(PIXEL_BLOCK, pixels - first)
            for (b in 0 until count) layer.bias.copyInto(accs[b])
            for (i in 0 until inChannels step 4) {
                for (b in 0 until count) {
                    val at = (first + b) * inChannels + i
                    addFour(accs[b], layer.weights, i * outChannels, x[at], x[at + 1], x[at + 2], x[at + 3])
                }
            }
            for (b in 0 until count) store(layer, accs[b], out, (first + b) * outChannels)
            first += count
        }
        return out
    }

    /** 3×3 卷积：第一层（一个输入通道，值铺到所有输出通道）和逐通道的那些层。边上按 TFLite 的 SAME 补零。 */
    private fun spatial(layer: Layer, x: FloatArray, height: Int, width: Int, outHeight: Int, outWidth: Int): FloatArray {
        val channels = layer.outChannels
        val single = layer.inChannels == 1
        val padTop = max(0, (outHeight - 1) * layer.stride + 3 - height) / 2
        val padLeft = max(0, (outWidth - 1) * layer.stride + 3 - width) / 2
        val out = FloatArray(outHeight * outWidth * channels)
        val acc = FloatArray(channels)
        for (oy in 0 until outHeight) for (ox in 0 until outWidth) {
            layer.bias.copyInto(acc)
            for (ky in 0 until 3) {
                val y = oy * layer.stride - padTop + ky
                if (y < 0 || y >= height) continue
                for (kx in 0 until 3) {
                    val xx = ox * layer.stride - padLeft + kx
                    if (xx < 0 || xx >= width) continue
                    val weightAt = (ky * 3 + kx) * channels
                    if (single) addScaled(acc, layer.weights, weightAt, x[y * width + xx])
                    else addProduct(acc, layer.weights, weightAt, x, (y * width + xx) * channels)
                }
            }
            store(layer, acc, out, (oy * outWidth + ox) * channels)
        }
        return out
    }

    // 计算量都在下面这几个函数里：最简单的循环，JIT 才能向量化。
    private fun addScaled(acc: FloatArray, weights: FloatArray, offset: Int, value: Float) {
        for (c in acc.indices) acc[c] += weights[offset + c] * value
    }

    /** 一次加 4 行（输入通道数都是 4 的倍数）。ReLU 之后很多是零，4 个都是零就跳过。 */
    private fun addFour(acc: FloatArray, weights: FloatArray, offset: Int, a: Float, b: Float, c: Float, d: Float) {
        if (a == 0f && b == 0f && c == 0f && d == 0f) return
        val size = acc.size
        val second = offset + size
        val third = second + size
        val fourth = third + size
        for (k in 0 until size) acc[k] += weights[offset + k] * a + weights[second + k] * b + weights[third + k] * c + weights[fourth + k] * d
    }

    private fun addProduct(acc: FloatArray, weights: FloatArray, weightAt: Int, x: FloatArray, xAt: Int) {
        for (c in acc.indices) acc[c] += weights[weightAt + c] * x[xAt + c]
    }

    private fun store(layer: Layer, acc: FloatArray, out: FloatArray, at: Int) {
        for (c in acc.indices) out[at + c] = quantize(acc[c] * layer.scale[c], layer.limit)
    }

    private companion object {
        const val PIXEL_BLOCK = 8

        /** 同时最多用几个线程。 */
        const val WORKERS = 4

        const val OP_CONV = 3
        const val OP_DEPTHWISE = 4
        const val OP_FULLY_CONNECTED = 9
        const val OP_MUL = 18
        const val OP_MEAN = 40
        const val OP_QUANTIZE = 114

        val COS = FloatArray(FFT_SIZE / 2) { cos(-2 * PI * it / FFT_SIZE).toFloat() }
        val SIN = FloatArray(FFT_SIZE / 2) { sin(-2 * PI * it / FFT_SIZE).toFloat() }

        /** 512 点基 2 FFT，原地算。 */
        fun fft(re: FloatArray, im: FloatArray) {
            var j = 0
            for (i in 1 until FFT_SIZE) {
                var bit = FFT_SIZE shr 1
                while (j and bit != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j or bit
                if (i < j) {
                    val r = re[i]; re[i] = re[j]; re[j] = r
                    val m = im[i]; im[i] = im[j]; im[j] = m
                }
            }
            var size = 2
            while (size <= FFT_SIZE) {
                val half = size / 2
                val step = FFT_SIZE / size
                var start = 0
                while (start < FFT_SIZE) {
                    for (k in 0 until half) {
                        val c = COS[k * step]
                        val s = SIN[k * step]
                        val a = start + k
                        val b = a + half
                        val r = re[b] * c - im[b] * s
                        val m = re[b] * s + im[b] * c
                        re[b] = re[a] - r
                        im[b] = im[a] - m
                        re[a] += r
                        im[a] += m
                    }
                    start += size
                }
                size *= 2
            }
        }
    }
}

/** 只读 yamnet.tflite 用得到的那几样：算子的顺序和参数、张量的形状、量化参数和内容（FlatBuffers 格式，字段序号见 TFLite 的 schema.fbs）。 */
internal class TfliteModel(private val data: ByteArray) {
    class Tensor(val shape: IntArray, val scales: FloatArray, val zeroPoint: Int, val bufferIndex: Int)
    class Operator(val code: Int, val inputs: IntArray, val outputs: IntArray, val stride: Int)

    private val buffers: List<Table>
    private val tensors: List<Tensor>
    val operators: List<Operator>

    init {
        val root = Table(u32(0))
        val codes = root.tables(1).map { max(it.int(3), it.byte(0)) }
        buffers = root.tables(4)
        val graph = root.tables(2).first()
        tensors = graph.tables(0).map { table ->
            val quantization = table.table(4)
            Tensor(
                shape = table.ints(0),
                scales = quantization?.floats(2) ?: FloatArray(0),
                zeroPoint = quantization?.firstLong(3)?.toInt() ?: 0,
                bufferIndex = table.int(2),
            )
        }
        operators = graph.tables(3).map { table ->
            Operator(
                code = codes[table.int(0)],
                inputs = table.ints(1),
                outputs = table.ints(2),
                // Conv2DOptions、DepthwiseConv2DOptions 的 stride_w 都是第 1 个字段，横竖一样。
                stride = table.table(4)?.int(1) ?: 0,
            )
        }
    }

    fun tensor(index: Int): Tensor = tensors[index]

    fun bytes(index: Int): ByteArray {
        val (at, size) = buffers[tensors[index].bufferIndex].vector(0)
        return data.copyOfRange(at, at + size)
    }

    fun ints(index: Int): IntArray {
        val (at, size) = buffers[tensors[index].bufferIndex].vector(0)
        return IntArray(size / 4) { u32(at + it * 4) }
    }

    fun floats(index: Int): FloatArray = ints(index).let { bits -> FloatArray(bits.size) { Float.fromBits(bits[it]) } }

    private fun u16(at: Int): Int = (data[at].toInt() and 0xff) or ((data[at + 1].toInt() and 0xff) shl 8)
    private fun u32(at: Int): Int = u16(at) or (u16(at + 2) shl 16)

    private inner class Table(private val at: Int) {
        private val vtable = at - u32(at)
        private val vtableSize = u16(vtable)

        private fun field(index: Int): Int {
            val slot = 4 + index * 2
            if (slot >= vtableSize) return 0
            val offset = u16(vtable + slot)
            return if (offset == 0) 0 else at + offset
        }

        fun int(index: Int): Int = field(index).let { if (it == 0) 0 else u32(it) }
        fun byte(index: Int): Int = field(index).let { if (it == 0) 0 else data[it].toInt() }
        fun table(index: Int): Table? = field(index).let { if (it == 0) null else Table(it + u32(it)) }

        /** 数组内容的起点和元素个数。 */
        fun vector(index: Int): Pair<Int, Int> {
            val field = field(index)
            if (field == 0) return 0 to 0
            val start = field + u32(field)
            return start + 4 to u32(start)
        }

        fun tables(index: Int): List<Table> = vector(index).let { (at, size) -> List(size) { Table(at + it * 4 + u32(at + it * 4)) } }
        fun ints(index: Int): IntArray = vector(index).let { (at, size) -> IntArray(size) { u32(at + it * 4) } }
        fun floats(index: Int): FloatArray = vector(index).let { (at, size) -> FloatArray(size) { Float.fromBits(u32(at + it * 4)) } }
        fun firstLong(index: Int): Long? = vector(index).let { (at, size) -> if (size == 0) null else u32(at).toLong() }
    }
}

// ───────────── 判断唱歌 / 纯音乐 ─────────────

/**
 * 整段判定：段内平均 speech < 0.1、平均 music ≥ 0.5，而且几乎没有一个窗口像在说话 → 唱歌或纯音乐，不送转写。
 *
 * 口播压着很响的音乐时（提供読み、广告），平均分也只有 0.03–0.07，光看平均会当成歌；但总有几个窗口冒到 0.05 以上，
 * 而唱歌的窗口几乎都是 0。所以冒头的窗口到了两个就算说话；只有前面已经连着放了半分钟歌时，零星冒头还是当歌（副歌、说唱）。
 * 12-24 用 12-18 的人工标注（3 段 × 30 分钟）加 Skyrocket Company、角松敏生两档比过：
 * 说话被当成歌的从 100 秒降到 16 秒，歌被当成说话的从 263 秒变成 338 秒（一共 4500 多秒）。和 Web 端 engine/yamnet.ts 一样。
 */
private const val MUSIC_MAX_SPEECH = 0.1
private const val MUSIC_MIN_MUSIC = 0.5
private const val VOICE_HINT = 0.05f
private const val VOICE_HINTS = 2

/** 前面连着放了这么多个窗口的歌（约半分钟），零星冒头的说话分就不算数。 */
internal const val SONG_WINDOWS = 30
private const val SONG_MAX_HINTS = 2
private const val SONG_MIN_MUSIC = 0.6

/** 连着这么多个窗口只有音乐，才算这段时间没人说话（逐字稿对时间用，见 fitToVoice）。 */
private const val GAP_WINDOWS = 3

/**
 * 两头修剪：段保留时，开头或结尾连续 ≥ 5 个窗口（约 5 s）speech < 0.05 且 music ≥ 0.5，就把这一截剪掉再送转写（留 1 个窗口余量）。
 * DJ 压着前奏说完一句歌就开始，整段送过去歌词也会被转出来。
 * 只有紧挨着的那个窗口明显在说话（≥ 0.2）才剪：说话分本来就弱的，多半是压着很响的音乐在念（提供読み），剪掉的那截里也有话。
 */
private const val TRIM_MAX_SPEECH = 0.05
private const val TRIM_WINDOWS = 5
private const val TRIM_NEXT_SPEECH = 0.2f

private fun List<YamnetWindow>.within(fromSec: Double, toSec: Double) =
    filter { it.t + WINDOW_SEC / 2 >= fromSec && it.t + WINDOW_SEC / 2 < toSec }

private fun List<YamnetWindow>.hints() = count { it.speech >= VOICE_HINT }
private fun List<YamnetWindow>.meanMusic() = sumOf { it.music.toDouble() } / size

/** 这一段是不是唱歌 / 纯音乐；段里没有窗口时当作不是。[windows] 里 [fromSec] 之前的也用得上（看前面是不是一直在放歌）。 */
internal fun isMusic(windows: List<YamnetWindow>, fromSec: Double, toSec: Double): Boolean {
    val inside = windows.within(fromSec, toSec)
    if (inside.isEmpty()) return false
    if (inside.sumOf { it.speech.toDouble() } / inside.size >= MUSIC_MAX_SPEECH || inside.meanMusic() < MUSIC_MIN_MUSIC) return false
    if (inside.hints() < VOICE_HINTS) return true
    val before = windows.filter { it.t + WINDOW_SEC / 2 < fromSec }.takeLast(SONG_WINDOWS)
    // 前面隔得太远的不算「连着」。
    return before.size == SONG_WINDOWS && fromSec - before.first().t < SONG_WINDOWS * WINDOW_SEC * 1.2 &&
        before.hints() <= SONG_MAX_HINTS && before.meanMusic() >= SONG_MIN_MUSIC
}

/**
 * 不是音乐，但也没人说话（片头的车站环境声、掌声）：听写模型在这种地方会编出话来，官方逐字稿也一样
 * （12-20 的角松敏生：头 17 秒是新干线车站的声音，稿子写着「1989年4月1日 日本の大阪市に発車」）。不出字幕，也不送转写。
 * 真的有人说话时平均分几乎都在 0.12 以上（五段一共两个多小时比过）。
 */
internal fun isQuiet(windows: List<YamnetWindow>, fromSec: Double, toSec: Double): Boolean {
    val inside = windows.within(fromSec, toSec)
    // 压着音乐的口播说话分也这么低（见 VOICE_HINT），有音乐时不算安静。
    return inside.size >= QUIET_WINDOWS && inside.meanMusic() < MUSIC_MIN_MUSIC && inside.sumOf { it.speech.toDouble() } / inside.size < QUIET_MAX_SPEECH
}

private const val QUIET_WINDOWS = 5
private const val QUIET_MAX_SPEECH = 0.08

/** 只有音乐、没人说话的几段时间（秒）。 */
internal fun musicGaps(windows: List<YamnetWindow>): List<Pair<Double, Double>> {
    val gaps = mutableListOf<Pair<Double, Double>>()
    var from = 0
    fun close(to: Int) {
        if (to - from >= GAP_WINDOWS) gaps += windows[from].t to windows[to - 1].t + WINDOW_SEC
    }
    windows.forEachIndexed { i, window ->
        val quiet = window.speech < VOICE_HINT && window.music >= MUSIC_MIN_MUSIC
        // 中间断开的（换了位置）不连成一段。
        if (!quiet || (i > from && window.t - windows[i - 1].t > WINDOW_SEC * 1.5)) {
            close(i)
            from = if (quiet) i else i + 1
        }
    }
    close(windows.size)
    return gaps
}

/** 两头修剪后该送转写的范围（秒）；剪完不到 1 s 返回 null（整段当音乐）。没剪就原样返回。 */
internal fun trimMusicEdges(windows: List<YamnetWindow>, fromSec: Double, toSec: Double): Pair<Double, Double>? {
    val inside = windows.within(fromSec, toSec).sortedBy { it.t }
    fun music(window: YamnetWindow) = window.speech < TRIM_MAX_SPEECH && window.music >= MUSIC_MIN_MUSIC
    val lead = inside.takeWhile(::music).size
    val tail = inside.drop(lead).takeLastWhile(::music).size
    fun talks(index: Int) = (inside.getOrNull(index)?.speech ?: 1f) >= TRIM_NEXT_SPEECH
    val from = if (lead >= TRIM_WINDOWS && talks(lead)) max(fromSec, inside[lead - 1].t) else fromSec
    val to = if (tail >= TRIM_WINDOWS && talks(inside.size - 1 - tail)) min(toSec, inside[inside.size - tail].t + WINDOW_SEC) else toSec
    return if (to - from >= 1) from to to else null
}
