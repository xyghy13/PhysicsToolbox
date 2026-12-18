import SwiftUI

/// Big number with unit, for a tool's main reading.
struct BigReadout: View {
    let value: String
    let unit: String
    var caption: LocalizedStringKey?
    var tint: Color = .primary

    var body: some View {
        VStack(spacing: 2) {
            HStack(alignment: .firstTextBaseline, spacing: 6) {
                Text(verbatim: value)
                    .font(.system(size: 64, weight: .semibold, design: .rounded))
                    .monospacedDigit()
                    .foregroundStyle(tint)
                    .minimumScaleFactor(0.4)
                    .lineLimit(1)
                    .contentTransition(.numericText())
                Text(verbatim: unit)
                    .font(.title2.weight(.medium))
                    .foregroundStyle(.secondary)
            }
            if let caption {
                Text(caption).font(.subheadline).foregroundStyle(.secondary)
            }
        }
        .frame(maxWidth: .infinity)
    }
}

/// Small labelled value for grids of secondary readings.
struct StatReadout: View {
    let title: LocalizedStringKey
    let value: String
    var unit: String = ""
    var tint: Color = .primary

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
                .font(.caption)
                .foregroundStyle(.secondary)
                .lineLimit(1)
            HStack(alignment: .firstTextBaseline, spacing: 3) {
                Text(verbatim: value)
                    .font(.title3.weight(.semibold).monospacedDigit())
                    .foregroundStyle(tint)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                if !unit.isEmpty {
                    Text(verbatim: unit).font(.caption).foregroundStyle(.secondary)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

struct StatGrid<Content: View>: View {
    var columns = 3
    @ViewBuilder var content: Content

    var body: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), alignment: .leading), count: columns), alignment: .leading, spacing: 12) {
            content
        }
    }
}

/// Shown instead of a tool when a permission was refused.
struct PermissionNotice: View {
    let message: LocalizedStringKey

    var body: some View {
        Card {
            Label {
                Text(message)
            } icon: {
                Image(systemName: "hand.raised.fill").foregroundStyle(.orange)
            }
            Button("Open Settings") {
                if let url = URL(string: UIApplication.openSettingsURLString) {
                    UIApplication.shared.open(url)
                }
            }
            .buttonStyle(.borderedProminent)
        }
    }
}

struct UnavailableNotice: View {
    let message: LocalizedStringKey

    var body: some View {
        Card {
            Label {
                Text(message)
            } icon: {
                Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.yellow)
            }
        }
    }
}

// MARK: - Number formatting

extension Double {
    /// Locale-aware fixed-point formatting.
    func fixed(_ digits: Int) -> String {
        guard isFinite else { return "—" }
        return formatted(.number.precision(.fractionLength(digits)).grouping(.never))
    }

    /// Like `fixed`, with an explicit + sign for positive values.
    func signed(_ digits: Int) -> String {
        guard isFinite else { return "—" }
        return formatted(.number.precision(.fractionLength(digits)).sign(strategy: .always()).grouping(.never))
    }

    var degrees: Double { self * 180 / .pi }
    var radians: Double { self * .pi / 180 }
}

extension Optional where Wrapped == Double {
    func fixed(_ digits: Int) -> String { self?.fixed(digits) ?? "—" }
}
