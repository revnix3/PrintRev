package com.printrev.translate

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * One OPUS-MT language pair, run on the phone with ONNX Runtime.
 *
 * The folder holds the files of a Hugging Face ONNX export: encoder.onnx, decoder.onnx (the "merged" decoder
 * that takes its own past keys and values), source.spm, target.spm, vocab.json and config.json.
 * The translation is greedy (one best word at a time) with the key/value cache, which is quick on a phone
 * and gives the same sentences as beam search most of the time.
 */
class MarianModel(dir: File, threads: Int = 2, private val prefix: String = "") : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val encoder: OrtSession
    private val decoder: OrtSession
    private val source = SentencePiece.load(File(dir, "source.spm").readBytes())
    private val vocab: Map<String, Int>
    private val reverse: Array<String?>
    private val eos: Int
    private val pad: Int
    private val unk: Int
    private val start: Int
    private val layers: Int
    private val heads: Int
    private val headDim: Int
    private val maxLength: Int
    private val pastNames: List<String>

    init {
        val opts = OrtSession.SessionOptions().apply {
            // Two threads keep the phone cool and responsive; more gives little for one sentence at a time.
            setIntraOpNumThreads(threads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        encoder = env.createSession(File(dir, "encoder.onnx").path, opts)
        decoder = env.createSession(File(dir, "decoder.onnx").path, opts)
        val json = Json { ignoreUnknownKeys = true }
        val v = json.parseToJsonElement(File(dir, "vocab.json").readText()).jsonObject
        vocab = v.mapValues { it.value.jsonPrimitive.int }
        reverse = arrayOfNulls((vocab.values.maxOrNull() ?: 0) + 1)
        for ((k, id) in vocab) reverse[id] = k
        val cfg = json.parseToJsonElement(File(dir, "config.json").readText()).jsonObject
        fun cfgInt(key: String, fallback: Int) = (cfg[key]?.jsonPrimitive?.intOrNull) ?: fallback
        eos = cfgInt("eos_token_id", vocab["</s>"] ?: 0)
        pad = cfgInt("pad_token_id", vocab["<pad>"] ?: (reverse.size - 1))
        unk = vocab["<unk>"] ?: 1
        start = cfgInt("decoder_start_token_id", pad)
        layers = cfgInt("decoder_layers", 6)
        heads = cfgInt("decoder_attention_heads", 8)
        headDim = cfgInt("d_model", 512) / heads
        maxLength = cfgInt("max_length", 512)
        pastNames = decoder.inputNames.filter { it.startsWith("past_key_values") }
    }

    fun tokenize(text: String): LongArray {
        // A language token such as >>ara<< is one whole piece, not split by SentencePiece.
        val body = source.encode(text)
        val pieces = if (prefix.isEmpty()) body else listOf(prefix) + body
        val ids = LongArray(pieces.size + 1)
        for (i in pieces.indices) ids[i] = (vocab[pieces[i]] ?: unk).toLong()
        ids[pieces.size] = eos.toLong()
        return ids
    }

    fun detokenize(ids: IntArray): String {
        val sb = StringBuilder()
        for (id in ids) {
            if (id == eos || id == pad || id == unk) continue
            val p = reverse.getOrNull(id) ?: continue
            if (p.startsWith("<") && p.endsWith(">")) continue
            sb.append(p)
        }
        return sb.toString().replace(SentencePiece.SPACE, ' ').trim()
    }

    /** Translates one sentence (or a short paragraph). */
    fun translate(text: String, cancelled: () -> Boolean = { false }): String {
        if (text.isBlank()) return text
        val input = tokenize(text)
        val len = input.size.toLong()
        val inIds = OnnxTensor.createTensor(env, LongBuffer.wrap(input), longArrayOf(1, len))
        val mask = OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(input.size) { 1 }), longArrayOf(1, len))
        val encOut = encoder.run(mapOf("input_ids" to inIds, "attention_mask" to mask))
        val hidden = encOut.get(0) as OnnxTensor
        val limit = minOf(maxLength, input.size * 2 + 16)
        val out = ArrayList<Int>()
        var first: OrtSession.Result? = null   // its encoder keys/values are reused at every step
        var last: OrtSession.Result? = null
        val empty = HashMap<String, OnnxTensor>()
        try {
            var token = start
            for (step in 0 until limit) {
                if (cancelled()) break
                val feeds = HashMap<String, OnnxTensor>()
                feeds["input_ids"] = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(token.toLong())), longArrayOf(1, 1))
                feeds["encoder_attention_mask"] = mask
                feeds["encoder_hidden_states"] = hidden
                val useCache = step > 0
                if ("use_cache_branch" in decoder.inputNames) {
                    feeds["use_cache_branch"] = OnnxTensor.createTensor(env, booleanArrayOf(useCache))
                }
                for (name in pastNames) {
                    feeds[name] = if (!useCache) {
                        empty.getOrPut(name) {
                            OnnxTensor.createTensor(env, FloatBuffer.allocate(0), longArrayOf(1, heads.toLong(), 0, headDim.toLong()))
                        }
                    } else {
                        val present = name.replace("past_key_values", "present")
                        val from = if (".encoder." in name) first!! else last!!
                        from.get(present).get() as OnnxTensor
                    }
                }
                val res = decoder.run(feeds)
                feeds["input_ids"]?.close()
                feeds["use_cache_branch"]?.close()
                val logits = res.get("logits").get() as OnnxTensor
                val buf = logits.floatBuffer
                val vocabSize = logits.info.shape.last().toInt()
                val base = buf.limit() - vocabSize
                var bestId = eos; var best = Float.NEGATIVE_INFINITY
                for (i in 0 until vocabSize) {
                    if (i == pad) continue
                    val x = buf.get(base + i)
                    if (x > best) { best = x; bestId = i }
                }
                if (step == 0) first = res else if (last !== first) last?.close()
                last = res
                if (bestId == eos) break
                out.add(bestId)
                token = bestId
                // A runaway repeat of the same word is a sign the model is lost: stop there.
                if (out.size > 12 && out.takeLast(6).toSet().size == 1) break
            }
        } finally {
            if (last !== first) last?.close()
            first?.close()
            empty.values.forEach { it.close() }
            encOut.close(); inIds.close(); mask.close()
        }
        return detokenize(out.toIntArray())
    }

    override fun close() { encoder.close(); decoder.close() }
}
