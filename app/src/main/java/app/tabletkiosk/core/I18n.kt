package app.tabletkiosk.core

/**
 * The interface language is chosen in the kiosk's own settings, independently of the
 * system language (spec 17.1), so strings are picked at the call site instead of
 * through Android resources.
 */
object Lang {
    /** The tablet's language (setting ui.language). */
    @Volatile
    var isRussian: Boolean = true

    /** Per-thread override: the web panel can be read in another language than the tablet's. */
    private val override = ThreadLocal<Boolean?>()

    /** Language used by [tr] on this thread right now. */
    val russianNow: Boolean get() = override.get() ?: isRussian

    /** Runs [block] with texts in [code] ("ru" or "en"); any other value keeps the tablet's language. */
    fun <T> withLanguage(code: String?, block: () -> T): T {
        val wanted = when (code) { "ru" -> true; "en" -> false; else -> null } ?: return block()
        val previous = override.get()
        override.set(wanted)
        try { return block() } finally { override.set(previous) }
    }
}

fun tr(ru: String, en: String): String = if (Lang.russianNow) ru else en

data class Text(val ru: String, val en: String) {
    fun get(): String = tr(ru, en)
}
