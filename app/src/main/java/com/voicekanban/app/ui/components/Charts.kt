package com.voicekanban.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voicekanban.app.ui.theme.VK
import kotlin.math.roundToInt

/** Grows from 0 to 1 when first shown, for chart entrance animations. */
@Composable
private fun appear(key: Any?): Float {
    val a = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { a.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
    return a.value
}

/** Donut of [values] with matching [colors]; [center] is drawn in the hole. */
@Composable
fun DonutChart(values: List<Double>, colors: List<Color>, size: Dp, thickness: Dp = 14.dp, center: @Composable () -> Unit = {}) {
    val c = VK.colors
    val t = appear(values)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val stroke = thickness.toPx()
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(c.surfaceWell, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            val total = values.sum()
            if (total <= 0) return@Canvas
            var start = -90f
            values.forEachIndexed { i, v ->
                val sweep = (v / total * 360f * t).toFloat()
                if (sweep > 0.5f) drawArc(colors[i % colors.size], start, (sweep - 1.5f).coerceAtLeast(0.5f), false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
                start += sweep
            }
        }
        center()
    }
}

/** Progress ring from 0..1. */
@Composable
fun ProgressRing(progress: Float, size: Dp, color: Color, thickness: Dp = 10.dp, track: Color = VK.colors.surfaceWell, center: @Composable () -> Unit = {}) {
    // Glide from the current value to the new one (starting from empty the first time).
    // Live timers update this several times a second, so it must never restart from zero.
    val target = progress.coerceIn(0f, 1f)
    val anim = remember { Animatable(0f) }
    LaunchedEffect(target) { anim.animateTo(target, tween(if (anim.value == 0f) 800 else 400, easing = FastOutSlowInEasing)) }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val stroke = thickness.toPx()
            val inset = stroke / 2
            val s = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), s, style = Stroke(stroke))
            val sweep = 360f * anim.value
            if (sweep > 0.2f) drawArc(color, -90f, sweep, false, Offset(inset, inset), s, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        center()
    }
}

/** Vertical bars with labels underneath; the last bar (today) is highlighted. */
@Composable
fun BarChart(values: List<Double>, labels: List<String>, color: Color, highlight: Color, modifier: Modifier = Modifier, height: Dp = 110.dp, valueLabel: ((Double) -> String)? = null) {
    val c = VK.colors
    val t = appear(values)
    val max = (values.maxOrNull() ?: 0.0).coerceAtLeast(1e-9)
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val n = values.size.coerceAtLeast(1)
            val slot = size.width / n
            val bw = slot * 0.56f
            values.forEachIndexed { i, v ->
                val h = (v / max * (size.height - 4f) * t).toFloat()
                val x = i * slot + (slot - bw) / 2
                drawRoundRect(c.surfaceWell, Offset(x, 0f), Size(bw, size.height), CornerRadius(bw / 2))
                if (h > 0) drawRoundRect(if (i == values.lastIndex) highlight else color, Offset(x, size.height - h), Size(bw, h), CornerRadius(bw / 2))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            labels.forEachIndexed { i, l ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(l, fontSize = 10.sp, color = if (i == labels.lastIndex) c.ink else c.inkTertiary, fontWeight = if (i == labels.lastIndex) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.Center)
                    valueLabel?.let { Text(it(values.getOrElse(i) { 0.0 }), fontSize = 9.sp, color = c.inkTertiary) }
                }
            }
        }
    }
}

/** Builds a smooth cubic Bezier curve through [points] clamped vertically within [minY]..[maxY] so curves never overshoot below zero. */
private fun buildSmoothCurvePath(points: List<Offset>, minY: Float, maxY: Float): Path {
    val path = Path()
    if (points.isEmpty()) return path
    path.moveTo(points.first().x, points.first().y)
    if (points.size == 1) return path
    for (i in 0 until points.lastIndex) {
        val p0 = points[i]
        val p1 = points[i + 1]
        val midX = (p0.x + p1.x) / 2f
        val c1y = p0.y.coerceIn(minY, maxY)
        val c2y = p1.y.coerceIn(minY, maxY)
        path.cubicTo(midX, c1y, midX, c2y, p1.x, p1.y)
    }
    return path
}

/** Single-series smooth line + area graph with optional goal reference line and tap-to-inspect readout. */
@Composable
fun LineAreaChart(
    values: List<Double>,
    labels: List<String>,
    lineColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 124.dp,
    goalLine: Double? = null,
    goalLabel: String? = null,
    highlightIndex: Int = values.lastIndex,
    interactive: Boolean = true,
    compact: Boolean = false,
    valueFormatter: ((Double) -> String)? = null,
    valueLabel: ((Double) -> String)? = null,
) {
    val c = VK.colors
    val t = appear(values)
    val n = values.size
    var selectedIdx by remember(values) {
        val defaultIdx = when {
            n == 0 -> -1
            highlightIndex in 0 until n -> highlightIndex
            else -> n - 1
        }
        mutableIntStateOf(defaultIdx)
    }

    val rawMax = maxOf(
        values.maxOrNull() ?: 0.0,
        goalLine ?: 0.0,
    )
    val yMax = if (rawMax <= 0.0) 1.0 else rawMax * 1.15

    Column(modifier) {
        if (interactive && !compact && selectedIdx in 0 until n) {
            val selVal = values[selectedIdx]
            val selLabel = labels.getOrElse(selectedIdx) { "" }
            val formatted = valueFormatter?.invoke(selVal) ?: "${selVal.roundToInt()}"
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    Modifier.clip(CircleShape).background(c.surface).border(1.dp, c.border, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Dot(lineColor, 7.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "$selLabel: $formatted",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (goalLine != null && goalLine > 0.0) {
                    Text(
                        goalLabel ?: "Goal ${goalLine.roundToInt()}",
                        fontSize = 10.sp,
                        color = c.inkTertiary,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        val tapModifier = if (interactive && n > 0) {
            Modifier.pointerInput(values) {
                detectTapGestures { offset ->
                    val padX = 10.dp.toPx()
                    val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
                    val idx = if (n == 1) 0 else (((offset.x - padX) / usableW) * (n - 1)).roundToInt().coerceIn(0, n - 1)
                    selectedIdx = idx
                }
            }
        } else Modifier

        Canvas(Modifier.fillMaxWidth().height(height).then(tapModifier)) {
            if (n == 0) return@Canvas
            val padX = (if (compact) 6.dp else 10.dp).toPx()
            val padTop = (if (compact) 8.dp else 10.dp).toPx()
            val padBottom = (if (compact) 6.dp else 8.dp).toPx()
            val chartW = (size.width - padX * 2f).coerceAtLeast(1f)
            val chartH = (size.height - padTop - padBottom).coerceAtLeast(1f)
            val baselineY = padTop + chartH

            // Subtle horizontal grid lines
            val gridSteps = if (compact) 2 else 3
            for (g in 0..gridSteps) {
                val y = padTop + chartH * (g.toFloat() / gridSteps)
                drawLine(
                    color = c.border.copy(alpha = if (g == gridSteps) 0.9f else 0.55f),
                    start = Offset(padX, y),
                    end = Offset(size.width - padX, y),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            // Optional dashed goal reference line
            if (goalLine != null && goalLine > 0.0) {
                val gy = baselineY - (goalLine / yMax * chartH).toFloat().coerceIn(0f, chartH)
                drawLine(
                    color = c.accentText.copy(alpha = 0.45f),
                    start = Offset(padX, gy),
                    end = Offset(size.width - padX, gy),
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                )
            }

            val stepX = if (n > 1) chartW / (n - 1) else 0f
            val points = values.mapIndexed { i, v ->
                val x = if (n == 1) size.width / 2f else padX + i * stepX
                val clamped = v.coerceAtLeast(0.0)
                val y = baselineY - (clamped / yMax * chartH * t).toFloat()
                Offset(x, y)
            }

            // Vertical guide on selected point
            if (!compact && selectedIdx in points.indices) {
                val sel = points[selectedIdx]
                drawLine(
                    color = lineColor.copy(alpha = 0.28f),
                    start = Offset(sel.x, padTop),
                    end = Offset(sel.x, baselineY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f),
                )
            }

            if (points.size >= 2) {
                val curve = buildSmoothCurvePath(points, padTop, baselineY)
                val fillPath = Path().apply {
                    addPath(curve)
                    lineTo(points.last().x, baselineY)
                    lineTo(points.first().x, baselineY)
                    close()
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(lineColor.copy(alpha = 0.30f), lineColor.copy(alpha = 0.02f)),
                        startY = padTop,
                        endY = baselineY,
                    ),
                )
                drawPath(
                    path = curve,
                    color = lineColor,
                    style = Stroke(
                        width = (if (compact) 2.4.dp else 2.8.dp).toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }

            // Draw data dots (skip dense dots when many points unless selected/non-zero peak)
            val dense = n > 14
            points.forEachIndexed { i, pt ->
                val isSelected = i == selectedIdx
                val showDot = !dense || isSelected || (values[i] > 0.0 && i == values.lastIndex)
                if (showDot) {
                    val outerR = (if (isSelected) (if (compact) 4.5.dp else 5.5.dp) else (if (compact) 2.8.dp else 3.4.dp)).toPx()
                    if (isSelected) {
                        drawCircle(lineColor.copy(alpha = 0.22f), radius = outerR * 1.8f, center = pt)
                    }
                    drawCircle(c.raised, radius = outerR, center = pt)
                    drawCircle(lineColor, radius = outerR, center = pt, style = Stroke(width = (if (isSelected) 2.5.dp else 2.dp).toPx()))
                    if (isSelected) {
                        drawCircle(lineColor, radius = outerR * 0.45f, center = pt)
                    }
                }
            }
        }

        // X-axis labels (intelligently thinned when > 10 points so labels never collide)
        if (labels.isNotEmpty()) {
            if (labels.size <= 10) {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    labels.forEachIndexed { i, l ->
                        val isHi = i == selectedIdx || (!interactive && i == labels.lastIndex)
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                l,
                                fontSize = if (compact) 9.sp else 10.sp,
                                color = if (isHi) c.ink else c.inkTertiary,
                                fontWeight = if (isHi) FontWeight.Bold else FontWeight.Normal,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                            )
                            valueLabel?.let {
                                val txt = it(values.getOrElse(i) { 0.0 })
                                if (txt.isNotEmpty()) {
                                    Text(txt, fontSize = 9.sp, color = if (isHi) c.inkSecondary else c.inkTertiary, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            } else {
                val ticks = listOf(0, labels.size / 4, labels.size / 2, (labels.size * 3) / 4, labels.lastIndex).distinct()
                Row(Modifier.fillMaxWidth().padding(top = 6.dp, start = 4.dp, end = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    ticks.forEach { idx ->
                        Text(
                            labels[idx],
                            fontSize = 10.sp,
                            color = if (idx == selectedIdx) c.ink else c.inkTertiary,
                            fontWeight = if (idx == selectedIdx) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
    }
}

/** One line series for [MultiLineAreaChart]. */
data class ChartSeries(
    val label: String,
    val values: List<Double>,
    val color: Color,
)

/** Multi-series smooth line + area graph (e.g. Income vs Expense) with tap-to-inspect readout. */
@Composable
fun MultiLineAreaChart(
    series: List<ChartSeries>,
    labels: List<String>,
    modifier: Modifier = Modifier,
    height: Dp = 156.dp,
    valueFormatter: (Double) -> String = { "${it.roundToInt()}" },
) {
    val c = VK.colors
    val n = labels.size
    val animKey = remember(series) { series.map { it.values } }
    val t = appear(animKey)

    var selectedIdx by remember(series, labels) {
        val lastActive = (n - 1 downTo 0).firstOrNull { idx ->
            series.any { s -> (s.values.getOrElse(idx) { 0.0 }) > 0.0 }
        } ?: (n - 1)
        mutableIntStateOf(lastActive.coerceAtLeast(0))
    }

    val rawMax = series.maxOfOrNull { s -> s.values.maxOrNull() ?: 0.0 } ?: 0.0
    val yMax = if (rawMax <= 0.0) 1.0 else rawMax * 1.15

    Column(modifier) {
        // Legend & selected point inspection header
        Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                series.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Dot(s.color, 8.dp)
                        Text(s.label, fontSize = 11.sp, color = c.inkSecondary, fontWeight = FontWeight.Medium)
                    }
                }
            }
            if (n > 0 && selectedIdx in 0 until n) {
                Text(
                    labels[selectedIdx],
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.ink,
                )
            }
        }

        // Selected point exact values pill
        if (n > 0 && selectedIdx in 0 until n) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(14.dp)).background(c.surface).border(1.dp, c.border, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                series.forEach { s ->
                    val v = s.values.getOrElse(selectedIdx) { 0.0 }
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Dot(s.color, 7.dp)
                        Text(
                            "${s.label}: ${valueFormatter(v)}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        val tapModifier = if (n > 0) {
            Modifier.pointerInput(labels, series) {
                detectTapGestures { offset ->
                    val padX = 10.dp.toPx()
                    val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
                    val idx = if (n == 1) 0 else (((offset.x - padX) / usableW) * (n - 1)).roundToInt().coerceIn(0, n - 1)
                    selectedIdx = idx
                }
            }
        } else Modifier

        Box(Modifier.fillMaxWidth()) {
            Canvas(Modifier.fillMaxWidth().height(height).then(tapModifier)) {
                if (n == 0) return@Canvas
                val padX = 10.dp.toPx()
                val padTop = 10.dp.toPx()
                val padBottom = 8.dp.toPx()
                val chartW = (size.width - padX * 2f).coerceAtLeast(1f)
                val chartH = (size.height - padTop - padBottom).coerceAtLeast(1f)
                val baselineY = padTop + chartH

                for (g in 0..3) {
                    val y = padTop + chartH * (g / 3f)
                    drawLine(
                        color = c.border.copy(alpha = if (g == 3) 0.9f else 0.55f),
                        start = Offset(padX, y),
                        end = Offset(size.width - padX, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                val stepX = if (n > 1) chartW / (n - 1) else 0f

                if (selectedIdx in 0 until n) {
                    val selX = if (n == 1) size.width / 2f else padX + selectedIdx * stepX
                    drawLine(
                        color = c.inkTertiary.copy(alpha = 0.35f),
                        start = Offset(selX, padTop),
                        end = Offset(selX, baselineY),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f),
                    )
                }

                val dense = n > 10
                series.forEach { s ->
                    val pts = (0 until n).map { i ->
                        val x = if (n == 1) size.width / 2f else padX + i * stepX
                        val v = s.values.getOrElse(i) { 0.0 }.coerceAtLeast(0.0)
                        val y = baselineY - (v / yMax * chartH * t).toFloat()
                        Offset(x, y)
                    }
                    if (pts.size >= 2) {
                        val curve = buildSmoothCurvePath(pts, padTop, baselineY)
                        val fill = Path().apply {
                            addPath(curve)
                            lineTo(pts.last().x, baselineY)
                            lineTo(pts.first().x, baselineY)
                            close()
                        }
                        drawPath(
                            path = fill,
                            brush = Brush.verticalGradient(
                                colors = listOf(s.color.copy(alpha = 0.20f), s.color.copy(alpha = 0.01f)),
                                startY = padTop,
                                endY = baselineY,
                            ),
                        )
                        drawPath(
                            path = curve,
                            color = s.color,
                            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                    }
                    pts.forEachIndexed { i, pt ->
                        val isSel = i == selectedIdx
                        if (!dense || isSel) {
                            val r = (if (isSel) 5.dp else 3.2.dp).toPx()
                            if (isSel) drawCircle(s.color.copy(alpha = 0.22f), radius = r * 1.8f, center = pt)
                            drawCircle(c.raised, radius = r, center = pt)
                            drawCircle(s.color, radius = r, center = pt, style = Stroke(width = (if (isSel) 2.4.dp else 1.8.dp).toPx()))
                            if (isSel) drawCircle(s.color, radius = r * 0.45f, center = pt)
                        }
                    }
                }
            }
            if (rawMax > 0.0) {
                Text(
                    valueFormatter(rawMax),
                    fontSize = 9.sp,
                    color = c.inkTertiary,
                    modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 2.dp),
                )
            }
        }

        // X-axis ticks
        if (n > 0) {
            if (n <= 8) {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    labels.forEachIndexed { i, l ->
                        Text(
                            l,
                            Modifier.weight(1f),
                            fontSize = 10.sp,
                            color = if (i == selectedIdx) c.ink else c.inkTertiary,
                            fontWeight = if (i == selectedIdx) FontWeight.Bold else FontWeight.Normal,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                        )
                    }
                }
            } else {
                val ticks = listOf(0, n / 4, n / 2, (n * 3) / 4, n - 1).distinct()
                Row(Modifier.fillMaxWidth().padding(top = 6.dp, start = 4.dp, end = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    ticks.forEach { idx ->
                        Text(
                            labels[idx],
                            fontSize = 10.sp,
                            color = if (idx == selectedIdx) c.ink else c.inkTertiary,
                            fontWeight = if (idx == selectedIdx) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
    }
}

/** Small line chart for live values (e.g. speed). */
@Composable
fun Sparkline(values: List<Float>, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val max = (values.maxOrNull() ?: 1f).coerceAtLeast(1f)
        val step = size.width / (values.size - 1)
        val p = Path()
        values.forEachIndexed { i, v ->
            val pt = Offset(i * step, size.height - v / max * size.height)
            if (i == 0) p.moveTo(pt.x, pt.y) else p.lineTo(pt.x, pt.y)
        }
        drawPath(p, color, style = Stroke(2.5f * density, cap = StrokeCap.Round))
    }
}

/** Legend row: colour dot + label + value. */
@Composable
fun LegendRow(color: Color, label: String, value: String) {
    val c = VK.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Dot(color, 9.dp)
        Text(label, fontSize = 12.sp, color = c.inkSecondary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, fontSize = 12.sp, color = c.ink, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}
