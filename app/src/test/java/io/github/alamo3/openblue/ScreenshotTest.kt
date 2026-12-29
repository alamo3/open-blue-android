package io.github.alamo3.openblue

import android.app.Application
import android.content.SharedPreferences
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.app.ActivityOptionsCompat
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import io.github.alamo3.openblue.ui.CarCamera
import io.github.alamo3.openblue.ui.ChargingScreen
import io.github.alamo3.openblue.ui.ChargersScreen
import io.github.alamo3.openblue.ui.ChargeHistoryScreen
import io.github.alamo3.openblue.ui.CarEffects
import io.github.alamo3.openblue.ui.ClimateFx
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import io.github.alamo3.openblue.api.ClimateSettings
import io.github.alamo3.openblue.api.VehicleCaps
import io.github.alamo3.openblue.api.VehicleInfo
import io.github.alamo3.openblue.data.SecureStore
import io.github.alamo3.openblue.ui.CameraScreen
import io.github.alamo3.openblue.ui.ClimateScreen
import io.github.alamo3.openblue.ui.CommandStrip
import io.github.alamo3.openblue.ui.DebugOverlay
import io.github.alamo3.openblue.ui.HomeScreen
import io.github.alamo3.openblue.ui.LocationScreen
import io.github.alamo3.openblue.ui.LoginScreen
import io.github.alamo3.openblue.ui.OpenBlueTheme
import io.github.alamo3.openblue.ui.SettingsScreen
import io.github.alamo3.openblue.ui.TripScreen
import io.github.alamo3.openblue.ui.VehicleScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Renders every screen from made-up demo data (no real account or vehicle details),
 * in light and dark. CI publishes the PNGs to the `screenshots` branch for review.
 */
@RunWith(Parameterized::class)
class ScreenshotTest(private val night: Boolean) {

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun modes() = listOf(arrayOf<Any>(false), arrayOf<Any>(true))
    }

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(nightMode = if (night) NightMode.NIGHT else NightMode.NOTNIGHT),
        theme = "android:Theme.Material.NoActionBar",
        maxPercentDifference = 1.0,
    )

    private fun demoVm(signedIn: Boolean = true, carName: String = "My IONIQ 5"): MainViewModel {
        val store = SecureStore(MemoryPrefs())
        if (signedIn) {
            store.username = "driver@example.com"
            store.password = "x"
            store.pin = "0000"
            store.vehicle = VehicleInfo("demo", carName, "IONIQ 5 EV", "2027", "KM8DEMO0000000000", "E")
            store.caps = VehicleCaps(
                genType = "G3", hvacTempType = 1, strgWhlHeatingOption = 2,
                seatOptions = listOf(6, 6, 1, 1), trim = "Ultimate", odometer = 1234.0, odometerUnit = 1, hasSvm = true,
            )
            store.cachedStatus = DEMO_STATUS
            store.lastClimate = ClimateSettings(tempC = 22.0, driverSeat = 8, passengerSeat = 3, heating = 1, durationMin = 15)
            store.localPresets = listOf(
                ClimateSettings(name = "Winter morning", tempC = 24.0, defrost = true, heating = 1, driverSeat = 8, durationMin = 20),
                ClimateSettings(name = "Summer", tempC = 19.0, driverSeat = 5, passengerSeat = 5, durationMin = 10),
            )
        }
        return MainViewModel(Application(), store, online = false)
    }

    private fun shot(name: String? = null, content: @Composable () -> Unit) = paparazzi.snapshot(name = name) {
        OpenBlueTheme {
            Surface(color = MaterialTheme.colorScheme.background) { content() }
        }
    }

    @Test fun home() = demoVm().let { vm -> vm.showDemoWeather(8.0); shot { HomeScreen(vm, open = {}, onUnlock = {}) } }
    /** Another car: the crossover stand-in, with climate on. */
    @Test fun homeStandIn() = demoVm().let { vm ->
        vm.showDemoWeather(8.0)
        vm.showDemoLook(io.github.alamo3.openblue.ui.CarBody.CROSSOVER, io.github.alamo3.openblue.ui.CarPaint.WHITE)
        shot { HomeScreen(vm, open = {}, onUnlock = {}) }
    }
    private fun modelScreens(body: io.github.alamo3.openblue.ui.CarBody) {
        val vm = demoVm(carName = "My ${body.label}")
        vm.showDemoLook(body, io.github.alamo3.openblue.ui.CarPaint.WHITE)
        shot(name = "home") { HomeScreen(vm, open = {}, onUnlock = {}) }
        shot(name = "climate") { ClimateScreen(vm, onBack = {}) }
    }

    @Test fun modelIoniq5N() = modelScreens(io.github.alamo3.openblue.ui.CarBody.IONIQ5)
    @Test fun modelIoniq5() = modelScreens(io.github.alamo3.openblue.ui.CarBody.IONIQ5_STANDARD)
    @Test fun modelIoniq6() = modelScreens(io.github.alamo3.openblue.ui.CarBody.IONIQ6)
    @Test fun modelIoniq9() = modelScreens(io.github.alamo3.openblue.ui.CarBody.IONIQ9)
    @Test fun modelKonaElectric() = modelScreens(io.github.alamo3.openblue.ui.CarBody.KONA_ELECTRIC)
    @Test fun modelElantra() = modelScreens(io.github.alamo3.openblue.ui.CarBody.ELANTRA)
    @Test fun modelElantraN() = modelScreens(io.github.alamo3.openblue.ui.CarBody.ELANTRA_N)
    @Test fun modelKona() = modelScreens(io.github.alamo3.openblue.ui.CarBody.KONA)
    @Test fun modelPalisade() = modelScreens(io.github.alamo3.openblue.ui.CarBody.PALISADE)
    @Test fun modelSantaFe() = modelScreens(io.github.alamo3.openblue.ui.CarBody.SANTA_FE)
    @Test fun modelSonata() = modelScreens(io.github.alamo3.openblue.ui.CarBody.SONATA)
    @Test fun modelTucson() = modelScreens(io.github.alamo3.openblue.ui.CarBody.TUCSON)
    @Test fun modelVenue() = modelScreens(io.github.alamo3.openblue.ui.CarBody.VENUE)

    @Test fun climate() = demoVm().let { vm -> vm.showDemoWeather(8.0); shot { ClimateScreen(vm, onBack = {}) } }
    @Test fun climateIoniq6Cabin() = demoVm().let { vm ->
        vm.showDemoLook(io.github.alamo3.openblue.ui.CarBody.IONIQ6, io.github.alamo3.openblue.ui.CarPaint.WHITE)
        shot { ClimateScreen(vm, onBack = {}) }
    }
    @Test fun climateIoniq9Cabin() = demoVm().let { vm ->
        vm.showDemoLook(io.github.alamo3.openblue.ui.CarBody.IONIQ9, io.github.alamo3.openblue.ui.CarPaint.WHITE)
        shot { ClimateScreen(vm, onBack = {}) }
    }
    @Test fun climateKonaElectricCabin() = demoVm().let { vm ->
        vm.showDemoLook(io.github.alamo3.openblue.ui.CarBody.KONA_ELECTRIC, io.github.alamo3.openblue.ui.CarPaint.WHITE)
        shot { ClimateScreen(vm, onBack = {}) }
    }
    /** Heated seats on a warm day: the climate screen points it out. */
    @Test fun climateSeatWarning() = demoVm().let { vm ->
        vm.showDemoWeather(27.0, code = 0)
        vm.updateEditor { it.withSeat(0, io.github.alamo3.openblue.api.SeatLevel.HEAT_HIGH.code) }
        shot { ClimateScreen(vm, onBack = {}) }
    }

    /** Whole climate screen, including the presets below the fold. */
    @Test fun climateTall() {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = DeviceConfig.PIXEL_5.copy(
                screenHeight = 4200,
                nightMode = if (night) NightMode.NIGHT else NightMode.NOTNIGHT,
            ),
        )
        val vm = demoVm()
        shot { ClimateScreen(vm, onBack = {}) }
    }
    @Test fun location() = demoVm().let { vm -> shot { LocationScreen(vm, onBack = {}) } }
    @Test fun charging() = demoVm().let { vm -> vm.showDemoCharging(); vm.showDemoSession(); shot { ChargingScreen(vm, onBack = {}) } }
    @Test fun chargingTall() {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = DeviceConfig.PIXEL_5.copy(screenHeight = 3400, nightMode = if (night) NightMode.NIGHT else NightMode.NOTNIGHT),
        )
        val vm = demoVm().apply { showDemoCharging() }
        shot { ChargingScreen(vm, onBack = {}) }
    }
    @Test fun chargers() = demoVm().let { vm ->
        vm.showDemoCharging()
        shot {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides NoopRegistryOwner) {
                ChargersScreen(vm, onBack = {})
            }
        }
    }
    @Test fun trip() = demoVm().let { vm -> vm.showDemoTrip(); shot { TripScreen(vm, onBack = {}) } }
    @Test fun tripOptions() = demoVm().let { vm ->
        vm.changeDeveloperMode(true)
        vm.tripDestination = MainViewModel.Place("Demo destination", "About 450 km away", 44.4, -83.9)
        vm.planTrip(15, 30, listOf(22, 0, 1))
        shot { TripScreen(vm, onBack = {}) }
    }
    @Test fun chargeHistory() = demoVm().let { vm -> vm.showDemoCharging(); shot { ChargeHistoryScreen(vm, onBack = {}) } }
    /** Bluelink Store when the token comes back without an address (the case Hyundai hides the store for). */
    @Test fun storeWithoutAddress() = demoVm().let { vm -> vm.showDemoStoreWithoutAddress(); shot { io.github.alamo3.openblue.ui.StoreScreen(vm, onBack = {}) } }
    @Test fun vehicle() = demoVm().let { vm -> shot { VehicleScreen(vm, onBack = {}) } }
    @Test fun settings() = demoVm().let { vm ->
        shot {
            // The photo picker needs an activity-result registry, which the renderer doesn't provide.
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides NoopRegistryOwner) {
                SettingsScreen(vm, onBack = {})
            }
        }
    }
    /** Whole settings screen, with background checks on so every notification option shows. */
    @Test fun settingsTall() {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = DeviceConfig.PIXEL_5.copy(screenHeight = 3600, nightMode = if (night) NightMode.NIGHT else NightMode.NOTNIGHT),
        )
        val vm = demoVm().apply { changeWatch(true) }
        vm.showDemoUpdate()
        shot {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides NoopRegistryOwner) {
                SettingsScreen(vm, onBack = {})
            }
        }
    }
    @Test fun sound() = demoVm().let { vm ->
        vm.showDemoSound()
        shot {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides NoopRegistryOwner) {
                io.github.alamo3.openblue.ui.SoundScreen(vm, onBack = {})
            }
        }
    }
    /** The whole sound screen, including the car auto-start settings. */
    @Test fun soundTall() {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = DeviceConfig.PIXEL_5.copy(screenHeight = 4200, nightMode = if (night) NightMode.NIGHT else NightMode.NOTNIGHT),
        )
        val vm = demoVm().apply { showDemoSound() }
        shot {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides NoopRegistryOwner) {
                io.github.alamo3.openblue.ui.SoundScreen(vm, onBack = {})
            }
        }
    }
    /** The Pi's remote: tone controls, the gear selector, why there's no car data, restart and reboot. */
    private fun piRemote(status: String) {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = DeviceConfig.PIXEL_5.copy(screenHeight = 9000, nightMode = if (night) NightMode.NIGHT else NightMode.NOTNIGHT),
        )
        val vm = demoVm().apply { showDemoSound(); showDemoPi(status) }
        shot {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides NoopRegistryOwner) {
                io.github.alamo3.openblue.ui.SoundScreen(vm, onBack = {})
            }
        }
    }
    @Test fun piRemoteLive() = piRemote(
        """{"v":"V8","vol":0.8,"car":true,"sel":"D","cq":true,"msg":"","svc":"running","nat":{"eq":[6.0,0.0,-3.0],"gears":true,"real":true,"mix":[80,65,60,100,85,100,45],"g":3,"rpm":2350,"kmh":42.0,"cpu":18.2,"live":1}}""",
    )
    @Test fun piRemoteNoDongle() = piRemote(
        """{"v":"V8","vol":0.8,"car":false,"why":"OBD dongle not found on the Pi's USB","sel":"","cq":true,"msg":"","svc":"running","nat":{"eq":[0.0,0.0,0.0],"gears":true,"real":true,"mix":[80,65,60,100,85,100,45],"g":1,"rpm":945,"kmh":0.0,"cpu":18.2,"live":0}}""",
    )
    @Test fun surround3dDownload() = demoVm().let { vm ->
        vm.showDemoSurround(null)
        shot { io.github.alamo3.openblue.ui.Surround3DScreen(vm, onBack = {}) }
    }
    @Test fun surround3dBuilding() = demoVm().let { vm ->
        vm.showDemoSurround("Estimating depth (5 of 12)")
        shot { io.github.alamo3.openblue.ui.Surround3DScreen(vm, onBack = {}) }
    }
    @Test fun camera() = demoVm().let { vm -> shot { CameraScreen(vm, onBack = {}) } }
    @Test fun login() = demoVm(signedIn = false).let { vm -> shot { LoginScreen(vm) } }

    /** Home screen driven by the developer panel's simulated car, with the panel open. */
    @Test fun debugPanel() {
        val vm = demoVm()
        vm.changeDeveloperMode(true)
        vm.updateDebug { it.copy(simulate = true, frunk = true, climateOn = true, tempC = 18.5, defrost = true, seats = listOf(8, 3, 6, 2)).withDoor(0, true) }
        shot {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                HomeScreen(vm, open = {}, onUnlock = {})
                DebugOverlay(vm, initiallyOpen = true)
            }
        }
    }

    /**
     * Effects over a still of the car from the charge-port side (rendered from the same model and
     * camera by tools/model/appview.py), to check they line up: cooling airflow with defrost, and
     * current running down the cable.
     */
    @Test fun carEffects() {
        val still = javaClass.getResourceAsStream("/car_still_port.webp")!!.use { BitmapFactory.decodeStream(it) }.asImageBitmap()
        val camera = CarCamera().apply { azimuth = CarCamera.PORT_AZIMUTH }
        shot {
            Box(Modifier.fillMaxWidth().aspectRatio(still.width.toFloat() / still.height)) {
                Image(still, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
                CarEffects(camera, ClimateFx.COOL, defrost = true, charging = true, cablePlugged = { 1f }, Modifier.fillMaxSize(), ownsCamera = true)
            }
        }
    }

    @Test fun commandStrip() = shot {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
            CommandStrip(
                CommandProgress(CommandProgress.Action.CLIMATE_START, CommandProgress.Stage.WAITING),
                onDismiss = {},
            )
        }
    }
}

private const val DEMO_STATUS = """
{"lastStatusDate":"20261027202614","airCtrlOn":true,"doorLock":true,
 "doorOpen":{"frontLeft":0,"frontRight":0,"backLeft":0,"backRight":0},
 "windowOpen":{"frontLeft":0,"frontRight":0,"backLeft":0,"backRight":0},
 "trunkOpen":false,"hoodOpen":false,"defrost":false,"airTemp":{"value":"10H","unit":0},
 "evStatus":{"batteryCharge":true,"batteryStatus":62,"batteryPlugin":1,
   "remainTime2":{"atc":{"value":95,"unit":1}},
   "drvDistance":[{"rangeByFuel":{"totalAvailableRange":{"value":309.0,"unit":1},"evModeRange":{"value":309.0,"unit":1}},"type":2}],
   "reservChargeInfos":{"targetSOClist":[{"plugType":0,"targetSOClevel":90},{"plugType":1,"targetSOClevel":80}]}},
 "steerWheelHeat":1,"sideBackWindowHeat":1,
 "battery":{"batSoc":89},"tirePressureLamp":{"tirePressureLampAll":0},
 "seatHeaterVentInfo":{"drvSeatHeatState":8,"astSeatHeatState":3,"rlSeatHeatState":2,"rrSeatHeatState":2}}
"""

/** Minimal in-memory SharedPreferences for tests. */
internal class MemoryPrefs : SharedPreferences {
    private val map = mutableMapOf<String, Any?>()
    private val listeners = mutableSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()

    override fun getAll(): MutableMap<String, *> = map
    override fun getString(key: String, defValue: String?) = map[key] as? String ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: MutableSet<String>?) = map[key] as? MutableSet<String> ?: defValues
    override fun getInt(key: String, defValue: Int) = map[key] as? Int ?: defValue
    override fun getLong(key: String, defValue: Long) = map[key] as? Long ?: defValue
    override fun getFloat(key: String, defValue: Float) = map[key] as? Float ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = map[key] as? Boolean ?: defValue
    override fun contains(key: String) = map.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) { if (l != null) listeners.add(l) }
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) { listeners.remove(l) }

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, Any?>()
        private var clear = false
        override fun putString(key: String, value: String?) = apply { pending[key] = value }
        override fun putStringSet(key: String, values: MutableSet<String>?) = apply { pending[key] = values }
        override fun putInt(key: String, value: Int) = apply { pending[key] = value }
        override fun putLong(key: String, value: Long) = apply { pending[key] = value }
        override fun putFloat(key: String, value: Float) = apply { pending[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { pending[key] = value }
        override fun remove(key: String) = apply { pending[key] = null }
        override fun clear() = apply { clear = true }
        override fun commit(): Boolean {
            apply()
            return true
        }
        override fun apply() {
            val changed = if (clear) map.keys.toMutableSet() else mutableSetOf()
            if (clear) map.clear()
            pending.forEach { (k, v) -> if (v == null) map.remove(k) else map[k] = v }
            changed.addAll(pending.keys)
            changed.forEach { key -> listeners.toList().forEach { it.onSharedPreferenceChanged(this@MemoryPrefs, key) } }
        }
    }
}

private object NoopRegistryOwner : ActivityResultRegistryOwner {
    override val activityResultRegistry: ActivityResultRegistry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {}
    }
}
