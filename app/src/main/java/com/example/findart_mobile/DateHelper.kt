package com.example.findart_mobile

import java.util.Calendar
import java.util.TimeZone

enum class ExhibitionStatus(val label: String) {
    CURRENT("Trwa teraz"),
    UPCOMING("Nadchodzące"),
    PAST("Archiwum"),
    UNKNOWN("Brak daty")
}

object DateHelper {

    private val SINGLE_DAY_KEYWORDS = listOf(
        "koncert", "wernisaż", "otwarcie", "finisaż", "spotkanie",
        "oprowadzanie", "warsztat", "wykład", "performans", "performance",
        "projekcja", "pokaz", "dyskusja", "debata", "towarzysząc"
    )

    fun parseToYmd(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()

        Regex("""(\d{4})-(\d{2})-(\d{2})""").find(trimmed)?.let { m ->
            return m.groupValues[1].toInt() * 10000 +
                    m.groupValues[2].toInt() * 100 +
                    m.groupValues[3].toInt()
        }

        Regex("""(\d{2})\.(\d{2})\.(\d{4})""").find(trimmed)?.let { m ->
            return m.groupValues[3].toInt() * 10000 +
                    m.groupValues[2].toInt() * 100 +
                    m.groupValues[1].toInt()
        }

        return null
    }

    fun todayYmd(): Int {
        val c = Calendar.getInstance()
        return c.get(Calendar.YEAR) * 10000 +
                (c.get(Calendar.MONTH) + 1) * 100 +
                c.get(Calendar.DAY_OF_MONTH)
    }

    fun utcMillisToYmd(millis: Long): Int {
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = millis
        }
        return c.get(Calendar.YEAR) * 10000 +
                (c.get(Calendar.MONTH) + 1) * 100 +
                c.get(Calendar.DAY_OF_MONTH)
    }

    fun ymdToDisplay(ymd: Int): String {
        val y = ymd / 10000
        val m = (ymd % 10000) / 100
        val d = ymd % 100
        return "%02d.%02d.%04d".format(d, m, y)
    }

    fun ymdToMillis(ymd: Int): Long {
        val y = ymd / 10000
        val m = (ymd % 10000) / 100
        val d = ymd % 100
        return Calendar.getInstance().apply {
            set(y, m - 1, d, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun addDaysToYmd(ymd: Int, days: Int): Int {
        val y = ymd / 10000
        val m = (ymd % 10000) / 100
        val d = ymd % 100
        val cal = Calendar.getInstance().apply {
            set(y, m - 1, d, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, days)
        }
        return cal.get(Calendar.YEAR) * 10000 +
                (cal.get(Calendar.MONTH) + 1) * 100 +
                cal.get(Calendar.DAY_OF_MONTH)
    }

    fun daysBetweenYmd(fromYmd: Int, toYmd: Int): Int {
        val startMs = ymdToMillis(fromYmd)
        val endMs = ymdToMillis(toYmd)
        return ((endMs - startMs) / (24L * 60L * 60L * 1000L)).toInt()
    }

    fun isSingleDayEvent(exhibition: Exhibition): Boolean {
        val type = exhibition.eventType?.lowercase().orEmpty()
        val title = exhibition.title.lowercase()
        return SINGLE_DAY_KEYWORDS.any { kw -> type.contains(kw) || title.contains(kw) }
    }

    /**
     * Wyznacza faktyczną datę końca wydarzenia:
     * - jeśli jest endDate -> używa endDate,
     * - jeśli brak endDate i jest to wydarzenie jednodniowe (koncert, wernisaż itp.) -> kończy się tego samego dnia,
     * - jeśli brak endDate i jest to wystawa -> domyślnie maks. 45 dni od startu, żeby stare wpisy nie wisiały wiecznie.
     */
    fun effectiveEndYmd(exhibition: Exhibition): Int? {
        val start = parseToYmd(exhibition.startDate)
        val end = parseToYmd(exhibition.endDate)
        if (end != null) return end
        if (start == null) return null

        return if (isSingleDayEvent(exhibition)) {
            start
        } else {
            addDaysToYmd(start, 45)
        }
    }

    fun daysRemaining(exhibition: Exhibition): Int? {
        val explicitEnd = parseToYmd(exhibition.endDate)
        val end = explicitEnd ?: if (isSingleDayEvent(exhibition)) parseToYmd(exhibition.startDate) else null
        if (end == null) return null

        val today = todayYmd()
        if (end < today) return null
        return daysBetweenYmd(today, end)
    }

    fun daysUntilStart(exhibition: Exhibition): Int? {
        val start = parseToYmd(exhibition.startDate) ?: return null
        val today = todayYmd()
        if (start <= today) return null
        return daysBetweenYmd(today, start)
    }

    fun countdownBadge(exhibition: Exhibition, status: ExhibitionStatus): Pair<String, Boolean>? {
        return when (status) {
            ExhibitionStatus.CURRENT -> {
                val left = daysRemaining(exhibition) ?: return null
                when {
                    left == 0 && isSingleDayEvent(exhibition) -> "Tylko dzisiaj!" to true
                    left == 0 -> "Ostatni dzień!" to true
                    left == 1 -> "Został 1 dzień" to true
                    left in 2..4 -> "Zostały $left dni" to true
                    left in 5..7 -> "Zostało $left dni" to true
                    else -> "Zostało $left dni" to false
                }
            }
            ExhibitionStatus.UPCOMING -> {
                val until = daysUntilStart(exhibition) ?: return null
                when (until) {
                    1 -> "Jutro" to true
                    in 2..4 -> "Za $until dni" to false
                    else -> "Za $until dni" to false
                }
            }
            else -> null
        }
    }

    fun isVernissage(exhibition: Exhibition): Boolean {
        val type = exhibition.eventType?.lowercase().orEmpty()
        val title = exhibition.title.lowercase()
        return type.contains("wernisaż") ||
                type.contains("otwarcie") ||
                title.contains("wernisaż")
    }

    fun extractEventHours(exhibition: Exhibition): String? {
        val timeInField = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")

        val startTime = exhibition.startDate?.let { timeInField.find(it)?.value }
            ?.takeIf { it != "00:00" }
        val endTime = exhibition.endDate?.let { timeInField.find(it)?.value }
            ?.takeIf { it != "00:00" && it != startTime }

        if (startTime != null) {
            return if (endTime != null) "$startTime–$endTime" else startTime
        }

        val desc = exhibition.description.orEmpty()
        if (desc.isNotBlank()) {
            val contextRegex = Regex(
                """(?:wernisaż|otwarcie|koncert|start|godz\.?|godzina)\s*[:\-]?\s*([01]?\d|2[0-3])[:.]([0-5]\d)""",
                RegexOption.IGNORE_CASE
            )
            contextRegex.find(desc)?.let { m ->
                return "${m.groupValues[1].padStart(2, '0')}:${m.groupValues[2]}"
            }

            if (isSingleDayEvent(exhibition)) {
                Regex("""\b([01]?\d|2[0-3])[:.]([0-5]\d)\b""").find(desc)?.let { m ->
                    return "${m.groupValues[1].padStart(2, '0')}:${m.groupValues[2]}"
                }
            }
        }
        return null
    }

    fun upcomingWeekendYmd(): Pair<Int, Int> {
        val cal = Calendar.getInstance()
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val daysToSat = when (dow) {
            Calendar.SATURDAY -> 0
            Calendar.SUNDAY -> -1
            else -> Calendar.SATURDAY - dow
        }
        cal.add(Calendar.DAY_OF_YEAR, daysToSat)
        val sat = cal.get(Calendar.YEAR) * 10000 +
                (cal.get(Calendar.MONTH) + 1) * 100 +
                cal.get(Calendar.DAY_OF_MONTH)
        cal.add(Calendar.DAY_OF_YEAR, 1)
        val sun = cal.get(Calendar.YEAR) * 10000 +
                (cal.get(Calendar.MONTH) + 1) * 100 +
                cal.get(Calendar.DAY_OF_MONTH)
        return sat to sun
    }

    fun isActiveOn(exhibition: Exhibition, targetYmd: Int): Boolean {
        val start = parseToYmd(exhibition.startDate)
        val end = effectiveEndYmd(exhibition)
        return when {
            start != null && end != null -> targetYmd in start..end
            start != null -> targetYmd == start
            end != null -> targetYmd <= end
            else -> false
        }
    }

    fun getStatus(exhibition: Exhibition, currentIds: Set<Int>): ExhibitionStatus {
        val today = todayYmd()
        val start = parseToYmd(exhibition.startDate)
        val end = effectiveEndYmd(exhibition)

        if (start != null && start > today) {
            return ExhibitionStatus.UPCOMING
        }
        if (end != null && end < today) {
            return ExhibitionStatus.PAST
        }
        if (isActiveOn(exhibition, today)) {
            return ExhibitionStatus.CURRENT
        }
        if (start == null && end == null && exhibition.id in currentIds) {
            return ExhibitionStatus.CURRENT
        }
        return ExhibitionStatus.UNKNOWN
    }
}