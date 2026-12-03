package com.runmoni.app.sharing

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.runmoni.app.domain.Mercator
import com.runmoni.app.domain.RunShareRoutePoint
import com.runmoni.app.domain.TrackPoint
import com.runmoni.app.ui.OPEN_FREE_MAP_STYLE
import com.runmoni.app.ui.OpenFreeMapTransport
import java.io.IOException
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.log2
import kotlin.math.floor
import kotlin.math.pow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.Style
import org.maplibre.android.snapshotter.MapSnapshotter
import org.json.JSONArray
import org.json.JSONObject

internal class RunVideoMapUnavailableException(cause: Throwable? = null) :
    IOException("지도를 불러오지 못했어요. 연결 상태를 확인한 뒤 다시 시도해 주세요.", cause)

/** One North-up snapshot with MapLibre projection used for both map pixels and every recorded segment. */
internal class RunVideoMapLoader(context: Context) {
    private val app = context.applicationContext

    suspend fun load(segments: List<List<TrackPoint>>): RunVideoMap {
        var bitmap: Bitmap? = null
        var staging: File? = null
        var delivered = false
        try {
            val camera = cameraFor(segments)
            val map = withTimeoutOrNull(35_000L) {
                val http = withContext(Dispatchers.Main.immediate) {
                    MapLibre.getInstance(app)
                    OpenFreeMapTransport.configure(app)
                }
                val style = withContext(Dispatchers.IO) {
                    val folder = Files.createTempDirectory(app.cacheDir.toPath(), "run-video-map-").toFile()
                    staging = folder
                    coveredStyle(http, camera, folder)
                }
                withContext(Dispatchers.Main.immediate) { snapshot(camera, segments, style) { bitmap = it } }
            } ?: throw RunVideoMapUnavailableException()
            currentCoroutineContext().ensureActive()
            delivered = true
            return map
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unavailable: RunVideoMapUnavailableException) {
            throw unavailable
        } catch (failure: Exception) {
            throw RunVideoMapUnavailableException(failure)
        } catch (failure: LinkageError) {
            throw RunVideoMapUnavailableException(failure)
        } finally {
            if (!delivered) bitmap?.recycle()
            withContext(NonCancellable + Dispatchers.IO) { staging?.deleteRecursively() }
        }
    }

    private suspend fun snapshot(camera: CameraPosition, segments: List<List<TrackPoint>>, style: String,
        onBitmap: (Bitmap) -> Unit): RunVideoMap =
        suspendCancellableCoroutine { continuation ->
            val options = MapSnapshotter.Options(SnapshotSize, SnapshotSize)
                .withPixelRatio(1f)
                .withLocalIdeographFontFamily("sans-serif")
                .withStyleBuilder(Style.Builder().fromJson(style))
                .withCameraPosition(camera)
                .withLogo(false)
                .withAttribution(false)
            val snapshotter = MapSnapshotter(app, options)
            continuation.invokeOnCancellation {
                val main = Looper.getMainLooper()
                if (Looper.myLooper() == main) snapshotter.cancel()
                else Handler(main).post { snapshotter.cancel() }
            }
            if (!continuation.isActive) return@suspendCancellableCoroutine
            snapshotter.start({ snapshot ->
                val image = snapshot.bitmap
                if (!continuation.isActive) {
                    image.recycle()
                    return@start
                }
                onBitmap(image)
                try {
                    val attribution = snapshot.attributions.joinToString(" ")
                    check(listOf("OpenFreeMap", "OpenMapTiles", "OpenStreetMap").all { attribution.contains(it, ignoreCase = true) })
                    check(image.width == SnapshotSize && image.height == SnapshotSize)
                    val projected = segments.map { segment ->
                        segment.map { point ->
                            val pixel = snapshot.pixelForLatLng(LatLng(point.latitude, point.longitude))
                            val x = pixel.x / image.width
                            val y = pixel.y / image.height
                            check(x in 0f..1f && y in 0f..1f)
                            RunShareRoutePoint(x, y)
                        }
                    }
                    check(projected.any { segment -> segment.any { it != segment.first() } })
                    continuation.resume(RunVideoMap(image, Attribution, projected))
                } catch (failure: Exception) {
                    continuation.resumeWithException(RunVideoMapUnavailableException(failure))
                }
            }, { error ->
                if (continuation.isActive) continuation.resumeWithException(RunVideoMapUnavailableException(IOException(error)))
            })
        }

    private suspend fun coveredStyle(http: OkHttpClient, camera: CameraPosition, folder: File): String {
        val style = JSONObject(http.resource(OPEN_FREE_MAP_STYLE, JsonLimit).decodeToString())
        val sources = style.getJSONObject("sources")
        val vector = sources.getJSONObject("openmaptiles")
        check(vector.getString("type") == "vector")
        val tileset = JSONObject(http.resource(vector.getString("url"), JsonLimit).decodeToString())
        val tiles = tileset.getJSONArray("tiles")
        val template = tiles.getString(0)
        check(listOf("{z}", "{x}", "{y}").all { it in template } && tileset.optString("scheme", "xyz") == "xyz")
        val attribution = tileset.getString("attribution")
        check(listOf("OpenFreeMap", "OpenMapTiles", "OpenStreetMap").all { attribution.contains(it, ignoreCase = true) })
        val zoom = floor(camera.zoom).toInt().coerceIn(tileset.getInt("minzoom"), tileset.getInt("maxzoom"))
        check(zoom in 0..17)
        val tileCount = 1 shl zoom
        val radius = SnapshotSize / (2 * WorldTileSize * 2.0.pow(camera.zoom))
        val center = requireNotNull(camera.target)
        val x = Mercator.x(center.longitude)
        val y = Mercator.y(center.latitude)
        fun indices(value: Double) = floor((value - radius) * tileCount).toInt()..floor((value + radius) * tileCount).toInt()
        val xs = indices(x).map { Math.floorMod(it, tileCount) }.distinct()
        val ys = indices(y).filter { it in 0 until tileCount }
        check(xs.isNotEmpty() && ys.isNotEmpty() && xs.size * ys.size <= 16)
        coroutineScope {
            // OkHttp shares the app's existing four-request dispatcher and cache.
            xs.flatMap { tileX -> ys.map { tileY -> async {
                val url = template.replace("{z}", "$zoom").replace("{x}", "$tileX").replace("{y}", "$tileY")
                val bytes = http.resource(url, TileLimit)
                val target = File(folder, "$zoom/$tileX/$tileY.pbf")
                check(target.parentFile!!.mkdirs() || target.parentFile!!.isDirectory)
                target.writeBytes(bytes)
            } } }.awaitAll()
        }
        // A native snapshot accepts cached 404s as empty tiles. Render exactly the
        // successful provider responses instead, so required geography cannot go missing.
        vector.remove("url")
        vector.put("tiles", JSONArray().put("${Uri.fromFile(folder)}/{z}/{x}/{y}.pbf"))
            .put("minzoom", zoom).put("maxzoom", zoom).put("attribution", attribution)
        // Liberty's optional Natural Earth hillshade is visible only at world scale.
        // It adds texture, while the verified vector source supplies the geography.
        sources.remove("ne2_shaded")
        val layers = style.getJSONArray("layers")
        for (index in layers.length() - 1 downTo 0) {
            if (layers.getJSONObject(index).optString("source") == "ne2_shaded") layers.remove(index)
        }
        return style.toString()
    }

    private suspend fun OkHttpClient.resource(url: String, maxBytes: Long): ByteArray {
        val request = Request.Builder().url(url).build()
        check(request.url.isHttps && request.url.host == "tiles.openfreemap.org")
        return try {
            fetch(request, maxBytes)
        } catch (unreachable: IOException) {
            // A complete and sufficiently recent real cache is usable without a connection.
            val cache = CacheControl.Builder().onlyIfCached().maxStale(7, TimeUnit.DAYS).build()
            try { fetch(request.newBuilder().cacheControl(cache).build(), maxBytes) }
            catch (_: IOException) { throw unreachable }
        }
    }

    private suspend fun OkHttpClient.fetch(request: Request, maxBytes: Long): ByteArray =
        suspendCancellableCoroutine { continuation ->
            val requestCall = newCall(request)
            continuation.invokeOnCancellation { requestCall.cancel() }
            requestCall.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val bytes = response.use {
                            if (it.code != 200) throw IOException("Map resource unavailable (${it.code})")
                            val source = it.body?.source() ?: throw IOException("Map resource missing")
                            if (source.request(maxBytes + 1)) throw IOException("Map resource too large")
                            source.readByteArray().takeIf { data -> data.isNotEmpty() }
                                ?: throw IOException("Map resource empty")
                        }
                        if (continuation.isActive) continuation.resume(bytes)
                    } catch (failure: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(failure)
                    }
                }
            })
        }

    private fun cameraFor(segments: List<List<TrackPoint>>): CameraPosition {
        val points = segments.flatten()
        require(points.size in 2..1_024 && segments.all { it.size >= 2 })
        require(points.all { it.latitude in -Mercator.MAX_LATITUDE..Mercator.MAX_LATITUDE && it.longitude in -180.0..180.0 })
        val xs = points.map { Mercator.x(it.longitude) }.distinct().sorted()
        // Remove the empty longitude arc so a course that crosses the date line stays local.
        val gap = xs.indices.maxBy { index -> (if (index == xs.lastIndex) xs.first() + 1 else xs[index + 1]) - xs[index] }
        val west = xs[(gap + 1) % xs.size]
        val east = xs[gap].let { if (it < west) it + 1 else it }
        val ys = points.map { Mercator.y(it.latitude) }
        val north = ys.min()
        val south = ys.max()
        val span = maxOf(east - west, south - north)
        require(span > 0.0)
        val zoom = log2(RouteSpan / (WorldTileSize * span)).coerceIn(2.0, 17.0)
        val border = SnapshotSize / (2 * WorldTileSize * 2.0.pow(zoom))
        val centerY = ((north + south) / 2).coerceIn(border, 1 - border)
        return CameraPosition.Builder()
            .target(LatLng(Mercator.latitude(centerY), Mercator.longitude((west + east) / 2)))
            .zoom(zoom).bearing(0.0).tilt(0.0).build()
    }

    private companion object {
        const val SnapshotSize = 1_536
        const val RouteSpan = 760.0
        const val WorldTileSize = 512.0
        const val JsonLimit = 1_048_576L
        const val TileLimit = 2_097_152L
        const val Attribution = "OpenFreeMap · © OpenMapTiles · © OpenStreetMap contributors"
    }
}
