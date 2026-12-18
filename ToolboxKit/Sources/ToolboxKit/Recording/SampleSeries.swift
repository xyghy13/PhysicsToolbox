import Foundation

/// A recording: a time column plus one or more value columns, exported as CSV.
public struct SampleSeries: Sendable, Equatable {
    /// Column headers after the time column, with units, e.g. "x (g)".
    public var columns: [String]
    public private(set) var times: [Double] = []
    public private(set) var rows: [[Double]] = []
    public static let timeHeader = "time (s)"

    public init(columns: [String]) {
        self.columns = columns
    }

    public var count: Int { times.count }
    public var isEmpty: Bool { times.isEmpty }
    public var duration: Double { (times.last ?? 0) - (times.first ?? 0) }

    public mutating func append(time: Double, values: [Double]) {
        precondition(values.count == columns.count, "expected \(columns.count) values")
        times.append(time)
        rows.append(values)
    }

    public mutating func removeAll() {
        times.removeAll()
        rows.removeAll()
    }

    public func column(_ index: Int) -> [Double] { rows.map { $0[index] } }

    public func csv() -> String {
        var lines = [([Self.timeHeader] + columns).map(Self.escape).joined(separator: ",")]
        lines.reserveCapacity(times.count + 1)
        for (t, row) in zip(times, rows) {
            lines.append(([t] + row).map(Self.format).joined(separator: ","))
        }
        return lines.joined(separator: "\n") + "\n"
    }

    public enum ParseError: Error, Equatable {
        case empty
        case badRow(line: Int)
    }

    public init(csv: String) throws {
        let lines = csv.split(whereSeparator: \.isNewline).map(String.init)
        guard let header = lines.first else { throw ParseError.empty }
        let names = Self.splitFields(header)
        guard names.count >= 1 else { throw ParseError.empty }
        self.init(columns: Array(names.dropFirst()))
        for (i, line) in lines.dropFirst().enumerated() where !line.isEmpty {
            let fields = line.split(separator: ",").map { Double($0.trimmingCharacters(in: .whitespaces)) }
            guard fields.count == names.count, fields.allSatisfy({ $0 != nil }) else { throw ParseError.badRow(line: i + 2) }
            let values = fields.map { $0! }
            append(time: values[0], values: Array(values.dropFirst()))
        }
    }

    static func format(_ v: Double) -> String {
        guard v.isFinite else { return "" }
        if v == v.rounded(), abs(v) < 1e15 { return String(Int64(v)) }
        return String(v)
    }

    static func escape(_ field: String) -> String {
        guard field.contains(where: { $0 == "," || $0 == "\"" || $0.isNewline }) else { return field }
        return "\"" + field.replacingOccurrences(of: "\"", with: "\"\"") + "\""
    }

    static func splitFields(_ line: String) -> [String] {
        var fields: [String] = []
        var current = ""
        var quoted = false
        let chars = Array(line)
        var i = 0
        while i < chars.count {
            let c = chars[i]
            if quoted {
                if c == "\"" {
                    if i + 1 < chars.count, chars[i + 1] == "\"" {
                        current.append("\"")
                        i += 1
                    } else {
                        quoted = false
                    }
                } else {
                    current.append(c)
                }
            } else if c == "\"" {
                quoted = true
            } else if c == "," {
                fields.append(current)
                current = ""
            } else {
                current.append(c)
            }
            i += 1
        }
        fields.append(current)
        return fields
    }
}
