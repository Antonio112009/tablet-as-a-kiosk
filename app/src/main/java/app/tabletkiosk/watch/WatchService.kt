package app.tabletkiosk.watch

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import app.tabletkiosk.Graph
import app.tabletkiosk.log.Level

/**
 * Watch service (spec 4.2, 8.3). Knows which app is in front, brings the kiosk back when a foreign
 * app opens, and counts touches inside tile apps for the idle timer.
 */
class WatchService : AccessibilityService() {

    private var lastReturn = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        Graph.init(applicationContext)
        instance = this
        // Brief interruptions (another accessibility client, an update) are not worth a log entry.
        if (disconnectLogged) Graph.log.log(Level.INFO, "kiosk", "watch_connected", "Watch service connected again")
        disconnectLogged = false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> onWindow(pkg, event)
            AccessibilityEvent.TYPE_VIEW_CLICKED, AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_TOUCH_INTERACTION_START, AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
            -> {
                // Taps in the kiosk's own dialogs and typing on the on-screen keyboard happen in other
                // windows than the admin screen, so the activity's touch handler does not see them;
                // without this the admin panel closed for inactivity in the middle of typing.
                val ui = Graph.controller.state
                val adminOpen = ui.admin != null || ui.pinPrompt
                if (adminOpen && (pkg == packageName || pkg == keyboardPackage())) Graph.controller.onAdminActivity()
                else if (pkg != packageName) Graph.controller.onAppActivity(pkg)
            }
        }
    }

    /** Package of the current on-screen keyboard. */
    private fun keyboardPackage(): String? =
        android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')

    private fun onWindow(pkg: String, event: AccessibilityEvent) {
        Graph.state.setForeground(pkg)
        Graph.overlayForeground(pkg)
        val ui = Graph.controller.state
        val cfg = Graph.config.current
        if (!cfg.bool("lockdown.watchService")) return
        if (ui.admin != null || ui.wizard || ui.unlocked || Graph.lockdown.unlockedByAdmin) return
        if (pkg == packageName || pkg in allowed(cfg)) return
        if (pkg == "com.android.systemui") {
            // Notification shade or quick settings opened: close it (light mode cannot block it).
            if (!Graph.lockdown.isDeviceOwner) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastReturn < 700) return
        lastReturn = now
        Graph.log.log(Level.WARNING, "apps", "foreign_app", "Returned to the kiosk from $pkg", mapOf("package" to pkg))
        Graph.controller.returnFromForeign()
    }

    private fun allowed(cfg: app.tabletkiosk.config.Config): Set<String> {
        val imes = runCatching {
            getSystemService(InputMethodManager::class.java).enabledInputMethodList.map { it.packageName }
        }.getOrDefault(emptyList())
        return Graph.lockdown.allowedPackages(cfg) + imes + ALWAYS_ALLOWED
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        instance = null
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (instance == null) {
                disconnectLogged = true
                Graph.log.log(Level.WARNING, "security", "watch_disconnected", "Watch service stopped for more than 10 s")
            }
        }, 10_000)
        super.onDestroy()
    }

    companion object {
        @Volatile
        var instance: WatchService? = null
            private set

        @Volatile
        private var disconnectLogged = false

        /** Transient system surfaces that tile apps legitimately open. */
        private val ALWAYS_ALLOWED = setOf(
            "android",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.documentsui",
            "com.google.android.documentsui",
        )
    }
}
