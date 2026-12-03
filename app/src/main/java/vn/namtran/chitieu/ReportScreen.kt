package vn.namtran.chitieu

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import java.time.LocalDate
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

internal fun periodLabel(period: Period): String {
    val first = period.from.atZone(VIETNAM).toLocalDate()
    val last = period.until.atZone(VIETNAM).toLocalDate().minusDays(1)
    return if (first == last) first.format(displayDate) else "${first.format(displayDate)} – ${last.format(displayDate)}"
}

private data class Segment(val label: String, val amount: Long, val category: String?)
private val ringColors = listOf(
    Color(0xFFFFAE36), Color(0xFFB45320), Color(0xFFF26A3D),
    Color(0xFF547D66), Color(0xFFA47548), Color(0xFFD6A6A4)
)

@Composable
internal fun Reports(entries: List<Entry>, padding: PaddingValues, showCategory: (Period, String?) -> Unit) {
    var interval by rememberSaveable { mutableStateOf(Interval.MONTH) }
    var anchorInput by rememberSaveable { mutableStateOf(today().toString()) }
    val anchor = LocalDate.parse(anchorInput)
    var customFrom by rememberSaveable { mutableStateOf<Long?>(null) }
    var customUntil by rememberSaveable { mutableStateOf<Long?>(null) }
    val custom = customFrom?.let { from -> customUntil?.let { Period(java.time.Instant.ofEpochMilli(from), java.time.Instant.ofEpochMilli(it)) } }
    fun setCustom(period: Period?) {
        customFrom = period?.from?.toEpochMilli()
        customUntil = period?.until?.toEpochMilli()
    }
    var choose by remember { mutableStateOf(false) }
    val period = custom ?: interval.period(anchor)
    val report = summarize(entries, period)
    val categories = report.expensesByCategory
    val segments = if (categories.size <= 6) categories.map { Segment(it.first, it.second, it.first) } else
        categories.take(5).map { Segment(it.first, it.second, it.first) } +
            Segment("Nhóm còn lại", categories.drop(5).sumOf { it.second }, null)
    var active by remember(period) { mutableStateOf<Int?>(null) }
    val selected = active?.let(segments::getOrNull)
    LazyColumn(contentPadding = screenPadding(padding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenTitle("Thống kê") }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                items(Interval.entries) { bucket ->
                    FilterChip(custom == null && interval == bucket, { setCustom(null); interval = bucket }, { Text(bucket.label) })
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(enabled = custom == null, onClick = { anchorInput = interval.shift(anchor, -1).toString() }) {
                    Icon(Icons.Outlined.ChevronLeft, "Kỳ trước")
                }
                TextButton(onClick = { choose = true }, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp)) {
                    Icon(Icons.Outlined.CalendarToday, "Chọn khoảng ngày", Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(periodLabel(period), style = MaterialTheme.typography.labelLarge)
                }
                IconButton(enabled = custom == null, onClick = { anchorInput = interval.shift(anchor, 1).toString() }) {
                    Icon(Icons.Outlined.ChevronRight, "Kỳ sau")
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                AmountCell("Thu", report.income, Modifier.weight(1f))
                AmountCell("Chi", report.expense, Modifier.weight(1f))
            }
            Spacer(Modifier.height(7.dp))
            AmountCell("Chênh lệch", report.net, Modifier.fillMaxWidth())
        }
        if (segments.isEmpty()) item {
            EmptyCard("Chưa có khoản chi trong kỳ", "Khoản chi đã xác nhận sẽ xuất hiện ở đây.")
        } else item {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Chi theo danh mục", style = MaterialTheme.typography.titleLarge)
                    Ring(segments, report.expense, active) { index ->
                        active = index
                        segments.getOrNull(index)?.category?.let { showCategory(period, it) }
                    }
                    segments.forEachIndexed { index, segment ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                            active = index
                            segment.category?.let { showCategory(period, it) }
                        }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(Modifier.size(12.dp), shape = CircleShape, color = ringColors[index]) {}
                            Text(segment.label, Modifier.weight(1f))
                            Text("${vnd(segment.amount)} · ${(100.0 * segment.amount / report.expense).roundToInt()}%")
                        }
                    }
                    if (categories.size > 6) TextButton(onClick = { showCategory(period, null) }) { Text("Xem tất cả khoản chi") }
                    selected?.let { Text(it.label + " · " + vnd(it.amount), style = MaterialTheme.typography.labelLarge) }
                }
            }
        }
    }
    if (choose) DatesDialog(custom, { choose = false }) { setCustom(it); choose = false }
}

@Composable
private fun Ring(segments: List<Segment>, total: Long, selected: Int?, onTap: (Int) -> Unit) {
    val strokeWidth = 24.dp
    val targetSweeps = remember(segments, total) {
        List(ringColors.size) { index -> segments.getOrNull(index)?.let { 360f * it.amount / total } ?: 0f }
    }
    val chartState = remember { MutableTransitionState(List(ringColors.size) { 0f }) }
    chartState.targetState = targetSweeps
    val transition = rememberTransition(chartState, label = "expense proportions")
    val sweeps = List(ringColors.size) { index ->
        transition.animateFloat(
            transitionSpec = { tween(CHART_MS, easing = SettleEasing) }, label = "slice $index"
        ) { angles -> angles[index] }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val diameter = min(maxWidth, 210.dp)
        Box(Modifier.size(diameter).align(Alignment.Center).semantics {
            contentDescription = "Biểu đồ chi theo danh mục, tổng ${vnd(total)}. Có chú giải bên dưới."
        }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().pointerInput(segments, total) {
                detectTapGestures { point ->
                    val radius = size.width / 2f
                    val dx = point.x - radius
                    val dy = point.y - radius
                    if (hypot(dx, dy) < radius - strokeWidth.toPx() - 6.dp.toPx()) return@detectTapGestures
                    val degrees = (Math.toDegrees(atan2(dy, dx).toDouble()) + 450) % 360
                    var end = 0.0
                    val index = sweeps.indexOfFirst { angle ->
                        end += angle.value
                        degrees < end
                    }
                    if (index in segments.indices) onTap(index)
                }
            }) {
                val width = strokeWidth.toPx()
                var start = -90f
                sweeps.forEachIndexed { index, angle ->
                    val sweep = angle.value
                    if (sweep <= 0f) return@forEachIndexed
                    val gap = if (segments.size == 1) 0f else (sweep / 4).coerceAtMost(2.4f)
                    drawArc(ringColors[index], start + gap / 2, sweep - gap, false,
                        topLeft = Offset(width / 2, width / 2),
                        size = Size(size.width - width, size.height - width), style = Stroke(width))
                    start += sweep
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(selected?.let(segments::getOrNull)?.label ?: "Tổng chi", style = MaterialTheme.typography.labelMedium)
                Text(vnd(selected?.let(segments::getOrNull)?.amount ?: total), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
internal fun DatesDialog(initial: Period?, close: () -> Unit, confirm: (Period) -> Unit) {
    var start by remember { mutableStateOf((initial?.from?.atZone(VIETNAM)?.toLocalDate() ?: today()).toString()) }
    var end by remember { mutableStateOf((initial?.until?.atZone(VIETNAM)?.toLocalDate()?.minusDays(1) ?: today()).toString()) }
    val first = parseDate(start)
    val last = parseDate(end)
    val valid = first != null && last != null && first <= last
    AlertDialog(onDismissRequest = close, title = { Text("Khoảng ngày") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(start, { start = it.take(10) }, label = { Text("Từ ngày (YYYY-MM-DD)") }, isError = first == null)
            OutlinedTextField(end, { end = it.take(10) }, label = { Text("Đến ngày (YYYY-MM-DD)") }, isError = last == null || first != null && last < first)
        }
    }, confirmButton = { Button(enabled = valid, onClick = { confirm(datePeriod(first!!, last!!)) }) { Text("Áp dụng") } },
        dismissButton = { TextButton(onClick = close) { Text("Hủy") } })
}
