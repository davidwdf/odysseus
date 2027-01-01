package hk.nextbus.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import hk.nextbus.kernel.BoardLine
import hk.nextbus.kernel.BoardPlace
import hk.nextbus.kernel.Bound
import hk.nextbus.kernel.GmbRegion
import hk.nextbus.kernel.I18nText
import hk.nextbus.kernel.KernelJson
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.Route
import hk.nextbus.kernel.RouteDetail
import hk.nextbus.kernel.RouteDetailStop
import hk.nextbus.kernel.RouteLite
import hk.nextbus.kernel.RouteRef
import hk.nextbus.kernel.RouteServiceSummary
import hk.nextbus.kernel.RouteSummary
import hk.nextbus.kernel.SearchIndex
import hk.nextbus.kernel.Stop
import hk.nextbus.kernel.StopDetail
import hk.nextbus.kernel.StopDetailRoute
import hk.nextbus.kernel.StopLite
import hk.nextbus.kernel.StopMember
import hk.nextbus.kernel.StopSource
import hk.nextbus.kernel.etaLineKey
import hk.nextbus.kernel.haversineMeters
import java.io.File
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Stops and routes from `nextbus.db`. Never touches the network, so what it returns carries no live
 * times: merge those in with the kernel's `applyLiveEtas*`.
 *
 * Safe to call from any thread, concurrently. One connection, used one query at a time off the caller's
 * thread; opened on first use.
 */
class StaticStore(
    private val driver: SQLiteDriver,
    private val path: String,
    io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val confined = io.limitedParallelism(1)
    private var connection: SQLiteConnection? = null

    /** Places with a pole within [radiusM], nearest pole first. */
    suspend fun nearby(at: LatLng, radiusM: Double = 500.0, limit: Int = 6): List<BoardPlace> = read {
        val dLat = radiusM / METERS_PER_DEG
        val dLng = radiusM / (METERS_PER_DEG * max(0.05, cos(Math.toRadians(at.lat))))
        val nearest = HashMap<Long, Double>()
        rows(
            // Boarding points only: a folded pole is the same pole, surveyed twice.
            """SELECT place_pk, lat, lng FROM pole
               WHERE lat BETWEEN ? AND ? AND lng BETWEEN ? AND ? AND member_pk = pk""",
            listOf(at.lat - dLat, at.lat + dLat, at.lng - dLng, at.lng + dLng),
        ) { it.long() to haversineMeters(at, it.latLng()) }
            .forEach { (place, metres) -> if (metres <= radiusM) nearest.merge(place, metres, ::minOf) }

        // Ties break on the id, so only places inside the cut-off distance need loading.
        val rounded = nearest.mapValues { it.value.roundToLong() }
        val cutoff = rounded.values.sorted().getOrNull(limit - 1) ?: Long.MAX_VALUE
        val near = places(rounded.filterValues { it <= cutoff }.keys)
            .sortedWith(compareBy({ rounded.getValue(it.pk) }, { it.stop.id }))
            .take(limit)
        val routes = routesAt(near.map { it.pk })
        near.map { place ->
            // A line at two kerbs, or with a variant, is one.
            val lines = routes[place.pk].orEmpty().distinctBy { etaLineKey(it.route) }
                .map { BoardLine(it.route.id, it.stopId, it.route.operator, it.route.routeNo) }
            BoardPlace(place.stop, rounded.getValue(place.pk).toDouble(), emptyList(), lines.size, lines = lines)
        }
    }

    /** The place that holds this pole, with every route serving it. Null if the pole is gone. */
    suspend fun stop(poleId: String): StopDetail? = stops(listOf(poleId)).firstOrNull()

    /** The places holding these poles, each once, in the order first named. Unknown ids are absent. */
    suspend fun stops(poleIds: Collection<String>): List<StopDetail> = read {
        val placeOf = select(poleIds, "SELECT id, place_pk FROM pole WHERE id IN (?)") {
            it.text() to it.long()
        }.toMap()
        val order = poleIds.mapNotNull { placeOf[it] }.distinct()
        val routes = routesAt(order)
        val byPk = places(order).associateBy { it.pk }
        val holidays = holidays()
        order.map { pk ->
            val place = byPk.getValue(pk)
            StopDetail(place.stop, routes[pk].orEmpty(), place.members, holidays = holidays)
        }
    }

    private fun SQLiteConnection.holidays() = meta()["holidays"]?.split(',')

    /**
     * A route and its stops in order; a circular may name one pole twice. No `eta` means "not asked"
     * until [withLive] has been applied.
     */
    suspend fun route(routeId: String): RouteDetail? = read {
        val (pk, route, reversePk) = rows(
            "SELECT r.pk, r.reverse_pk, $ROUTE_COLUMNS, r.service_json FROM route r WHERE r.id = ?",
            listOf(routeId),
        ) {
            val pk = it.long()
            val reverse = it.longOrNull()
            Triple(pk, it.route(), reverse)
        }.firstOrNull() ?: return@read null

        val stops = rows(
            """SELECT s.seq, s.fare, $POLE_COLUMNS FROM route_stop s JOIN pole p ON p.pk = s.pole_pk
               WHERE s.route_pk = ? ORDER BY s.seq""",
            listOf(pk),
        ) {
            val seq = it.int()
            val fare = it.textOrNull()
            val pole = it.pole()
            RouteDetailStop(seq, pole.asStop(), fare = fare)
        }
        val reverse = reversePk?.let { other ->
            rows(
                """SELECT id, origin_en, origin_tc, origin_sc, dest_en, dest_tc, dest_sc
                   FROM route WHERE pk = ?""",
                listOf(other),
            ) { RouteRef(it.text(), it.i18n(), it.i18n()) }.firstOrNull()
        }
        RouteDetail(route, stops, reverse = reverse, holidays = holidays())
    }

    /** What the Transport Department calls this route in its survey of route lines, if it lists it. */
    suspend fun surveyId(routeId: String): String? = read {
        rows("SELECT survey_id FROM route WHERE id = ?", listOf(routeId)) { it.textOrNull() }.firstOrNull()
    }

    /** Pole id → pole. Unknown ids are absent. */
    suspend fun poles(ids: Collection<String>): Map<String, Pole> = read {
        select(
            ids,
            """SELECT pl.id, m.id, $POLE_COLUMNS FROM pole p
               JOIN place pl ON pl.pk = p.place_pk JOIN pole m ON m.pk = p.member_pk
               WHERE p.id IN (?)""",
        ) {
            val placeId = it.text()
            val memberId = it.text()
            it.pole().run { Pole(id, placeId, memberId, operator, operatorStopId, name, location) }
        }.associateBy { it.id }
    }

    /** Everything on-device search needs. About 13,000 rows: load it once and keep it. */
    suspend fun searchIndex(): SearchIndex = read {
        val operators = HashMap<Long, MutableList<OperatorId>>()
        rows("SELECT DISTINCT place_pk, operator FROM pole ORDER BY place_pk, operator") {
            operators.getOrPut(it.long()) { mutableListOf() } += OperatorId(it.text())
        }
        val otherNames = HashMap<Long, MutableList<I18nText>>()
        rows(
            """SELECT DISTINCT p.place_pk, p.name_en, p.name_tc, p.name_sc FROM pole p JOIN place ON place.pk = p.place_pk
               WHERE (p.name_en, p.name_tc, p.name_sc) <> (place.name_en, place.name_tc, place.name_sc)""",
        ) {
            otherNames.getOrPut(it.long()) { mutableListOf() } += it.i18n()
        }
        SearchIndex(
            version = meta().getValue("build_hash"),
            routes = rows(
                """SELECT id, operator, route_no, bound, origin_en, origin_tc, origin_sc,
                          dest_en, dest_tc, dest_sc, region, sort_key
                   FROM route WHERE in_search = 1 ORDER BY sort_key, id""",
            ) {
                RouteLite(
                    id = it.text(),
                    operator = OperatorId(it.text()),
                    routeNo = it.text(),
                    bound = Bound(it.text()),
                    origin = it.i18n(),
                    destination = it.i18n(),
                    region = it.textOrNull()?.let(::GmbRegion),
                    sortKey = it.text(),
                )
            },
            stops = rows("SELECT pk, id, name_en, name_tc, name_sc, lat, lng FROM place ORDER BY pk") {
                val pk = it.long()
                StopLite(it.text(), it.i18n(), it.real(), it.real(), operators[pk].orEmpty(), otherNames[pk])
            },
        )
    }

    suspend fun info(): DatasetInfo = read {
        meta().let {
            DatasetInfo(it.getValue("build_hash"), it.getValue("source_hash"), it.getValue("built_at"))
        }
    }

    suspend fun close() = withContext(confined) {
        connection?.close()
        connection = null
    }

    /** What the live boards of these poles need. Lines cover the whole place, as the edge's tables do. */
    internal suspend fun boards(poleIds: Collection<String>): List<Board> = read {
        class Asked(val place: Long, val id: String, val operator: OperatorId, val stopId: String)

        val poles = select(
            poleIds,
            "SELECT place_pk, id, operator, operator_stop_id FROM pole WHERE id IN (?)",
        ) { Asked(it.long(), it.text(), OperatorId(it.text()), it.text()) }
        val lines = select(poles.map { it.place }, PLACE_LINES) {
            it.long() to Line(
                poleId = it.text(),
                fare = it.textOrNull(),
                routeId = it.text(),
                operator = OperatorId(it.text()),
                routeNo = it.text(),
                bound = Bound(it.text()),
                serviceType = it.text(),
                operatorRouteId = it.textOrNull(),
                destination = it.i18n(),
                seqs = it.text().split(',').map(String::toInt),
                loop = it.int() == 1,
            )
        }.groupBy({ it.first }, { it.second })
        poles.map { Board(it.id, it.operator, it.stopId, lines[it.place].orEmpty()) }
    }

    private fun SQLiteConnection.routesAt(places: Collection<Long>): Map<Long, List<StopDetailRoute>> =
        select(places, PLACE_ROUTES) {
            it.long() to StopDetailRoute(
                stopId = it.text(),
                fare = it.textOrNull(),
                route = it.routeSummary(),
            )
        }.groupBy({ it.first }, { it.second })

    private class PlaceRow(
        val pk: Long,
        val stop: Stop,
        val members: List<StopMember>,
    )

    private fun SQLiteConnection.places(pks: Collection<Long>): List<PlaceRow> {
        class Member(val place: Long, val pk: Long, val memberPk: Long, val pole: PoleRow)

        val poles = select(
            pks,
            "SELECT p.place_pk, p.pk, p.member_pk, $POLE_COLUMNS FROM pole p WHERE p.place_pk IN (?)",
        ) { Member(it.long(), it.long(), it.long(), it.pole()) }
            .sortedBy { it.pole.id }
            .groupBy { it.place }
        return select(
            pks,
            """SELECT pk, id, name_en, name_tc, name_sc, lat, lng, bearing_deg
               FROM place WHERE pk IN (?)""",
        ) {
            val pk = it.long()
            val mine = poles.getValue(pk)
            val members = mine.filter { m -> m.pk == m.memberPk }
            val stop = Stop(
                id = it.text(),
                poleIds = mine.map { m -> m.pole.id },
                name = it.i18n(),
                location = it.latLng(),
                sources = members.map { m -> StopSource(m.pole.operator, m.pole.operatorStopId) },
                bearingDeg = it.realOrNull(),
            )
            val rows = members.map { m ->
                val aliases = mine.filter { a -> a.memberPk == m.pk && a.pk != m.pk }.map { a -> a.pole.id }
                m.pole.run {
                    StopMember(id, operator, operatorStopId, name, location, aliases.ifEmpty { null })
                }
            }
            PlaceRow(pk, stop, rows)
        }
    }

    private fun SQLiteConnection.meta(): Map<String, String> =
        rows("SELECT key, value FROM meta") { it.text() to it.text() }.toMap()

    private suspend fun <T> read(block: SQLiteConnection.() -> T): T = withContext(confined) {
        (connection ?: open().also { connection = it }).block()
    }

    private fun open(): SQLiteConnection {
        // SQLite would otherwise create an empty file here, and the real one would never replace it.
        check(File(path).isFile) { "no dataset at $path" }
        val db = driver.open(path)
        val version = db.rows("PRAGMA user_version") { it.int() }.first()
        if (version != SCHEMA_VERSION) {
            db.close()
            error("dataset schema $version, expected $SCHEMA_VERSION")
        }
        return db
    }

    private companion object {
        /** `SCHEMA_VERSION` in apps/edge/scripts/build-sqlite.mts. */
        const val SCHEMA_VERSION = 3

        /** Below the true value everywhere, so the box always contains the circle. */
        const val METERS_PER_DEG = 111_000.0

        const val POLE_COLUMNS =
            "p.id, p.operator, p.operator_stop_id, p.name_en, p.name_tc, p.name_sc, p.lat, p.lng"
        const val ROUTE_COLUMNS =
            """r.id, r.operator, r.route_no, r.bound, r.service_type, r.operator_route_id,
               r.origin_en, r.origin_tc, r.origin_sc, r.dest_en, r.dest_tc, r.dest_sc"""

        /**
         * One row per (pole, route). A circular can call at a pole twice; `min(seq)` picks the first
         * call, and SQLite takes the bare `fare` column from that same row.
         */
        const val PLACE_ROUTES =
            """SELECT place_pk, pole_id, fare, $ROUTE_COLUMNS, r.service_json FROM (
                 SELECT p.place_pk, p.id AS pole_id, p.member_pk, s.route_pk, min(s.seq), s.fare
                 FROM pole p JOIN route_stop s ON s.pole_pk = p.pk
                 WHERE p.place_pk IN (?) GROUP BY p.pk, s.route_pk
               ) JOIN route r ON r.pk = route_pk
               ORDER BY member_pk, pole_id, r.sort_key, r.id"""
        const val PLACE_LINES =
            """SELECT p.place_pk, p.id, s.fare, r.id, r.operator, r.route_no, r.bound, r.service_type,
                      r.operator_route_id, r.dest_en, r.dest_tc, r.dest_sc, group_concat(s.seq),
                      (SELECT pole_pk FROM route_stop WHERE route_pk = r.pk ORDER BY seq LIMIT 1) =
                      (SELECT pole_pk FROM route_stop WHERE route_pk = r.pk ORDER BY seq DESC LIMIT 1),
                      min(s.seq)
               FROM pole p JOIN route_stop s ON s.pole_pk = p.pk JOIN route r ON r.pk = s.route_pk
               WHERE p.place_pk IN (?) GROUP BY p.pk, r.pk ORDER BY p.id, r.id"""
    }
}

/** Reads one row's columns left to right. */
internal class Row(private val statement: SQLiteStatement) {
    private var column = 0

    fun next(): Boolean {
        column = 0
        return statement.step()
    }

    fun text(): String = statement.getText(column++)
    fun bytes(): ByteArray = statement.getBlob(column++)
    fun long(): Long = statement.getLong(column++)
    fun int(): Int = long().toInt()
    fun real(): Double = statement.getDouble(column++)
    fun textOrNull(): String? = orNull { text() }
    fun longOrNull(): Long? = orNull { long() }
    fun realOrNull(): Double? = orNull { real() }
    fun i18n() = I18nText(text(), text(), text())
    fun latLng() = LatLng(real(), real())

    private inline fun <T> orNull(read: () -> T): T? {
        if (!statement.isNull(column)) return read()
        column++
        return null
    }
}

private class PoleRow(
    val id: String,
    val operator: OperatorId,
    val operatorStopId: String,
    val name: I18nText,
    val location: LatLng,
) {
    fun asStop() = Stop(id, listOf(id), name, location, listOf(StopSource(operator, operatorStopId)))
}

private fun Row.pole() = PoleRow(text(), OperatorId(text()), text(), i18n(), latLng())

private fun Row.route() = Route(
    id = text(),
    operator = OperatorId(text()),
    routeNo = text(),
    bound = Bound(text()),
    serviceType = text(),
    operatorRouteId = textOrNull(),
    origin = i18n(),
    destination = i18n(),
    service = textOrNull()?.let { KernelJson.decodeFromString(it) },
)

private fun Row.routeSummary() = RouteSummary(
    id = text(),
    operator = OperatorId(text()),
    routeNo = text(),
    bound = Bound(text()),
    serviceType = text(),
    operatorRouteId = textOrNull(),
    origin = i18n(),
    destination = i18n(),
    service = textOrNull()
        ?.let { KernelJson.decodeFromString<RouteServiceSummary>(it) }
        ?.takeIf { it != RouteServiceSummary() },
)

internal fun <T> SQLiteConnection.rows(
    sql: String,
    args: List<Any> = emptyList(),
    map: (Row) -> T,
): List<T> = prepare(sql).use { statement ->
    args.forEachIndexed { i, arg ->
        when (arg) {
            is Double -> statement.bindDouble(i + 1, arg)
            is Long -> statement.bindLong(i + 1, arg)
            else -> statement.bindText(i + 1, arg as String)
        }
    }
    val row = Row(statement)
    buildList { while (row.next()) add(map(row)) }
}

/** Runs [sql] with its one `(?)` widened to [values], in batches SQLite's variable limit allows. */
private fun <T> SQLiteConnection.select(
    values: Collection<Any>,
    sql: String,
    map: (Row) -> T,
): List<T> = values.distinct().chunked(500).flatMap { chunk ->
    rows(sql.replace("(?)", chunk.joinToString(",", "(", ")") { "?" }), chunk, map)
}
