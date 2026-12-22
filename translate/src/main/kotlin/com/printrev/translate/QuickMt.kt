package com.printrev.translate

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.exp
import kotlin.math.ln

/** A translation model for one language pair. */
interface MtModel : AutoCloseable {
    fun translate(text: String, beams: Int, cancelled: () -> Boolean): String
}

/**
 * The "accurate" packs: quickmt models, with a large encoder that understands the sentence and a short
 * decoder that writes it, so they are both better and quicker than the older OPUS-MT packs.
 *
 * The folder holds encoder.onnx, decoder.onnx, source.spm, source_vocab.json, target_vocab.json and
 * config.json, as written by tools/quickmt_onnx.py.
 */
class QuickMtModel(dir: File, threads: Int = 2) : MtModel {
    private val env = OrtEnvironment.getEnvironment()
    private val encoder: OrtSession
    private val decoder: OrtSession
    private val source = SentencePiece.load(File(dir, "source.spm").readBytes())
    private val sourceIds: Map<String, Int>
    private val target: List<String>
    private val layers: Int
    private val heads: Int
    private val headDim: Int
    private val maxLength: Int
    private val unk: Int
    private val bos: Int
    private val eos: Int
    private val never: Set<Int>

    init {
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        encoder = env.createSession(File(dir, "encoder.onnx").path, opts)
        decoder = env.createSession(File(dir, "decoder.onnx").path, opts)
        fun words(name: String) = Json.parseToJsonElement(File(dir, name).readText()).jsonArray.map { it.jsonPrimitive.content }
        sourceIds = HashMap<String, Int>().apply { words("source_vocab.json").forEachIndexed { i, s -> putIfAbsent(s, i) } }
        target = words("target_vocab.json")
        val cfg = Json.parseToJsonElement(File(dir, "config.json").readText()).jsonObject
        fun num(key: String) = cfg.getValue(key).jsonPrimitive.int
        layers = num("decoder_layers"); heads = num("decoder_attention_heads"); headDim = num("d_model") / heads
        maxLength = num("max_length")
        unk = sourceIds["<unk>"] ?: 0
        bos = target.indexOf("<s>"); eos = target.indexOf("</s>")
        never = listOf("<unk>", "<blank>", "<s>").map { target.indexOf(it) }.filter { it >= 0 }.toSet()
    }

    internal fun tokenize(text: String): LongArray {
        val out = ArrayList<Long>()
        for (p in source.encode(text)) {
            val id = sourceIds[p]
            if (id != null) { out += id.toLong(); continue }
            // A character the model has no piece for is spelled out byte by byte.
            for (b in p.toByteArray()) out += (sourceIds["<0x%02X>".format(b.toInt() and 0xFF)] ?: unk).toLong()
        }
        return out.take(maxLength - 1).toLongArray()
    }

    internal fun detokenize(ids: IntArray): String {
        val out = ByteArrayOutputStream()
        for (id in ids) {
            val p = target.getOrNull(id) ?: continue
            if (p.length == 6 && p.startsWith("<0x")) p.substring(3, 5).toIntOrNull(16)?.let { out.write(it) }
            else if (!(p.startsWith("<") && p.endsWith(">") && p.length > 2)) out.write(p.toByteArray())
        }
        return out.toString("UTF-8").replace(SentencePiece.SPACE, ' ').trim()
    }

    private class Beam(val tokens: IntArray, val score: Double)

    /** Repeats a one-row tensor [n] times, for [n] sentences-in-progress that share one source. */
    private fun repeat(t: OnnxTensor, n: Int): OnnxTensor {
        val src = t.floatBuffer
        val row = FloatArray(src.remaining()).also { src.get(it) }
        val all = FloatArray(row.size * n)
        for (i in 0 until n) System.arraycopy(row, 0, all, i * row.size, row.size)
        return OnnxTensor.createTensor(env, FloatBuffer.wrap(all), t.info.shape.also { it[0] = n.toLong() })
    }

    override fun translate(text: String, beams: Int, cancelled: () -> Boolean): String {
        val input = tokenize(text)
        if (input.isEmpty()) return text
        val width = beams.coerceIn(1, 6)
        val len = input.size.toLong()
        val fixed = HashMap<String, OnnxTensor>()   // the same at every step: the source sentence
        var past: Map<String, OnnxTensor> = emptyMap()
        try {
            val ids = OnnxTensor.createTensor(env, LongBuffer.wrap(input), longArrayOf(1, len))
            val mask = OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(input.size) { 1 }), longArrayOf(1, len))
            ids.use { mask.use {
                encoder.run(mapOf("input_ids" to ids, "attention_mask" to mask)).use { r ->
                    for ((name, value) in r) if (name.startsWith("cross.")) fixed[name] = repeat(value as OnnxTensor, width)
                }
            } }
            fixed["encoder_attention_mask"] = OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(input.size * width) { 1 }), longArrayOf(width.toLong(), len))
            past = (0 until layers).flatMap { l -> listOf("key", "value").map { "past_key_values.$l.decoder.$it" } }.associateWith {
                OnnxTensor.createTensor(env, FloatBuffer.allocate(0), longArrayOf(width.toLong(), heads.toLong(), 0, headDim.toLong()))
            }
            // All beams start equal, so only the first one counts at step 0.
            var live = List(width) { Beam(IntArray(0), if (it == 0) 0.0 else Double.NEGATIVE_INFINITY) }
            val done = ArrayList<Beam>()
            val limit = minOf(maxLength, input.size * 3 + 12)
            for (step in 0 until limit) {
                if (cancelled()) break
                val last = LongArray(width) { (live[it].tokens.lastOrNull() ?: bos).toLong() }
                val tokens = OnnxTensor.createTensor(env, LongBuffer.wrap(last), longArrayOf(width.toLong(), 1))
                val position = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(step.toLong())), longArrayOf(1))
                val res = tokens.use { position.use { decoder.run(fixed + past + mapOf("input_ids" to tokens, "position" to position)) } }
                res.use {
                    val next = pickNext(res.get("logits").get() as OnnxTensor, live, width, done)
                    past.values.forEach { it.close() }; past = emptyMap()
                    if (next.isEmpty()) { live = emptyList(); return@use }
                    past = carry(res, next.map { it.first }, width)
                    live = List(width) { i -> next.getOrNull(i)?.second ?: Beam(IntArray(0), Double.NEGATIVE_INFINITY) }
                }
                val best = live.firstOrNull() ?: break
                // Enough finished sentences, and nothing still open can beat the best of them.
                if (done.size >= width && done.maxOf { it.score / (it.tokens.size + 1) } >= best.score / (best.tokens.size + 1)) break
                if (looping(best.tokens)) break
            }
            val best = done.maxByOrNull { it.score / (it.tokens.size + 1) } ?: live.firstOrNull()
            return best?.let { detokenize(it.tokens) }.orEmpty()
        } finally {
            fixed.values.forEach { it.close() }
            past.values.forEach { it.close() }
        }
    }

    /** The best continuations of the open beams, best first, as (parent row, new beam). Ended ones go to [done]. */
    private fun pickNext(logits: OnnxTensor, live: List<Beam>, width: Int, done: MutableList<Beam>): List<Pair<Int, Beam>> {
        val v = logits.info.shape.last().toInt()
        val row = FloatArray(v)
        val buf = logits.floatBuffer
        val options = ArrayList<Triple<Int, Int, Double>>()
        for (b in 0 until width) {
            if (live[b].score == Double.NEGATIVE_INFINITY) continue
            buf.position(b * v); buf.get(row)
            for (n in never) row[n] = Float.NEGATIVE_INFINITY
            val max = row.max()
            var sum = 0.0
            for (x in row) sum += exp((x - max).toDouble())
            val norm = max + ln(sum)
            repeat(width + 1) {
                var at = 0
                for (i in 1 until v) if (row[i] > row[at]) at = i
                options += Triple(b, at, live[b].score + row[at] - norm)
                row[at] = Float.NEGATIVE_INFINITY
            }
        }
        val next = ArrayList<Pair<Int, Beam>>()
        for ((b, token, score) in options.sortedByDescending { it.third }) {
            if (token == eos) done += Beam(live[b].tokens, score) else next += b to Beam(live[b].tokens + token, score)
            if (width == 1 && done.isNotEmpty()) return emptyList()
            if (next.size == width) break
        }
        return next
    }

    /** What each surviving beam remembers of its own words, taken from its parent's row. */
    private fun carry(res: OrtSession.Result, parents: List<Int>, width: Int): Map<String, OnnxTensor> {
        val out = HashMap<String, OnnxTensor>()
        for ((name, value) in res) {
            if (!name.startsWith("present.")) continue
            val t = value as OnnxTensor
            val src = t.floatBuffer
            val size = src.remaining() / width
            val all = FloatArray(size * width)
            for (i in 0 until width) { src.position((parents.getOrNull(i) ?: 0) * size); src.get(all, i * size, size) }
            out[name.replace("present", "past_key_values")] = OnnxTensor.createTensor(env, FloatBuffer.wrap(all), t.info.shape)
        }
        return out
    }

    /** The same one to four words over and over: the model is lost and will not stop by itself. */
    private fun looping(t: IntArray): Boolean = (1..4).any { n ->
        val need = n * 5
        t.size >= need && (t.size - need until t.size - n).all { t[it] == t[it + n] }
    }

    override fun close() { encoder.close(); decoder.close() }
}
