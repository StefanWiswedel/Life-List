package dk.lifelist.app

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import dk.lifelist.core.WindowBuffer
import dk.lifelist.core.pcm16ToFloat
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * The microphone, and nothing else.
 *
 * Deliberately thin, because none of it can be executed anywhere but a phone. Everything that
 * *can* be tested has been moved out: the windowing arithmetic and the PCM conversion live in
 * `dk.lifelist.core.WindowBuffer`, with tests, and the identification is spec §4A in `core`
 * against a golden fixture. What is left here is the part that would need a device either way,
 * kept small enough to read in one go.
 *
 * That split is §53's lesson taken seriously: a screen whose content came from a system service
 * this environment cannot run was reasoned about carefully and shipped broken. The way to be
 * wrong less often is to leave less unrunnable code, not to reason harder about it.
 */
class Recorder(
    private val sampleRate: Int = Listener.SAMPLE_RATE,
    private val windowSamples: Int = Listener.WINDOW_SAMPLES,
    private val hopSamples: Int = Listener.HOP_SAMPLES,
) {
    private val running = AtomicBoolean(false)

    val isRunning: Boolean get() = running.get()

    fun stop() {
        running.set(false)
    }

    /**
     * What the phone actually gave us, as opposed to what was asked for.
     *
     * Android will quietly substitute a different source, rate or microphone, and hand a
     * silenced app a stream of perfect zeros. None of that is an error, and all of it looks
     * the same from the list: nothing appears (§94).
     */
    @Volatile
    var facts: Map<String, String> = emptyMap()
        private set

    /**
     * Record until [stop], handing each complete window to [onWindow] on a thread of its own.
     *
     * Blocking, and meant to be called on a background thread. This one only ever reads the
     * microphone: the buffer holds a fraction of a second, and the model takes about that long
     * per window, so running it here — as this did — can lose audio between windows with
     * nothing to say so.
     */
    @SuppressLint("MissingPermission") // the caller holds RECORD_AUDIO; see ListenScreen
    fun record(
        context: Context,
        /**
         * Every sample, as it arrives, for the display.
         *
         * Separate from [onWindow] on purpose: a window is five seconds long and arrives every
         * two and a half, so a spectrogram fed from windows would be a slideshow. This is the
         * same audio, undivided, and whatever is done with it must be quick — it runs on the
         * thread that is reading the microphone, and a slow one here is lost audio.
         */
        onSamples: (FloatArray) -> Unit = {},
        onWindow: (WindowBuffer.Window) -> Unit,
    ) {
        val minimum = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        check(minimum > 0) { "this device cannot record 16-bit mono at $sampleRate Hz" }

        // Four times the minimum: the minimum is what the hardware needs to not glitch, not what
        // leaves room for a slow consumer, and an overrun is silently lost audio.
        val bufferBytes = minimum * 4
        val unprocessed = supportsUnprocessed(context)
        val record = AudioRecord(
            if (unprocessed) MediaRecorder.AudioSource.UNPROCESSED
            else MediaRecorder.AudioSource.MIC,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferBytes,
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            error("could not open the microphone")
        }

        val windows = WindowBuffer(windowSamples, hopSamples, sampleRate)
        val scratch = ShortArray(bufferBytes / 2)
        val analysis = Executors.newSingleThreadExecutor()
        val waiting = AtomicInteger()
        val broke = AtomicReference<Throwable?>()
        var skipped = 0

        fun analyse(window: WindowBuffer.Window) {
            // A phone that cannot keep up drops whole windows and counts them. The alternative
            // is an identification for a bird that sang a minute ago, falling further behind.
            if (waiting.get() >= MOST_WAITING) { skipped++; return }
            waiting.incrementAndGet()
            analysis.execute {
                runCatching { onWindow(window) }.onFailure { broke.compareAndSet(null, it) }
                waiting.decrementAndGet()
            }
        }

        running.set(true)
        val startedAt = SystemClock.elapsedRealtime()
        var captured = 0L
        var silent = 0L
        try {
            record.startRecording()
            while (running.get()) {
                val read = record.read(scratch, 0, scratch.size)
                // Negative is an error, and it used to be skipped — for ever, in silence.
                check(read >= 0) { "the microphone stopped delivering (code $read)" }
                broke.get()?.let { throw it }
                if (read == 0) continue
                // Only what was actually read: the rest of `scratch` is the previous read's
                // audio, and feeding that to the model is a stutter it will try to identify.
                val samples = pcm16ToFloat(scratch, read)
                captured += read
                if (samples.all { it == 0f }) silent += read
                onSamples(samples)
                windows.add(samples).forEach(::analyse)
                val taken = (SystemClock.elapsedRealtime() - startedAt) / 1000f
                facts = mapOf(
                    "source" to if (unprocessed) "unprocessed" else "standard microphone",
                    "rate asked / given" to "$sampleRate / ${record.sampleRate} Hz",
                    "microphone" to (record.routedDevice?.let {
                        "${it.productName}, type ${it.type}, rates ${it.sampleRates.toList()}"
                    } ?: "unknown"),
                    // The hardware's own format, which is what Android converts from.
                    "hardware format" to (record.activeRecordingConfiguration?.format
                        ?.let { "${it.sampleRate} Hz, ${it.channelCount} channel" } ?: "unknown"),
                    "silenced by Android" to
                        "${record.activeRecordingConfiguration?.isClientSilenced ?: "unknown"}",
                    // These two should agree. Audio running long means the rate is wrong; short
                    // means some of it was lost.
                    "audio / clock" to "%.1f s / %.1f s".format(
                        Locale.UK, captured.toFloat() / sampleRate, taken,
                    ),
                    "pure silence" to "%.1f s".format(Locale.UK, silent.toFloat() / sampleRate),
                    "windows skipped" to "$skipped",
                )
            }
            windows.flush()?.let(::analyse)
        } finally {
            running.set(false)
            runCatching { record.stop() }
            record.release()
            analysis.shutdown()
            analysis.awaitTermination(20, TimeUnit.SECONDS)
        }
        broke.get()?.let { throw it }
    }

    /**
     * `UNPROCESSED` where the device says it offers it.
     *
     * The default `MIC` source runs whatever noise suppression and automatic gain the phone
     * ships for speech, which is tuned to keep a voice and discard everything else — exactly
     * the wrong instinct for a bush-cricket. This used to check only the Android version, which
     * is a different question (§94).
     */
    private fun supportsUnprocessed(context: Context): Boolean = runCatching {
        (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager)
            .getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
    }.getOrDefault(false)

    private companion object {
        /** Ten seconds behind, at a window every two and a half. */
        const val MOST_WAITING = 4
    }
}
