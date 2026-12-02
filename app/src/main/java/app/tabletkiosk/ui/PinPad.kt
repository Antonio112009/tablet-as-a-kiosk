package app.tabletkiosk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tabletkiosk.Graph
import app.tabletkiosk.core.Lang
import app.tabletkiosk.core.tr
import app.tabletkiosk.log.Level
import app.tabletkiosk.secrets.PinCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** PIN entry after the exit gesture (spec 12.2). No hint about the PIN length. */
@Composable
fun PinPrompt(setup: Boolean) {
    Box(Modifier.fillMaxSize().background(Color(0xF2101418)).clickable(enabled = true) {}, contentAlignment = Alignment.Center) {
        if (setup) {
            PinSetup(
                title = tr("Придумайте новый PIN", "Choose a new PIN"),
                onDone = { pin ->
                    Graph.secrets.setPin(pin)
                    Graph.log.log(Level.WARNING, "security", "pin_set", "PIN set on the tablet")
                    Graph.controller.onPinAccepted()
                },
                onCancel = { Graph.controller.cancelPin() },
            )
        } else {
            PinCheckPad()
        }
        LanguageSwitch(Modifier.align(Alignment.TopEnd).padding(24.dp))
    }
}

/**
 * Switches the interface language right before the admin panel opens: shows the other
 * language's name in that language, so it can be found without reading the current one.
 * The whole kiosk UI follows ui.language, so this changes the setting itself.
 */
@Composable
private fun LanguageSwitch(modifier: Modifier) {
    val toRussian = !Lang.russianNow
    Surface(
        modifier.clip(RoundedCornerShape(24.dp)).clickable { Graph.config.set("ui.language", if (toRussian) "ru" else "en") },
        color = Color(0x26FFFFFF), shape = RoundedCornerShape(24.dp),
    ) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Translate, null, tint = Color.White)
            Spacer(Modifier.width(10.dp))
            Text(if (toRussian) "Русский" else "English", color = Color.White, fontSize = 18.sp)
        }
    }
}

@Composable
private fun PinCheckPad() {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var lockedUntil by remember { mutableLongStateOf(Graph.secrets.pinLockedUntil()) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lockedUntil) { while (lockedUntil > now) { delay(500); now = System.currentTimeMillis() } }

    val locked = lockedUntil > now
    PinPadLayout(
        title = tr("Введите PIN администратора", "Enter the administrator PIN"),
        dots = pin.length,
        message = when {
            locked -> tr("Ввод заблокирован на ${(lockedUntil - now + 999) / 1000} с", "Entry blocked for ${(lockedUntil - now + 999) / 1000} s")
            else -> error
        },
        enabled = !locked && !checking,
        onDigit = { d -> if (pin.length < 12) { pin += d; error = null } },
        onBackspace = { pin = pin.dropLast(1) },
        onOk = {
            if (pin.isEmpty()) return@PinPadLayout
            checking = true
            val entered = pin
            pin = ""
            scope.launch {
                val r = withContext(Dispatchers.Default) { Graph.secrets.checkPin(entered) }
                checking = false
                when (r) {
                    PinCheck.Ok -> Graph.controller.onPinAccepted()
                    is PinCheck.Wrong -> {
                        error = tr("Неверный PIN", "Wrong PIN")
                        Graph.log.log(Level.WARNING, "security", "pin_wrong", "Wrong PIN entered")
                    }
                    is PinCheck.LockedOut -> {
                        lockedUntil = r.untilMs; now = System.currentTimeMillis()
                        Graph.log.log(Level.PROBLEM, "security", "pin_lockout", "PIN entry blocked after wrong attempts")
                    }
                    PinCheck.NotSet -> Graph.controller.onExitGesture()
                }
            }
        },
        onCancel = { Graph.controller.cancelPin() },
    )
}

/** Two-step PIN creation used by the prompt, the wizard and the settings. */
@Composable
fun PinSetup(title: String, onDone: (String) -> Unit, onCancel: (() -> Unit)?) {
    var first by remember { mutableStateOf<String?>(null) }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    PinPadLayout(
        title = if (first == null) title else tr("Повторите PIN", "Repeat the PIN"),
        dots = pin.length,
        message = error ?: tr("От 4 до 12 цифр, не 1111 и не 1234", "4 to 12 digits, not 1111 or 1234"),
        enabled = true,
        onDigit = { d -> if (pin.length < 12) { pin += d; error = null } },
        onBackspace = { pin = pin.dropLast(1) },
        onOk = {
            val f = first
            if (f == null) {
                when (Graph.secrets.validatePinFormat(pin)) {
                    null -> { first = pin; pin = "" }
                    "length" -> { error = tr("Нужно от 4 до 12 цифр", "4 to 12 digits are required"); pin = "" }
                    else -> { error = tr("Слишком простой PIN", "PIN is too simple"); pin = "" }
                }
            } else if (f == pin) {
                onDone(pin)
            } else {
                error = tr("PIN не совпал, начните заново", "PINs do not match, start again"); first = null; pin = ""
            }
        },
        onCancel = onCancel,
    )
}

@Composable
private fun PinPadLayout(
    title: String,
    dots: Int,
    message: String?,
    enabled: Boolean,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onOk: () -> Unit,
    onCancel: (() -> Unit)?,
) {
    // A landscape tablet is only ~600 dp high: smaller keys so that the whole pad, "Cancel" included, fits.
    val compact = LocalConfiguration.current.screenHeightDp < 720
    val key = if (compact) 64.dp else 84.dp
    val gap = if (compact) 10.dp else 16.dp
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = if (compact) 8.dp else 24.dp),
    ) {
        Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(if (compact) 10.dp else 20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.height(20.dp)) {
            repeat(dots) { Box(Modifier.size(14.dp).clip(CircleShape).background(Color.White)) }
        }
        Spacer(Modifier.height(if (compact) 4.dp else 10.dp))
        Text(message ?: " ", color = Color(0xFFFFB4A9), fontSize = 15.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(if (compact) 8.dp else 18.dp))
        val rows = listOf("123", "456", "789")
        for (r in rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) { r.forEach { d -> Key(d.toString(), enabled, key) { onDigit(d) } } }
            Spacer(Modifier.height(gap))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            Surface(Modifier.size(key).clip(CircleShape).clickable(enabled) { onBackspace() }, color = Color.Transparent) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.Backspace, tr("Стереть", "Delete"), tint = Color.White) }
            }
            Key("0", enabled, key) { onDigit('0') }
            Surface(Modifier.size(key).clip(CircleShape).clickable(enabled) { onOk() }, color = MaterialTheme.colorScheme.primary) {
                Box(contentAlignment = Alignment.Center) { Text("OK", color = Color.White, fontSize = 22.sp) }
            }
        }
        if (onCancel != null) {
            Spacer(Modifier.height(if (compact) 4.dp else 16.dp))
            TextButton(onClick = onCancel) { Text(tr("Отмена", "Cancel"), color = Color(0xFFB0B8C4), fontSize = 18.sp) }
        }
    }
}

@Composable
private fun Key(label: String, enabled: Boolean, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Surface(
        Modifier.size(size).clip(CircleShape).clickable(enabled, onClick = onClick),
        color = Color(0x26FFFFFF), shape = RoundedCornerShape(50),
    ) {
        Box(contentAlignment = Alignment.Center) { Text(label, color = if (enabled) Color.White else Color(0x66FFFFFF), fontSize = 30.sp) }
    }
}
