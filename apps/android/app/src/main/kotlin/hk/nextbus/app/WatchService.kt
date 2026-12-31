package hk.nextbus.app

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Resources
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import hk.nextbus.app.ui.RouteTap
import hk.nextbus.kernel.EtaLabelParts
import hk.nextbus.kernel.EtaReport
import hk.nextbus.kernel.FeedNoticeKind
import hk.nextbus.kernel.FeedTrouble
import hk.nextbus.kernel.Locale
import hk.nextbus.kernel.WATCH_TTL_MS
import hk.nextbus.kernel.WatchReadout
import hk.nextbus.kernel.WatchRecord
import hk.nextbus.kernel.WatchSubLineKind
import hk.nextbus.kernel.RouteVehicle
import hk.nextbus.kernel.WatchView
import hk.nextbus.kernel.routeVehicle
import hk.nextbus.kernel.WatchViewInput
import hk.nextbus.kernel.watchExpired
import hk.nextbus.kernel.watchView
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * Keeps asking the watched pole while the app is out of sight, and shows the answer as one ongoing
 * notification. [WatchStore] says what to watch; when that goes, so does this.
 */
class WatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val container get() = (application as NextBusApp).container
    private var running = false

    /** What the notification says now, so opening the app does not blank it. */
    @Volatile private var shown: Pair<WatchRecord, WatchView>? = null

    /** A phone in a pocket would otherwise sleep between rounds, and wake to an old time. */
    private val awake by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nextbus:watch")
            .apply { setReferenceCounted(false) }
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val record = intent?.getStringExtra(RECORD)?.let { Json.decodeFromString<WatchRecord>(it) }
        if (record == null) {
            scope.launch {
                container.watch.stop()
                stopSelf()
            }
            return START_NOT_STICKY
        }
        // Android allows a few seconds, and reading the store may take them.
        val known = shown?.takeIf { (of, _) -> of.poleId == record.poleId && of.routeId == record.routeId }
        ServiceCompat.startForeground(
            this, ID, notification(record, known?.second ?: view(record, null)),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        awake.acquire(WATCH_TTL_MS)
        if (!running) {
            running = true
            scope.launch {
                container.watch.record.collectLatest { if (it == null) stopSelf() else follow(it) }
            }
        }
        return START_REDELIVER_INTENT
    }

    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        scope.cancel()
        if (awake.isHeld) awake.release()
        super.onDestroy()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun follow(record: WatchRecord) {
        val data = container.data.await()
        val place = data.store.stop(record.poleId) ?: return container.watch.stop()
        val pole = WatchedPole(record, place)
        container.online
            .polling {
                screenOn(this).flatMapLatest { on ->
                    data.etas.watch(listOf(record.poleId), if (on) 30.seconds else 60.seconds)
                }
            }
            .collect { live ->
                val now = System.currentTimeMillis()
                if (watchExpired(record, now)) return@collect container.watch.stop()
                show(record, view(record, pole.report(live, now), now))
            }
    }

    private fun view(record: WatchRecord, report: EtaReport?, now: Long = System.currentTimeMillis()) = watchView(
        WatchViewInput(
            watch = record,
            report = report,
            now = now,
            locale = Locale(getString(R.string.localeTag)),
            online = container.online.value,
            trouble = FeedTrouble.NONE,
        ),
    )

    private fun show(record: WatchRecord, view: WatchView) {
        shown = record to view
        val manager = NotificationManagerCompat.from(this)
        // The rider can turn notifications off while one is up.
        if (manager.areNotificationsEnabled()) {
            try {
                manager.notify(ID, notification(record, view))
            } catch (e: SecurityException) {
                Log.w("WatchService", "cannot post", e)
            }
        }
    }

    private fun notification(record: WatchRecord, view: WatchView): Notification {
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(getString(R.string.watchChannel))
                .build(),
        )
        val text = resources.watchText(view)
        val stop = PendingIntent.getService(
            this, 0, Intent(this, WatchService::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(if (routeVehicle(record.operator) == RouteVehicle.MINIBUS) R.drawable.ic_minibus else R.drawable.ic_bus)
            .setContentTitle(text.title)
            .setContentText(text.line)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.line))
            .setSubText(view.stop.label)
            .setShortCriticalText(text.chip)
            .setRequestPromotedOngoing(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open(record))
            .setDeleteIntent(stop)
            .addAction(0, getString(R.string.stopWatching), stop)
            .build()
    }

    private fun open(record: WatchRecord): PendingIntent {
        val tap = RouteTap(record.routeId, record.poleId, record.operator, record.routeNo)
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.ROUTE, Json.encodeToString(tap))
        return PendingIntent.getActivity(
            this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    companion object {
        const val CHANNEL = "watch"
        private const val ID = 1
        private const val RECORD = "record"

        /** Again for a watch already running does no harm. Without a record it stops. */
        fun start(context: Context, record: WatchRecord) {
            val intent = Intent(context, WatchService::class.java).putExtra(RECORD, Json.encodeToString(record))
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: IllegalStateException) {
                // The app left the screen first. It starts again when the app is next opened.
                if (Build.VERSION.SDK_INT < 31 || e !is ForegroundServiceStartNotAllowedException) throw e
                Log.w("WatchService", "not started from the background", e)
            }
        }
    }
}

private class WatchText(val title: String, val line: String, val chip: String)

private fun Resources.watchText(view: WatchView): WatchText {
    val reading = view.readout as? WatchReadout.Reading
    val said = when {
        view.readout == WatchReadout.Pending -> getString(R.string.loadingTimes)
        view.subLine.kind == WatchSubLineKind.OFFLINE ->
            getString(if (reading != null) R.string.watchOffline else R.string.etasUnavailable)
        view.subLine.kind == WatchSubLineKind.UNAVAILABLE -> getString(R.string.etasUnavailable)
        view.subLine.kind == WatchSubLineKind.NO_SERVICE -> getString(R.string.nothingDue)
        view.subLine.kind == WatchSubLineKind.SCHEDULED -> getString(R.string.watchScheduled)
        view.notice.kind == FeedNoticeKind.LAST_UPDATED -> getString(R.string.feedLastUpdated, view.notice.at)
        else -> null
    }
    val times = view.arrivals.mapNotNull { it.label.text() }
    val towards = "→ ${view.destination}"
    return WatchText(
        title = (listOf(view.routeNo) + if (reading == null) emptyList() else times).joinToString(" · "),
        line = listOfNotNull(said, towards).joinToString(" · "),
        chip = times.firstOrNull().takeIf { reading != null } ?: view.routeNo,
    )
}

private fun EtaLabelParts.text(): String? = when (this) {
    is EtaLabelParts.Mins -> "$value $unit"
    is EtaLabelParts.Due -> label
    else -> null
}

private fun screenOn(context: Context): Flow<Boolean> = callbackFlow {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            trySend(intent.action == Intent.ACTION_SCREEN_ON)
        }
    }
    val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
    ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    trySend(context.getSystemService(PowerManager::class.java).isInteractive)
    awaitClose { context.unregisterReceiver(receiver) }
}.conflate().distinctUntilChanged()
