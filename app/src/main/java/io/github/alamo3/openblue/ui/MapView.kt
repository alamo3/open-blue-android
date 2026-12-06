package io.github.alamo3.openblue.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.alamo3.openblue.R
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

/** Free vector maps from OpenStreetMap data (openfreemap.org); no account or key needed. */
private const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/positron"
private const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"

/** A spot on the map, drawn as the car seen from above, pointing along [heading]. */
data class MapCar(val lat: Double, val lon: Double, val heading: Double?)

/** A pin. [state]: 0 = chargers free, 1 = all busy, 2 = unknown or out of order, 3 = destination. */
data class MapPin(val id: String, val lat: Double, val lon: Double, val state: Int)

/**
 * An embedded map (MapLibre with OpenFreeMap tiles) showing the car and, optionally, charging
 * stations. Follows the app's light or dark theme. Shows a plain placeholder where the map can't
 * run (screenshot tests, or if MapLibre fails to start).
 *
 * [fitKey] changes whenever the camera should reframe around the car and [pins]; [onMoved] gets
 * the centre after the user pans.
 */
@Composable
fun CarMap(
    car: MapCar?,
    modifier: Modifier = Modifier,
    pins: List<MapPin> = emptyList(),
    selected: String? = null,
    fitKey: Any? = null,
    onPin: (String) -> Unit = {},
    onMoved: ((Double, Double) -> Unit)? = null,
    /** A route to draw: stretches of (traffic code, points). */
    line: List<Pair<Int, List<Pair<Double, Double>>>> = emptyList(),
    /** The phone's position, drawn as a dot. */
    me: Pair<Double, Double>? = null,
    /** Include the car when framing the map (off when it's far from what's being looked at). */
    frameCar: Boolean = true,
) {
    if (LocalInspectionMode.current) {
        MapPlaceholder(modifier)
        return
    }
    LiveCarMap(car, modifier, pins, selected, fitKey, onPin, onMoved, line, me, frameCar)
}

@Composable
private fun MapPlaceholder(modifier: Modifier) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Map, contentDescription = "Map", tint = MaterialTheme.colorScheme.outline)
    }
}

/** Kept apart from [CarMap] so the screenshot renderer never loads MapLibre's classes. */
@Composable
private fun LiveCarMap(
    car: MapCar?,
    modifier: Modifier,
    pins: List<MapPin>,
    selected: String?,
    fitKey: Any?,
    onPin: (String) -> Unit,
    onMoved: ((Double, Double) -> Unit)?,
    line: List<Pair<Int, List<Pair<Double, Double>>>>,
    me: Pair<Double, Double>?,
    frameCar: Boolean,
) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colors = AppTheme.colors
    val state = MapState(car, pins, selected, fitKey, line, me, frameCar)
    val current by rememberUpdatedState(state)
    val pinClick by rememberUpdatedState(onPin)
    val moved by rememberUpdatedState(onMoved)
    val palette = intArrayOf(
        colors.charge.toArgb(), colors.heat.toArgb(), Color(0xFF8A9199).toArgb(),
        MaterialTheme.colorScheme.primary.toArgb(), colors.cool.toArgb(), colors.alert.toArgb(),
    )
    // MapLibre is native code; if it can't start (or in the screenshot renderer), show a placeholder.
    val holder = remember {
        runCatching { MapHolder(context, palette, { pinClick(it) }, { la, lo -> moved?.invoke(la, lo) }) }
            .onFailure { android.util.Log.w("OpenBlue", "Map unavailable", it) }
            .getOrNull()
    }
    if (holder == null) {
        MapPlaceholder(modifier)
        return
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> holder.view.onStart()
                Lifecycle.Event.ON_RESUME -> holder.view.onResume()
                Lifecycle.Event.ON_PAUSE -> holder.view.onPause()
                Lifecycle.Event.ON_STOP -> holder.view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            holder.stop()
            holder.view.onPause()
            holder.view.onStop()
            holder.view.onDestroy()
        }
    }

    AndroidView(
        factory = { holder.view.also { holder.load(if (dark) STYLE_DARK else STYLE_LIGHT) { holder.show(current) } } },
        update = { holder.show(current) },
        modifier = modifier,
    )
}

private data class MapState(
    val car: MapCar?,
    val pins: List<MapPin>,
    val selected: String?,
    val fitKey: Any?,
    val line: List<Pair<Int, List<Pair<Double, Double>>>> = emptyList(),
    val me: Pair<Double, Double>? = null,
    val frameCar: Boolean = true,
)

/** Owns the MapLibre view, its style, the car marker and the station pins. */
private class MapHolder(
    context: Context,
    private val palette: IntArray,
    private val onPin: (String) -> Unit,
    private val onMoved: (Double, Double) -> Unit,
) {
    val view: MapView
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var shown: MapState? = null
    private var userMoved = false
    private val carIcon: Bitmap = carIcon(context, palette[4])
    private var pulse: android.animation.ValueAnimator? = null

    init {
        MapLibre.getInstance(context)
        view = MapView(context)
        view.onCreate(null)
    }

    fun load(url: String, onReady: () -> Unit) {
        view.getMapAsync { m ->
            map = m
            m.uiSettings.isTiltGesturesEnabled = false
            m.addOnMapClickListener { point ->
                val screen = m.projection.toScreenLocation(point)
                val hit = m.queryRenderedFeatures(screen, "pins").firstOrNull()?.getStringProperty("id")
                if (hit != null) onPin(hit)
                hit != null
            }
            m.addOnCameraMoveStartedListener { reason ->
                userMoved = reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE
            }
            m.addOnCameraIdleListener {
                if (userMoved) {
                    userMoved = false
                    m.cameraPosition.target?.let { onMoved(it.latitude, it.longitude) }
                }
            }
            fun apply(u: String) {
                m.setStyle(Style.Builder().fromUri(u)) { s ->
                    style = s
                    s.addImage(CAR_IMAGE, carIcon)
                    // Route line: blue, amber or red by traffic, under everything else.
                    s.addSource(GeoJsonSource("route"))
                    s.addLayer(
                        org.maplibre.android.style.layers.LineLayer("route-casing", "route").withProperties(
                            PropertyFactory.lineColor(android.graphics.Color.WHITE),
                            PropertyFactory.lineWidth(9f),
                            PropertyFactory.lineCap("round"),
                            PropertyFactory.lineJoin("round"),
                        ),
                    )
                    s.addLayer(
                        org.maplibre.android.style.layers.LineLayer("route", "route").withProperties(
                            PropertyFactory.lineColor(
                                Expression.match(
                                    Expression.get("traffic"),
                                    Expression.color(palette[4]),
                                    Expression.stop(2, Expression.color(palette[1])),
                                    Expression.stop(3, Expression.color(palette[5])),
                                ),
                            ),
                            PropertyFactory.lineWidth(5.5f),
                            PropertyFactory.lineCap("round"),
                            PropertyFactory.lineJoin("round"),
                        ),
                    )
                    s.addSource(GeoJsonSource("pins"))
                    s.addLayer(
                        CircleLayer("pins", "pins").withProperties(
                            PropertyFactory.circleColor(
                                Expression.match(
                                    Expression.get("state"),
                                    Expression.color(palette[2]),
                                    Expression.stop(0, Expression.color(palette[0])),
                                    Expression.stop(1, Expression.color(palette[1])),
                                    Expression.stop(3, Expression.color(palette[3])),
                                ),
                            ),
                            PropertyFactory.circleRadius(Expression.switchCase(Expression.get("selected"), Expression.literal(11f), Expression.literal(7.5f))),
                            PropertyFactory.circleStrokeColor(android.graphics.Color.WHITE),
                            PropertyFactory.circleStrokeWidth(Expression.switchCase(Expression.get("selected"), Expression.literal(3.5f), Expression.literal(2f))),
                        ),
                    )
                    // The phone: a blue dot with a white ring.
                    s.addSource(GeoJsonSource("ob-me"))
                    s.addLayer(
                        CircleLayer("ob-me", "ob-me").withProperties(
                            PropertyFactory.circleColor(palette[3]),
                            PropertyFactory.circleRadius(7f),
                            PropertyFactory.circleStrokeColor(android.graphics.Color.WHITE),
                            PropertyFactory.circleStrokeWidth(3f),
                        ),
                    )
                    s.addSource(GeoJsonSource("ob-car"))
                    // A ring that keeps rippling out from the car, so it's easy to spot.
                    s.addLayer(
                        CircleLayer("ob-car-pulse", "ob-car").withProperties(
                            PropertyFactory.circleColor(palette[4]),
                            PropertyFactory.circleRadius(PULSE_FROM),
                            PropertyFactory.circleOpacity(0.5f),
                            PropertyFactory.circlePitchAlignment("map"),
                        ),
                    )
                    s.addLayer(
                        SymbolLayer("ob-car", "ob-car").withProperties(
                            PropertyFactory.iconImage(CAR_IMAGE),
                            PropertyFactory.iconAllowOverlap(true),
                            PropertyFactory.iconIgnorePlacement(true),
                            PropertyFactory.iconRotationAlignment("map"),
                        ),
                    )
                    startPulse(s)
                    shown = null
                    onReady()
                }
            }
            // If the dark style isn't available, fall back to the light one (once).
            var fellBack = url == STYLE_LIGHT
            view.addOnDidFailLoadingMapListener {
                if (!fellBack) {
                    fellBack = true
                    apply(STYLE_LIGHT)
                }
            }
            apply(url)
        }
    }

    fun show(next: MapState) {
        val m = map ?: return
        val s = style ?: return
        val prev = shown
        if (next == prev) return
        shown = next

        val car = next.car
        if (car != prev?.car) {
            s.getSourceAs<GeoJsonSource>("ob-car")?.setGeoJson(
                if (car == null) FeatureCollection.fromFeatures(emptyList()) else FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(car.lon, car.lat))),
            )
            (s.getLayer("ob-car") as? SymbolLayer)?.setProperties(PropertyFactory.iconRotate((car?.heading ?: 0.0).toFloat()))
        }
        if (next.me != prev?.me) {
            val me = next.me
            s.getSourceAs<GeoJsonSource>("ob-me")?.setGeoJson(
                if (me == null) FeatureCollection.fromFeatures(emptyList()) else FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(me.second, me.first))),
            )
        }
        if (next.pins != prev?.pins || next.selected != prev?.selected) {
            s.getSourceAs<GeoJsonSource>("pins")?.setGeoJson(
                FeatureCollection.fromFeatures(
                    next.pins.map { p ->
                        Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply {
                            addStringProperty("id", p.id)
                            addNumberProperty("state", p.state)
                            addBooleanProperty("selected", p.id == next.selected)
                        }
                    },
                ),
            )
        }

        if (next.line != prev?.line) {
            s.getSourceAs<GeoJsonSource>("route")?.setGeoJson(
                FeatureCollection.fromFeatures(
                    next.line.filter { it.second.size >= 2 }.map { (traffic, pts) ->
                        Feature.fromGeometry(org.maplibre.geojson.LineString.fromLngLats(pts.map { Point.fromLngLat(it.second, it.first) })).apply {
                            addNumberProperty("traffic", traffic)
                        }
                    },
                ),
            )
        }

        // Camera: frame the car and pins on first show and whenever fitKey changes;
        // otherwise only follow the car if it moved, and centre a newly selected pin.
        val reframe = prev == null || next.fitKey != prev.fitKey
        val points = buildList {
            if (next.frameCar) car?.let { add(LatLng(it.lat, it.lon)) }
            next.me?.let { add(LatLng(it.first, it.second)) }
            next.pins.forEach { add(LatLng(it.lat, it.lon)) }
            next.line.forEach { (_, pts) -> pts.forEach { add(LatLng(it.first, it.second)) } }
        }
        when {
            reframe && points.size >= 2 -> {
                val bounds = LatLngBounds.Builder().includes(points).build()
                val pad = (48 * view.resources.displayMetrics.density).toInt()
                if (prev == null) m.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, pad))
                else m.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, pad), 600)
            }
            reframe && points.size == 1 -> {
                val camera = CameraPosition.Builder().target(points[0]).zoom(16.5).build()
                if (prev == null) m.cameraPosition = camera else m.animateCamera(CameraUpdateFactory.newCameraPosition(camera), 600)
            }
            next.selected != null && next.selected != prev?.selected -> {
                next.pins.firstOrNull { it.id == next.selected }?.let {
                    m.animateCamera(CameraUpdateFactory.newLatLng(LatLng(it.lat, it.lon)), 400)
                }
            }
            car != null && car != prev?.car && next.pins.isEmpty() -> {
                m.animateCamera(CameraUpdateFactory.newLatLng(LatLng(car.lat, car.lon)), 600)
            }
        }
    }

    private fun startPulse(s: Style) {
        pulse?.cancel()
        val layer = s.getLayer("ob-car-pulse") as? CircleLayer ?: return
        pulse = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1800
            repeatCount = android.animation.ValueAnimator.INFINITE
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { a ->
                val t = a.animatedValue as Float
                runCatching {
                    layer.setProperties(
                        PropertyFactory.circleRadius(PULSE_FROM + (PULSE_TO - PULSE_FROM) * t),
                        PropertyFactory.circleOpacity(0.45f * (1 - t)),
                    )
                }
            }
            start()
        }
    }

    /** Stops the marker's ripple (the map is going away). */
    fun stop() {
        pulse?.cancel()
        pulse = null
    }

    companion object {
        /** Not just "car": the map style's own icon set has one by that name, and it wins. */
        private const val CAR_IMAGE = "openblue-car-marker"
        private const val PULSE_FROM = 22f
        private const val PULSE_TO = 52f

        /**
         * The car seen from above (nose up, so it can be turned to its heading) on a tinted disc
         * with a white rim: easy to pick out on a light or dark map.
         */
        fun carIcon(context: Context, accent: Int): Bitmap {
            val density = context.resources.displayMetrics.density
            val size = (64 * density).toInt()
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            out.density = context.resources.displayMetrics.densityDpi
            val c = Canvas(out)
            val mid = size / 2f
            val disc = 22 * density
            val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x55000000
                maskFilter = android.graphics.BlurMaskFilter(4 * density, android.graphics.BlurMaskFilter.Blur.NORMAL)
            }
            c.drawCircle(mid, mid + 1.5f * density, disc, shadow)
            c.drawCircle(mid, mid, disc, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })
            c.drawCircle(mid, mid, disc, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 2.5f * density; color = android.graphics.Color.WHITE
            })
            // The car, a little longer than the disc so its nose and tail show which way it faces.
            val src = BitmapFactory.decodeResource(context.resources, CarBody.current(context).top)
            val h = 52 * density
            val w = src.width * h / src.height
            val dst = android.graphics.RectF(mid - w / 2, mid - h / 2, mid + w / 2, mid + h / 2)
            c.drawRoundRect(android.graphics.RectF(dst.left + density, dst.top + 2 * density, dst.right - density, dst.bottom + 2 * density), w / 3, w / 3, shadow)
            c.drawBitmap(src, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            return out
        }
    }
}
