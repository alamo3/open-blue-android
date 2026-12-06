package io.github.alamo3.openblue.ui

import android.Manifest
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.rounded.Tune
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.alamo3.openblue.MainViewModel
import io.github.alamo3.openblue.api.Station
import io.github.alamo3.openblue.api.ChargerPrefs
import io.github.alamo3.openblue.api.distanceKm
import kotlin.math.roundToInt

/** Speed filters, applied here by charger power (the server's own speed filter isn't reliable). */
private enum class SpeedFilter(val code: String, val label: String, val keep: (Station) -> Boolean) {
    ALL("all", "All", { true }),
    DC("dc", "DC fast", { it.isDc }),
    L2("l2", "Level 2", { !it.isDc }),
    ;
    companion object {
        fun of(code: String) = entries.firstOrNull { it.code == code } ?: ALL
    }
}

private enum class SortOrder(val code: String, val label: String) {
    NEAR("near", "Nearest"),
    FAST("fast", "Fastest"),
    FREE("free", "Most free"),
    ;
    companion object {
        fun of(code: String) = entries.firstOrNull { it.code == code } ?: NEAR
    }
}

private val MIN_KW = listOf(0, 50, 100, 150)
private val RADII = listOf(0, 5, 15, 40, 80)

/** Power used for the minimum-power filter when a station doesn't say. */
private fun Station.powerGuess(): Double = maxKw ?: if (isDc) 50.0 else 7.0

/** The stations to list, filtered and sorted by [p], with distances from [from] where known. */
private fun arrange(all: List<Station>, p: ChargerPrefs, from: Pair<Double, Double>?): List<Pair<Station, Double?>> {
    val speed = SpeedFilter.of(p.speed)
    return all
        .filter { s ->
            speed.keep(s) &&
                (!p.freeOnly || (s.available ?: 0) > 0) &&
                (p.minKw == 0 || s.powerGuess() >= p.minKw) &&
                (s.network == null || s.network !in p.hiddenNetworks)
        }
        .map { s -> s to (from?.let { distanceKm(it.first, it.second, s.lat, s.lon) } ?: s.distanceKm) }
        .sortedWith(
            when (SortOrder.of(p.sort)) {
                SortOrder.NEAR -> compareBy<Pair<Station, Double?>> { it.second ?: Double.MAX_VALUE }
                SortOrder.FAST -> compareByDescending<Pair<Station, Double?>> { it.first.maxKw ?: 0.0 }.thenBy { it.second ?: Double.MAX_VALUE }
                SortOrder.FREE -> compareByDescending<Pair<Station, Double?>> { it.first.available ?: -1 }.thenBy { it.second ?: Double.MAX_VALUE }
            },
        )
}

/** How many filters differ from the defaults (sort and search area aside). */
private fun activeFilters(p: ChargerPrefs) =
    listOf(p.speed != "all", p.freeOnly, p.minKw > 0, p.hiddenNetworks.isNotEmpty(), p.radiusKm > 0).count { it }

/**
 * Public chargers near the phone (or the car, or wherever the map is moved to), from Hyundai's
 * charging service: a map with pins coloured by availability, and a list that can be sorted and
 * filtered. Tap one for its chargers, prices and directions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChargersScreen(vm: MainViewModel, onBack: () -> Unit) {
    LaunchedEffect(Unit) { vm.loadChargeService() }
    val scheme = MaterialTheme.colorScheme
    val prefs = vm.chargerPrefs
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<String?>(null) }
    var mapCentre by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var showFilters by remember { mutableStateOf(false) }
    /** The phone couldn't be found (no permission or no fix), so the car is used instead. */
    var phoneMissing by rememberSaveable { mutableStateOf(false) }
    val loc = vm.location
    val car = loc?.let { it.lat to it.lon }
    val listState = rememberLazyListState()

    fun searchNearCar() {
        if (car == null) vm.locate() else vm.searchStations(car.first, car.second)
    }
    fun searchNearPhone() {
        vm.locatePhone { at ->
            phoneMissing = at == null
            if (at != null) vm.searchStations(at.first, at.second) else searchNearCar()
        }
    }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) searchNearPhone() else { phoneMissing = true; searchNearCar() }
    }
    fun searchAroundOrigin() {
        mapCentre = null
        when {
            prefs.nearCar -> searchNearCar()
            vm.hasLocationPermission() -> searchNearPhone()
            else -> askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    // First search: around the phone, or the car if that's what was chosen last time.
    LaunchedEffect(Unit) { if (vm.stationsCenter == null) searchAroundOrigin() }
    // Searching near the car before it was located: search once it is.
    LaunchedEffect(car != null) {
        if (car != null && vm.stationsCenter == null && (prefs.nearCar || phoneMissing)) vm.searchStations(car.first, car.second)
    }

    val usingCar = prefs.nearCar || phoneMissing || vm.phoneAt == null
    val origin = if (usingCar) car else vm.phoneAt
    val shown = arrange(vm.stations, prefs, origin ?: vm.stationsCenter)
    val movedFar = mapCentre?.let { m -> vm.stationsCenter?.let { distanceKm(m.first, m.second, it.first, it.second) > 2.0 } } == true
    // Frame the car only when it's near what's shown, so a car at home doesn't zoom the map out.
    val carNearby = car != null && vm.stationsCenter?.let { distanceKm(car.first, car.second, it.first, it.second) < 20.0 } != false

    LaunchedEffect(selected) {
        val i = shown.indexOfFirst { it.first.id == selected }
        if (i >= 0) listState.animateScrollToItem(i)
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Find chargers", onBack)
        Box(Modifier.fillMaxWidth().height(300.dp)) {
            CarMap(
                car = loc?.let { MapCar(it.lat, it.lon, it.heading) },
                modifier = Modifier.fillMaxSize(),
                pins = shown.map { (s, _) -> MapPin(s.id, s.lat, s.lon, s.state) },
                selected = selected,
                fitKey = vm.stationsSearch to prefs.copy(sort = ""),
                onPin = { selected = it },
                onMoved = { la, lo -> mapCentre = la to lo },
                me = vm.phoneAt,
                frameCar = carNearby,
            )
            androidx.compose.animation.AnimatedVisibility(
                visible = movedFar && !vm.stationsLoading,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
            ) {
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(scheme.primary)
                        .pressable {
                            val c = mapCentre ?: return@pressable
                            mapCentre = null
                            vm.searchStations(c.first, c.second)
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, null, tint = scheme.onPrimary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Search this area", style = MaterialTheme.typography.labelLarge, color = scheme.onPrimary)
                }
            }
            if (vm.stationsLoading || vm.phoneLocating) {
                CircularProgressIndicator(Modifier.align(Alignment.Center).size(36.dp))
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OptionPill("Near me", !prefs.nearCar, {
                phoneMissing = false
                vm.updateChargerPrefs(prefs.copy(nearCar = false))
                if (vm.hasLocationPermission()) searchNearPhone()
                else askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            })
            OptionPill("Near car", prefs.nearCar, {
                vm.updateChargerPrefs(prefs.copy(nearCar = true))
                mapCentre = null
                searchNearCar()
            })
            Spacer(Modifier.weight(1f))
            val n = activeFilters(prefs)
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(if (n > 0) scheme.primary.copy(alpha = 0.14f) else scheme.surfaceContainerHigh)
                    .pressable { showFilters = true }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Tune, contentDescription = "Sort and filter", modifier = Modifier.size(18.dp))
                if (n > 0) {
                    Spacer(Modifier.width(6.dp))
                    Text("$n", style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                }
            }
        }
        Text(
            listOfNotNull(
                SortOrder.of(prefs.sort).label + " first",
                if (vm.stationsRadius > 0) "within ${vm.stationsRadius} km" else null,
                when {
                    !prefs.nearCar && phoneMissing -> "distances from the car (couldn't find your phone)"
                    usingCar && car != null -> "distances from the car"
                    origin != null -> "distances from you"
                    else -> null
                },
            ).joinToString(" · "),
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
        )
        Legend()

        when {
            vm.stationsError != null -> Message(vm.stationsError!!)
            vm.stationsCenter == null && shown.isEmpty() -> Message(
                when {
                    vm.phoneLocating -> "Finding your location…"
                    vm.progress != null -> "Finding the car…"
                    else -> "Locate the car, or allow location, to search for chargers."
                },
            )
            !vm.stationsLoading && shown.isEmpty() ->
                Message(
                    if (vm.stations.isEmpty()) "No chargers found within ${vm.stationsRadius} km."
                    else "None of the ${vm.stations.size} chargers within ${vm.stationsRadius} km match your filters.",
                )
        }

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(shown, key = { it.first.id }) { (s, km) ->
                StationRow(s, km, s.id == selected) {
                    selected = s.id
                    detail = s.id
                    vm.loadStation(s.id)
                }
            }
        }
    }

    if (showFilters) {
        ModalBottomSheet(
            onDismissRequest = { showFilters = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            FilterSheet(prefs, vm.stations.mapNotNull { it.network }.distinct().sortedBy { it.lowercase() }) { vm.updateChargerPrefs(it) }
        }
    }

    detail?.let { id ->
        val s = vm.stations.firstOrNull { it.id == id }
        if (s != null) {
            ModalBottomSheet(
                onDismissRequest = { detail = null; vm.clearOffer() },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            ) {
                StationDetail(vm, s, onStarted = { detail = null; onBack() })
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(p: ChargerPrefs, networks: List<String>, onChange: (ChargerPrefs) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 32.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Sort and filter", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            androidx.compose.material3.TextButton(
                onClick = { onChange(ChargerPrefs(nearCar = p.nearCar)) },
                enabled = p != ChargerPrefs(nearCar = p.nearCar),
            ) { Text("Reset") }
        }

        SectionTitle("Sort by")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SortOrder.entries.forEach { o -> OptionPill(o.label, p.sort == o.code, { onChange(p.copy(sort = o.code)) }) }
        }

        SectionTitle("Speed")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SpeedFilter.entries.forEach { f -> OptionPill(f.label, p.speed == f.code, { onChange(p.copy(speed = f.code)) }) }
        }

        SectionTitle("Minimum power")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MIN_KW.forEach { kw -> OptionPill(if (kw == 0) "Any" else "$kw kW+", p.minKw == kw, { onChange(p.copy(minKw = kw)) }) }
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 16.dp).clickable { onChange(p.copy(freeOnly = !p.freeOnly)) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Free now", style = MaterialTheme.typography.titleSmall)
                Text("Only stations with a charger free right now", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            androidx.compose.material3.Switch(checked = p.freeOnly, onCheckedChange = { onChange(p.copy(freeOnly = it)) })
        }

        SectionTitle("Search distance")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RADII.forEach { r -> OptionPill(if (r == 0) "Auto" else "$r km", p.radiusKm == r, { onChange(p.copy(radiusKm = r)) }) }
        }
        Text(
            "Auto starts at 5 km and widens until there are enough chargers to choose from.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )

        if (networks.isNotEmpty() || p.hiddenNetworks.isNotEmpty()) {
            SectionTitle("Networks")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (networks + p.hiddenNetworks).distinct().sortedBy { it.lowercase() }.forEach { n ->
                    val on = n !in p.hiddenNetworks
                    OptionPill(n, on, {
                        onChange(p.copy(hiddenNetworks = if (on) p.hiddenNetworks + n else p.hiddenNetworks - n))
                    })
                }
            }
            Text(
                "Tap a network to hide or show it.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun Legend() {
    val app = AppTheme.colors
    Row(Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        LegendDot(app.charge, "Free")
        LegendDot(app.heat, "Busy")
        LegendDot(Color(0xFF8A9199), "Unknown")
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Message(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )
}

private fun stateColor(s: Station, app: AppColors): Color = when (s.state) {
    0 -> app.charge
    1 -> app.heat
    else -> Color(0xFF8A9199)
}

@Composable
private fun StationRow(s: Station, km: Double?, selected: Boolean, onClick: () -> Unit) {
    val app = AppTheme.colors
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(scheme.surfaceContainerHigh)
            .border(if (selected) 2.dp else 1.dp, if (selected) scheme.primary else app.hairline, MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(stateColor(s, app)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Text(
                listOfNotNull(s.network, s.speedLabel, s.power).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
            s.availability?.let {
                Text(it, style = MaterialTheme.typography.labelMedium, color = stateColor(s, app), modifier = Modifier.padding(top = 2.dp))
            }
        }
        km?.let {
            Spacer(Modifier.width(8.dp))
            Text(formatKm(it), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
        }
    }
}

private fun formatKm(km: Double) = if (km < 1) "${(km * 1000).roundToInt()} m" else "%.1f km".format(km)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun StationDetail(vm: MainViewModel, s: Station, onStarted: () -> Unit) {
    val app = AppTheme.colors
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val activity = remember(context) {
        var c: android.content.Context? = context
        while (c is android.content.ContextWrapper && c !is androidx.fragment.app.FragmentActivity) c = c.baseContext
        c as? androidx.fragment.app.FragmentActivity
    }
    val canStart = vm.chargeService?.remoteStart != false
    var chosen by remember(s.id) { mutableStateOf<String?>(null) }
    var card by remember(s.id) { mutableStateOf(vm.savedCardId) }
    var agreed by remember(s.id) { mutableStateOf(false) }
    val offer = vm.offer?.takeIf { vm.offerFor == chosen }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 32.dp),
    ) {
        Text(s.name, style = MaterialTheme.typography.headlineSmall)
        listOfNotNull(s.network, s.address).forEach {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
        s.availability?.let {
            Text(it, style = MaterialTheme.typography.titleMedium, color = stateColor(s, app), modifier = Modifier.padding(top = 10.dp))
        }

        if (s.chargers.isNotEmpty()) {
            SectionTitle(if (canStart) "Choose a charger" else "Chargers")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                s.chargers.forEachIndexed { i, c ->
                    val id = c.id
                    val pickable = canStart && id != null
                    val isChosen = id != null && id == chosen
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .background(if (isChosen) scheme.primary.copy(alpha = 0.08f) else scheme.surfaceContainerHigh)
                            .border(if (isChosen) 2.dp else 1.dp, if (isChosen) scheme.primary else app.hairline, MaterialTheme.shapes.medium)
                            .let { m -> if (pickable) m.clickable { chosen = id; agreed = false; vm.loadOffer(s, c) } else m }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(c.reference ?: "Charger ${i + 1}", style = MaterialTheme.typography.titleSmall)
                            Text(
                                listOfNotNull(
                                    c.connectors.flatMap { it.types }.distinct().joinToString(", ").ifEmpty { null },
                                    c.maxKw?.let { "${it.roundToInt()} kW" },
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        c.status?.let { st ->
                            Text(
                                connectorStatus(st),
                                style = MaterialTheme.typography.labelLarge,
                                color = when (st.uppercase()) {
                                    "AVAILABLE" -> app.charge
                                    "CHARGING", "OCCUPIED", "BLOCKED", "RESERVED" -> app.heat
                                    else -> scheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
        }
        if (offer == null && chosen == null) {
            s.price?.let {
                SectionTitle("Price")
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
        }

        // Price and start, once a charger is chosen.
        if (chosen != null) {
            SectionTitle("Price")
            when {
                vm.offerLoading -> Text("Getting the price…", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                vm.offerError != null -> Text("Couldn't get the price: ${vm.offerError}", style = MaterialTheme.typography.bodyMedium, color = app.alert)
                offer != null -> {
                    val lines = offer.priceLines.ifEmpty { listOfNotNull(offer.price, s.price) }
                    lines.forEach { Text(it, style = MaterialTheme.typography.titleMedium) }
                    if (lines.isEmpty()) Text("The network didn't send a price.", style = MaterialTheme.typography.bodyMedium)
                    offer.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant) }

                    if (offer.cards.isNotEmpty()) {
                        SectionTitle("Pay with")
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val current = card?.takeIf { id -> offer.cards.any { it.id == id } } ?: offer.cards.first().id
                            offer.cards.forEach { c -> OptionPill(c.card.label, current == c.id, { card = c.id }) }
                        }
                    }

                    if (!offer.remoteStart) {
                        Text(
                            "This charger can't be started from the app. Use the charger's screen or the network's app.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = app.alert,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    } else {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 16.dp).clickable { agreed = !agreed },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.Checkbox(checked = agreed, onCheckedChange = { agreed = it })
                            Text(
                                "I agree to pay this price and to the charging network's terms",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Text(
                            "Plug the car in first. You'll confirm with your fingerprint or screen lock.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                        val enabled = agreed && !vm.sessionBusy && vm.session == null
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                                .clip(CircleShape)
                                .background(if (enabled) app.charge else app.charge.copy(alpha = 0.35f))
                                .pressable(enabled) {
                                    val charger = s.chargers.firstOrNull { it.id == chosen } ?: return@pressable
                                    val payWith = card?.takeIf { id -> offer.cards.any { it.id == id } } ?: offer.cards.firstOrNull()?.id
                                    val go = { vm.startCharge(s, charger, payWith, onStarted) }
                                    if (activity != null) activity.confirmIdentity("Start charging", "${s.name}, ${charger.reference ?: "charger"}") { go() } else go()
                                }
                                .padding(vertical = 14.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                when {
                                    vm.sessionBusy -> "Starting…"
                                    vm.session != null -> "A session is already running"
                                    else -> "Start charging"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                            )
                        }
                    }
                }
            }
        } else if (canStart && s.chargers.isNotEmpty()) {
            Text(
                "Pick a charger to see its price and start charging from here.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        } else if (s.chargers.isEmpty()) {
            Text(
                "Loading chargers…",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        Spacer(Modifier.height(20.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(scheme.surfaceContainerHigh)
                .pressable {
                    val gmaps = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${s.lat},${s.lon}&travelmode=driving"))
                        .setPackage("com.google.android.apps.maps")
                    val any = Intent(Intent.ACTION_VIEW, Uri.parse("geo:${s.lat},${s.lon}?q=${s.lat},${s.lon}(${Uri.encode(s.name)})"))
                    runCatching { context.startActivity(gmaps) }.onFailure { runCatching { context.startActivity(any) } }
                }
                .padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Directions, null, tint = scheme.onSurface, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Directions", style = MaterialTheme.typography.labelLarge, color = scheme.onSurface)
        }
    }
}

private fun connectorStatus(raw: String) = when (raw.uppercase()) {
    "AVAILABLE" -> "Free"
    "CHARGING", "OCCUPIED" -> "In use"
    "RESERVED" -> "Reserved"
    "BLOCKED" -> "Blocked"
    "OUTOFORDER", "OUT_OF_ORDER", "INOPERATIVE", "FAULTED" -> "Out of order"
    "UNKNOWN" -> "Unknown"
    else -> raw.lowercase().replaceFirstChar { it.uppercase() }
}
