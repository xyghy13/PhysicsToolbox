import Foundation
import Testing
@testable import ToolboxKit

@Suite("Signal")
struct SignalTests {
    @Test func ringBufferKeepsNewest() {
        var buffer = RingBuffer<Int>(capacity: 3)
        buffer.append(contentsOf: [1, 2, 3, 4, 5])
        #expect(buffer.elements == [3, 4, 5])
        #expect(buffer.first == 3)
        #expect(buffer.last == 5)
        #expect(buffer.suffix(2) == [4, 5])
        buffer.removeAll()
        #expect(buffer.isEmpty)
    }

    @Test func linearAndQuadraticFits() throws {
        let x = (0..<50).map { Double($0) * 0.1 }
        let line = try #require(Statistics.linearFit(x: x, y: x.map { 3 - 2 * $0 }))
        #expect(abs(line.slope + 2) < 1e-9 && abs(line.intercept - 3) < 1e-9)
        let q = try #require(Statistics.quadraticFit(x: x, y: x.map { 1 + 0.5 * $0 - 4.9 * $0 * $0 }))
        #expect(abs(q.c0 - 1) < 1e-6 && abs(q.c1 - 0.5) < 1e-6 && abs(q.c2 + 4.9) < 1e-6)
        #expect(q.r2 > 0.999999)
    }

    /// A pendulum of length 1 m, sampled at 100 Hz for 30 s, slightly damped and noisy.
    func pendulumSignal(period: Double, noise: Double = 0.02) -> [Double] {
        var generator = SignalGenerator(waveform: .whiteNoise, amplitude: noise)
        let n = generator.render(count: 3000, sampleRate: 100)
        return (0..<3000).map { i in
            let t = Double(i) * 0.01
            return exp(-0.02 * t) * cos(2 * .pi * t / period + 0.3) + Double(n[i])
        }
    }

    @Test func zeroCrossingPeriodGivesG() throws {
        let period = Mechanics.pendulumPeriod(length: 1.0)
        let estimate = try #require(PeriodEstimator.zeroCrossings(of: pendulumSignal(period: period), dt: 0.01))
        #expect(abs(estimate.period - period) / period < 0.001, "T = \(estimate.period), expected \(period)")
        let g = Mechanics.pendulumGravity(length: 1.0, period: estimate.period)
        #expect(abs(g - Mechanics.standardGravity) / Mechanics.standardGravity < 0.005, "g = \(g)")
        #expect(estimate.cycles >= 13)
    }

    @Test func autocorrelationPeriod() throws {
        let period = 2.006
        let estimate = try #require(PeriodEstimator.autocorrelation(of: pendulumSignal(period: period, noise: 0.1), dt: 0.01, minPeriod: 0.3, maxPeriod: 5))
        #expect(abs(estimate.period - period) / period < 0.003, "T = \(estimate.period)")
    }

    @Test func dominantFrequencyOfVibration() throws {
        let x = (0..<1024).map { 0.05 * sin(2 * .pi * 12.5 * Double($0) / 100) + 1 } // 12.5 Hz, 1 g offset
        let peak = try #require(PeriodEstimator.dominantFrequency(of: x, sampleRate: 100))
        #expect(abs(peak.frequency - 12.5) < 0.1)
        #expect(abs(peak.amplitude - 0.05) < 0.005)
    }

    @Test func lowPassConverges() {
        var filter = LowPassFilter(timeConstant: 0.1, sampleInterval: 0.01)
        var y = 0.0
        filter(0)
        for _ in 0..<100 { y = filter(1) }
        #expect(abs(y - 1) < 1e-3)
        var angle = AngleLowPassFilter(timeConstant: 0.05, sampleInterval: 0.01)
        _ = angle(359)
        let mid = angle(1)
        #expect(mid > 355 || mid < 5, "wraps through 0, got \(mid)")
    }
}

@Suite("Physics")
struct PhysicsTests {
    @Test func standardAtmosphere() {
        #expect(abs(Barometric.pressure(altitude: 0) - 1013.25) < 1e-9)
        #expect(abs(Barometric.pressure(altitude: 1000) - 898.76) < 0.1)
        #expect(abs(Barometric.pressure(altitude: 3000) - 701.12) < 0.2)
        #expect(abs(Barometric.altitude(pressure: 898.76) - 1000) < 1)
        let slp = Barometric.seaLevelPressure(stationPressure: Barometric.pressure(altitude: 250, seaLevelPressure: 1020), altitude: 250)
        #expect(abs(slp - 1020) < 1e-6)
        #expect(Barometric.floors(heightChange: 8.7) == 3)
    }

    @Test func pressureTendency() throws {
        let times = (0..<60).map { Double($0) * 60 } // one hour
        let pressures = times.map { 1012 - 0.5 * $0 / 3600 } // falling 0.5 hPa/h
        let tendency = try #require(Barometric.tendency(times: times, pressures: pressures))
        #expect(abs(tendency + 1.5) < 1e-6)
    }

    @Test func mechanics() {
        let t = Mechanics.pendulumPeriod(length: 0.5, amplitude: 0.5)
        #expect(abs(Mechanics.pendulumGravity(length: 0.5, period: t, amplitude: 0.5) - Mechanics.standardGravity) < 1e-9)
        #expect(abs(Mechanics.springConstant(mass: 0.171, period: 0.5) - 27.0) < 0.01)
        #expect(abs(Mechanics.staticFriction(angle: .pi / 4) - 1) < 1e-12)
        let angle = 20 * Double.pi / 180
        let a = Mechanics.standardGravity * (sin(angle) - 0.3 * cos(angle))
        #expect(abs(Mechanics.kineticFriction(angle: angle, acceleration: a) - 0.3) < 1e-12)
        #expect(abs(Mechanics.fallHeight(duration: 0.45) - 0.99291) < 1e-4)
        #expect(abs(Mechanics.rpm(angularVelocity: 2 * .pi) - 60) < 1e-12)
    }

    @Test func inclinometer() {
        let flat = SIMD3<Double>(0, 0, -1)
        #expect(Inclinometer.isFlat(gravity: flat))
        #expect(Inclinometer.flatTilt(gravity: flat) == (0, 0))
        let r = 10 * Double.pi / 180
        // Right edge raised by 10°: gravity tips toward -x.
        let tilted = SIMD3(-sin(r), 0, -cos(r))
        #expect(abs(Inclinometer.flatTilt(gravity: tilted).x - 10) < 1e-9)
        #expect(abs(Inclinometer.inclination(gravity: tilted) - 10) < 1e-9)
        // Upright portrait, rotated 3° clockwise.
        let r3 = 3 * Double.pi / 180
        let upright = SIMD3(sin(r3), -cos(r3), 0)
        #expect(!Inclinometer.isFlat(gravity: upright))
        #expect(abs(Inclinometer.edgeTilt(gravity: upright) - 3) < 1e-9)
        // Landscape on its edge, rotated 2° the other way.
        let r88 = 88 * Double.pi / 180
        #expect(abs(Inclinometer.edgeTilt(gravity: SIMD3(sin(r88), -cos(r88), 0)) + 2) < 1e-9)
        #expect(abs(Inclinometer.angle(between: SIMD3(1, 0, 0), and: SIMD3(0, 1, 0)) - 90) < 1e-9)
        #expect(Inclinometer.wrap(190) == -170)
    }

    @Test func photometry() {
        let ev = Photometry.ev100(aperture: 1.6, exposureDuration: 1.0 / 50, iso: 100)
        #expect(abs(ev - 7) < 1e-9)
        #expect(abs(Photometry.illuminance(ev100: ev) - 320) < 1e-9)
        #expect(abs(Photometry.ev100(illuminance: 320) - 7) < 1e-9)
        #expect(abs(Photometry.sceneEV100(cameraEV100: 7, meanLinearLuminance: 0.36) - 8) < 1e-9)
        #expect(abs(Photometry.ev100(aperture: 1.6, exposureDuration: 1.0 / 50, iso: 400) - 5) < 1e-9)
    }

    @Test func colour() throws {
        let white = RGBColor(red: 1, green: 1, blue: 1)
        let cct = try #require(white.correlatedColorTemperature)
        #expect(abs(cct - 6504) < 5, "D65 white reads \(cct) K")
        #expect(RGBColor(red: 1, green: 0.5, blue: 0).hex == "#FF8000")
        let hsv = RGBColor(red: 0, green: 0, blue: 1).hsv
        #expect(hsv.hue == 240 && hsv.saturation == 1 && hsv.value == 1)
        #expect(abs(white.luminance - 1) < 1e-3)
    }

    @Test func freeFallFromSyntheticDrop() throws {
        var detector = FreeFallDetector()
        var event: FreeFallEvent?
        for i in 0..<300 {
            let t = Double(i) * 0.01
            let a: Double
            switch t {
            case ..<1.0: a = 1.0
            case ..<1.45: a = 0.04
            case ..<1.5: a = 4.0
            default: a = 1.0
            }
            if let e = detector.process(time: t, acceleration: a) { event = e }
        }
        let e = try #require(event)
        #expect(abs(e.duration - 0.45) < 0.012, "duration \(e.duration)")
        #expect(abs(e.height - 0.993) < 0.06)
    }

    @Test func slideOnAnIncline() throws {
        var detector = SlideDetector()
        var event: SlideEvent?
        let slideAngle = 20 * Double.pi / 180
        let a = Mechanics.standardGravity * (sin(slideAngle) - 0.3 * cos(slideAngle))
        var noise = SignalGenerator(waveform: .whiteNoise, amplitude: 0.05)
        let n = noise.render(count: 1500, sampleRate: 100)
        for i in 0..<1500 {
            let t = Double(i) * 0.01
            var angle = min(t / 10, 1) * slideAngle // tilted up over 10 s
            var acceleration = Double(n[i])
            if t >= 10.2, t < 11.0 { acceleration += a }
            if t >= 11.0, t < 11.05 { acceleration = -6 } // hits the stop
            if t >= 10 { angle = slideAngle }
            if let e = detector.process(time: t, angle: angle, acceleration: acceleration) { event = e }
        }
        let e = try #require(event)
        #expect(abs(e.staticFriction - tan(slideAngle)) < 0.01, "μs \(e.staticFriction)")
        let mk = try #require(e.kineticFriction)
        #expect(abs(mk - 0.3) < 0.02, "μk \(mk)")
    }

    @Test func inclineComponents() {
        let angle = 30 * Double.pi / 180
        // Top edge raised: gravity tips toward -y; sliding toward the bottom edge (-y).
        let g = SIMD3(0, -sin(angle), -cos(angle))
        let parts = SlideDetector.inclineComponents(gravity: g, userAcceleration: SIMD3(0, -0.1, 0))
        #expect(abs(parts.angle - angle) < 1e-9)
        #expect(abs(parts.downSlope - 0.980665) < 1e-6)
    }
}
