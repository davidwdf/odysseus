package hk.nextbus.app

import android.app.Application
import android.content.Context
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import hk.nextbus.data.EtaRepository
import hk.nextbus.data.MapStore
import hk.nextbus.data.RouteLines
import hk.nextbus.data.StaticStore
import hk.nextbus.data.installDataset
import hk.nextbus.kernel.Locale
import hk.nextbus.kernel.SearchIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

class NextBusApp : Application() {
    lateinit var container: Container
        private set

    override fun onCreate() {
        super.onCreate()
        container = Container(this)
    }
}

/** Everything that lives as long as the process. */
class Container(context: Context) {
    class Data(val store: StaticStore, val etas: EtaRepository)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Ready once the bundled dataset is a file: at once, except on the first run of a new version. */
    val data: Deferred<Data> = scope.async {
        val store = StaticStore(BundledSQLiteDriver(), bundled(context, "nextbus"))
        Data(store, EtaRepository(store) { Locale(context.getString(R.string.localeTag)) })
    }

    private val map: Deferred<MapStore> = scope.async(start = CoroutineStart.LAZY) {
        MapStore(BundledSQLiteDriver(), bundled(context, "map"))
    }

    /** Where a bundled database is as a file. */
    private suspend fun bundled(context: Context, name: String): String {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        return installDataset(context.noBackupFilesDir, name, "$version") { context.assets.open("$name.db") }.path
    }

    /** Read on the first search, then kept: it is about 13,000 rows. */
    val searchIndex: Deferred<SearchIndex> = scope.async(start = CoroutineStart.LAZY) { data.await().store.searchIndex() }

    val favourites = FavouriteStore(context)
    val recentRoutes = RecentStore(context, "recentRoutes")
    val recentStops = RecentStore(context, "recentStops")
    val watch = WatchStore(context)
    val look = LookStore(context, scope)
    val location = LocationSource(context)
    val lines = RouteLines(context.cacheDir.resolve("lines"))
    val tiles = Tiles(map)
    val online = online(context, scope)

    fun toggleTag(favourite: String, tag: String) = scope.launch { favourites.toggleTag(favourite, tag) }.let {}

    /** Forgets everything the rider has told the app. How it looks stays. */
    fun clearRider() = scope.launch {
        watch.stop()
        favourites.clear()
        recentRoutes.clear()
        recentStops.clear()
    }
}
