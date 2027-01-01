// Whether the timetable says a line is running, and which nights or days it keeps to.
//
// The timetable gives departures from the first stop only. So a line counts as running until its last bus
// has had time to finish, and one we have no timetable for is never called "not running".
package hk.nextbus.kernel

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private val HONG_KONG: ZoneOffset = ZoneOffset.ofHours(8)
private const val DAY_MIN = 24 * 60
private const val DAY_MS = DAY_MIN * 60_000L

/** Long enough to find the next Sunday service past a run of holidays. */
private const val LOOK_AHEAD_DAYS = 14

/** How long the last bus is given to finish where the dataset has no journey time. */
private const val JOURNEY_MIN = 90.0

/**
 * When a line that is not running now next sets off, in epoch milliseconds. Null when it is running, or
 * when we cannot say. Pass every variant the row stands for: one that is running is enough.
 */
fun nextServiceStart(services: List<RouteServiceSummary?>, now: Long, holidays: List<String> = emptyList()): Long? =
    nextStart(services.map { it?.runs to it?.journeyMin }, now, holidays)

internal fun nextServiceStart(runs: List<ServiceRun>?, journeyMin: Double?, now: Long, holidays: List<String>): Long? =
    nextStart(listOf(runs to journeyMin), now, holidays)

private fun nextStart(services: List<Pair<List<ServiceRun>?, Double?>>, now: Long, holidays: List<String>): Long? {
    val local = Instant.ofEpochMilli(now).atOffset(HONG_KONG)
    val today = local.toLocalDate()
    val minute = local.hour * 60 + local.minute
    val starts = mutableListOf<Int>()
    for ((timetable, journeyMin) in services) {
        val runs = timetable ?: return null
        val journey = journeyMin?.takeIf { it > 0 } ?: JOURNEY_MIN
        for (run in runs) {
            // From yesterday, whose last bus may still be out.
            for (offset in -1..LOOK_AHEAD_DAYS) {
                if (!run.runsOn(today.plusDays(offset.toLong()), holidays)) continue
                val from = offset * DAY_MIN + run.from
                if (from > minute) {
                    starts += from
                    break
                }
                if (minute <= offset * DAY_MIN + run.to + journey) return null
            }
        }
    }
    val next = starts.minOrNull() ?: return null
    return today.atStartOfDay(HONG_KONG).toInstant().toEpochMilli() + next * 60_000L
}

/** Whose timetable a day runs to, Sunday being 0: a public holiday runs to the Sunday one. */
internal fun timetableDay(day: LocalDate, holidays: List<String>) =
    if (day.toString() in holidays) 0 else day.dayOfWeek.value % 7

private fun ServiceRun.runsOn(day: LocalDate, holidays: List<String>): Boolean =
    days[timetableDay(day, holidays)] == '1'

/**
 * What sets a line apart from one that runs all day, every day: it only sets off at [night], or only on
 * [days], which is null when that is every day.
 */
@Serializable
data class ServicePattern(val night: Boolean, val days: String? = null)

private const val EVERY_DAY = "1111111"
private val NIGHT_NUMBER = Regex("^N|N$")

/**
 * Null for an ordinary line, and for one with a variant we have no timetable for.
 *
 * Not the `N` in the number alone: about half of the night lines do not have one. It does settle the hour
 * around dawn, when the last night buses and the first day buses overlap.
 */
fun servicePattern(routeNo: String, services: List<RouteServiceSummary?>): ServicePattern? {
    val runs = services.flatMap { it?.runs ?: return null }
    val latestStart = if (NIGHT_NUMBER.containsMatchIn(routeNo)) 6 * 60 + 30 else 5 * 60 - 1
    val night = runs.all { it.from >= 22 * 60 || (it.from <= latestStart && it.to <= 7 * 60) }
    val days = EVERY_DAY.indices.joinToString("") { day -> if (runs.any { it.days[day] == '1' }) "1" else "0" }
    if (!night && days == EVERY_DAY) return null
    return ServicePattern(night, days.takeIf { it != EVERY_DAY })
}

/** The sets of days the catalogue has a phrase for. */
enum class ServiceDays(internal val mask: String) {
    WEEKDAY("0111110"),
    MON_SAT("0111111"),
    WEEKEND("1000001"),
    SATURDAY("0000001"),
    SUNDAY("1000000"),
}

class ServiceLabels(
    /** "Nights only". */
    val nights: String,
    /** "Mon – Fri", "Sat, Sun and holidays". */
    val days: (ServiceDays) -> String,
    /** Short day names, Sunday first. */
    val dayNames: List<String>,
    /** "from", before a time within the next day. */
    val from: String,
)

/** "Nights only · Mon – Sat". A set of days with no phrase of its own is named day by day. */
fun serviceNote(pattern: ServicePattern, labels: ServiceLabels): String {
    val days = pattern.days?.let { mask ->
        ServiceDays.entries.find { it.mask == mask }?.let { listOf(labels.days(it)) }
            ?: labels.dayNames.filterIndexed { day, _ -> mask[day] == '1' }
    }
    return (listOfNotNull(labels.nights.takeIf { pattern.night }) + days.orEmpty()).joinToString(" · ")
}

@Serializable
data class ServiceStart(val day: String, val time: String)

/** "from 23:20" within a day, else "Sat 07:00": the word above the time, and the time. */
fun serviceStartText(start: Long, now: Long, labels: ServiceLabels): ServiceStart {
    val local = Instant.ofEpochMilli(start).atOffset(HONG_KONG)
    return ServiceStart(
        day = if (start - now < DAY_MS) labels.from else labels.dayNames[local.dayOfWeek.value % 7],
        time = local.toLocalTime().toString().take(5),
    )
}
