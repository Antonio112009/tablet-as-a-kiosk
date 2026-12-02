package app.tabletkiosk

import app.tabletkiosk.browser.Bridge
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeShimTest {
    @Test
    fun `shim exposes every documented method and nothing about settings`() {
        val shim = Bridge.SHIM
        for (m in listOf(
            "getInfo", "getState", "reportActivity", "resetSession", "reload", "setIdlePaused", "setBrightness",
            "screenOff", "startScreensaver", "playSound", "stopSound", "setVolume", "speak", "log", "openTile", "home",
        )) {
            assertTrue(m, shim.contains("'$m'"))
        }
        for (forbidden in listOf("setSetting", "changePin", "rebootDevice", "unlock", "installUpdate")) {
            assertFalse(forbidden, shim.contains(forbidden))
        }
        assertTrue(shim.contains("Object.freeze"))
    }
}
