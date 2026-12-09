package io.github.sevgjan.c60

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs

/**
 * One long-lived audio stream, mixed in software on its own thread.
 *
 * Callers only add a [Source] to a queue, which never touches the audio service, so a burst of
 * sounds can't stall the UI (starting an AudioTrack per sound did, in Spacer). The stream opens on
 * the first sound and pauses itself after about a second of silence.
 */
class Mixer(
    val rate: Int,
    private val usage: Int = AudioAttributes.USAGE_MEDIA,
    private val threadName: String = "tool-audio",
) {
    /** Something that plays: adds [n] frames into [out] and returns false once it has finished. */
    fun interface Source {
        fun render(out: FloatArray, n: Int): Boolean
    }

    /** Overall level, 0..1, applied after mixing. */
    @Volatile
    var volume: Float = 1f

    private val lock = ReentrantLock()
    private val wake = lock.newCondition()
    private val queued = ArrayList<Source>()
    private var clearRequested = false
    private var released = false
    private var thread: Thread? = null

    fun play(pcm: FloatArray, gain: Float = 1f) {
        if (pcm.isNotEmpty()) add(PcmSource(pcm, gain))
    }

    fun add(source: Source) = lock.withLock {
        if (released) return
        queued += source
        if (thread == null) thread = Thread(::mixLoop, threadName).apply { isDaemon = true; start() }
        wake.signal()
    }

    /** Silences everything now. */
    fun stopAll() = lock.withLock {
        queued.clear()
        clearRequested = true
        wake.signal()
    }

    fun release() = lock.withLock {
        released = true
        wake.signal()
    }

    private fun mixLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val track = openTrack() ?: return lock.withLock { thread = null }
        val sources = ArrayList<Source>(MAX_SOURCES)
        val mix = FloatArray(CHUNK)
        val out = ShortArray(CHUNK)
        var playing = false
        var silentChunks = 0
        try {
            while (true) {
                lock.withLock {
                    while (true) {
                        if (released) return
                        if (clearRequested) {
                            clearRequested = false
                            sources.clear()
                            if (playing) { track.pause(); track.flush(); playing = false }
                        }
                        for (s in queued) {
                            if (sources.size >= MAX_SOURCES) sources.removeAt(0)
                            sources += s
                        }
                        queued.clear()
                        if (sources.isNotEmpty() || (playing && silentChunks < IDLE_CHUNKS)) break
                        if (playing) { track.pause(); track.flush(); playing = false }
                        wake.await()
                    }
                }
                if (!playing) { track.play(); playing = true; silentChunks = 0 }
                mix.fill(0f)
                val any = sources.isNotEmpty()
                val it = sources.iterator()
                while (it.hasNext()) if (!it.next().render(mix, CHUNK)) it.remove()
                silentChunks = if (any) 0 else silentChunks + 1
                val v = volume
                for (i in 0 until CHUNK) out[i] = (softClip(mix[i] * v) * Short.MAX_VALUE).toInt().toShort()
                if (track.write(out, 0, CHUNK, AudioTrack.WRITE_BLOCKING) < 0) return
            }
        } finally {
            runCatching { track.stop() }
            track.release()
            lock.withLock { thread = null }
        }
    }

    private fun openTrack(): AudioTrack? {
        val format = AudioFormat.Builder()
            .setSampleRate(rate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val content = if (usage == AudioAttributes.USAGE_MEDIA) AudioAttributes.CONTENT_TYPE_MUSIC else AudioAttributes.CONTENT_TYPE_SONIFICATION
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(content).build())
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(min, CHUNK * 2 * 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
        }.getOrNull() ?: return null
        if (track.state != AudioTrack.STATE_INITIALIZED) { track.release(); return null }
        return track
    }

    private class PcmSource(private val pcm: FloatArray, private val gain: Float) : Source {
        private var pos = 0
        override fun render(out: FloatArray, n: Int): Boolean {
            val k = minOf(n, pcm.size - pos)
            for (i in 0 until k) out[i] += pcm[pos + i] * gain
            pos += k
            return pos < pcm.size
        }
    }

    companion object {
        /** Frames mixed at a time: about 5 ms at 48 kHz. */
        const val CHUNK = 256
        const val MAX_SOURCES = 24
        /** About a second of silence before the stream pauses. */
        const val IDLE_CHUNKS = 190

        /** Gentle limiter: linear up to 0.6, then eases towards ±1 instead of clipping hard. */
        fun softClip(x: Float): Float {
            val a = abs(x)
            if (a <= 0.6f) return x
            val y = 0.6f + 0.4f * (1f - 1f / (1f + (a - 0.6f) * 2.5f))
            return if (x < 0) -y else y
        }
    }
}
