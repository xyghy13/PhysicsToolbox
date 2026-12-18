package dev.local.physicstoolbox.sensors

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Process
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.local.physicstoolbox.AppEnvironment
import dev.local.physicstoolbox.core.dsp.SignalGenerator
import dev.local.physicstoolbox.core.dsp.Sweep
import dev.local.physicstoolbox.core.dsp.Waveform
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Samples handed from the audio thread to the main thread. Older samples are dropped beyond [capacity]. */
class SampleQueue(private val capacity: Int = 48_000 * 4) {
    private val buffer = FloatArray(capacity)
    private var count = 0

    @Synchronized
    fun append(samples: FloatArray, n: Int = samples.size) {
        if (n >= capacity) {
            System.arraycopy(samples, n - capacity, buffer, 0, capacity)
            count = capacity
            return
        }
        val overflow = count + n - capacity
        if (overflow > 0) {
            System.arraycopy(buffer, overflow, buffer, 0, count - overflow)
            count -= overflow
        }
        System.arraycopy(samples, 0, buffer, count, n)
        count += n
    }

    @Synchronized
    fun drain(): FloatArray {
        val out = buffer.copyOf(count)
        count = 0
        return out
    }
}

/** What the simulated microphone plays in demo mode. */
enum class AudioScenario {
    /** A sung A4 with harmonics over background noise, getting louder and softer. */
    TONE,

    /**
     * Background noise with a clap every 4 seconds and its echo from a wall 10 m away
     * (20 m at 343.2 m/s, 20 °C: 58.3 ms later, at half the amplitude).
     */
    CLAPS,
}

enum class AudioState { STARTING, RUNNING, DENIED, FAILED }

/**
 * The microphone in measurement mode: the UNPROCESSED source when the phone supports it (no
 * automatic gain, noise suppression or filtering), else VOICE_RECOGNITION, which is close to it.
 */
object AudioInputService {
    const val SAMPLE_RATE = 48_000
    private lateinit var audioManager: AudioManager

    fun init(context: Context) {
        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    val supportsUnprocessed: Boolean
        get() = ::audioManager.isInitialized && audioManager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"

    /**
     * Runs the microphone until the calling coroutine is cancelled and hands every captured block
     * to [process] on the caller's thread, about 30 times a second.
     */
    suspend fun pump(scenario: AudioScenario = AudioScenario.TONE, state: (AudioState) -> Unit, process: (FloatArray, Double) -> Unit) {
        state(AudioState.STARTING)
        val queue = SampleQueue()
        val stop = if (AppEnvironment.isSimulated) startSimulation(queue, scenario) else startRecording(queue)
        if (stop == null) {
            state(AudioState.FAILED)
            return
        }
        state(AudioState.RUNNING)
        try {
            while (coroutineContext.isActive) {
                delay(33)
                val samples = queue.drain()
                if (samples.isNotEmpty()) process(samples, SAMPLE_RATE.toDouble())
            }
        } finally {
            stop()
        }
    }

    @SuppressLint("MissingPermission")
    private fun startRecording(queue: SampleQueue): (() -> Unit)? {
        val source = if (supportsUnprocessed) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION
        val minSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        if (minSize <= 0) return null
        val record = try {
            AudioRecord(source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, max(minSize, SAMPLE_RATE / 5 * 4))
        } catch (e: Exception) {
            return null
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return null
        }
        try {
            record.startRecording()
        } catch (e: Exception) {
            record.release()
            return null
        }
        val running = AtomicBoolean(true)
        val thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val block = FloatArray(1024)
            while (running.get()) {
                val n = record.read(block, 0, block.size, AudioRecord.READ_BLOCKING)
                if (n > 0) queue.append(block, n) else if (n < 0) break
            }
        }, "microphone")
        thread.start()
        return {
            running.set(false)
            runCatching { record.stop() }
            thread.join(500)
            record.release()
        }
    }

    private fun startSimulation(queue: SampleQueue, scenario: AudioScenario): () -> Unit {
        val running = AtomicBoolean(true)
        val rate = SAMPLE_RATE.toDouble()
        val thread = Thread({
            val voice = listOf(
                SignalGenerator(waveform = Waveform.SINE, frequency = 440.0, amplitude = 0.06),
                SignalGenerator(waveform = Waveform.SINE, frequency = 880.0, amplitude = 0.025),
                SignalGenerator(waveform = Waveform.SINE, frequency = 1320.0, amplitude = 0.012),
            )
            val noise = SignalGenerator(waveform = Waveform.PINK_NOISE, amplitude = if (scenario == AudioScenario.TONE) 0.01 else 0.004)
            var produced = 0L
            val start = System.nanoTime()
            val period = (4 * rate).toLong()
            val echo = (20 / 343.2 * rate).toLong()
            val claps = listOf(rate.toLong() to 0.7, rate.toLong() + echo to 0.35)
            while (running.get()) {
                val due = ((System.nanoTime() - start) / 1e9 * rate).toLong()
                val count = (due - produced).toInt()
                if (count > 0) {
                    val block = noise.render(count, rate)
                    when (scenario) {
                        AudioScenario.TONE -> voice.forEach { g ->
                            val tone = g.render(count, rate)
                            for (j in 0 until count) {
                                val t = (produced + j) / rate
                                val envelope = 0.55 + 0.45 * sin(2 * PI * t / 6) // swells every 6 s
                                block[j] += (tone[j] * envelope).toFloat()
                            }
                        }
                        AudioScenario.CLAPS -> for (j in 0 until count) {
                            val n = (produced + j) % period
                            for ((onset, gain) in claps) {
                                if (n >= onset && n < onset + 2400) {
                                    val k = (n - onset).toDouble()
                                    block[j] += (gain * exp(-k / 300) * sin(k * 1.7)).toFloat()
                                }
                            }
                        }
                    }
                    queue.append(block)
                    produced += count
                }
                Thread.sleep(20)
            }
        }, "simulated-microphone")
        thread.start()
        return { running.set(false); thread.join(200) }
    }
}

/** Plays generated signals through the speaker (tone generator, metal-detector beeps). */
class ToneEngine {
    val sampleRate = 48_000.0
    var isPlaying by mutableStateOf(false)
        private set

    private val lock = Any()
    private val generator = SignalGenerator()
    private var gain = 0f
    private var targetGain = 0f
    @Volatile private var thread: Thread? = null
    @Volatile private var running = false

    var waveform: Waveform = Waveform.SINE
        set(value) { field = value; synchronized(lock) { generator.waveform = value } }
    var frequency: Double = 440.0
        set(value) { field = value; synchronized(lock) { generator.frequency = value } }
    var amplitude: Double = 0.5
        set(value) { field = value; synchronized(lock) { generator.amplitude = value } }
    var sweep: Sweep? = null
        set(value) {
            field = value
            synchronized(lock) {
                generator.sweep = value
                generator.restartSweep()
            }
        }

    /** Frequency being played right now (moves during a sweep). */
    val currentFrequency: Double get() = synchronized(lock) { generator.currentFrequency }

    fun play() {
        synchronized(lock) {
            generator.waveform = waveform
            generator.frequency = frequency
            generator.amplitude = amplitude
            generator.sweep = sweep
            generator.restartSweep()
            targetGain = 1f
        }
        isPlaying = true
        if (thread != null) return
        running = true
        val t = Thread({ render() }, "tone")
        thread = t
        t.start()
    }

    /** Fades out over about 20 ms, then stops the track. */
    fun stop() {
        synchronized(lock) { targetGain = 0f }
        isPlaying = false
    }

    /** Stops at once (leaving the screen). */
    fun release() {
        synchronized(lock) { targetGain = 0f }
        running = false
        thread?.join(300)
        thread = null
        isPlaying = false
    }

    private fun render() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val frames = 960
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(sampleRate.toInt()).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(max(AudioTrack.getMinBufferSize(sampleRate.toInt(), AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT), frames * 4 * 4))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
        track.play()
        val buffer = FloatArray(frames)
        val step = 1 / (sampleRate * 0.02).toFloat() // gain ramp of 20 ms so starting and stopping don't click
        var silentBlocks = 0
        while (running) {
            synchronized(lock) {
                generator.render(buffer, 0, frames, sampleRate)
                for (i in 0 until frames) {
                    if (gain < targetGain) gain = min(targetGain, gain + step) else if (gain > targetGain) gain = max(targetGain, gain - step)
                    buffer[i] *= gain
                }
            }
            track.write(buffer, 0, frames, AudioTrack.WRITE_BLOCKING)
            silentBlocks = if (gain == 0f && targetGain == 0f) silentBlocks + 1 else 0
            if (silentBlocks > 25) break // stopped for half a second: release the speaker
        }
        runCatching { track.stop() }
        track.release()
        synchronized(lock) { if (thread == Thread.currentThread()) thread = null }
    }
}

/**
 * Flashes the torch LED at a set frequency on its own thread. Switching the torch takes a few
 * milliseconds, so this is for slow rotations (≲ 25 Hz).
 */
class TorchStrobe(context: Context) {
    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val cameraId: String? = runCatching {
        manager.cameraIdList.firstOrNull { id ->
            val c = manager.getCameraCharacteristics(id)
            c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true && c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        }
    }.getOrNull()

    @Volatile var frequency = 5.0
    /** Fraction of each period the light is on. */
    @Volatile var duty = 0.15
    @Volatile private var running = false
    private var thread: Thread? = null

    val isAvailable: Boolean get() = cameraId != null

    fun start() {
        val id = cameraId ?: return
        if (running) return
        running = true
        thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
            var next = System.nanoTime()
            while (running) {
                val period = (1e9 / max(frequency, 0.1)).toLong()
                runCatching { manager.setTorchMode(id, true) }
                sleepUntil(next + (period * duty).toLong())
                runCatching { manager.setTorchMode(id, false) }
                next += period
                if (next < System.nanoTime()) next = System.nanoTime() // fell behind: don't burst
                sleepUntil(next)
            }
            runCatching { manager.setTorchMode(id, false) }
        }, "strobe").also { it.start() }
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
    }

    private fun sleepUntil(nanos: Long) {
        val wait = nanos - System.nanoTime()
        if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
    }
}
