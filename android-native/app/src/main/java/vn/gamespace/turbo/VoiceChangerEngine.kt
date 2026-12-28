package vn.gamespace.turbo

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.sin

/**
 * Local real-time DSP Voice Changer preview (AudioRecord -> AudioTrack headphones only).
 * 100% anti-ban safe: NEVER injects into or hooks any third-party game's mic/process.
 */
object VoiceChangerEngine {
    val MODES = listOf("normal", "deep", "girl", "chipmunk", "robot", "echo")
    @Volatile private var running = false
    @Volatile private var currentMode = "normal"
    private var worker: Thread? = null

    fun setMode(mode: String) { if (MODES.contains(mode)) currentMode = mode }
    fun getMode(): String = currentMode
    fun isRunning(): Boolean = running
    fun cycleMode(): String {
        val next = MODES[(MODES.indexOf(currentMode) + 1) % MODES.size]
        currentMode = next
        return next
    }

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (running) return true
        val sr = 16000
        val minRec = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minRec <= 0) return false
        val buf = maxOf(minRec, 2048)
        val rec = try { AudioRecord(MediaRecorder.AudioSource.MIC, sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, buf * 2) } catch (_: Exception) { return false }
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return false }
        val trk = try {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(buf * 2).setTransferMode(AudioTrack.MODE_STREAM).build()
        } catch (_: Exception) { rec.release(); return false }

        running = true
        worker = thread(start = true, name = "VoiceDSP") {
            val inB = ShortArray(buf / 2); val outB = ShortArray(buf / 2)
            val echo = ShortArray(sr / 4); var ei = 0; var phase = 0.0
            try {
                rec.startRecording(); trk.play()
                while (running) {
                    val n = rec.read(inB, 0, inB.size)
                    if (n <= 0) continue
                    for (i in 0 until n) if (abs(inB[i].toInt()) < 160) inB[i] = 0
                    when (currentMode) {
                        "deep" -> shift(inB, outB, n, 0.72f)
                        "girl" -> shift(inB, outB, n, 1.24f)
                        "chipmunk" -> shift(inB, outB, n, 1.48f)
                        "robot" -> for (i in 0 until n) {
                            outB[i] = (inB[i] * sin(2.0 * Math.PI * 95.0 * phase / sr)).toInt().coerceIn(-32768, 32767).toShort()
                            phase += 1.0
                        }
                        "echo" -> for (i in 0 until n) {
                            val m = (inB[i] + echo[ei] * 0.5f).toInt().coerceIn(-32768, 32767).toShort()
                            echo[ei] = m; ei = (ei + 1) % echo.size; outB[i] = m
                        }
                        else -> System.arraycopy(inB, 0, outB, 0, n)
                    }
                    trk.write(outB, 0, n)
                }
            } catch (_: Exception) {
            } finally {
                running = false
                try { rec.stop() } catch (_: Exception) {}; try { rec.release() } catch (_: Exception) {}
                try { trk.stop() } catch (_: Exception) {}; try { trk.release() } catch (_: Exception) {}
            }
        }
        return true
    }

    fun stop() { running = false; worker = null }

    private fun shift(src: ShortArray, dst: ShortArray, len: Int, factor: Float) {
        val fade = minOf(24, len / 8)
        for (i in 0 until len) {
            val pos = i * factor; val idx = pos.toInt()
            val raw = if (idx < len - 1) src[idx] * (1f - (pos - idx)) + src[idx + 1] * (pos - idx) else src[idx % maxOf(len, 1)] * 0.5f
            val env = when { i < fade -> i.toFloat() / fade; i > len - fade -> (len - i).toFloat() / fade; else -> 1f }
            dst[i] = (raw * env).toInt().coerceIn(-32768, 32767).toShort()
        }
    }
}
