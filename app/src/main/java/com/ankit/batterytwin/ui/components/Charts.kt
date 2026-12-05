package com.ankit.batterytwin.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ankit.batterytwin.ui.theme.Tw

/** A series sampled every [xStep] minutes starting at [x0]. */
class Series(
    val values: FloatArray,
    val color: Color,
    val dashed: Boolean = false,
    val width: Dp = 2.5.dp,
    val xStep: Float = 1f,
    val x0: Float = 0f,
)

class Band(val lo: FloatArray, val hi: FloatArray, val color: Color, val xStep: Float = 1f)

class Marker(val x: Float, val label: String, val color: Color)

/** Battery-level-over-time chart (x in minutes from now, y in %). */
@Composable
fun TimeChart(
    series: List<Series>,
    xMax: Float,
    modifier: Modifier = Modifier,
    band: Band? = null,
    markers: List<Marker> = emptyList(),
    hLine: Float? = null,
    xLabel: (Float) -> String = { minutesShort(it) },
    height: Dp = 190.dp,
    yMax: Float = 100f,
    ySuffix: String = "%",
) {
    val tm = rememberTextMeasurer()
    val labelStyle = TextStyle(color = Tw.muted, fontSize = 10.sp)
    Canvas(modifier.fillMaxWidth().height(height)) {
        val left = 30.dp.toPx()
        val bottom = 18.dp.toPx()
        val top = 12.dp.toPx()
        val w = size.width - left - 6.dp.toPx()
        val h = size.height - bottom - top
        val xm = xMax.coerceAtLeast(1f)
        fun px(x: Float) = left + (x / xm).coerceIn(0f, 1f) * w
        fun py(y: Float) = top + h - (y / yMax).coerceIn(0f, 1f) * h

        // grid
        for (i in 0..4) {
            val v = yMax * i / 4
            val y = py(v)
            drawLine(Tw.stroke, Offset(left, y), Offset(left + w, y), 1f)
            drawText(tm, "${v.toInt()}$ySuffix", Offset(0f, y - 7.dp.toPx()), labelStyle)
        }
        val ticks = 4
        for (i in 0..ticks) {
            val x = xm * i / ticks
            val t = xLabel(x)
            val m = tm.measure(t, labelStyle)
            val tx = (px(x) - m.size.width / 2f).coerceIn(left - 4f, size.width - m.size.width.toFloat())
            drawText(m, topLeft = Offset(tx, top + h + 4.dp.toPx()))
        }
        hLine?.let {
            drawLine(Tw.red.copy(alpha = 0.6f), Offset(left, py(it)), Offset(left + w, py(it)), 1.5f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
        }
        band?.let { b ->
            if (b.lo.isNotEmpty()) {
                val p = Path()
                val stride = maxOf(1, b.lo.size / 300)
                p.moveTo(px(0f), py(b.hi[0]))
                var i = 0
                while (i < b.hi.size) { p.lineTo(px(i * b.xStep), py(b.hi[i])); i += stride }
                i = b.lo.size - 1
                while (i >= 0) { p.lineTo(px(i * b.xStep), py(b.lo[i])); i -= stride }
                p.close()
                drawPath(p, b.color)
            }
        }
        for (m in markers) {
            if (m.x < 0 || m.x > xm) continue
            val x = px(m.x)
            drawLine(m.color.copy(alpha = 0.7f), Offset(x, top), Offset(x, top + h), 1.5f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 6f)))
            val lm = tm.measure(m.label, TextStyle(color = m.color, fontSize = 10.sp))
            drawText(lm, topLeft = Offset((x + 3f).coerceAtMost(size.width - lm.size.width), top - 10.dp.toPx() + 8f))
        }
        for (s in series) {
            if (s.values.isEmpty()) continue
            val p = Path()
            val stride = maxOf(1, s.values.size / 400)
            p.moveTo(px(s.x0), py(s.values[0]))
            var i = stride
            while (i < s.values.size) { p.lineTo(px(s.x0 + i * s.xStep), py(s.values[i])); i += stride }
            p.lineTo(px(s.x0 + (s.values.size - 1) * s.xStep), py(s.values.last()))
            drawPath(
                p, s.color,
                style = Stroke(
                    width = s.width.toPx(), cap = StrokeCap.Round,
                    pathEffect = if (s.dashed) PathEffect.dashPathEffect(floatArrayOf(14f, 10f)) else null
                )
            )
        }
    }
}

/** Vertical bars, e.g. charge-start rate per hour of day. */
@Composable
fun HourBars(values: DoubleArray, color: Color, modifier: Modifier = Modifier, highlight: Int? = null) {
    val tm = rememberTextMeasurer()
    val style = TextStyle(color = Tw.muted, fontSize = 10.sp)
    Canvas(modifier.fillMaxWidth().height(110.dp)) {
        val bottom = 16.dp.toPx()
        val h = size.height - bottom
        val n = values.size
        val bw = size.width / n
        val max = (values.maxOrNull() ?: 0.0).coerceAtLeast(1e-6)
        for (i in 0 until n) {
            val bh = (values[i] / max * (h - 4)).toFloat()
            drawRoundRect(
                if (i == highlight) Tw.amber else color,
                topLeft = Offset(i * bw + bw * 0.15f, h - bh),
                size = androidx.compose.ui.geometry.Size(bw * 0.7f, bh.coerceAtLeast(2f)),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f)
            )
            if (i % 6 == 0) drawText(tm, "${i}h", Offset(i * bw, h + 2.dp.toPx()), style)
        }
    }
}

fun minutesShort(m: Float): String {
    val mm = m.toInt()
    return when {
        mm == 0 -> "now"
        mm < 60 -> "${mm}m"
        mm % 60 == 0 -> "${mm / 60}h"
        else -> "${mm / 60}h%02d".format(mm % 60)
    }
}
