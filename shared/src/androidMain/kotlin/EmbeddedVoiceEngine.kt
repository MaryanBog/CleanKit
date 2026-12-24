import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File

internal object EmbeddedVoiceEngine {
    private val russianLetter = Regex("[А-Яа-яЁё]")
    @Synchronized
    fun synthesize(context: Context, sample: String, speed: Float, wav: File, pauseMs: Int = 0) {
        val segments = splitText(sample)
        if (segments.size <= 1) { synthesizeSingle(context, sample, speed, wav); return }
        val engines = mutableMapOf<Boolean, OfflineTts>()
        try {
            val parts = segments.map { (text, sentenceEnd) ->
                val engine = engines.getOrPut(russianLetter.containsMatchIn(text)) { createEngine(context, text) }
                val audio = engine.generate(text = text, sid = 0, speed = speed.coerceIn(0.7f, 1.5f))
                Triple(audio.samples, audio.sampleRate, sentenceEnd)
            }
            val rate = parts.first().second
            val pcm = java.io.ByteArrayOutputStream()
            for ((index, part) in parts.withIndex()) {
                val (samples, sourceRate, sentenceEnd) = part
                check(sourceRate > 0 && rate > 0 && samples.isNotEmpty())
                val count = (samples.size.toLong() * rate / sourceRate).toInt()
                for (i in 0 until count) {
                    val pos = i.toDouble() * sourceRate / rate
                    val lo = pos.toInt().coerceAtMost(samples.lastIndex)
                    val hi = (lo + 1).coerceAtMost(samples.lastIndex)
                    val value = (samples[lo] + (samples[hi] - samples[lo]) * (pos - lo)).coerceIn(-1.0, 1.0)
                    val v = (value * 32767).toInt()
                    pcm.write(v and 255); pcm.write((v shr 8) and 255)
                }
                if (sentenceEnd && index < parts.lastIndex) repeat(rate * pauseMs.coerceIn(0, 1000) / 1000) { pcm.write(0); pcm.write(0) }
            }
            val data = pcm.toByteArray()
            check(data.isNotEmpty())
            wav.outputStream().use { out ->
                fun le(value: Int, bytes: Int) { repeat(bytes) { out.write((value shr (it * 8)) and 255) } }
                out.write("RIFF".toByteArray()); le(36 + data.size, 4); out.write("WAVEfmt ".toByteArray())
                le(16, 4); le(1, 2); le(1, 2); le(rate, 4); le(rate * 2, 4); le(2, 2); le(16, 2)
                out.write("data".toByteArray()); le(data.size, 4); out.write(data)
            }
        } finally { engines.values.forEach { it.release() } }
    }

    private fun splitText(text: String): List<Pair<String, Boolean>> {
        val result = mutableListOf<Pair<String, Boolean>>()
        val buffer = StringBuilder()
        var russian: Boolean? = null
        fun flush(end: Boolean) {
            val value = buffer.toString().trim()
            if (value.isNotEmpty()) result.add(value to end)
            buffer.clear()
        }
        for (ch in text) {
            val lang = when { ch in 'А'..'я' || ch == 'Ё' || ch == 'ё' -> true; ch in 'A'..'Z' || ch in 'a'..'z' -> false; else -> null }
            if (lang != null && russian != null && lang != russian) flush(false)
            if (lang != null) russian = lang
            buffer.append(ch)
            if (ch in ".!?\n") { flush(true); russian = null }
        }
        flush(false)
        return result
    }

    private fun createEngine(context: Context, sample: String): OfflineTts {
        val russian = russianLetter.containsMatchIn(sample)
        val voice = if (russian) "ru_RU-irina-medium" else "en_US-joe-medium"
        val root = "vits-piper-$voice"
        val dir = File(context.cacheDir, root)
        val marker = File(dir, ".complete")
        if (!marker.exists()) {
            dir.deleteRecursively()
            copyAsset(context, root, dir)
            marker.writeText("1")
        }
        val model = File(dir, "$voice.onnx")
        val tokens = File(dir, "tokens.txt")
        val data = File(dir, "espeak-ng-data")
        check(model.length() > 0 && tokens.length() > 0 && data.isDirectory) { "Missing bundled voice assets" }
        val config = OfflineTtsConfig(model = OfflineTtsModelConfig(
            vits = OfflineTtsVitsModelConfig(model = model.absolutePath,
                tokens = tokens.absolutePath, dataDir = data.absolutePath),
            numThreads = 2, debug = false
        ))
        return OfflineTts(config = config)
    }

    private fun synthesizeSingle(context: Context, sample: String, speed: Float, wav: File) {
        val tts = createEngine(context, sample)
        try {
            wav.delete()
            val audio = tts.generate(text = sample, sid = 0, speed = speed.coerceIn(0.7f, 1.5f))
            audio.save(filename = wav.absolutePath)
            check(wav.length() > 44) { "Empty WAV" }
        } finally {
            tts.release()
        }
    }

    private fun copyAsset(context: Context, path: String, dest: File) {
        val children = context.assets.list(path).orEmpty()
        if (children.isNotEmpty()) {
            check(dest.mkdirs() || dest.isDirectory)
            children.forEach { copyAsset(context, "$path/$it", File(dest, it)) }
        } else {
            dest.parentFile?.mkdirs()
            context.assets.open(path).use { input -> dest.outputStream().use { input.copyTo(it) } }
        }
    }
}
