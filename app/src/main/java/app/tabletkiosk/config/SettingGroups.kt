package app.tabletkiosk.config

import app.tabletkiosk.core.Text

/**
 * What the administrator sees in Settings: seven groups in plain words, on the tablet and in the web
 * panel. Sections stay the technical grouping of the registry (appendix A); each belongs to one group.
 * The first section gives the group its icon and its one-line summary.
 */
enum class SettingGroup(val title: Text, val sections: List<Section>) {
    CONTENT(Text("Что показывать", "What to show"), listOf(Section.CONTENT, Section.BROWSER)),
    EXIT(Text("Выход и защита", "Exit and protection"), listOf(Section.EXIT, Section.LOCKDOWN)),
    SCREEN(Text("Экран и заставка", "Screen and screensaver"), listOf(Section.SCREEN, Section.SCREENSAVER, Section.MOTION, Section.LOOK)),
    SESSION(Text("Посетители и сеанс", "Visitors and session"), listOf(Section.SESSION)),
    NETWORK(Text("Сеть и управление", "Network and control"), listOf(Section.NETWORK, Section.REMOTE, Section.MQTT, Section.ALERTS, Section.BRIDGE)),
    UPDATES(Text("Обновления и обслуживание", "Updates and maintenance"), listOf(Section.UPDATES, Section.MAINTENANCE, Section.LOG)),
    DEVICE(Text("О планшете", "This tablet"), listOf(Section.DEVICE));

    val main: Section get() = sections.first()

    companion object {
        fun of(section: Section): SettingGroup = entries.first { section in it.sections }
    }
}
