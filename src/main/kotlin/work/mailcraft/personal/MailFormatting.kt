// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0

package work.mailcraft.personal

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar

private val MonthShortNames =
    listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

internal enum class DeadlineUrgency {
    None,
    Scheduled,
    Urgent,
}

internal data class RailTiming(
    val primaryLabel: String,
    val secondaryLabel: String,
    val urgency: DeadlineUrgency,
    val detailBannerText: String,
)

internal typealias CalendarDay = LocalDate

internal fun currentCalendarDay(nowSeconds: Long): LocalDate =
    Instant.ofEpochSecond(nowSeconds).atZone(ZoneId.systemDefault()).toLocalDate()

private fun parseIsoDate(iso: String): LocalDate? {
    val date = iso.trim()
    if (date.length != 10) return null
    return runCatching { LocalDate.parse(date) }.getOrNull()
}

private fun formatMonthDay(d: LocalDate): String =
    "${MonthShortNames[d.monthValue - 1]} ${d.dayOfMonth}"

internal fun computeRailTiming(
    row: MailRow,
    today: CalendarDay,
    chronological: Boolean = false,
): RailTiming {
    if (chronological) return receivedTiming(row, today)
    val parsedDue = parseIsoDate(row.due)
    if (parsedDue != null) {
        val delta = (parsedDue.toEpochDay() - today.toEpochDay()).toInt()
        val shortDate = formatMonthDay(parsedDue)
        val fullDate =
            if (today.year == parsedDue.year) shortDate else "$shortDate, ${parsedDue.year}"
        return when {
            delta < 0 ->
                RailTiming(
                    primaryLabel = shortDate,
                    secondaryLabel = "OVERDUE",
                    urgency = DeadlineUrgency.Urgent,
                    detailBannerText = "Overdue · $fullDate",
                )
            delta == 0 ->
                RailTiming(
                    primaryLabel = "Today",
                    secondaryLabel = "",
                    urgency = DeadlineUrgency.Urgent,
                    detailBannerText = "Due today · $fullDate",
                )
            delta == 1 ->
                RailTiming(
                    primaryLabel = "Tomorrow",
                    secondaryLabel = "",
                    urgency = DeadlineUrgency.Urgent,
                    detailBannerText = "Due tomorrow · $fullDate",
                )
            else ->
                RailTiming(
                    primaryLabel = shortDate,
                    secondaryLabel = if (delta <= 14) "${delta}D" else "DUE",
                    urgency = DeadlineUrgency.Scheduled,
                    detailBannerText = "Scheduled · $fullDate",
                )
        }
    }

    return receivedTiming(row, today)
}

private fun receivedTiming(row: MailRow, today: CalendarDay): RailTiming {
    val receivedLabel = formatRailDate(row.date, today)
    val year = if (row.date > 0L) currentCalendarDay(row.date).year else today.year
    val secondary = if (year != today.year) year.toString() else ""
    return RailTiming(
        primaryLabel = receivedLabel,
        secondaryLabel = secondary,
        urgency = DeadlineUrgency.None,
        detailBannerText = "",
    )
}

private fun formatRailDate(unixSeconds: Long, today: CalendarDay): String {
    if (unixSeconds <= 0L) return "--"
    val cal = Calendar.getInstance()
    cal.timeInMillis = unixSeconds * 1000L
    val year = cal.get(Calendar.YEAR)
    val month = cal.get(Calendar.MONTH) + 1
    val day = cal.get(Calendar.DAY_OF_MONTH)
    if (year == today.year && month == today.monthValue && day == today.dayOfMonth) {
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        return "${twoDigits(hour)}:${twoDigits(minute)}"
    }
    val monthName = MonthShortNames.getOrElse(month - 1) { "Jan" }
    return "$monthName $day"
}

internal fun formatDetailDate(unixSeconds: Long): String {
    if (unixSeconds <= 0L) return ""
    val cal = Calendar.getInstance()
    cal.timeInMillis = unixSeconds * 1000L
    val year = cal.get(Calendar.YEAR)
    val monthName = MonthShortNames.getOrElse(cal.get(Calendar.MONTH)) { "Jan" }
    val day = cal.get(Calendar.DAY_OF_MONTH)
    val hour = cal.get(Calendar.HOUR_OF_DAY)
    val minute = cal.get(Calendar.MINUTE)
    return "$monthName $day, $year · ${twoDigits(hour)}:${twoDigits(minute)}"
}

internal fun formatAge(unixSeconds: Long, nowSeconds: Long): String {
    if (unixSeconds <= 0L) return "Recent"
    val diff = (nowSeconds - unixSeconds).coerceAtLeast(0L)
    return when {
        diff < 60L -> "Now"
        diff < 3600L -> "${diff / 60L}m ago"
        diff < 86400L -> "${diff / 3600L}h ago"
        else -> "${diff / 86400L}d ago"
    }
}

private val validityMinutes =
    Regex(
        """\b(?:valid for|expires? in|within)\s+(\d{1,3}|one|two|three|four|five|ten|fifteen|twenty|thirty|sixty)\s+min(?:ute)?s?\b""",
        RegexOption.IGNORE_CASE,
    )

private val minuteWords =
    mapOf(
        "one" to 1,
        "two" to 2,
        "three" to 3,
        "four" to 4,
        "five" to 5,
        "ten" to 10,
        "fifteen" to 15,
        "twenty" to 20,
        "thirty" to 30,
        "sixty" to 60,
    )

// The sender's actual expiry is unknown. Never block copying or estimate a default lifetime.
internal fun MailRow.checkExpiry(nowSeconds: Long): Boolean {
    if (date <= 0 || code.isBlank() || excluded) return false
    val duration =
        validityMinutes.find(preview) ?: validityMinutes.find(body.take(512)) ?: return false
    val value = duration.groupValues[1].lowercase()
    val minutes = value.toIntOrNull() ?: minuteWords[value] ?: return false
    return minutes > 0 && nowSeconds - date >= 60L * minutes
}

internal fun formatCodeForDisplay(raw: String): String {
    val clean = raw.trim()
    if (clean.length == 6 && clean.all { it.isDigit() }) {
        return "${clean.substring(0, 3)} ${clean.substring(3, 6)}"
    }
    return clean
}

internal fun senderInitials(name: String): String {
    val parts = name.trim().split(' ', '.', '@', '_').filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(2).uppercase()
        else -> "${parts[0].first()}${parts[1].first()}".uppercase()
    }
}

private fun twoDigits(value: Int): String = if (value < 10) "0$value" else value.toString()
