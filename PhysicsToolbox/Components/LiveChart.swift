import Charts
import SwiftUI
import ToolboxKit

struct ChartPoint: Identifiable, Hashable {
    var x: Double
    var y: Double
    var id: Double { x }
}

struct ChartSeries: Identifiable {
    var name: String
    var color: Color
    var points: [ChartPoint]
    var id: String { name }
}

/// A time-series plot of one or more series. Points are thinned to keep drawing cheap.
struct LiveChart: View {
    var series: [ChartSeries]
    var xLabel: String = "s"
    var yLabel: String = ""
    var yDomain: ClosedRange<Double>?
    var xDomain: ClosedRange<Double>?
    var height: CGFloat = 180
    var maxPoints = 300
    var showLegend = true
    /// When set (and `yDomain` isn't), the y axis fits the data instead of starting at zero,
    /// spanning at least this much: for slowly changing values like air pressure.
    var fitSpan: Double?

    var body: some View {
        Chart {
            ForEach(series) { s in
                ForEach(Self.thin(s.points, to: maxPoints)) { p in
                    LineMark(x: .value("x", p.x), y: .value(s.name, p.y), series: .value("series", s.name))
                        .foregroundStyle(s.color)
                        .lineStyle(StrokeStyle(lineWidth: 1.6))
                        .interpolationMethod(.linear)
                }
            }
        }
        .chartXScale(domain: xDomain ?? Self.xRange(series))
        .modifier(OptionalYDomain(domain: yDomain ?? fitSpan.flatMap { Self.fittedRange(series, minimumSpan: $0) }))
        .chartXAxisLabel(xLabel, alignment: .trailing)
        .chartYAxisLabel(yLabel)
        .chartLegend(.hidden)
        .frame(height: height)
        .overlay(alignment: .topLeading) {
            if showLegend, series.count > 1 {
                HStack(spacing: 10) {
                    ForEach(series) { s in
                        HStack(spacing: 4) {
                            Circle().fill(s.color).frame(width: 7, height: 7)
                            Text(verbatim: s.name).font(.caption2)
                        }
                    }
                }
                .padding(4)
                .background(.thinMaterial, in: RoundedRectangle(cornerRadius: 6))
            }
        }
        .animation(nil, value: series.first?.points.last?.x)
    }

    static func thin(_ points: [ChartPoint], to maxPoints: Int) -> [ChartPoint] {
        guard points.count > maxPoints, maxPoints > 1 else { return points }
        let step = Double(points.count - 1) / Double(maxPoints - 1)
        return (0..<maxPoints).map { points[Int((Double($0) * step).rounded())] }
    }

    /// The data's y range with 10% padding, widened around its centre to `minimumSpan`.
    static func fittedRange(_ series: [ChartSeries], minimumSpan: Double) -> ClosedRange<Double>? {
        let ys = series.flatMap { $0.points.map(\.y) }
        guard let lo = ys.min(), let hi = ys.max() else { return nil }
        let span = max((hi - lo) * 1.2, minimumSpan)
        let mid = (lo + hi) / 2
        return (mid - span / 2)...(mid + span / 2)
    }

    static func xRange(_ series: [ChartSeries]) -> ClosedRange<Double> {
        let xs = series.flatMap { [$0.points.first?.x, $0.points.last?.x] }.compactMap { $0 }
        guard let lo = xs.min(), let hi = xs.max(), hi > lo else { return 0...1 }
        return lo...hi
    }
}

private struct OptionalYDomain: ViewModifier {
    let domain: ClosedRange<Double>?
    func body(content: Content) -> some View {
        if let domain {
            content.chartYScale(domain: domain)
        } else {
            content
        }
    }
}

/// Rolling history of one or more values against time, for live charts.
struct History {
    let names: [String]
    let colors: [Color]
    private var buffers: [RingBuffer<ChartPoint>]
    let window: Double

    init(names: [String], colors: [Color], capacity: Int = 1500, window: Double = 10) {
        self.names = names
        self.colors = colors
        buffers = names.map { _ in RingBuffer(capacity: capacity) }
        self.window = window
    }

    mutating func append(time: Double, values: [Double]) {
        for (i, v) in values.enumerated() where i < buffers.count && v.isFinite {
            buffers[i].append(ChartPoint(x: time, y: v))
        }
    }

    mutating func removeAll() {
        for i in buffers.indices { buffers[i].removeAll() }
    }

    var latestTime: Double { buffers.first?.last?.x ?? 0 }

    /// Series trimmed to the last `window` seconds.
    var series: [ChartSeries] {
        let cutoff = latestTime - window
        return names.indices.map { i in
            ChartSeries(name: names[i], color: colors[i], points: buffers[i].elements.filter { $0.x >= cutoff })
        }
    }

    var xDomain: ClosedRange<Double> {
        let end = max(latestTime, window)
        return (end - window)...end
    }
}
