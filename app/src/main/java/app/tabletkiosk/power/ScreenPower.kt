package app.tabletkiosk.power

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.view.WindowManager
import app.tabletkiosk.Graph
import app.tabletkiosk.log.Level
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Brightness, volume, system timeout and power events (spec 9). Values follow the current power
 * source: a ".plugged"/".battery" pair is re-applied whenever the charger is connected or removed.
 */
class ScreenPower(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audio = context.getSystemService(AudioManager::class.java)
    private var lastPlugged: Boolean? = null
    private var lastPercent = 100
    private var lastOnline: Boolean? = null
    private var screenOnSince = System.currentTimeMillis()
    private var lastScreenOn: Boolean? = null

    fun start() {
        scope.launch {
            combine(Graph.config.config, Graph.state.state.map { it.plugged }.distinctUntilChanged()) { c, p -> c to p }.collect { (_, plugged) ->
                applySystem(plugged)
            }
        }
        scope.launch {
            Graph.state.state.collect { s ->
                val was = lastPlugged
                if (was != null && was != s.plugged) {
                    Graph.log.log(Level.INFO, "power", if (s.plugged) "charger_connected" else "charger_disconnected",
                        if (s.plugged) "Charger connected" else "Charger disconnected")
                    Graph.mqttEvent("power", mapOf("plugged" to s.plugged, "battery" to s.batteryPercent))
                    if (s.plugged) Graph.maintenance.onCharging()
                }
                if ((was != null && was != s.plugged) || lastPercent != s.batteryPercent) {
                    Graph.bridgeEvent("battery", mapOf("percent" to s.batteryPercent, "charging" to s.plugged))
                }
                lastPlugged = s.plugged
                if (lastOnline != null && lastOnline != s.online) {
                    Graph.bridgeEvent("network", mapOf("online" to s.online))
                    Graph.log.log(if (s.online) Level.INFO else Level.WARNING, "network", if (s.online) "network_back" else "network_lost",
                        if (s.online) "Network is back" else "Network lost")
                    Graph.mqttEvent("network", mapOf("online" to s.online))
                    if (s.online) Graph.mqtt.ensureConnected()
                }
                lastOnline = s.online
                if (lastScreenOn != null && lastScreenOn != s.screenOn) {
                    Graph.bridgeEvent("screen", mapOf("on" to s.screenOn))
                    Graph.mqttEvent("screen", mapOf("on" to s.screenOn))
                    Graph.log.log(Level.INFO, "power", if (s.screenOn) "screen_on" else "screen_off", if (s.screenOn) "Screen on" else "Screen off")
                    if (s.screenOn) {
                        screenOnSince = System.currentTimeMillis()
                        Graph.controller.onScreenTurnedOn()
                    } else {
                        Graph.log.statIncrement("screenOnMs", System.currentTimeMillis() - screenOnSince)
                    }
                }
                lastScreenOn = s.screenOn
                val c = Graph.config.current
                val low = c.int("power.lowPercent")
                val critical = c.int("power.criticalPercent")
                if (!s.plugged) {
                    if (s.batteryPercent <= critical && lastPercent > critical) {
                        Graph.log.log(Level.PROBLEM, "power", "battery_critical", "Battery critical: ${s.batteryPercent}%")
                    } else if (s.batteryPercent <= low && lastPercent > low) {
                        Graph.log.log(Level.WARNING, "power", "battery_low", "Battery low: ${s.batteryPercent}%")
                    }
                }
                lastPercent = s.batteryPercent
            }
        }
    }

    private fun applySystem(plugged: Boolean) {
        val c = Graph.config.current
        Graph.lockdown.setSystemBrightness(c.power("screen.brightness", plugged), c.bool("screen.autoBrightness"))
        Graph.lockdown.setSystemScreenTimeout(c.power("screen.offAfterSec", plugged))
        if (c.bool("sound.fixedVolume")) setVolume(c.int("sound.volumePercent"))
        runCatching {
            if (Settings.System.canWrite(context)) {
                Settings.System.putInt(context.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, if (c.bool("sound.touchSounds")) 1 else 0)
            }
        }
    }

    fun setVolume(percent: Int) {
        runCatching {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, (max * percent / 100).coerceIn(0, max), 0)
        }
    }

    /** Window brightness of the kiosk itself; works in both modes. */
    fun applyWindow(activity: Activity, screensaver: Boolean, dimmed: Boolean) {
        val c = Graph.config.current
        val plugged = Graph.state.current.plugged
        val critical = Graph.controller.state.batteryCritical
        val percent = when {
            dimmed -> 1
            critical -> 20
            screensaver -> c.int("screensaver.brightness")
            c.bool("screen.autoBrightness") -> -1
            else -> c.power("screen.brightness", plugged)
        }
        val lp = activity.window.attributes
        lp.screenBrightness = if (percent < 0) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else percent / 100f
        activity.window.attributes = lp
    }
}
