import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

internal class MissingOfflineVoice(val languages: Set<String>) : Exception("Missing offline voice")

internal object SystemVoiceEngine {
    suspend fun synthesize(context: Context, sample: String, speed: Float, wav: File, pauseMs: Int) {
        val initialized = CompletableDeferred<Int>()
        val tts = withContext(Dispatchers.Main) { TextToSpeech(context.applicationContext) { initialized.complete(it) } }
        try {
            check(withTimeout(15000L) { initialized.await() } == TextToSpeech.SUCCESS)
            val voices = tts.voices.orEmpty().filter { !it.isNetworkConnectionRequired && !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            val segments = splitText(sample).flatMap { (text, end) ->
                text.chunked(TextToSpeech.getMaxSpeechInputLength().coerceAtMost(3000)).mapIndexed { i, chunk -> chunk to (end && (i + 1) * 3000 >= text.length) }
            }
            check(segments.isNotEmpty())
            val missing = segments.map { (text, _) -> languageOf(text) }.toSet() - voices.map { it.locale.language }.toSet()
            if (missing.isNotEmpty()) throw MissingOfflineVoice(missing)
            val rate = 24000
            RandomAccessFile(wav, "rw").use { out ->
                out.setLength(0); out.write(ByteArray(44))
                for ((index, part) in segments.withIndex()) {
                    val (text, end) = part
                    val lang = languageOf(text)
                    val voice = voices.filter { it.locale.language == lang }.maxByOrNull { it.quality }
                        ?: error("No installed offline voice for $lang")
                    check(tts.setVoice(voice) == TextToSpeech.SUCCESS)
                    check(tts.setSpeechRate(speed) == TextToSpeech.SUCCESS)
                    val tmp = File(context.cacheDir, "system_tts_${UUID.randomUUID()}.wav")
                    val id = UUID.randomUUID().toString()
                    val done = CompletableDeferred<Boolean>()
                    try {
                        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {}
                            override fun onDone(utteranceId: String?) { if (utteranceId == id) done.complete(true) }
                            override fun onError(utteranceId: String?) { if (utteranceId == id) done.complete(false) }
                            override fun onError(utteranceId: String?, errorCode: Int) { if (utteranceId == id) done.complete(false) }
                        })
                        check(tts.synthesizeToFile(text, Bundle(), tmp, id) == TextToSpeech.SUCCESS)
                        check(withTimeout(120000L) { done.await() })
                        appendPcm(tmp, out, rate)
                        if (end && index < segments.lastIndex) out.write(ByteArray(rate * pauseMs.coerceIn(0, 1000) / 1000 * 2))
                    } finally { tmp.delete() }
                }
                val size = out.length() - 44
                check(size in 1..(Int.MAX_VALUE - 36).toLong())
                val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                header.put("RIFF".toByteArray()).putInt(36 + size.toInt()).put("WAVEfmt ".toByteArray())
                header.putInt(16).putShort(1.toShort()).putShort(1.toShort()).putInt(rate).putInt(rate * 2).putShort(2.toShort()).putShort(16.toShort())
                header.put("data".toByteArray()).putInt(size.toInt())
                out.seek(0); out.write(header.array())
            }
        } finally { tts.stop(); tts.shutdown() }
    }

    private fun languageOf(text: String): String = if (Regex("[А-Яа-яЁё]").containsMatchIn(text)) "ru" else "en"

    private fun appendPcm(file: File, out: RandomAccessFile, targetRate: Int) {
        val bytes = file.readBytes()
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        check(bytes.size >= 44 && String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WAVE")
        var rate = 0; var channels = 0; var bits = 0; var format = 0; var start = -1; var length = 0
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val n = b.getInt(pos + 4); val body = pos + 8
            check(n >= 0 && n <= bytes.size - body)
            when (String(bytes, pos, 4)) {
                "fmt " -> { check(n >= 16); format = b.getShort(body).toInt(); channels = b.getShort(body + 2).toInt(); rate = b.getInt(body + 4); bits = b.getShort(body + 14).toInt() }
                "data" -> { start = body; length = n }
            }
            pos = body + n + n % 2
        }
        check(format == 1 && bits == 16 && channels in 1..2 && rate > 0 && start >= 0 && length >= channels * 2)
        val frames = length / (channels * 2)
        val count = frames.toLong() * targetRate / rate
        val buffer = ByteArray(8192); var used = 0
        for (i in 0L until count) {
            val frame = (i * rate / targetRate).toInt().coerceAtMost(frames - 1)
            var value = 0
            for (c in 0 until channels) value += b.getShort(start + (frame * channels + c) * 2).toInt()
            value /= channels
            buffer[used++] = value.toByte(); buffer[used++] = (value shr 8).toByte()
            if (used == buffer.size) { out.write(buffer); used = 0 }
        }
        if (used > 0) out.write(buffer, 0, used)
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

}
