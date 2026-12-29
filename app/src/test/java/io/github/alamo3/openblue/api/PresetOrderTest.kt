package io.github.alamo3.openblue.api

import io.github.alamo3.openblue.MemoryPrefs
import io.github.alamo3.openblue.data.SecureStore
import org.junit.Assert.assertEquals
import org.junit.Test

class PresetOrderTest {
    private val server = listOf(
        ServerPreset(1, true, ClimateSettings(name = "Winter")),
        ServerPreset(2, false, ClimateSettings(name = "Summer")),
    )
    private val local = listOf(ClimateSettings(name = "Dog"), ClimateSettings(name = "Quick"))
    private fun names(order: List<String>, s: List<ServerPreset> = server) =
        PresetOrder.arrange(s, local, order).map { it.settings.name }

    private fun move(name: String, later: Boolean, order: List<String>, s: List<ServerPreset> = server): List<String> {
        val shown = PresetOrder.arrange(s, local, order)
        return PresetOrder.moved(shown, order, shown.first { it.settings.name == name }.key, later)
    }

    @Test fun withoutAnOrderBluelinksComeFirst() =
        assertEquals(listOf("Winter", "Summer", "Dog", "Quick"), names(emptyList()))

    @Test fun phonePresetsCanGoAheadOfBluelinks() {
        var order = move("Dog", later = false, order = emptyList())
        assertEquals(listOf("Winter", "Dog", "Summer", "Quick"), names(order))
        order = move("Dog", later = false, order = order)
        assertEquals(listOf("Dog", "Winter", "Summer", "Quick"), names(order))
        order = move("Winter", later = true, order = order)
        assertEquals(listOf("Dog", "Summer", "Winter", "Quick"), names(order))
    }

    @Test fun movingPastTheEndsChangesNothing() {
        assertEquals(emptyList<String>(), move("Winter", later = false, order = emptyList()))
        assertEquals(emptyList<String>(), move("Quick", later = true, order = emptyList()))
    }

    @Test fun newPresetsGoAtTheEnd() {
        val order = move("Quick", later = false, order = emptyList())
        val more = server + ServerPreset(3, false, ClimateSettings(name = "New"))
        assertEquals(listOf("Winter", "Summer", "Quick", "Dog", "New"), names(order, more))
    }

    @Test fun movingBeforeBluelinksLoadKeepsTheirPlaces() {
        val order = move("Dog", later = false, order = emptyList()) // Winter, Dog, Summer, Quick
        val moved = move("Quick", later = false, order = order, s = emptyList())
        assertEquals(listOf("Winter", "Quick", "Summer", "Dog"), names(moved))
    }

    @Test fun orderAndCacheAreStored() {
        val store = SecureStore(MemoryPrefs())
        store.serverPresetsCache = server
        store.presetOrder = listOf("phone:Dog")
        assertEquals(server, store.serverPresetsCache)
        assertEquals(listOf("phone:Dog"), store.presetOrder)
    }

    @Test fun cacheFromAnOlderVersionStillReads() {
        val prefs = MemoryPrefs()
        prefs.edit().putString("serverPresetsCache", """[{"name":"Winter","tempC":23.0}]""").apply()
        assertEquals(listOf("Winter"), SecureStore(prefs).serverPresetsCache.map { it.settings.name })
    }
}
