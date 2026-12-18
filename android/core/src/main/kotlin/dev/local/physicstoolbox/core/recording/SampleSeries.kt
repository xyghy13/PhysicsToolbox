package dev.local.physicstoolbox.core.recording

/** A recording: a time column plus one or more value columns, exported as CSV. */
class SampleSeries(
    /** Column headers after the time column, with units, e.g. "x (g)". */
    val columns: List<String>,
) {
    private val _times = ArrayList<Double>()
    private val _rows = ArrayList<DoubleArray>()
    val times: List<Double> get() = _times
    val rows: List<DoubleArray> get() = _rows

    val count: Int get() = _times.size
    val isEmpty: Boolean get() = _times.isEmpty()
    val duration: Double get() = (_times.lastOrNull() ?: 0.0) - (_times.firstOrNull() ?: 0.0)

    fun append(time: Double, values: DoubleArray) {
        require(values.size == columns.size) { "expected ${columns.size} values" }
        _times.add(time)
        _rows.add(values)
    }

    fun clear() {
        _times.clear()
        _rows.clear()
    }

    fun column(index: Int): List<Double> = _rows.map { it[index] }

    fun csv(): String {
        val sb = StringBuilder()
        sb.append((listOf(TIME_HEADER) + columns).joinToString(",") { escape(it) }).append('\n')
        for (i in _times.indices) {
            sb.append(format(_times[i]))
            for (v in _rows[i]) sb.append(',').append(format(v))
            sb.append('\n')
        }
        return sb.toString()
    }

    override fun equals(other: Any?): Boolean =
        other is SampleSeries && columns == other.columns && _times == other._times &&
            _rows.size == other._rows.size && _rows.indices.all { _rows[it].contentEquals(other._rows[it]) }

    override fun hashCode(): Int = columns.hashCode() * 31 + _times.hashCode()

    class ParseException(val line: Int) : Exception(if (line == 0) "empty CSV" else "bad row on line $line")

    companion object {
        const val TIME_HEADER = "time (s)"

        fun parse(csv: String): SampleSeries {
            val lines = csv.split('\n', '\r').filter { it.isNotEmpty() }
            val header = lines.firstOrNull() ?: throw ParseException(0)
            val names = splitFields(header)
            val series = SampleSeries(names.drop(1))
            for ((i, line) in lines.drop(1).withIndex()) {
                val fields = line.split(',').map { it.trim().toDoubleOrNull() }
                if (fields.size != names.size || fields.any { it == null }) throw ParseException(i + 2)
                val values = fields.map { it!! }
                series.append(values[0], values.drop(1).toDoubleArray())
            }
            return series
        }

        fun format(v: Double): String {
            if (!v.isFinite()) return ""
            if (v == Math.rint(v) && kotlin.math.abs(v) < 1e15) return v.toLong().toString()
            return v.toString()
        }

        fun escape(field: String): String {
            if (field.none { it == ',' || it == '"' || it == '\n' || it == '\r' }) return field
            return "\"" + field.replace("\"", "\"\"") + "\""
        }

        fun splitFields(line: String): List<String> {
            val fields = mutableListOf<String>()
            val current = StringBuilder()
            var quoted = false
            var i = 0
            while (i < line.length) {
                val c = line[i]
                if (quoted) {
                    if (c == '"') {
                        if (i + 1 < line.length && line[i + 1] == '"') {
                            current.append('"')
                            i++
                        } else {
                            quoted = false
                        }
                    } else {
                        current.append(c)
                    }
                } else if (c == '"') {
                    quoted = true
                } else if (c == ',') {
                    fields.add(current.toString())
                    current.clear()
                } else {
                    current.append(c)
                }
                i++
            }
            fields.add(current.toString())
            return fields
        }
    }
}
