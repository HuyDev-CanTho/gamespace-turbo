package vn.gamespace.turbo

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlin.concurrent.thread
import kotlin.math.sin

/**
 * Real-time DSP Voice Changer engine using Android AudioRecord + AudioTrack.
 * Modes:
 *  - "normal": original voice
 *  - "deep": deep bass / monster voice (pitch 0.72x)
 *  - "chipmunk": high anime / squirrel voice (pitch 1.48x)
 *  - "robot": metallic ring-modulation robot effect
 *  - "girl": brighter raised-pitch voice (pitch 1.24x)
 *  - "echo": subtle cavern echo
 *
 * Note: Android 10+ OS privacy policies block non-root third-party apps from
 * injecting processed mic audio directly into another app's VoIP stream.
 * This engine runs real live monitoring/testing on headphones/speaker.
 */
object VoiceChangerEngine {

    @Volatile
    private var running = false

    @Volatile
    private var currentMode = "normal"

    private var workerThread: Thread? = null

    fun setMode(mode: String) {
        currentMode = mode
    }

    fun getMode(): String = currentMode

    fun isRunning(): Boolean = running

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (running) return true
        val sampleRate = 16000
        val minRec = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minRec <= 0) return false
        val bufSize = maxOf(minRec, 2048)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufSize * 2
            )
        } catch (_: Exception) {
            return false
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return false
        }

        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufSize * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Exception) {
            recorder.release()
            return false
        }

        running = true
        workerThread = thread(start = true, name = "VoiceChangerDSP") {
            val inBuf = ShortArray(bufSize / 2)
            val outBuf = ShortArray(bufSize / 2)
            val echoBuf = ShortArray(sampleRate / 4) // 250ms echo delay
            var echoIdx = 0
            var phase = 0.0

            try {
                recorder.startRecording()
                track.play()

                while (running) {
                    val read = recorder.read(inBuf, 0, inBuf.size)
                    if (read <= 0) continue

                    val mode = currentMode
                    when (mode) {
                        "deep" -> pitchShiftResample(inBuf, outBuf, read, 0.72f)
                        "girl" -> pitchShiftResample(inBuf, outBuf, read, 1.24f)
                        "chipmunk" -> pitchShiftResample(inBuf, outBuf, read, 1.48f)
                        "robot" -> {
                            val freq = 95.0
                            for (i in 0 until read) {
                                val mod = sin(2.0 * Math.PI * freq * phase / sampleRate)
                                phase += 1.0
                                outBuf[i] = (inBuf[i] * mod).toInt().coerceIn(-32768, 32767).toShort()
                            }
                        }
                        "echo" -> {
                            for (i in 0 until read) {
                                val delayed = echoBuf[echoIdx]
                                val mixed = (inBuf[i] + delayed * 0.55f).toInt().coerceIn(-32768, 32767).toShort()
                                echoBuf[echoIdx] = mixed
                                echoIdx = (echoIdx + 1) % echoBuf.size
                                outBuf[i] = mixed
                            }
                        }
                        else -> System.arraycopy(inBuf, 0, outBuf, 0, read)
                    }
                    track.write(outBuf, 0, read)
                }
            } catch (_: Exception) {
            } finally {
                running = false
                try { recorder.stop() } catch (_: Exception) {}
                try { recorder.release() } catch (_: Exception) {}
                try { track.stop() } catch (_: Exception) {}
                try { track.release() } catch (_: Exception) {}
            }
        }
        return true
    }

    fun stop() {
        running = false
        workerThread = null
    }

    private fun pitchShiftResample(src: ShortArray, dst: ShortArray, len: Int, factor: Float) {
        for (i in 0 until len) {
            val pos = i * factor
            val idx = pos.toInt()
            if (idx < len - 1) {
                val frac = pos - idx
                val s = src[idx] * (1f - frac) + src[idx + 1] * frac
                dst[i] = s.toInt().coerceIn(-32768, 32767).toShort()
            } else if (idx < len) {
                dst[i] = src[idx]
            } else {
                val wrapIdx = idx % maxOf(len, 1)
                dst[i] = (src[wrapIdx] * 0.6f).toInt().toShort()
            }
        }
    }
}
