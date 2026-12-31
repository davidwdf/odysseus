package hk.nextbus.data

import hk.nextbus.kernel.KernelJson
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.PathPoint
import hk.nextbus.kernel.RouteDetail
import hk.nextbus.kernel.RoutePathCandidate
import hk.nextbus.kernel.RoutePathMatch
import hk.nextbus.kernel.resolveRoutePath
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.intOrNull
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Route lines from the Transport Department, asked for when a route is opened. Its licence allows keeping
 * copies, so a line seen once still draws with no signal.
 */
class RouteLines internal constructor(cacheDir: File, private val survey: String) {
    constructor(cacheDir: File) : this(cacheDir, "https://portal.csdi.gov.hk/server/rest/services/common")

    private val http by lazy {
        OkHttpClient.Builder()
            .callTimeout(12.seconds.toJavaDuration())
            .cache(Cache(cacheDir, CACHE_BYTES))
            // Their own headers forbid using an old copy when the network fails.
            .addNetworkInterceptor { chain ->
                val answer = chain.proceed(chain.request())
                if (!answer.isSuccessful) answer
                else answer.newBuilder().removeHeader("Pragma")
                    .header("Cache-Control", "max-age=${KEEP.inWholeSeconds}").build()
            }
            .build()
    }

    /**
     * The road a route follows, or null when the survey has no line that fits: about 7% of routes, and not
     * an error. Throws [IOException] when it could not ask.
     */
    suspend fun routeLine(detail: RouteDetail, surveyId: String?): List<PathPoint>? {
        val route = detail.route
        val minibus = route.operator == OperatorId.GMB
        val byId = surveyId?.let { candidates(minibus, "ROUTE_ID=$it", RoutePathMatch.GTFS_ID) }.orEmpty()
        val found = byId.ifEmpty {
            val field = if (minibus) "ROUTE_NAME" else "ROUTE_NAMEE"
            candidates(minibus, "$field='${route.routeNo.replace("'", "''")}'", RoutePathMatch.ROUTE_NUMBER)
        }
        return withContext(Dispatchers.Default) {
            resolveRoutePath(detail.stops.map { it.stop.location }, found)?.path
        }
    }

    private suspend fun candidates(minibus: Boolean, where: String, matchedBy: RoutePathMatch): List<RoutePathCandidate> {
        val set = if (minibus) "td_rcd_1697082463580_57453" else "td_rcd_1638844988873_41214"
        val url = "$survey/$set/FeatureServer/0/query".toHttpUrl().newBuilder()
            .addQueryParameter("where", where)
            .addQueryParameter("outFields", "ROUTE_ID,ROUTE_SEQ")
            .addQueryParameter("returnGeometry", "true")
            .addQueryParameter("outSR", "4326")
            .addQueryParameter("f", "geojson")
            .build()
        val body = get("$url").decodeToString()
        val features = try {
            KernelJson.decodeFromString<Features>(body).features
        } catch (e: SerializationException) {
            throw IOException("unreadable route lines", e)
        }
        return features.mapNotNull { feature ->
            val line = buildList { feature.geometry?.get("coordinates")?.let { points(it) } }
            if (line.size < 2) return@mapNotNull null
            val about = feature.properties.orEmpty()
            RoutePathCandidate(
                id = (about["ROUTE_ID"] as? JsonPrimitive)?.content ?: "unknown",
                seq = (about["ROUTE_SEQ"] as? JsonPrimitive)?.intOrNull,
                matchedBy = matchedBy,
                line = line,
            )
        }
    }

    /** The network, or the copy we hold when that fails. */
    private suspend fun get(url: String): ByteArray {
        val request = Request.Builder().url(url).build()
        return try {
            http.newCall(request).body()
        } catch (e: IOException) {
            val held = CacheControl.Builder().onlyIfCached().maxStale(Int.MAX_VALUE, TimeUnit.SECONDS).build()
            // Not queued: behind other calls to a server that is down, it would wait for each to time out.
            withContext(Dispatchers.IO) {
                http.newCall(request.newBuilder().cacheControl(held).build()).execute()
                    .use { if (it.isSuccessful) it.body.bytes() else throw e }
            }
        }
    }

    private companion object {
        const val CACHE_BYTES = 20L * 1024 * 1024
        val KEEP = 7.days
    }
}

@Serializable
private class Features(val features: List<Feature> = emptyList())

@Serializable
private class Feature(val properties: JsonObject? = null, val geometry: JsonObject? = null)

/** A line comes whole, or in the pieces it was surveyed in. Both become one run of points. */
private fun MutableList<PathPoint>.points(node: JsonElement) {
    if (node !is JsonArray) return
    val lng = node.getOrNull(0) as? JsonPrimitive
    val lat = node.getOrNull(1) as? JsonPrimitive
    if (lng != null && lat != null) add(PathPoint(lng.double, lat.double))
    else node.forEach { points(it) }
}
