package hk.nextbus.app.ui

import android.content.res.Resources
import hk.nextbus.app.R
import hk.nextbus.kernel.GmbRegion
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.PlaceDetailLabels
import hk.nextbus.kernel.RouteCategory
import hk.nextbus.kernel.RouteDetailLabels
import hk.nextbus.kernel.RouteFactLabels
import hk.nextbus.kernel.SearchLabels
import hk.nextbus.kernel.ServiceDayType
import hk.nextbus.kernel.ServiceDays
import hk.nextbus.kernel.ServiceLabels

private val SIDES = listOf(
    R.string.poleSideNorth, R.string.poleSideNortheast, R.string.poleSideEast,
    R.string.poleSideSoutheast, R.string.poleSideSouth, R.string.poleSideSouthwest,
    R.string.poleSideWest, R.string.poleSideNorthwest,
)

private fun Resources.stopCount(n: Int) = getQuantityString(R.plurals.stopCount, n, n)

fun Resources.operatorName(operator: OperatorId): String = when (operator) {
    OperatorId.KMB -> getString(R.string.operatorKmb)
    OperatorId.LWB -> getString(R.string.operatorLwb)
    OperatorId.CTB -> getString(R.string.operatorCtb)
    OperatorId.GMB -> getString(R.string.operatorGmb)
    else -> operator.code
}

fun Resources.placeLabels() = PlaceDetailLabels(
    operator = ::operatorName,
    servedBy = getString(R.string.servedBy),
    routeCount = { getQuantityString(R.plurals.routeCount, it, it) },
    side = { getString(SIDES[it]) },
    service = serviceLabels(),
)

private fun Resources.serviceLabels() = ServiceLabels(
    nights = getString(R.string.nightsOnly),
    days = {
        getString(
            when (it) {
                ServiceDays.WEEKDAY -> R.string.dayWeekday
                ServiceDays.MON_SAT -> R.string.daysMonSat
                ServiceDays.WEEKEND -> R.string.daysWeekend
                ServiceDays.SATURDAY -> R.string.daySaturday
                ServiceDays.SUNDAY -> R.string.daysSunday
            },
        )
    },
    dayNames = getString(R.string.dayNames).split(','),
    from = getString(R.string.startsFrom),
)

fun Resources.routeLabels() = RouteDetailLabels(
    stopCount = ::stopCount,
    holiday = getString(R.string.holiday),
    circularVia = { getString(R.string.circularVia, it) },
    busApproaching = { getString(R.string.busApproaching, it) },
    busAtStop = { getString(R.string.busAtStop, it) },
)

fun Resources.factLabels() = RouteFactLabels(
    stopCount = ::stopCount,
    dayNames = getString(R.string.daysShort).split(','),
    day = {
        getString(
            when (it) {
                ServiceDayType.WEEKDAY -> R.string.dayWeekday
                ServiceDayType.SATURDAY -> R.string.daySaturday
                ServiceDayType.SUNDAY -> R.string.daySunday
                ServiceDayType.DAILY -> R.string.dayDaily
                else -> R.string.dayOther
            },
        )
    },
)

fun Resources.searchLabels() = SearchLabels(
    operator = ::operatorName,
    category = {
        getString(
            when (it) {
                RouteCategory.NIGHT -> R.string.filterNight
                RouteCategory.AIRPORT -> R.string.filterAirport
                RouteCategory.EXPRESS -> R.string.filterExpress
            },
        )
    },
    region = {
        when (it) {
            GmbRegion.HKI -> getString(R.string.regionHki)
            GmbRegion.KLN -> getString(R.string.regionKln)
            GmbRegion.NT -> getString(R.string.regionNt)
            else -> it.code
        }
    },
)
