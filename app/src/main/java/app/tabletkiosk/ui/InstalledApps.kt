package app.tabletkiosk.ui

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

data class AppEntry(val packageName: String, val label: String, val system: Boolean)

/** Apps the administrator can put on tiles (spec 8.1). */
object InstalledApps {
    fun list(context: Context, includeSystem: Boolean): List<Map<String, Any>> =
        entries(context, includeSystem).map { mapOf("package" to it.packageName, "label" to it.label, "system" to it.system) }

    fun entries(context: Context, includeSystem: Boolean): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != context.packageName }
            .map { AppEntry(it.packageName, pm.getApplicationLabel(it).toString(), (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0) }
            .filter { includeSystem || !it.system || it.packageName.startsWith("com.android.chrome") }
            .sortedBy { it.label.lowercase() }
    }

    fun label(context: Context, pkg: String): String =
        runCatching { context.packageManager.let { pm -> pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() } }.getOrDefault(pkg)
}
