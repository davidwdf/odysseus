package hk.nextbus.app

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import hk.nextbus.data.LiveEtas
import hk.nextbus.kernel.EtaReport
import hk.nextbus.kernel.RouteDetail
import hk.nextbus.kernel.StopDetail
import hk.nextbus.kernel.WatchRecord
import hk.nextbus.kernel.applyLiveEtasToStopDetail
import hk.nextbus.kernel.watchExpired
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

/** The one route at one pole the rider is watching, or null. [WatchService] runs while there is one. */
class WatchStore(private val context: Context, private val clock: () -> Long = System::currentTimeMillis) {
    private val data = context.preferences

    val record: Flow<WatchRecord?> = data.data
        .map { saved -> saved[WATCH]?.let { Json.decodeFromString<WatchRecord>(it) } }
        .distinctUntilChanged()
        .map { it?.takeUnless { record -> watchExpired(record, clock()) } }

    /** Call while the app is on screen: Android refuses a background start. */
    suspend fun start(record: WatchRecord) {
        val fresh = record.copy(touchedIso = now())
        data.edit { it[WATCH] = Json.encodeToString(fresh) }
        WatchService.start(context, fresh)
    }

    suspend fun stop() {
        data.edit { it -= WATCH }
    }

    fun now() = Instant.fromEpochMilliseconds(clock()).toString()

    private companion object {
        val WATCH = stringPreferencesKey("watch")
    }
}

/** A record of this stop on this route, or null when the route does not call there. */
fun watchRecord(detail: RouteDetail, poleId: String, startedIso: String): WatchRecord? {
    val stop = detail.stops.find { it.stop.id == poleId }?.stop ?: return null
    return detail.route.run {
        WatchRecord(
            poleId = poleId, routeId = id, routeNo = routeNo, operator = operator,
            stop = stop.name, destination = destination,
            startedIso = startedIso, touchedIso = startedIso,
        )
    }
}

/** What the watched pole has said, across rounds. */
class WatchedPole(private val record: WatchRecord, private val place: StopDetail) {
    private var answeredAt: Long? = null

    /**
     * One missed round keeps the last times; a pole silent for longer could not be asked.
     *
     * The reading is the one this route's row at the stop would show, which may be off another variant of
     * the same line.
     */
    fun report(live: LiveEtas, now: Long): EtaReport {
        val failed = live.failed.filter { it.stopId == record.poleId }
        if (failed.isEmpty()) answeredAt = now
        val eta = applyLiveEtasToStopDetail(place, live.etas).routes
            .find { it.stopId == record.poleId && it.route.id == record.routeId }?.eta
            ?.copy(stopId = record.poleId, routeId = record.routeId)
        val silent = answeredAt?.let { isOld(it, now) } ?: true
        return EtaReport(listOfNotNull(eta), failed.takeIf { it.isNotEmpty() && silent })
    }
}
