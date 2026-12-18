import Charts
import SwiftUI
import ToolboxKit

@MainActor
@Observable
final class SpectrumModel {
    enum Display: String, CaseIterable { case spectrum, spectrogram }

    static let bandCount = 160
    static let minFrequency = 20.0
    static let maxFrequency = 20_000.0

    private(set) var state = AudioState.starting
    var display = Display.spectrum
    var fftSize = 4096 { didSet { analyzer = SpectrumAnalyzer(size: fftSize) } }
    var peakHold = false { didSet { held = [] } }
    var freeze = false
    /// dBFS per log-spaced band.
    private(set) var bands: [Float] = []
    private(set) var held: [Float] = []
    private(set) var peakFrequency: Double?
    private(set) var peakLevel: Float = -160
    private(set) var spectrogram: CGImage?
    @ObservationIgnored private var analyzer = SpectrumAnalyzer(size: 4096)
    @ObservationIgnored private var samples: [Float] = []
    @ObservationIgnored private var rows: [[Float]] = []
    @ObservationIgnored private var sampleRate = 48_000.0

    func run() async {
        await pumpAudio(scenario: .tone, state: { self.state = $0 }) { new, rate in
            self.process(new, rate: rate)
        }
    }

    /// Centre frequency of a band.
    static func frequency(ofBand i: Int) -> Double {
        minFrequency * pow(maxFrequency / minFrequency, (Double(i) + 0.5) / Double(bandCount))
    }

    private func process(_ new: [Float], rate: Double) {
        sampleRate = rate
        samples.append(contentsOf: new)
        if samples.count > 16_384 { samples.removeFirst(samples.count - 16_384) }
        guard !freeze, samples.count >= analyzer.size else { return }
        let amplitudes = analyzer.amplitudes(samples)
        // Resample to log-spaced bands: the strongest bin in each band (or interpolate when bins are wider than bands).
        var out = [Float](repeating: -160, count: Self.bandCount)
        let binWidth = rate / Double(analyzer.size)
        for i in 0..<Self.bandCount {
            let lo = Self.minFrequency * pow(Self.maxFrequency / Self.minFrequency, Double(i) / Double(Self.bandCount))
            let hi = Self.minFrequency * pow(Self.maxFrequency / Self.minFrequency, Double(i + 1) / Double(Self.bandCount))
            let b0 = max(1, Int(lo / binWidth)), b1 = min(amplitudes.count - 1, Int(hi / binWidth))
            var a: Float = 0
            if b1 >= b0 {
                for b in b0...b1 { a = max(a, amplitudes[b]) }
            } else {
                a = amplitudes[min(amplitudes.count - 1, max(1, Int((lo + hi) / 2 / binWidth)))]
            }
            out[i] = decibels(a)
        }
        bands = out
        if peakHold {
            held = held.isEmpty ? out : zip(held, out).map { max($0, $1) }
        }
        let minBin = max(1, Int(40 / binWidth))
        if let peak = SpectrumAnalyzer.peak(in: amplitudes, minBin: minBin), decibels(peak.amplitude) > -80 {
            peakFrequency = analyzer.frequency(ofBin: peak.bin, sampleRate: rate)
            peakLevel = decibels(peak.amplitude)
        } else {
            peakFrequency = nil
        }
        rows.append(out)
        if rows.count > 180 { rows.removeFirst(rows.count - 180) }
        if display == .spectrogram { spectrogram = Self.image(rows: rows) }
    }

    /// Time runs left to right, frequency bottom to top.
    static func image(rows: [[Float]]) -> CGImage? {
        let width = 180, height = bandCount
        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        let offset = width - rows.count
        for (x, row) in rows.enumerated() {
            for (i, db) in row.enumerated() {
                let v = Double(max(0, min(1, (db + 100) / 80))) // -100…-20 dBFS
                let (r, g, b) = colormap(v)
                let p = ((height - 1 - i) * width + x + offset) * 4
                pixels[p] = r; pixels[p + 1] = g; pixels[p + 2] = b; pixels[p + 3] = 255
            }
        }
        guard let provider = CGDataProvider(data: Data(pixels) as CFData) else { return nil }
        return CGImage(width: width, height: height, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: width * 4,
                       space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue),
                       provider: provider, decode: nil, shouldInterpolate: true, intent: .defaultIntent)
    }

    /// Dark blue → magenta → orange → yellow.
    static func colormap(_ v: Double) -> (UInt8, UInt8, UInt8) {
        let stops: [(Double, Double, Double)] = [(0.02, 0.02, 0.1), (0.35, 0.05, 0.45), (0.85, 0.2, 0.4), (1.0, 0.6, 0.1), (1.0, 1.0, 0.6)]
        let x = v * Double(stops.count - 1)
        let i = min(Int(x), stops.count - 2)
        let f = x - Double(i)
        func mix(_ a: Double, _ b: Double) -> UInt8 { UInt8(max(0, min(255, (a + (b - a) * f) * 255))) }
        return (mix(stops[i].0, stops[i + 1].0), mix(stops[i].1, stops[i + 1].1), mix(stops[i].2, stops[i + 1].2))
    }
}

struct SpectrumTool: View {
    @State private var model = SpectrumModel()

    var body: some View {
        ToolContainer(tool: .spectrum) {
            AudioStateNotice(state: model.state)
            Card {
                HStack(alignment: .firstTextBaseline) {
                    if let f = model.peakFrequency {
                        StatReadout(title: "Peak", value: f >= 1000 ? (f / 1000).fixed(3) : f.fixed(1), unit: f >= 1000 ? "kHz" : "Hz")
                        StatReadout(title: "Note", value: MusicalNote(frequency: f).fullName)
                        StatReadout(title: "Level", value: Double(model.peakLevel).fixed(0), unit: "dBFS")
                    } else {
                        StatReadout(title: "Peak", value: "—")
                    }
                }
                Picker("Display", selection: $model.display) {
                    Text("Spectrum").tag(SpectrumModel.Display.spectrum)
                    Text("Spectrogram").tag(SpectrumModel.Display.spectrogram)
                }
                .pickerStyle(.segmented)
                switch model.display {
                case .spectrum: spectrumChart
                case .spectrogram: spectrogramView
                }
            }
            Card {
                Picker("FFT size", selection: $model.fftSize) {
                    ForEach([2048, 4096, 8192, 16384], id: \.self) { Text(verbatim: "\($0)").tag($0) }
                }
                .pickerStyle(.segmented)
                Text("Resolution \((48_000 / Double(model.fftSize)).fixed(1)) Hz, window \((Double(model.fftSize) / 48).fixed(0)) ms")
                    .font(.footnote).foregroundStyle(.secondary)
                HStack {
                    Toggle(isOn: $model.peakHold) { Label("Peak hold", systemImage: "chart.line.uptrend.xyaxis") }
                        .toggleStyle(.button)
                    Toggle(isOn: $model.freeze) { Label("Freeze", systemImage: "pause.circle") }
                        .toggleStyle(.button)
                }
                .buttonStyle(.bordered)
            }
        }
        .task { await model.run() }
    }

    private var spectrumChart: some View {
        Chart {
            ForEach(Array(model.bands.enumerated()), id: \.offset) { i, db in
                AreaMark(x: .value("Hz", SpectrumModel.frequency(ofBand: i)), yStart: .value("dB", -120), yEnd: .value("dB", Double(db)))
                    .foregroundStyle(.linearGradient(colors: [.pink.opacity(0.6), .pink.opacity(0.1)], startPoint: .top, endPoint: .bottom))
                    .interpolationMethod(.monotone)
            }
            if model.peakHold {
                ForEach(Array(model.held.enumerated()), id: \.offset) { i, db in
                    LineMark(x: .value("Hz", SpectrumModel.frequency(ofBand: i)), y: .value("held", Double(db)))
                        .foregroundStyle(.orange)
                        .lineStyle(StrokeStyle(lineWidth: 1))
                }
            }
        }
        .chartXScale(domain: SpectrumModel.minFrequency...SpectrumModel.maxFrequency, type: .log)
        .chartYScale(domain: -120...0)
        .chartXAxis {
            AxisMarks(values: [20, 50, 100, 200, 500, 1000, 2000, 5000, 10_000, 20_000]) { value in
                AxisGridLine()
                AxisValueLabel {
                    if let f = value.as(Double.self) {
                        Text(verbatim: f >= 1000 ? "\(Int(f / 1000))k" : "\(Int(f))")
                    }
                }
            }
        }
        .chartYAxisLabel("dBFS")
        .chartXAxisLabel("Hz", alignment: .trailing)
        .frame(height: 260)
    }

    private var spectrogramView: some View {
        VStack(alignment: .leading, spacing: 4) {
            ZStack {
                if let image = model.spectrogram {
                    Image(decorative: image, scale: 1)
                        .resizable()
                        .interpolation(.medium)
                } else {
                    Color.black
                }
            }
            .frame(height: 260)
            .clipShape(RoundedRectangle(cornerRadius: 8))
            .overlay(alignment: .leading) {
                VStack {
                    Text(verbatim: "20k"); Spacer(); Text(verbatim: "1k"); Spacer(); Text(verbatim: "20")
                }
                .font(.caption2)
                .foregroundStyle(.white.opacity(0.8))
                .padding(4)
            }
            Text("Last 6 seconds; frequency on a log scale (Hz).")
                .font(.caption2).foregroundStyle(.secondary)
        }
    }
}
