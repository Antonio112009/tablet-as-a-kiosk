package app.tabletkiosk.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SmartScreen
import androidx.compose.material.icons.filled.Swipe
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.core.graphics.drawable.toBitmap
import app.tabletkiosk.Graph
import app.tabletkiosk.config.Section
import app.tabletkiosk.core.jsonOf
import java.io.ByteArrayOutputStream

/**
 * Data the web panel needs to look like the tablet's admin screens: the same Material icons
 * (converted to SVG path data), section titles and summaries, and human event titles.
 */
object PanelMeta {

    private val uiIcons: Map<String, ImageVector> by lazy {
        mapOf(
            "dashboard" to Icons.Default.Dashboard, "settings" to Icons.Default.Settings, "info" to Icons.Default.Info,
            "list" to Icons.AutoMirrored.Filled.List, "terminal" to Icons.Default.Terminal, "chart" to Icons.Default.BarChart,
            "key" to Icons.Default.Key, "logout" to Icons.AutoMirrored.Filled.Logout, "close" to Icons.Default.Close,
            "lock" to Icons.Default.Lock, "lockOpen" to Icons.Default.LockOpen, "refresh" to Icons.Default.Refresh,
            "restart" to Icons.Default.RestartAlt, "power" to Icons.Default.PowerSettingsNew, "apps" to Icons.Default.Apps,
            "touch" to Icons.Default.TouchApp, "hand" to Icons.Default.PanTool, "swipe" to Icons.Default.Swipe,
            "wifi" to Icons.Default.Wifi, "wifiOff" to Icons.Default.WifiOff, "search" to Icons.Default.Search,
            "share" to Icons.Default.Share, "download" to Icons.Default.Download, "upload" to Icons.Default.Upload,
            "expandMore" to Icons.Default.ExpandMore, "expandLess" to Icons.Default.ExpandLess, "warning" to Icons.Default.Warning,
            "error" to Icons.Default.Error, "ok" to Icons.Default.CheckCircle, "add" to Icons.Default.Add, "remove" to Icons.Default.Remove,
            "delete" to Icons.Default.Delete, "up" to Icons.Default.KeyboardArrowUp, "down" to Icons.Default.KeyboardArrowDown,
            "arrowUp" to Icons.Default.ArrowUpward, "arrowDown" to Icons.Default.ArrowDownward,
            "arrowLeft" to Icons.AutoMirrored.Filled.ArrowBack, "arrowRight" to Icons.AutoMirrored.Filled.ArrowForward,
            "back" to Icons.AutoMirrored.Filled.ArrowBack, "chevron" to Icons.AutoMirrored.Filled.KeyboardArrowRight,
            "link" to Icons.Default.Link, "sync" to Icons.Default.Sync, "update" to Icons.Default.SystemUpdate,
            "battery" to Icons.Default.BatteryFull, "charging" to Icons.Default.BatteryChargingFull, "cloud" to Icons.Default.Cloud,
            "security" to Icons.Default.Security, "screen" to Icons.Default.SmartScreen, "globe" to Icons.Default.Language,
            "filter" to Icons.Default.FilterList, "password" to Icons.Default.Password, "message" to Icons.Default.Message,
            "eye" to Icons.Default.Visibility, "wizard" to Icons.Default.AutoFixHigh, "importExport" to Icons.Default.ImportExport,
            "reset" to Icons.Default.SettingsBackupRestore, "wallpaper" to Icons.Default.Wallpaper, "build" to Icons.Default.Build,
            "code" to Icons.Default.Code, "theme" to Icons.Default.Contrast, "dark" to Icons.Default.DarkMode,
        )
    }

    private val iconCache: Map<String, String> by lazy {
        val all = LinkedHashMap<String, ImageVector>(uiIcons)
        Section.entries.forEach { all["section:" + it.name.lowercase()] = it.vector() }
        CATEGORY_TITLES.keys.forEach { all["category:$it"] = categoryIcon(it) }
        all.mapValues { (_, v) -> svgPath(v) }
    }

    fun build(): kotlinx.serialization.json.JsonObject {
        val cfg = Graph.config.current
        return jsonOf(
            // Language these texts are in: the panel's own choice if it sent one, else the tablet's.
            "language" to (if (app.tabletkiosk.core.Lang.russianNow) "ru" else "en"),
            "tabletLanguage" to cfg.language,
            "icons" to iconCache,
            "sections" to Section.entries.map { s ->
                mapOf(
                    "id" to s.name.lowercase(), "title" to s.title.get(), "icon" to "section:" + s.name.lowercase(),
                    "summary" to runCatching { sectionSummary(s, cfg) }.getOrDefault(""),
                )
            },
            "groups" to app.tabletkiosk.config.SettingGroup.entries.map { g ->
                mapOf(
                    "id" to g.name.lowercase(), "title" to g.title.get(), "icon" to "section:" + g.main.name.lowercase(),
                    "sections" to g.sections.map { it.name.lowercase() }, "summary" to runCatching { sectionSummary(g.main, cfg) }.getOrDefault(""),
                )
            },
            "categories" to CATEGORY_TITLES.mapValues { (k, t) -> mapOf("title" to t.get(), "icon" to "category:$k") },
            "events" to eventTitleMap(),
            "corners" to app.tabletkiosk.config.Settings.corners.values.associate { it.first to it.second.get() },
            "settingTitles" to app.tabletkiosk.config.Settings.all.associate { it.key to it.title.get() },
            "mode" to Graph.lockdown.mode.name.lowercase(),
        )
    }

    /** Launcher icon of an installed app as PNG, for tiles and the app picker. */
    fun appIcon(context: Context, pkg: String): ByteArray? = runCatching {
        val bmp = context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96)
        ByteArrayOutputStream().use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out); out.toByteArray() }
    }.getOrNull()

    // ---- ImageVector → SVG path data (viewBox 0 0 24 24) ----

    private fun svgPath(v: ImageVector): String = buildString { appendGroup(v.root) }

    private fun StringBuilder.appendGroup(g: VectorGroup) {
        for (i in 0 until g.size) {
            when (val n: VectorNode = g[i]) {
                is VectorGroup -> appendGroup(n)
                is VectorPath -> n.pathData.forEach { appendNode(it) }
            }
        }
    }

    private fun f(x: Float): String {
        val r = Math.round(x * 1000) / 1000f
        return if (r == r.toInt().toFloat()) r.toInt().toString() else r.toString()
    }

    private fun StringBuilder.appendNode(p: PathNode) {
        when (p) {
            is PathNode.Close -> append("Z")
            is PathNode.MoveTo -> append("M${f(p.x)} ${f(p.y)}")
            is PathNode.RelativeMoveTo -> append("m${f(p.dx)} ${f(p.dy)}")
            is PathNode.LineTo -> append("L${f(p.x)} ${f(p.y)}")
            is PathNode.RelativeLineTo -> append("l${f(p.dx)} ${f(p.dy)}")
            is PathNode.HorizontalTo -> append("H${f(p.x)}")
            is PathNode.RelativeHorizontalTo -> append("h${f(p.dx)}")
            is PathNode.VerticalTo -> append("V${f(p.y)}")
            is PathNode.RelativeVerticalTo -> append("v${f(p.dy)}")
            is PathNode.CurveTo -> append("C${f(p.x1)} ${f(p.y1)} ${f(p.x2)} ${f(p.y2)} ${f(p.x3)} ${f(p.y3)}")
            is PathNode.RelativeCurveTo -> append("c${f(p.dx1)} ${f(p.dy1)} ${f(p.dx2)} ${f(p.dy2)} ${f(p.dx3)} ${f(p.dy3)}")
            is PathNode.ReflectiveCurveTo -> append("S${f(p.x1)} ${f(p.y1)} ${f(p.x2)} ${f(p.y2)}")
            is PathNode.RelativeReflectiveCurveTo -> append("s${f(p.dx1)} ${f(p.dy1)} ${f(p.dx2)} ${f(p.dy2)}")
            is PathNode.QuadTo -> append("Q${f(p.x1)} ${f(p.y1)} ${f(p.x2)} ${f(p.y2)}")
            is PathNode.RelativeQuadTo -> append("q${f(p.dx1)} ${f(p.dy1)} ${f(p.dx2)} ${f(p.dy2)}")
            is PathNode.ReflectiveQuadTo -> append("T${f(p.x)} ${f(p.y)}")
            is PathNode.RelativeReflectiveQuadTo -> append("t${f(p.dx)} ${f(p.dy)}")
            is PathNode.ArcTo -> append(
                "A${f(p.horizontalEllipseRadius)} ${f(p.verticalEllipseRadius)} ${f(p.theta)} ${if (p.isMoreThanHalf) 1 else 0} " +
                    "${if (p.isPositiveArc) 1 else 0} ${f(p.arcStartX)} ${f(p.arcStartY)}",
            )
            is PathNode.RelativeArcTo -> append(
                "a${f(p.horizontalEllipseRadius)} ${f(p.verticalEllipseRadius)} ${f(p.theta)} ${if (p.isMoreThanHalf) 1 else 0} " +
                    "${if (p.isPositiveArc) 1 else 0} ${f(p.arcStartDx)} ${f(p.arcStartDy)}",
            )
        }
    }
}
