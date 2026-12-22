package app.tabletkiosk

import app.tabletkiosk.config.Config
import app.tabletkiosk.config.ConfigRules
import app.tabletkiosk.config.Ha
import app.tabletkiosk.config.SType
import app.tabletkiosk.config.Section
import app.tabletkiosk.config.Settings
import app.tabletkiosk.config.Tile
import app.tabletkiosk.core.inWindow
import app.tabletkiosk.core.parseWindow
import app.tabletkiosk.secrets.PinRules
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTest {

    @Test
    fun `keys are unique and every default passes its own validation`() {
        val keys = Settings.all.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        for (d in Settings.all) {
            assertNull("default of ${d.key}", d.validate(d.default))
        }
    }

    @Test
    fun `defaults are mutually consistent`() {
        assertTrue(ConfigRules.crossValidate(Config.DEFAULT).isEmpty())
    }

    @Test
    fun `security-relevant settings are never reachable over MQTT`() {
        val neverSections = setOf(Section.LOCKDOWN, Section.EXIT, Section.REMOTE, Section.MQTT, Section.BRIDGE)
        for (d in Settings.all.filter { it.section in neverSections }) {
            assertEquals("${d.key} must be NEVER", Ha.NEVER, d.ha)
        }
        for (k in listOf("tiles", "browser.allowedUrls", "browser.cameraEnabled", "browser.mediaOrigins", "update.auto.manifestUrl", "alerts.webhook.url")) {
            assertEquals(k, Ha.NEVER, Settings.byKey.getValue(k).ha)
        }
    }

    @Test
    fun `power pairs exist`() {
        for (base in listOf("screen.offAfterSec", "screen.brightness", "screensaver.afterSec", "mqtt.stateIntervalSec")) {
            assertNotNull(Settings.byKey["$base.plugged"])
            assertNotNull(Settings.byKey["$base.battery"])
        }
        val c = Config.DEFAULT
        assertEquals(0, c.power("screen.offAfterSec", plugged = true))
        assertEquals(300, c.power("screen.offAfterSec", plugged = false))
    }

    @Test
    fun `integer validation with zero meaning off`() {
        val d = Settings.byKey.getValue("screen.offAfterSec.battery")
        assertNull(d.validate(JsonPrimitive(0)))
        assertNull(d.validate(JsonPrimitive(30)))
        assertNotNull(d.validate(JsonPrimitive(10)))
        assertNotNull(d.validate(JsonPrimitive("abc")))
        assertEquals(JsonPrimitive(45), d.normalize(JsonPrimitive("45")))
    }

    @Test
    fun `bool, choice, url, colour and window validation`() {
        val b = Settings.byKey.getValue("idle.enabled")
        assertEquals(JsonPrimitive(true), b.normalize(JsonPrimitive("ON")))
        assertNull(b.validate(b.normalize(JsonPrimitive("off"))))
        assertNotNull(Settings.byKey.getValue("screen.orientation").validate(JsonPrimitive("sideways")))
        assertNull(Settings.byKey.getValue("screen.orientation").validate(JsonPrimitive("portrait")))
        assertNotNull(Settings.byKey.getValue("screensaver.url").validate(JsonPrimitive("ftp://x")))
        assertNull(Settings.byKey.getValue("screensaver.url").validate(JsonPrimitive("")))
        assertNotNull(Settings.byKey.getValue("ui.accentColor").validate(JsonPrimitive("blue")))
        assertNull(Settings.byKey.getValue("ui.accentColor").validate(JsonPrimitive("#AABBCC")))
        assertNotNull(Settings.byKey.getValue("maintenance.preferredWindow").validate(JsonPrimitive("25:00-03:00")))
    }

    @Test
    fun `cross rules`() {
        val critical = Config(mapOf("power.criticalPercent" to JsonPrimitive(25), "power.lowPercent" to JsonPrimitive(20)))
        assertTrue(ConfigRules.crossValidate(critical).containsKey("power.criticalPercent"))

        val noGesture = Config(mapOf("exit.taps.enabled" to JsonPrimitive(false), "exit.hold.enabled" to JsonPrimitive(false)))
        assertTrue(ConfigRules.crossValidate(noGesture).isNotEmpty())

        val appTile = Config.tilesJson(listOf(Tile("a", "app", packageName = "com.example")))
        val swipesOnlyWithApp = Config(
            mapOf(
                "tiles" to appTile,
                "exit.taps.enabled" to JsonPrimitive(false), "exit.hold.enabled" to JsonPrimitive(false), "exit.swipes.enabled" to JsonPrimitive(true),
            ),
        )
        assertTrue(ConfigRules.crossValidate(swipesOnlyWithApp).containsKey("exit.hold.enabled"))

        val imageWithoutFile = Config(mapOf("screensaver.type" to JsonPrimitive("image")))
        assertTrue(ConfigRules.crossValidate(imageWithoutFile).containsKey("screensaver.type"))

        val badTile = Config(mapOf("tiles" to Config.tilesJson(listOf(Tile("s", "site", url = "example.com")))))
        assertTrue(ConfigRules.crossValidate(badTile).containsKey("tiles"))
    }

    @Test
    fun `tiles round trip`() {
        val tiles = listOf(Tile("s", "site", "Shop", url = "https://shop.example.com"), Tile("a", "app", "Till", packageName = "com.example.till"))
        val c = Config(mapOf("tiles" to Config.tilesJson(tiles)))
        assertEquals(tiles, c.tiles)
        assertEquals("https://shop.example.com", c.startUrl)
        assertTrue(c.hasAppTiles)
    }

    @Test
    fun `every structured or list default has the right shape`() {
        for (d in Settings.all.filter { it.type == SType.StrList }) {
            assertTrue(d.key, d.default is kotlinx.serialization.json.JsonArray)
        }
    }

    @Test
    fun `time windows`() {
        val w = parseWindow("02:00-05:00")!!
        assertEquals(120 to 300, w)
        assertTrue(inWindow(w, 150))
        assertFalse(inWindow(w, 300))
        val overnight = parseWindow("22:00-02:00")!!
        assertTrue(inWindow(overnight, 23 * 60))
        assertTrue(inWindow(overnight, 60))
        assertFalse(inWindow(overnight, 12 * 60))
        assertNull(parseWindow("2-5"))
    }

    @Test
    fun `every section belongs to exactly one settings group`() {
        assertEquals(app.tabletkiosk.config.Section.entries.sortedBy { it.name }, app.tabletkiosk.config.SettingGroup.entries.flatMap { it.sections }.sortedBy { it.name })
    }

    @Test
    fun `pin rules`() {
        assertNull(PinRules.problem("739154"))
        assertNull(PinRules.problem("739154820631"))
        assertEquals("simple", PinRules.problem("12345"))
        assertEquals("length", PinRules.problem("1234567890123"))
        assertEquals("simple", PinRules.problem("000000"))
        assertEquals("simple", PinRules.problem("123456"))
        assertEquals("simple", PinRules.problem("1111"))
        assertEquals("simple", PinRules.problem("4321"))
        assertNull(PinRules.problem("4829"))
        assertEquals("length", PinRules.problem("482"))
        assertEquals("simple", PinRules.problem("987654"))
        assertEquals("digits", PinRules.problem("12a456"))
        assertEquals("digits", PinRules.problem(""))
    }
}
