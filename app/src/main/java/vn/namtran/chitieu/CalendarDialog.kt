package vn.namtran.chitieu

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate
import java.time.YearMonth

@Composable
internal fun DatesDialog(initial: Period?, close: () -> Unit, confirm: (Period) -> Unit) {
    val first = initial?.from?.atZone(VIETNAM)?.toLocalDate()
    val last = initial?.until?.atZone(VIETNAM)?.toLocalDate()?.minusDays(1)
    CalendarDialog(first, last, range = true, close = close) { start, end ->
        confirm(datePeriod(start, end))
    }
}

@Composable
internal fun CalendarDialog(
    first: LocalDate?, last: LocalDate? = first, range: Boolean = false,
    close: () -> Unit, confirm: (LocalDate, LocalDate) -> Unit
) {
    var fromDay by rememberSaveable { mutableStateOf(first?.toEpochDay()) }
    var toDay by rememberSaveable { mutableStateOf(last?.toEpochDay()) }
    var shownMonth by rememberSaveable {
        mutableStateOf(YearMonth.from(first ?: today()).toString())
    }
    val month = YearMonth.parse(shownMonth)
    val currentDay = today()
    val start = fromDay?.let(LocalDate::ofEpochDay)
    val end = toDay?.let(LocalDate::ofEpochDay)
    var textMode by rememberSaveable { mutableStateOf(false) }
    var typedStart by rememberSaveable { mutableStateOf("") }
    var typedEnd by rememberSaveable { mutableStateOf("") }
    val inputStart = if (textMode) civilDate(typedStart) else start
    val inputEnd = if (!range) inputStart else if (textMode) civilDate(typedEnd) else end
    val valid = inputStart != null && inputEnd != null && inputStart <= inputEnd
    val rangeActive = range && start != null && end != null && start < end
    val monthTitle = "Tháng ${month.monthValue}, ${month.year}"

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.padding(horizontal = 12.dp, vertical = 12.dp).widthIn(max = 408.dp).fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp, horizontal = 8.dp)) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (range) "Chọn khoảng ngày" else "Chọn ngày", Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge)
                        IconButton(onClick = {
                            if (textMode) {
                                if (inputStart != null) {
                                    fromDay = inputStart.toEpochDay()
                                    toDay = inputEnd?.takeIf { it >= inputStart }?.toEpochDay()
                                    shownMonth = YearMonth.from(inputStart).toString()
                                }
                            } else {
                                typedStart = start?.toString().orEmpty()
                                typedEnd = end?.toString().orEmpty()
                            }
                            textMode = !textMode
                        }) {
                            Icon(
                                if (textMode) Icons.Outlined.CalendarToday else Icons.Outlined.Edit,
                                if (textMode) "Mở lịch" else "Nhập ngày trực tiếp"
                            )
                        }
                    }
                    if (!textMode) MotionText(
                        when {
                            start == null -> "Chọn ngày bắt đầu"
                            range && end == null -> "${start.format(displayDate)} · Chọn ngày kết thúc"
                            range && end != start -> "${start.format(displayDate)} – ${end?.format(displayDate)}"
                            else -> start.format(displayDate)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (textMode) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CalendarInput(typedStart, { typedStart = it }, if (range) "Từ ngày" else "Ngày", typedStart.isNotEmpty() && inputStart == null)
                        if (range) CalendarInput(typedEnd, { typedEnd = it }, "Đến ngày", typedEnd.isNotEmpty() && !valid)
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(enabled = month.year > 1 || month.monthValue > 1, onClick = {
                            shownMonth = month.minusMonths(1).toString()
                        }) { Icon(Icons.Outlined.ChevronLeft, "Tháng trước") }
                        Text(monthTitle, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center)
                        IconButton(enabled = month.year < 9999 || month.monthValue < 12, onClick = {
                            shownMonth = month.plusMonths(1).toString()
                        }) { Icon(Icons.Outlined.ChevronRight, "Tháng sau") }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN").forEach { label ->
                            Box(Modifier.weight(1f).height(28.dp), contentAlignment = Alignment.Center) {
                                Text(label, style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    AnimatedContent(
                        targetState = month,
                        transitionSpec = { fadeIn(tween(TAB_ENTER_MS, easing = SettleEasing)) togetherWith fadeOut(tween(TAB_EXIT_MS)) },
                        label = "Calendar month"
                    ) { shown ->
                        val firstOffset = shown.atDay(1).dayOfWeek.value - 1
                        Column {
                            val weekCount = (firstOffset + shown.lengthOfMonth() + 6) / 7
                            for (week in 0 until weekCount) {
                                Row(Modifier.fillMaxWidth()) {
                                    for (weekday in 0..6) {
                                        val day = week * 7 + weekday - firstOffset + 1
                                        if (day !in 1..shown.lengthOfMonth()) {
                                            Spacer(Modifier.weight(1f).height(48.dp))
                                        } else {
                                            val date = shown.atDay(day)
                                            CalendarDay(
                                                date = date,
                                                isToday = date == currentDay,
                                                selected = date == start || date == end,
                                                bandLeft = rangeActive && date > start!! && date <= end!!,
                                                bandRight = rangeActive && date >= start!! && date < end!!,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                val next = CalendarSelection(start, end).pick(date, range)
                                                fromDay = next.start?.toEpochDay()
                                                toDay = next.end?.toEpochDay()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    TextButton(onClick = close) { Text("Hủy") }
                    Button(enabled = valid, onClick = {
                        if (valid) confirm(inputStart, inputEnd)
                    }) { Text(if (range) "Áp dụng" else "Chọn") }
                }
            }
        }
    }
}

@Composable
private fun CalendarDay(
    date: LocalDate, isToday: Boolean, selected: Boolean, bandLeft: Boolean, bandRight: Boolean,
    modifier: Modifier, onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val marker by animateColorAsState(
        if (selected) colors.primary else Color.Transparent, tween(TAB_ENTER_MS, easing = SettleEasing), label = "Calendar selection"
    )
    val foreground by animateColorAsState(
        if (selected) colors.onPrimary else colors.onSurface, tween(TAB_ENTER_MS), label = "Calendar day text"
    )
    val rangeTint by animateColorAsState(
        if (bandLeft || bandRight) colors.secondaryContainer else Color.Transparent,
        tween(TAB_ENTER_MS), label = "Calendar range color"
    )
    val description = date.format(displayDate) + if (isToday) ", hôm nay" else ""
    Box(
        modifier.height(48.dp)
            .drawBehind {
                val stripeHeight = 34.dp.toPx()
                val left = if (bandLeft) 0f else size.width / 2
                val right = if (bandRight) size.width else size.width / 2
                if (left < right) drawRect(rangeTint, Offset(left, (size.height - stripeHeight) / 2),
                    Size(right - left, stripeHeight))
            }
            .selectable(selected || (bandLeft && bandRight), onClick = onClick, role = Role.Button)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            Modifier.size(34.dp), shape = CircleShape,
            color = marker,
            contentColor = foreground,
            border = if (isToday && !selected) BorderStroke(1.dp, colors.primary) else null
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun CalendarInput(value: String, update: (String) -> Unit, label: String, invalid: Boolean) {
    OutlinedTextField(
        value = value, onValueChange = { update(it.take(10)) }, modifier = Modifier.fillMaxWidth(),
        label = { Text("$label (YYYY-MM-DD)") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
        isError = invalid
    )
}
