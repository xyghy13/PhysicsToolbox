package dev.local.physicstoolbox.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

class ChartSeries(val name: String, val color: Color, val xs: DoubleArray, val ys: DoubleArray)

/** A time-series plot of one or more series. Points are thinned to keep drawing cheap. */
@Composable
fun LiveChart(
    series: List<ChartSeries>,
    xLabel: String = "s",
    yLabel: String = "",
    yDomain: ClosedFloatingPointRange<Double>? = null,
    xDomain: ClosedFloatingPointRange<Double>? = null,
    height: Dp = 180.dp,
    maxPoints: Int = 300,
    showLegend: Boolean = true,
    /** When set (and [yDomain] isn't), the y axis fits the data, spanning at least this much. */
    fitSpan: Double? = null,
    /** Bars from zero instead of lines (spectra). */
    bars: Boolean = false,
) {
    val measurer = rememberTextMeasurer()
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val labelStyle = TextStyle(fontSize = 10.sp, color = labelColor)
    Box(Modifier.fillMaxWidth().height(height)) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val xr = xDomain ?: xRange(series)
            val yr = yDomain ?: fitSpan?.let { fittedRange(series, it) } ?: autoRange(series)
            val yTicks = niceTicks(yr.start, yr.endInclusive, 4)
            val xTicks = niceTicks(xr.start, xr.endInclusive, 5)
            val yLabels = yTicks.map { measurer.measure(tickLabel(it, yTicks), labelStyle) }
            val left = 0f
            val right = size.width - (yLabels.maxOfOrNull { it.size.width } ?: 0) - 6f
            val top = 4f
            val bottom = size.height - 16f
            fun px(x: Double) = (left + (x - xr.start) / (xr.endInclusive - xr.start).let { if (it == 0.0) 1.0 else it } * (right - left)).toFloat()
            fun py(y: Double) = (bottom - (y - yr.start) / (yr.endInclusive - yr.start).let { if (it == 0.0) 1.0 else it } * (bottom - top)).toFloat()
            val dash = PathEffect.dashPathEffect(floatArrayOf(4f, 4f))
            yTicks.forEachIndexed { i, t ->
                val y = py(t)
                if (y < top - 1 || y > bottom + 1) return@forEachIndexed
                drawLine(gridColor, Offset(left, y), Offset(right, y), 1f, pathEffect = dash)
                drawText(yLabels[i], topLeft = Offset(right + 4f, y - yLabels[i].size.height / 2))
            }
            xTicks.forEach { t ->
                val x = px(t)
                if (x < left - 1 || x > right + 1) return@forEach
                drawLine(gridColor, Offset(x, top), Offset(x, bottom), 1f, pathEffect = dash)
                val l = measurer.measure(tickLabel(t, xTicks), labelStyle)
                drawText(l, topLeft = Offset((x - l.size.width / 2).coerceIn(0f, right - l.size.width), bottom + 2f))
            }
            if (xLabel.isNotEmpty()) {
                val l = measurer.measure(xLabel, labelStyle)
                drawText(l, topLeft = Offset(size.width - l.size.width.toFloat(), bottom + 2f))
            }
            clipRectSafe(left, top, right, bottom) {
                for (s in series) {
                    val n = s.xs.size
                    if (n == 0) continue
                    val step = if (n > maxPoints) (n - 1).toDouble() / (maxPoints - 1) else 1.0
                    val count = if (n > maxPoints) maxPoints else n
                    if (bars) {
                        val w = max(1f, (right - left) / count * 0.8f)
                        for (k in 0 until count) {
                            val i = (k * step).roundToInt()
                            val x = px(s.xs[i])
                            val y = py(s.ys[i])
                            drawLine(s.color, Offset(x, py(max(yr.start, 0.0).coerceAtMost(yr.endInclusive))), Offset(x, y), w)
                        }
                    } else {
                        val path = Path()
                        for (k in 0 until count) {
                            val i = (k * step).roundToInt()
                            val x = px(s.xs[i])
                            val y = py(s.ys[i])
                            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path, s.color, style = Stroke(width = 1.6.dp.toPx()))
                    }
                }
            }
        }
        if (yLabel.isNotEmpty()) {
            Text(yLabel, fontSize = 10.sp, color = labelColor, modifier = Modifier.align(Alignment.TopEnd))
        }
        if (showLegend && series.size > 1) {
            Row(
                Modifier.align(Alignment.TopStart).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f), RoundedCornerShape(6.dp)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                series.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).background(s.color, CircleShape))
                        Spacer(Modifier.width(4.dp))
                        Text(s.name, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

private inline fun androidx.compose.ui.graphics.drawscope.DrawScope.clipRectSafe(
    l: Float, t: Float, r: Float, b: Float, block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit,
) {
    if (r <= l || b <= t) return
    drawContext.canvas.save()
    drawContext.canvas.clipRect(l, t, r, b)
    block()
    drawContext.canvas.restore()
}

private fun tickLabel(v: Double, ticks: List<Double>): String {
    val step = if (ticks.size > 1) abs(ticks[1] - ticks[0]) else 1.0
    val digits = when {
        step >= 1 -> 0
        else -> ceil(-log10(step)).toInt().coerceIn(0, 4)
    }
    return v.fixed(digits)
}

fun niceTicks(lo: Double, hi: Double, count: Int): List<Double> {
    if (!lo.isFinite() || !hi.isFinite() || hi <= lo) return listOf(lo)
    val raw = (hi - lo) / count
    val mag = 10.0.pow(floor(log10(raw)))
    val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * mag }.first { it >= raw }
    val start = ceil(lo / step) * step
    val out = ArrayList<Double>()
    var v = start
    while (v <= hi + step * 1e-6 && out.size < 20) {
        out.add(if (abs(v) < step * 1e-9) 0.0 else v)
        v += step
    }
    return out
}

private fun xRange(series: List<ChartSeries>): ClosedFloatingPointRange<Double> {
    val xs = series.flatMap { listOfNotNull(it.xs.firstOrNull(), it.xs.lastOrNull()) }
    val lo = xs.minOrNull() ?: return 0.0..1.0
    val hi = xs.max()
    return if (hi > lo) lo..hi else 0.0..1.0
}

/** The data's y range with 10% padding, widened around its centre to [minimumSpan]. */
fun fittedRange(series: List<ChartSeries>, minimumSpan: Double): ClosedFloatingPointRange<Double>? {
    var lo = Double.POSITIVE_INFINITY
    var hi = Double.NEGATIVE_INFINITY
    series.forEach { s -> s.ys.forEach { if (it.isFinite()) { lo = minOf(lo, it); hi = maxOf(hi, it) } } }
    if (lo > hi) return null
    val span = max((hi - lo) * 1.2, minimumSpan)
    val mid = (lo + hi) / 2
    return (mid - span / 2)..(mid + span / 2)
}

/** Like Swift Charts' default: include zero, round outwards to nice values. */
private fun autoRange(series: List<ChartSeries>): ClosedFloatingPointRange<Double> {
    var lo = 0.0
    var hi = 0.0
    series.forEach { s -> s.ys.forEach { if (it.isFinite()) { lo = minOf(lo, it); hi = maxOf(hi, it) } } }
    if (hi - lo < 1e-9) return lo - 1..hi + 1
    val ticks = niceTicks(lo, hi, 4)
    val step = if (ticks.size > 1) ticks[1] - ticks[0] else (hi - lo)
    return (floor(lo / step) * step)..(ceil(hi / step) * step)
}

/** Rolling history of one or more values against time, for live charts. */
class History(
    private val names: List<String>,
    private val colors: List<Color>,
    capacity: Int = 1500,
    val window: Double = 10.0,
) {
    private val xs = names.map { RingDoubles(capacity) }
    private val ys = names.map { RingDoubles(capacity) }

    fun append(time: Double, vararg values: Double) {
        values.forEachIndexed { i, v ->
            if (i < xs.size && v.isFinite()) {
                xs[i].add(time)
                ys[i].add(v)
            }
        }
    }

    fun clear() {
        xs.forEach { it.clear() }
        ys.forEach { it.clear() }
    }

    val latestTime: Double get() = xs.firstOrNull()?.last() ?: 0.0

    /** Series trimmed to the last [window] seconds. */
    fun series(): List<ChartSeries> {
        val cutoff = latestTime - window
        return names.indices.map { i ->
            val x = xs[i].toArray()
            val y = ys[i].toArray()
            val from = x.indexOfFirst { it >= cutoff }.let { if (it < 0) x.size else it }
            ChartSeries(names[i], colors[i], x.copyOfRange(from, x.size), y.copyOfRange(from, y.size))
        }
    }

    val xDomain: ClosedFloatingPointRange<Double>
        get() {
            val end = max(latestTime, window)
            return (end - window)..end
        }
}

/** Fixed-capacity ring of doubles. */
class RingDoubles(private val capacity: Int) {
    private val data = DoubleArray(capacity)
    private var start = 0
    var size = 0
        private set

    fun add(v: Double) {
        if (size < capacity) {
            data[(start + size) % capacity] = v
            size++
        } else {
            data[start] = v
            start = (start + 1) % capacity
        }
    }

    fun last(): Double? = if (size == 0) null else data[(start + size - 1) % capacity]
    fun clear() { start = 0; size = 0 }
    fun toArray() = DoubleArray(size) { data[(start + it) % capacity] }
}
