package io.github.alamo3.openblue.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PiStatusTest {
    @Test fun driveMixUsesPiOrderAndFractionalCommands() {
        val mix = parsePiStatus("""{"nat":{"real":false,"mix":[80,65,60,100,85,100,45]}}""")!!.native!!.mix!!
        assertFalse(mix.enabled)
        assertEquals(listOf(80,65,60,100,85,100,45), PiMixControl.entries.map { mix.levels[it] })
        assertEquals("set mix_pedal 0.65", PiMixControl.PEDAL.command(65))
        assertEquals("set mix_detail 1.0", PiMixControl.DETAIL.command(120))
    }

    @Test fun unsupportedMixLeavesTheRestOfTheRemoteAvailable() {
        for (json in listOf("""{"nat":{"gears":true}}""", """{"nat":{"real":true,"mix":[1]}}""",
                           """{"nat":{"real":true,"mix":[80,65,60,-1,85,100,45]}}""")) {
            assertNull(parsePiStatus(json)!!.native!!.mix)
        }
    }

    @Test fun nativePiWithThePlayersState() {
        // as virtual-car-sound's ble_control.py sends it with --native-sound
        val s = parsePiStatus("""{"v":"Hypercar","vol":0.6,"kmh":0.0,"info":"","car":false,"fx":true,"ss":false,"vg":true,"cq":true,"ih":0.0,"msg":"","nat":{"gears":true,"g":2,"rpm":3416,"kmh":40.5,"lim":0,"td":"hard to 100 km/h","ur":3,"cpu":1.6,"live":0}}""")
        assertNotNull(s)
        assertEquals("Hypercar", s!!.voice)
        assertEquals(0.6f, s.volume, 1e-6f)
        val n = s.native!!
        assertTrue(n.gears)
        assertEquals(2, n.gear)
        assertEquals(3416, n.rpm)
        assertEquals("hard to 100 km/h", n.testDrive)
        assertEquals(3, n.underruns)
        assertFalse(n.live)
    }

    @Test fun nativePiBeforeThePlayerReports() {
        val n = parsePiStatus("""{"v":"Flat-6","vol":1.0,"car":true,"msg":"","nat":{"gears":false}}""")!!.native!!
        assertFalse(n.gears)
        assertNull(n.gear)
        assertNull(n.testDrive)
    }

    @Test fun engineStateFromTheBluetoothService() {
        // the engine updating: the Bluetooth service reports systemd's state, no player state
        val s = parsePiStatus("""{"v":"Flat-6","vol":1.0,"car":false,"cq":true,"svc":"activating","msg":"The engine is starting (or updating)."}""")!!
        assertEquals("activating", s.engineState)
        assertNull(s.native)
        assertNull(parsePiStatus("""{"v":"Flat-6","vol":1.0,"car":true,"msg":""}""")!!.engineState)   // an older Pi
    }

    @Test fun eqSelectorAndWhyThereIsNoCarData() {
        val s = parsePiStatus("""{"v":"V8","vol":1.0,"car":false,"why":"OBD dongle not found on the Pi's USB","sel":"","msg":"","nat":{"eq":[6.0,-1.5,0.0],"gears":true}}""")!!
        assertEquals("OBD dongle not found on the Pi's USB", s.whyNoData)
        assertNull(s.selector)
        assertEquals(listOf(6f, -1.5f, 0f), PiEqBand.entries.map { s.native!!.eq!![it] })
        assertEquals("set eq_mid -1.5", PiEqBand.MIDS.command(-1.5f))
        assertEquals("set eq_bass 12.0", PiEqBand.BASS.command(40f))
        assertEquals("R", parsePiStatus("""{"v":"V8","car":true,"sel":"R"}""")!!.selector)
        // an older Pi, or a garbled one: no EQ, the rest still there
        for (nat in listOf("""{"gears":true}""", """{"gears":true,"eq":[1]}""", """{"gears":true,"eq":["x",0,0]}""")) {
            val old = parsePiStatus("""{"v":"V8","nat":$nat}""")!!
            assertNull(old.native!!.eq)
            assertNull(old.whyNoData)
        }
    }

    @Test fun dataOnlyPiHasNoRemote() {
        assertNull(parsePiStatus("""{"v":"Starship","vol":1.0,"car":true,"msg":""}""")!!.native)
        assertNull(parsePiStatus("not json"))
    }
}
