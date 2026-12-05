package com.xiaohei.tv.data

import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class VpnTimeWindow(
    val start: LocalTime = LocalTime.of(19, 0),
    val end: LocalTime = LocalTime.MIDNIGHT,
) {
    fun contains(time: LocalTime): Boolean = when {
        start < end -> time >= start && time < end
        start > end -> time >= start || time < end
        else -> false
    }

    internal fun nextBoundary(now: ZonedDateTime): ZonedDateTime =
        listOf(start, end).minOf { time ->
            val date = now.toLocalDate()
            val today = date.atTime(time).atZone(now.zone)
            if (today.isAfter(now)) today else date.plusDays(1).atTime(time).atZone(now.zone)
        }

    fun label(): String = "${start.vpnTimeLabel()}–${if (end < start) "次日 " else ""}${end.vpnTimeLabel()}"
}

internal fun LocalTime.vpnTimeLabel(): String =
    format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT))
