import SwiftUI
import ToolboxKit

/// Records a tool's readings and exports them as CSV.
@Observable
final class Recorder {
    let name: String
    private(set) var isRecording = false
    private(set) var series: SampleSeries
    private(set) var exportURL: URL?
    private var startTime: Double?
    /// Seconds between stored rows (sensors may deliver faster).
    var minimumInterval: Double

    init(name: String, columns: [String], minimumInterval: Double = 0) {
        self.name = name
        series = SampleSeries(columns: columns)
        self.minimumInterval = minimumInterval
    }

    func start() {
        series.removeAll()
        exportURL = nil
        startTime = nil
        isRecording = true
    }

    func stop() {
        isRecording = false
        writeFile()
    }

    func clear() {
        isRecording = false
        series.removeAll()
        exportURL = nil
    }

    /// `time` is any monotonic clock in seconds; rows are stored relative to the first one.
    func append(time: Double, values: [Double]) {
        guard isRecording else { return }
        let t0 = startTime ?? time
        startTime = t0
        let t = time - t0
        if let last = series.times.last, t - last < minimumInterval { return }
        series.append(time: t, values: values)
    }

    private func writeFile() {
        guard !series.isEmpty else { return }
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyyMMdd-HHmmss"
        let stamp = formatter.string(from: .now)
        let url = FileManager.default.temporaryDirectory.appending(path: "\(name)-\(stamp).csv")
        do {
            try series.csv().write(to: url, atomically: true, encoding: .utf8)
            exportURL = url
        } catch {
            exportURL = nil
        }
    }
}

/// Record / stop / share controls for a tool.
struct RecordControls: View {
    let recorder: Recorder

    var body: some View {
        HStack(spacing: 12) {
            Button {
                if recorder.isRecording { recorder.stop() } else { recorder.start() }
            } label: {
                Label(recorder.isRecording ? "Stop" : "Record",
                      systemImage: recorder.isRecording ? "stop.circle.fill" : "record.circle")
            }
            .buttonStyle(.borderedProminent)
            .tint(recorder.isRecording ? .red : .accentColor)

            VStack(alignment: .leading, spacing: 0) {
                Text("\(recorder.series.count) rows")
                    .font(.caption.monospacedDigit())
                Text(verbatim: "\(recorder.series.duration.fixed(1)) s")
                    .font(.caption2.monospacedDigit())
                    .foregroundStyle(.secondary)
            }
            Spacer()
            if let url = recorder.exportURL, !recorder.isRecording {
                ShareLink(item: url) {
                    Label("CSV", systemImage: "square.and.arrow.up")
                }
                .buttonStyle(.bordered)
            }
        }
    }
}
