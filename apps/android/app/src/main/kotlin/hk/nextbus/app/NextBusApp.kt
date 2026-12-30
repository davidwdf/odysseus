package hk.nextbus.app

import android.app.Application
import android.content.Context
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import hk.nextbus.data.EtaRepository
import hk.nextbus.data.MapSource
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
        val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        val file = installDataset(context.noBackupFilesDir, "$version") { context.assets.open("nextbus.db") }
        val store = StaticStore(BundledSQLiteDriver(), file.path)
        Data(store, EtaRepository(store) { Locale(context.getString(R.string.localeTag)) })
    }

    /** Read on the first search, then kept: it is about 13,000 rows. */
    val searchIndex: Deferred<SearchIndex> = scope.async(start = CoroutineStart.LAZY) { data.await().store.searchIndex() }

    val favourites = FavouriteStore(context)
    val recentRoutes = RecentStore(context, "recentRoutes")
    val recentStops = RecentStore(context, "recentStops")
    val watch = WatchStore(context)
    val location = LocationSource(context)
    val maps = MapSource(context.cacheDir.resolve("map"))
    val tiles = Tiles(maps)
    val online = online(context, scope)
}
