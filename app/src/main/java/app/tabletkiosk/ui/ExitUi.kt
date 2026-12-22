package app.tabletkiosk.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Swipe
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tabletkiosk.config.Config
import app.tabletkiosk.config.ConfigRules
import app.tabletkiosk.config.Section
import app.tabletkiosk.core.tr
import kotlinx.serialization.json.JsonPrimitive

/**
 * "Exit and PIN" (spec 12.1): one card per gesture with plain words, a corner picker drawn as a
 * tablet, +/− steppers, and a clear note that changes are saved only after the gesture is tried.
 */
@Composable
fun ExitSettingsScreen(onBack: () -> Unit) {
    val cfg = GestureDraft.effective()
    val errors = ConfigRules.crossValidate(cfg).filterKeys { it.startsWith("exit.") }
    fun set(key: String, value: Any) = GestureDraft.stage(key, when (value) {
        is Boolean -> JsonPrimitive(value)
        is Int -> JsonPrimitive(value)
        else -> JsonPrimitive(value.toString())
    })

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageHeader(Section.EXIT.title.get(), Section.EXIT.vector(), onBack) }
        item {
            Text(
                tr("Чтобы открыть эту панель, сделайте любой из включённых жестов и введите PIN. Посетители о жестах не знают.",
                    "To open this panel, make any enabled gesture and enter the PIN. Visitors do not know about the gestures."),
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
        if (GestureDraft.hasChanges() || errors.isNotEmpty()) {
            item { DraftBanner(errors.values.firstOrNull()) }
        } else {
            // Trying the gesture without changing anything: "can I still get in?"
            item {
                SectionCard {
                    NavRow(Icons.Default.PlayCircle, tr("Проверить жест", "Test the gesture"),
                        tr("Ничего не меняется: просто убедитесь, что жест у вас получается", "Nothing changes: just make sure the gesture works for you")) {
                        app.tabletkiosk.Graph.controller.setGestureTest(true)
                    }
                }
            }
        }

        // Taps
        item {
            GestureCard(
                Icons.Default.TouchApp, tr("Быстрые касания в углу", "Quick taps in a corner"),
                tr("Несколько быстрых касаний в одном углу экрана", "Several quick taps in one corner of the screen"),
                cfg.bool("exit.taps.enabled"), { set("exit.taps.enabled", it) },
            ) {
                Label(tr("Угол", "Corner"))
                CornerPicker(cfg.str("exit.taps.corner")) { set("exit.taps.corner", it) }
                Stepper(tr("Сколько касаний", "How many taps"), cfg.int("exit.taps.count"), 5, 10, "") { set("exit.taps.count", it) }
                Stepper(tr("Успеть за", "Within"), cfg.int("exit.taps.windowSec"), 2, 8, tr("с", "s")) { set("exit.taps.windowSec", it) }
            }
        }
        // Hold
        item {
            GestureCard(
                Icons.Default.PanTool, tr("Удержание пальца в углу", "Hold a finger in a corner"),
                tr("Прижать палец в углу и не двигать", "Press a finger in the corner and keep it still"),
                cfg.bool("exit.hold.enabled"), { set("exit.hold.enabled", it) },
            ) {
                Label(tr("Угол", "Corner"))
                CornerPicker(cfg.str("exit.hold.corner")) { set("exit.hold.corner", it) }
                Stepper(tr("Сколько держать", "Hold for"), cfg.int("exit.hold.seconds"), 3, 10, tr("с", "s")) { set("exit.hold.seconds", it) }
            }
        }
        // Swipes
        item {
            GestureCard(
                Icons.Default.Swipe, tr("Серия смахиваний", "A series of swipes"),
                tr("Провести по экрану несколько раз подряд. Работает на экранах киоска, но не внутри приложений с плиток",
                    "Swipe across the screen several times in a row. Works on kiosk screens, not inside tile apps"),
                cfg.bool("exit.swipes.enabled"), { set("exit.swipes.enabled", it) },
            ) {
                Label(tr("Куда вести палец", "Swipe direction"))
                DirectionPicker(cfg.str("exit.swipes.direction")) { set("exit.swipes.direction", it) }
                Label(tr("Сколькими пальцами одновременно", "How many fingers at once"))
                Text(
                    tr("Одним пальцем посетители листают страницу, поэтому жест лучше делать двумя пальцами: так он не сработает случайно.",
                        "Visitors scroll with one finger, so two fingers are better: the gesture will not fire by accident."),
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                val fingers = cfg.int("exit.swipes.fingers")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(1 to tr("1 палец", "1 finger"), 2 to tr("2 пальца", "2 fingers"), 3 to tr("3 пальца", "3 fingers")).forEachIndexed { i, (n, label) ->
                        SegmentedButton(
                            selected = fingers == n, onClick = { set("exit.swipes.fingers", n) },
                            shape = SegmentedButtonDefaults.itemShape(i, 3),
                        ) { Text(label) }
                    }
                }
                Stepper(tr("Сколько раз провести", "How many swipes"), cfg.int("exit.swipes.count"), 3, 5, "") { set("exit.swipes.count", it) }
                Stepper(tr("Успеть за", "Within"), cfg.int("exit.swipes.windowSec"), 2, 6, tr("с", "s")) { set("exit.swipes.windowSec", it) }
            }
        }
        // PIN
        item {
            SectionCard {
                NavRow(Icons.Default.Password, tr("Сменить PIN", "Change PIN"), tr("4–12 цифр", "4–12 digits")) { PinChange.open = true }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(start = 72.dp))
                Column(Modifier.padding(16.dp)) {
                    Stepper(tr("Размер зоны в углу", "Size of the corner zone"), cfg.int("exit.zoneSizeDp"), 64, 160, "dp", step = 8) { set("exit.zoneSizeDp", it) }
                    Stepper(
                        tr("Закрывать ввод PIN через", "Close PIN entry after"), Config.DEFAULT.let { cfg.int("exit.pinPromptTimeoutSec") }, 10, 60, tr("с", "s"), step = 5,
                    ) { set("exit.pinPromptTimeoutSec", it) }
                }
            }
        }
        item { Spacer(Modifier.height(32.dp)) }
    }
}

@Composable
private fun DraftBanner(error: String?) {
    val bad = error != null
    Card(
        colors = CardDefaults.cardColors(containerColor = (if (bad) StatusColors.bad else StatusColors.warn).copy(alpha = 0.12f)),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Warning, null, tint = if (bad) StatusColors.bad else StatusColors.warn)
                Spacer(Modifier.width(12.dp))
                Text(
                    error ?: tr("Изменения ещё не сохранены. Выполните новый жест на проверочном экране, и они сохранятся.",
                        "Changes are not saved yet. Perform the new gesture on the test screen and they will be saved."),
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = { app.tabletkiosk.Graph.controller.setGestureTest(true) }, enabled = !bad) {
                    Text(tr("Проверить и сохранить", "Test and save"))
                }
                OutlinedButton(onClick = { GestureDraft.clear() }) { Text(tr("Отменить изменения", "Discard changes")) }
            }
        }
    }
}

@Composable
private fun GestureCard(
    icon: ImageVector, title: String, subtitle: String, enabled: Boolean, onToggle: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().clickable { onToggle(!enabled) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBadge(icon)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    Text(subtitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(enabled, onToggle)
            }
            if (enabled) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
            }
        }
    }
}

@Composable
private fun Label(text: String) = Text(text, fontWeight = FontWeight.Medium, fontSize = 15.sp)

/** The tablet drawn as a rectangle with four tappable corners. */
@Composable
private fun CornerPicker(selected: String, onPick: (String) -> Unit) {
    Box(
        Modifier.size(width = 180.dp, height = 120.dp)
            .border(BorderStroke(2.dp, MaterialTheme.colorScheme.outline), RoundedCornerShape(14.dp))
            .padding(6.dp),
    ) {
        for ((corner, align) in listOf(
            "topLeft" to Alignment.TopStart, "topRight" to Alignment.TopEnd,
            "bottomLeft" to Alignment.BottomStart, "bottomRight" to Alignment.BottomEnd,
        )) {
            val on = selected == corner
            Box(
                Modifier.align(align).size(40.dp)
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                    .clickable { onPick(corner) },
                contentAlignment = Alignment.Center,
            ) {
                if (on) Icon(Icons.Default.TouchApp, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(22.dp))
            }
        }
        Text(
            app.tabletkiosk.config.Settings.corners.values.firstOrNull { it.first == selected }?.second?.get() ?: "",
            Modifier.align(Alignment.Center), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DirectionPicker(selected: String, onPick: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((dir, icon, label) in listOf(
            Triple("left", Icons.AutoMirrored.Filled.ArrowBack, tr("влево", "left")),
            Triple("right", Icons.AutoMirrored.Filled.ArrowForward, tr("вправо", "right")),
            Triple("up", Icons.Default.ArrowUpward, tr("вверх", "up")),
            Triple("down", Icons.Default.ArrowDownward, tr("вниз", "down")),
        )) {
            val on = selected == dir
            Column(
                Modifier.background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                    .clickable { onPick(dir) }.padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(icon, label, tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(label, fontSize = 12.sp)
            }
        }
    }
}

/** − value + with big touch targets instead of a text field. */
@Composable
fun Stepper(label: String, value: Int, min: Int, max: Int, unit: String, step: Int = 1, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 15.sp)
        FilledTonalIconButton(onClick = { onChange((value - step).coerceAtLeast(min)) }, enabled = value > min) { Icon(Icons.Default.Remove, "−") }
        Text("$value${if (unit.isNotEmpty()) " $unit" else ""}", Modifier.width(72.dp), fontSize = 18.sp, fontWeight = FontWeight.Medium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        FilledTonalIconButton(onClick = { onChange((value + step).coerceAtMost(max)) }, enabled = value < max) { Icon(Icons.Default.Add, "+") }
    }
}
