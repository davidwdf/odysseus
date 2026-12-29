package hk.nextbus.kernel

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** What favourites.test.ts pins and the corpus does not. */
class FavouritesTest {
    private val pole = "CTB:001992"
    private val name = I18nText("Park", "公園", "公园")
    private val opts = StopCardOptions(Locale.EN, now = 1_785_861_000_000)

    private fun route(no: String, destination: String, headway: HeadwayRange?, eta: Eta? = null) =
        StopDetailRoute(
            route = RouteSummary(
                id = "CTB:$no:outbound:1",
                operator = OperatorId.CTB,
                routeNo = no,
                bound = Bound.OUTBOUND,
                serviceType = "1",
                origin = name,
                destination = I18nText(destination, destination, destination),
                service = RouteServiceSummary(headway = headway),
            ),
            eta = eta,
            stopId = pole,
        )

    private fun rows(vararg routes: StopDetailRoute): List<StopCardRow> {
        val stop = Stop(pole, listOf(pole), name, LatLng(22.45, 114.0), emptyList())
        val saved = routes.map { formatFavoriteRouteKey(it.stopId, it.route.id) }
        val place = StopDetail(stop, routes.toList(), members = emptyList())
        return favouritesView(FavouritesInput(saved, listOf(place)), opts).single().rows
    }

    @Test
    fun `a timetable ranks above silence, and silent rows keep their order`() {
        val rows = rows(
            route("969", "Kornhill", headway = null),
            route("962", "Kornhill", headway = HeadwayRange(12, 20)),
            route("970", "", headway = null),
        )
        assertEquals(listOf("962", "969", "970"), rows.map { it.routeNo })
        assertEquals(EtaLabelParts.Headway("every 12 – 20 min"), rows[0].label)
        assertNull(rows[2].headline)
    }

    @Test
    fun `a remark is the headline when there is no destination, and is not repeated`() {
        val eta = Eta(
            routeId = "CTB:969:outbound:1",
            stopId = pole,
            operator = OperatorId.CTB,
            routeNo = "969",
            bound = Bound.OUTBOUND,
            arrivals = emptyList(),
            remark = I18nText("Scheduled departure", "原定班次", "原定班次"),
            dataTimestamp = "2026-08-05T00:30:00+08:00",
            observedAt = "2026-08-04T16:30:00.000Z",
        )
        val row = rows(route("969", "", headway = null, eta = eta)).single()
        assertEquals("Scheduled departure", row.headline)
        assertNull(row.remark)
        assertEquals("Scheduled departure", rows(route("969", "Park", null, eta)).single().remark?.text)
    }
}
