package com.seega.game

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Lightweight zero-asset audio synthesizer producing warm wooden stone taps and chimes.
 */
class SoundManager(var enabled: Boolean = true) {

    private val executor = Executors.newSingleThreadExecutor()
    private val sampleRate = 22050

    fun playPlace(isHuman: Boolean) {
        if (!enabled) return
        val freq = if (isHuman) 320.0 else 245.0
        playTone(freq, 0.085, 0.35, decay = 32.0)
    }

    fun playSlide() {
        if (!enabled) return
        executor.execute {
            try {
                val duration = 0.095
                val numSamples = (sampleRate * duration).toInt()
                val buffer = ShortArray(numSamples)
                for (i in 0 until numSamples) {
                    val t = i.toDouble() / sampleRate
                    val f = 220.0 + 180.0 * (t / duration)
                    val env = sin(PI * t / duration) * exp(-10.0 * t)
                    val sample = sin(2.0 * PI * f * t) * env * 0.25
                    buffer[i] = (sample * Short.MAX_VALUE).toInt().coerceIn(-32768, 32767).toShort()
                }
                writeBuffer(buffer)
            } catch (_: Throwable) {
            }
        }
    }

    fun playSelect() {
        if (!enabled) return
        playTone(520.0, 0.045, 0.18, decay = 48.0)
    }

    fun playWin() {
        if (!enabled) return
        playSequence(doubleArrayOf(392.0, 493.88, 587.33, 783.99), 0.11, 0.28)
    }

    fun playLose() {
        if (!enabled) return
        playSequence(doubleArrayOf(349.23, 311.13, 261.63), 0.14, 0.24)
    }

    fun playDraw() {
        if (!enabled) return
        playSequence(doubleArrayOf(392.0, 392.0), 0.12, 0.20)
    }

    private fun playTone(freq: Double, duration: Double, volume: Double, decay: Double) {
        executor.execute {
            try {
                val numSamples = (sampleRate * duration).toInt()
                val buffer = ShortArray(numSamples)
                for (i in 0 until numSamples) {
                    val t = i.toDouble() / sampleRate
                    val env = exp(-decay * t)
                    val wave = 0.75 * sin(2.0 * PI * freq * t) + 0.25 * sin(4.0 * PI * freq * t)
                    buffer[i] = (wave * env * volume * Short.MAX_VALUE)
                        .toInt().coerceIn(-32768, 32767).toShort()
                }
                writeBuffer(buffer)
            } catch (_: Throwable) {
            }
        }
    }

    private fun playSequence(freqs: DoubleArray, noteDuration: Double, volume: Double) {
        executor.execute {
            try {
                val perNote = (sampleRate * noteDuration).toInt()
                val total = perNote * freqs.size + (sampleRate * 0.15).toInt()
                val buffer = ShortArray(total)
                for ((nIdx, freq) in freqs.withIndex()) {
                    val offset = nIdx * perNote
                    val len = if (nIdx == freqs.lastIndex) perNote + (sampleRate * 0.15).toInt() else perNote
                    for (i in 0 until len) {
                        val pos = offset + i
                        if (pos >= total) break
                        val t = i.toDouble() / sampleRate
                        val attack = (t / 0.008).coerceAtMost(1.0)
                        val env = attack * exp(-9.0 * t)
                        val wave = 0.8 * sin(2.0 * PI * freq * t) + 0.2 * sin(4.0 * PI * freq * t)
                        buffer[pos] = (wave * env * volume * Short.MAX_VALUE)
                            .toInt().coerceIn(-32768, 32767).toShort()
                    }
                }
                writeBuffer(buffer)
            } catch (_: Throwable) {
            }
        }
    }

    private fun writeBuffer(samples: ShortArray) {
        val bytesLen = samples.size * 2
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bytesLen)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(samples, 0, samples.size)
        track.play()
        val sleepMs = (samples.size * 1000L / sampleRate) + 40L
        Thread.sleep(sleepMs)
        track.stop()
        track.release()
    }

    fun release() {
        executor.shutdownNow()
    }
}
