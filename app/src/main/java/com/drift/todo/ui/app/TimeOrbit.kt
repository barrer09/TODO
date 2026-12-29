package com.drift.todo.ui.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drift.todo.domain.LandingPoint
import com.drift.todo.domain.TimeRules
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

private val OrbitTimeParser: DateTimeFormatter =
    DateTimeFormatter.ofPattern("H:mm").withResolverStyle(ResolverStyle.STRICT)

internal fun parseOrbitTime(raw: String): LocalTime? {
    val normalized = raw.trim().replace('：', ':')
    if (!Regex("\\d{1,2}:\\d{2}").matches(normalized)) return null
    return runCatching { LocalTime.parse(normalized, OrbitTimeParser) }.getOrNull()
}

@Composable
internal fun TimeOrbit(
    current: Long?,
    currentDay: Long? = null,
    allDay: Boolean = false,
    onChoose: (LandingPoint) -> Unit,
    onDismiss: () -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val initial = current?.takeIf(TimeRules::isValidInstant)?.let { Instant.ofEpochMilli(it).atZone(zone) }
    val validDay = currentDay?.takeIf(TimeRules::isValidEpochDay)?.let { LocalDate.ofEpochDay(it) }
    // A timed landing is read in the current zone from its instant; a stale stored day only serves all-day tasks.
    val startDay = (if (allDay) validDay ?: initial?.toLocalDate() else initial?.toLocalDate() ?: validDay)
        ?: LocalDate.now()
    var selected by rememberSaveable(current, currentDay, allDay) { mutableStateOf(startDay.toString()) }
    var monthString by rememberSaveable(current, currentDay, allDay) { mutableStateOf(YearMonth.from(LocalDate.parse(selected)).toString()) }
    var time by rememberSaveable(current, currentDay, allDay) { mutableStateOf(initial?.toLocalTime()?.format(DateTimeFormatter.ofPattern("HH:mm")) ?: "") }
    var wholeDay by rememberSaveable(current, currentDay, allDay) { mutableStateOf(allDay) }
    var error by rememberSaveable(current, currentDay, allDay) { mutableStateOf(false) }
    val month = YearMonth.parse(monthString)
    Chamber("TIME ORBIT / 选择时间落点", onDismiss) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OrbitAction("←", { monthString = month.minusMonths(1).toString() }, description = "上个月")
            DriftText(
                "${month.year} / ${month.monthValue.toString().padStart(2, '0')}",
                modifier = Modifier.weight(1f),
                size = 20,
                mono = true,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            OrbitAction("→", { monthString = month.plusMonths(1).toString() }, description = "下个月")
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("一", "二", "三", "四", "五", "六", "日").forEach { DriftText(it, Modifier.weight(1f).padding(5.dp), size = 12, color = Fog) }
        }
        val offset = month.atDay(1).dayOfWeek.value - 1
        val cellCount = ((offset + month.lengthOfMonth() + 6) / 7) * 7
        (0 until cellCount).chunked(7).forEach { cells ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                cells.forEach { index ->
                    val day = index - offset + 1
                    if (day in 1..month.lengthOfMonth()) {
                        val date = month.atDay(day)
                        DayCell(
                            day = day.toString(),
                            isSelected = selected == date.toString(),
                            description = "${date.year}年${date.monthValue}月${date.dayOfMonth}日",
                            modifier = Modifier.weight(1f),
                            onClick = { selected = date.toString() },
                        )
                    } else Box(Modifier.weight(1f).height(44.dp))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OrbitAction("今天", { selected = LocalDate.now().toString(); monthString = YearMonth.now().toString() }, Modifier.weight(1f))
            OrbitAction("明天", { val day = LocalDate.now().plusDays(1); selected = day.toString(); monthString = YearMonth.from(day).toString() }, Modifier.weight(1f))
        }
        DriftText("${selected} · 本机时区 ${zone.id}", size = 12, color = Fog)
        OrbitAction(
            if (wholeDay) "整天 · 这天没有具体时刻" else "整天 · 只落到某一天",
            { wholeDay = !wholeDay; error = false },
            Modifier.fillMaxWidth(),
            selected = wholeDay,
            description = if (wholeDay) "取消整天，回到具体时刻" else "把落点设为整天，不带具体时刻",
        )
        if (wholeDay) {
            DriftText("整天：这一天只标记日期，不会因为某个时刻而过期。", size = 12, color = Fog)
        } else {
            SignalInput(time, { time = it.take(5); error = false }, "时间 HH:mm，例如 18:30")
            if (error) {
                DriftText(
                    "请输入有效时间，例如 09:30 或 18:00。",
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = Coral,
                    size = 13,
                )
            }
        }
        OrbitAction("确定时间落点 ↗", {
            val day = LocalDate.parse(selected)
            if (wholeDay) {
                onChoose(LandingPoint(dueAt = null, dueDay = day.toEpochDay(), isAllDay = true))
            } else {
                val parsed = parseOrbitTime(time)
                if (parsed == null) {
                    error = true
                } else {
                    onChoose(
                        LandingPoint(
                            dueAt = day.atTime(parsed).atZone(zone).toInstant().toEpochMilli(),
                            dueDay = day.toEpochDay(),
                            isAllDay = false,
                        ),
                    )
                }
            }
        }, Modifier.fillMaxWidth(), selected = true)
        OrbitAction("不安排日期", { onChoose(LandingPoint()) }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun DayCell(
    day: String,
    isSelected: Boolean,
    description: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) Lime else Color.Transparent)
            .border(1.dp, if (isSelected) Lime else Stroke, RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = description
                selected = isSelected
            }
            .padding(horizontal = 2.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        DriftText(
            day,
            size = 14,
            color = if (isSelected) OnFocus else Ink,
            weight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            softWrap = false,
        )
    }
}
