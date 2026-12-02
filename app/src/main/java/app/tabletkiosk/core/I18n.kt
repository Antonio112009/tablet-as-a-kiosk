package app.tabletkiosk.core

/**
 * The interface language is chosen in the kiosk's own settings, independently of the
 * system language (spec 17.1), so strings are picked at the call site instead of
 * through Android resources.
 */
object Lang {
    @Volatile
    var isRussian: Boolean = true
}

fun tr(ru: String, en: String): String = if (Lang.isRussian) ru else en

data class Text(val ru: String, val en: String) {
    fun get(): String = tr(ru, en)
}
