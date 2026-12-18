package dev.local.physicstoolbox.core

import dev.local.physicstoolbox.core.dsp.FrequencyWeighting
import dev.local.physicstoolbox.core.dsp.MusicalNote
import dev.local.physicstoolbox.core.dsp.OnsetDetector
import dev.local.physicstoolbox.core.dsp.PitchDetector
import dev.local.physicstoolbox.core.dsp.ScopeTrigger
import dev.local.physicstoolbox.core.dsp.SignalGenerator
import dev.local.physicstoolbox.core.dsp.SoundLevelMeter
import dev.local.physicstoolbox.core.dsp.SpectrumAnalyzer
import dev.local.physicstoolbox.core.dsp.Sweep
import dev.local.physicstoolbox.core.dsp.TimeWeighting
import dev.local.physicstoolbox.core.dsp.Waveform
import dev.local.physicstoolbox.core.dsp.WeightingFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.sin

fun sine(frequency: Double, amplitude: Double = 1.0, sampleRate: Double = 48_000.0, count: Int, phase: Double = 0.0) =
    FloatArray(count) { (amplitude * sin(2 * PI * frequency * it / sampleRate + phase)).toFloat() }

class SpectrumTest {
    @Test fun peakOf1kHzSine() {
        val fft = SpectrumAnalyzer(4096)
        val peak = expectNotNull(SpectrumAnalyzer.peak(fft.amplitudes(sine(1000.0, 0.5, count = 4096))))
        val frequency = fft.frequency(peak.bin, 48_000.0)
        assertTrue("peak at $frequency Hz", abs(frequency - 1000) < 2)
    }

    @Test fun amplitudeOfBinCentredSine() {
        val fft = SpectrumAnalyzer(4096)
        val f = 85 * 48_000.0 / 4096 // exactly bin 85
        val amplitudes = fft.amplitudes(sine(f, 0.5, count = 4096))
        assertEquals(0.5, amplitudes[85].toDouble(), 0.005)
        assertTrue(amplitudes[400] < 1e-4)
    }
}

class WeightingTest {
    @Test fun aWeightingTable() {
        listOf(31.623 to -39.4, 100.0 to -19.1, 1000.0 to 0.0, 4000.0 to 1.0, 10_000.0 to -2.5).forEach { (f, expected) ->
            assertEquals("A at $f", expected, FrequencyWeighting.A.gain(f), 0.1)
        }
    }

    @Test fun cWeightingTable() {
        listOf(31.623 to -3.0, 100.0 to -0.3, 1000.0 to 0.0, 10_000.0 to -4.4).forEach { (f, expected) ->
            assertEquals("C at $f", expected, FrequencyWeighting.C.gain(f), 0.1)
        }
    }

    @Test fun digitalFilterFollowsTheCurve() {
        for (weighting in listOf(FrequencyWeighting.A, FrequencyWeighting.C)) {
            val filter = WeightingFilter(weighting, 48_000.0)
            for (f in listOf(20.0, 50.0, 100.0, 250.0, 500.0, 1000.0, 2000.0)) {
                val error = filter.response(f) - weighting.gain(f)
                assertTrue("$weighting at $f Hz off by $error dB", abs(error) < 0.3)
            }
            // Bilinear-transform droop near 5 kHz; Class 1 tolerance there is ±1.5 dB.
            for (f in listOf(4000.0, 5000.0)) {
                val error = filter.response(f) - weighting.gain(f)
                assertTrue("$weighting at $f Hz off by $error dB", abs(error) < 0.6)
            }
            val error10k = filter.response(10_000.0) - weighting.gain(10_000.0)
            assertTrue("$weighting at 10 kHz off by $error10k dB", abs(error10k) < 1.5)
        }
    }
}

class SoundLevelMeterTest {
    @Test fun fullScaleSineReadsMinus3dB() {
        val meter = SoundLevelMeter(48_000.0, FrequencyWeighting.A, TimeWeighting.FAST)
        val signal = sine(1000.0, count = 48_000)
        for (chunk in 0 until signal.size step 1024) meter.process(signal.copyOfRange(chunk, minOf(chunk + 1024, signal.size)))
        assertEquals(-3.01, meter.level, 0.15)
        assertEquals(-3.01, meter.leq, 0.15)
        assertTrue(meter.maxLevel >= meter.level)
    }

    @Test fun aWeightingAttenuates100Hz() {
        val meter = SoundLevelMeter(48_000.0, FrequencyWeighting.A, TimeWeighting.SLOW)
        meter.process(sine(100.0, 0.5, count = 96_000))
        meter.reset()
        meter.process(sine(100.0, 0.5, count = 48_000))
        val expected = 20 * log10(0.5) - 3.01 - 19.1
        assertEquals(expected, meter.leq, 0.4)
    }

    @Test fun zWeightingIsFlat() {
        val meter = SoundLevelMeter(48_000.0, FrequencyWeighting.Z)
        meter.process(sine(100.0, 0.1, count = 48_000))
        assertEquals(20 * log10(0.1) - 3.01, meter.leq, 0.1)
    }
}

class PitchTest {
    @Test fun findsA440WithHarmonicsAndNoise() {
        val noise = SignalGenerator(Waveform.WHITE_NOISE, amplitude = 0.02).render(4096, 48_000.0)
        val a = sine(440.0, 0.5, count = 4096)
        val h2 = sine(880.0, 0.25, count = 4096)
        val h3 = sine(1320.0, 0.12, count = 4096)
        val frame = FloatArray(4096) { a[it] + h2[it] + h3[it] + noise[it] }
        val pitch = expectNotNull(PitchDetector(48_000.0).detect(frame))
        assertEquals(440.0, pitch.frequency, 0.5)
        assertTrue(pitch.clarity > 0.8)
    }

    @Test fun findsLowE() {
        val detector = PitchDetector(48_000.0)
        val pitch = expectNotNull(detector.detect(sine(82.41, 0.3, count = detector.preferredFrameLength)))
        assertEquals(82.41, pitch.frequency, 0.3)
    }

    @Test fun silenceHasNoPitch() {
        assertNull(PitchDetector(48_000.0).detect(FloatArray(4096)))
    }

    @Test fun noteNamesAndCents() {
        val a4 = MusicalNote(440.0)
        assertEquals("A4", a4.fullName)
        assertEquals(0.0, a4.cents, 1e-9)
        val sharp = MusicalNote(445.0)
        assertEquals("A4", sharp.fullName)
        assertEquals(19.56, sharp.cents, 0.05)
        assertEquals("C4", MusicalNote(261.63).fullName)
        assertEquals("E2", MusicalNote(82.41).fullName)
        assertEquals(261.6256, MusicalNote.frequency(60), 0.001)
    }
}

class OnsetTest {
    @Test fun timesTheGapBetweenTwoClicks() {
        val signal = FloatArray(96_000) { 0.001f }
        for (start in listOf(24_000, 83_232)) { // 0.5 s and 1.734 s
            for (i in 0 until 480) signal[start + i] = (0.8 * exp(-i / 60.0) * (if (i % 2 == 0) 1 else -1)).toFloat()
        }
        val detector = OnsetDetector(48_000.0, 0.3f, 0.05)
        val onsets = mutableListOf<Long>()
        for (chunk in 0 until signal.size step 1000) onsets += detector.process(signal.copyOfRange(chunk, minOf(chunk + 1000, signal.size)))
        assertEquals(2, onsets.size)
        assertEquals(1.234, detector.time(onsets[1]) - detector.time(onsets[0]), 0.0001)
    }

    @Test fun risingEdge() {
        val x = sine(1000.0, count = 480)
        // 48 samples per period; sin(2πi/48) first reaches 0.1 at i = 1 of each period.
        assertEquals(49, ScopeTrigger.risingEdge(x, 0.1f, 10, 480))
        assertNull(ScopeTrigger.risingEdge(x, 2f))
    }
}

class SignalGeneratorTest {
    @Test fun sineHasTheRightFrequencyAndAmplitude() {
        val out = SignalGenerator(Waveform.SINE, 1000.0, 0.5).render(4096, 48_000.0)
        val fft = SpectrumAnalyzer(4096)
        val peak = expectNotNull(SpectrumAnalyzer.peak(fft.amplitudes(out)))
        assertEquals(1000.0, fft.frequency(peak.bin, 48_000.0), 2.0)
        assertEquals(0.5, peak.amplitude.toDouble(), 0.03)
        assertTrue(out.all { abs(it) <= 0.5001f })
    }

    @Test fun sweepEndsAtEndFrequency() {
        val sweep = Sweep(20.0, 20_000.0, 10.0, logarithmic = true, repeats = false)
        assertEquals(20.0, sweep.frequency(0.0), 1e-9)
        assertEquals(632.46, sweep.frequency(5.0), 0.01) // geometric mean
        assertEquals(20_000.0, sweep.frequency(10.0), 1e-6)
    }

    @Test fun squareWaveHasOddHarmonics() {
        val out = SignalGenerator(Waveform.SQUARE, 375.0, 1.0).render(4096, 48_000.0) // bin 32
        val amplitudes = SpectrumAnalyzer(4096).amplitudes(out)
        assertEquals(4 / PI, amplitudes[32].toDouble(), 0.05)
        assertEquals(4 / (3 * PI), amplitudes[96].toDouble(), 0.03)
        assertTrue(amplitudes[64] < 0.02)
    }
}

fun <T> expectNotNull(value: T?): T {
    org.junit.Assert.assertNotNull(value)
    return value!!
}
