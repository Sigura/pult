package com.tvcontrol.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.tvcontrol.hidUsage
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.ImeAction
import com.tvcontrol.SavedTv
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import com.tvcontrol.R
import kotlinx.coroutines.delay
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.tvcontrol.FakeTransport
import com.tvcontrol.Mode
import com.tvcontrol.ModeAvailability
import com.tvcontrol.RemoteKey
import com.tvcontrol.RemoteState
import com.tvcontrol.TransportKind
import com.tvcontrol.TransportStatus
import com.tvcontrol.enabledModes
import com.tvcontrol.protocol.KeyDirection

private const val HOLD_MS = 400L
private const val HINT_MS = 4_000L
private const val DIMMED = 0.4f
private val MAX_DPAD = 300.dp

// Pointer speed: a full swipe across the cover screen (about 360 dp wide) crosses a 1080p TV.
private const val TV_WIDTH_PX = 1920f
private const val COVER_WIDTH_DP = 360f
private val SCROLL_STEP = 24.dp

typealias KeyHandler = (RemoteKey, KeyDirection) -> Unit

/** Mouse mode: [move] in TV pixels, [click] with true for the right button, [scroll] in wheel steps. */
class PointerActions(val move: (Int, Int) -> Unit, val click: (Boolean) -> Unit, val scroll: (Int) -> Unit)

@Composable
fun RemoteScreen(
    state: RemoteState,
    sideBySide: Boolean,
    currentTv: SavedTv?,
    tvs: List<SavedTv>,
    onSelectTv: (SavedTv) -> Unit,
    onManageTvs: () -> Unit,
    onKey: KeyHandler,
    onText: (String) -> String?,
    pointer: PointerActions,
    onMode: (Mode) -> Unit,
    onRetry: () -> Unit,
    onSettings: () -> Unit,
) {
    val modes = enabledModes(state)
    val serving = modes[state.mode]
    val status = (serving as? ModeAvailability.On)?.let { if (it.transport == TransportKind.WIFI) state.wifi else state.bluetooth }
    val connected = status is TransportStatus.Connected
    // A tap on an unavailable mode shows its reason here for a moment.
    var hint by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(hint) {
        if (hint != null) {
            delay(HINT_MS)
            hint = null
        }
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TvPicker(currentTv, tvs, onSelectTv, onManageTvs, Modifier.weight(1f))
            IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, contentDescription = "Settings") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Mode.entries.forEach { mode ->
                val availability = modes[mode]
                FilterChip(
                    selected = state.mode == mode,
                    onClick = {
                        when (availability) {
                            is ModeAvailability.Off -> hint = "${mode.label} unavailable. ${availability.reason}"
                            else -> onMode(mode)
                        }
                    },
                    label = { Text(mode.label, Modifier.alpha(if (availability is ModeAvailability.On) 1f else DIMMED)) },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                hint ?: statusLine(serving, status, currentTv?.name, state.tvPowerOn),
                style = MaterialTheme.typography.bodyMedium,
                color = if (connected || hint != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f),
            )
            if (!connected) TextButton(onClick = onRetry) { Text("Retry") }
        }
        if (state.mode == Mode.KEYBOARD && modes[Mode.KEYBOARD] is ModeAvailability.On) TextInput({ text -> onText(text)?.let { hint = it } }, onKey)
        // Dimmed, not disabled: a press while disconnected still starts the service and the connection.
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).alpha(if (connected) 1f else DIMMED), contentAlignment = Alignment.Center) {
            val maxWidth = this.maxWidth
            val maxHeight = this.maxHeight
            val mouse = state.mode == Mode.MOUSE && modes[Mode.MOUSE] is ModeAvailability.On
            val overBluetooth = (serving as? ModeAvailability.On)?.transport == TransportKind.BLUETOOTH
            if (state.mode == Mode.MORE) {
                if (sideBySide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
                        MoreKeys(withBasics = false, state.tvPowerOn, overBluetooth, onKey, Modifier.size(width = maxWidth / 2, height = maxHeight))
                        SideKeys(state.tvPowerOn, onKey)
                    }
                } else {
                    MoreKeys(withBasics = true, state.tvPowerOn, overBluetooth, onKey, Modifier.fillMaxSize())
                }
            } else if (sideBySide) {
                Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (mouse) {
                        Touchpad(pointer, Modifier.size(width = maxWidth / 2, height = maxHeight))
                    } else {
                        DPad(min(min(maxHeight, maxWidth / 2), MAX_DPAD), onKey)
                    }
                    SideKeys(state.tvPowerOn, onKey)
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (mouse) {
                        Touchpad(pointer, Modifier.size(width = maxWidth, height = maxHeight * 0.5f))
                    } else {
                        DPad(min(min(maxWidth * 0.85f, maxHeight * 0.5f), MAX_DPAD), onKey)
                    }
                    SideKeys(state.tvPowerOn, onKey)
                }
            }
        }
    }
}

/** One line: what the remote is connected through and the TV's power, or why it is not connected. */
private fun statusLine(serving: ModeAvailability?, status: TransportStatus?, tvName: String?, tvPowerOn: Boolean?): String {
    val tv = tvName ?: "the TV"
    val on = serving as? ModeAvailability.On ?: return (serving as? ModeAvailability.Off)?.reason ?: "Not connected"
    val via = on.transport.label
    return when (status) {
        is TransportStatus.Connected -> listOfNotNull(
            "$via connected",
            when (tvPowerOn) {
                true -> "TV on"
                false -> "TV off"
                null -> null
            },
        ).joinToString("  ·  ")
        TransportStatus.Connecting -> "Connecting to $tv over $via…"
        TransportStatus.Available, null -> "Not connected to $tv"
        is TransportStatus.Unavailable -> "Not connected: ${status.reason}"
    }
}

/** The current TV's name; tapping it lists the saved TVs to switch to. */
@Composable
private fun TvPicker(current: SavedTv?, tvs: List<SavedTv>, onSelect: (SavedTv) -> Unit, onManage: () -> Unit, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { open = true }.padding(vertical = 8.dp)) {
            Text(current?.name ?: "No TV", style = MaterialTheme.typography.titleLarge)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Switch TV")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            tvs.forEach { tv ->
                DropdownMenuItem(
                    text = { Text(if (tv.id == current?.id) "${tv.name}  ✓" else tv.name) },
                    onClick = {
                        open = false
                        onSelect(tv)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("Manage TVs…") },
                onClick = {
                    open = false
                    onManage()
                },
            )
        }
    }
}

/** Keyboard mode: text typed here goes to the TV on Send. Saved across fold and unfold. */
@Composable
private fun TextInput(onText: (String) -> Unit, onKey: KeyHandler) {
    var text by rememberSaveable { mutableStateOf("") }
    val send = {
        if (text.isNotEmpty()) {
            onText(text)
            text = ""
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            placeholder = { Text("Text for the TV") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = send, enabled = text.isNotEmpty()) { Text("Send") }
    }
    // Edit what is already on the TV: Backspace repeats while held, Enter submits a search.
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 8.dp)) {
        val keySize = Modifier.size(width = 88.dp, height = 48.dp)
        KeyButton(RemoteKey.DELETE, "Backspace", onKey, keySize, RoundedCornerShape(16.dp)) { Text("⌫") }
        KeyButton(RemoteKey.ENTER, "Enter", onKey, keySize, RoundedCornerShape(16.dp)) { Text("Enter") }
    }
}

@Composable
private fun DPad(size: Dp, onKey: KeyHandler) {
    val cell = size / 3
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.size(size)) {
        Box {
            KeyButton(RemoteKey.UP, "Up", onKey, Modifier.size(cell).align(Alignment.TopCenter)) { KeyIcon(Icons.Filled.KeyboardArrowUp) }
            KeyButton(RemoteKey.DOWN, "Down", onKey, Modifier.size(cell).align(Alignment.BottomCenter)) { KeyIcon(Icons.Filled.KeyboardArrowDown) }
            KeyButton(RemoteKey.LEFT, "Left", onKey, Modifier.size(cell).align(Alignment.CenterStart)) {
                KeyIcon(Icons.AutoMirrored.Filled.KeyboardArrowLeft)
            }
            KeyButton(RemoteKey.RIGHT, "Right", onKey, Modifier.size(cell).align(Alignment.CenterEnd)) {
                KeyIcon(Icons.AutoMirrored.Filled.KeyboardArrowRight)
            }
            KeyButton(
                RemoteKey.OK,
                "OK",
                onKey,
                Modifier.size(cell).align(Alignment.Center),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) { Text("OK", style = MaterialTheme.typography.titleLarge) }
        }
    }
}

@Composable
private fun SideKeys(tvPowerOn: Boolean?, onKey: KeyHandler) {
    val keySize = Modifier.size(width = 88.dp, height = 56.dp)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KeyButton(RemoteKey.BACK, "Back", onKey, keySize, RoundedCornerShape(16.dp)) { KeyIcon(Icons.AutoMirrored.Filled.ArrowBack) }
            KeyButton(RemoteKey.HOME, "Home", onKey, keySize, RoundedCornerShape(16.dp)) { KeyIcon(Icons.Filled.Home) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KeyButton(RemoteKey.VOLUME_DOWN, "Volume down", onKey, keySize, RoundedCornerShape(16.dp)) { Text("Vol −") }
            KeyButton(RemoteKey.VOLUME_UP, "Volume up", onKey, keySize, RoundedCornerShape(16.dp)) { Text("Vol +") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KeyButton(RemoteKey.MUTE, "Mute", onKey, keySize, RoundedCornerShape(16.dp)) { Text("Mute") }
            KeyButton(RemoteKey.PLAY_PAUSE, "Play or pause", onKey, keySize, RoundedCornerShape(16.dp)) { Text("Play ⏯") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PowerKey(tvPowerOn, onKey, keySize, RoundedCornerShape(16.dp))
        }
    }
}

@Composable
private fun PowerKey(tvPowerOn: Boolean?, onKey: KeyHandler, modifier: Modifier, shape: Shape) = KeyButton(
    RemoteKey.POWER,
    "Power",
    onKey,
    modifier,
    shape,
    // Lit while the TV is on; off and unknown look like any other key, since red would read as an error.
    color = if (tvPowerOn == true) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
) { Icon(painterResource(R.drawable.ic_power), contentDescription = null, modifier = Modifier.size(32.dp)) }

/**
 * The keys of a full TV remote, scrolling. [withBasics] adds Back, Home, volume and power for the cover
 * screen, where the side keys do not fit. Over Bluetooth, keys without a HID usage are dimmed.
 */
@Composable
private fun MoreKeys(withBasics: Boolean, tvPowerOn: Boolean?, overBluetooth: Boolean, onKey: KeyHandler, modifier: Modifier) {
    val shape = RoundedCornerShape(12.dp)
    val keySize = Modifier.size(width = 68.dp, height = 48.dp)

    @Composable
    fun Key(key: RemoteKey, label: String, text: String = label, color: Color = MaterialTheme.colorScheme.secondaryContainer) {
        val dim = overBluetooth && key.hidUsage() == null
        KeyButton(key, label, onKey, keySize.alpha(if (dim) DIMMED else 1f), shape, color) {
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }

    @Composable
    fun Keys(vararg keys: @Composable () -> Unit) =
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { keys.forEach { it() } }

    @Composable
    fun Section(title: String) =
        Text(title, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))

    Column(
        modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (withBasics) {
            Keys(
                { KeyButton(RemoteKey.BACK, "Back", onKey, keySize, shape) { KeyIcon(Icons.AutoMirrored.Filled.ArrowBack) } },
                { KeyButton(RemoteKey.HOME, "Home", onKey, keySize, shape) { KeyIcon(Icons.Filled.Home) } },
                { Key(RemoteKey.VOLUME_DOWN, "Volume down", "Vol −") },
                { Key(RemoteKey.VOLUME_UP, "Volume up", "Vol +") },
                { PowerKey(tvPowerOn, onKey, keySize, shape) },
            )
        }
        Section("Inputs")
        Keys(
            { Key(RemoteKey.INPUT, "Input") },
            { Key(RemoteKey.HDMI_1, "HDMI 1") },
            { Key(RemoteKey.HDMI_2, "HDMI 2") },
            { Key(RemoteKey.HDMI_3, "HDMI 3") },
            { Key(RemoteKey.HDMI_4, "HDMI 4") },
        )
        Section("Numbers")
        val digits = listOf(
            RemoteKey.DIGIT_1, RemoteKey.DIGIT_2, RemoteKey.DIGIT_3, RemoteKey.DIGIT_4, RemoteKey.DIGIT_5,
            RemoteKey.DIGIT_6, RemoteKey.DIGIT_7, RemoteKey.DIGIT_8, RemoteKey.DIGIT_9,
        )
        digits.chunked(3).forEachIndexed { row, keys ->
            Keys(*keys.mapIndexed { i, key -> @Composable { Key(key, "${row * 3 + i + 1}") } }.toTypedArray())
        }
        Keys(
            { Key(RemoteKey.CHANNEL_DOWN, "Channel down", "Ch −") },
            { Key(RemoteKey.DIGIT_0, "0") },
            { Key(RemoteKey.CHANNEL_UP, "Channel up", "Ch +") },
        )
        Section("Colours")
        Keys(
            { Key(RemoteKey.RED, "Red", "", Color(0xFFC62828)) },
            { Key(RemoteKey.GREEN, "Green", "", Color(0xFF2E7D32)) },
            { Key(RemoteKey.YELLOW, "Yellow", "", Color(0xFFF9A825)) },
            { Key(RemoteKey.BLUE, "Blue", "", Color(0xFF1565C0)) },
        )
        Section("TV")
        Keys(
            { Key(RemoteKey.GUIDE, "Guide") },
            { Key(RemoteKey.INFO, "Info") },
            { Key(RemoteKey.CAPTIONS, "Subtitles", "Subs") },
            { Key(RemoteKey.AUDIO_TRACK, "Audio track", "Audio") },
        )
        Keys(
            { Key(RemoteKey.MENU, "Menu") },
            { Key(RemoteKey.SETTINGS, "Settings", "Setup") },
            { Key(RemoteKey.TV, "TV") },
            { Key(RemoteKey.MUTE, "Mute") },
        )
        Section("Media")
        Keys(
            { Key(RemoteKey.REWIND, "Rewind", "⏪") },
            { Key(RemoteKey.PLAY, "Play", "▶") },
            { Key(RemoteKey.FAST_FORWARD, "Fast forward", "⏩") },
            { Key(RemoteKey.STOP, "Stop", "⏹") },
        )
        Keys(
            { Key(RemoteKey.PREVIOUS, "Previous", "⏮") },
            { Key(RemoteKey.PAUSE, "Pause", "⏸") },
            { Key(RemoteKey.NEXT, "Next", "⏭") },
            { Key(RemoteKey.RECORD, "Record", "⏺") },
        )
    }
}

private enum class Gesture { TAP, LONG_PRESS, DRAG, SCROLL }

/**
 * Drag moves the pointer, tap is a left click, long press a right click, two-finger drag scrolls.
 * Movement is in TV pixels, scaled by [TV_WIDTH_PX] / [COVER_WIDTH_DP].
 */
@Composable
private fun Touchpad(actions: PointerActions, modifier: Modifier) {
    val view = LocalView.current
    val current by rememberUpdatedState(actions)
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .semantics { contentDescription = "Touchpad" }
            .pointerInput(Unit) {
                val tvPxPerPx = TV_WIDTH_PX / (COVER_WIDTH_DP * density)
                val scrollStepPx = SCROLL_STEP.toPx()
                awaitEachGesture {
                    awaitFirstDown()
                    var pending = Offset.Zero
                    val slop = viewConfiguration.touchSlop
                    val gesture = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        classifyGesture(slop) { pending += it }
                    } ?: Gesture.LONG_PRESS
                    when (gesture) {
                        Gesture.TAP -> {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            current.click(false)
                        }
                        Gesture.LONG_PRESS -> {
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            current.click(true)
                            do {
                                val event = awaitPointerEvent()
                            } while (event.changes.any { it.pressed })
                        }
                        Gesture.DRAG, Gesture.SCROLL -> {
                            var move = pending
                            var scroll = 0f
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break
                                if (pressed.size >= 2) {
                                    scroll += pressed.map { it.positionChange().y }.average().toFloat()
                                    val steps = (scroll / scrollStepPx).toInt()
                                    if (steps != 0) {
                                        scroll -= steps * scrollStepPx
                                        current.scroll(steps)
                                    }
                                } else {
                                    move += pressed[0].positionChange()
                                    val dx = (move.x * tvPxPerPx).toInt()
                                    val dy = (move.y * tvPxPerPx).toInt()
                                    if (dx != 0 || dy != 0) {
                                        move -= Offset(dx / tvPxPerPx, dy / tvPxPerPx)
                                        current.move(dx, dy)
                                    }
                                }
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                }
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text("Touchpad", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Waits until the touch is a tap (all fingers up), a drag (one finger past [slop]) or a scroll (two fingers). */
private suspend fun AwaitPointerEventScope.classifyGesture(slop: Float, onMove: (Offset) -> Unit): Gesture {
    var total = Offset.Zero
    while (true) {
        val event = awaitPointerEvent()
        val pressed = event.changes.filter { it.pressed }
        if (pressed.isEmpty()) return Gesture.TAP
        if (pressed.size > 1) return Gesture.SCROLL
        val change = pressed[0].positionChange()
        total += change
        onMove(change)
        if (total.getDistance() > slop) return Gesture.DRAG
    }
}

@Composable
private fun KeyIcon(icon: ImageVector) = Icon(icon, contentDescription = null, modifier = Modifier.size(36.dp))

/** Tap sends SHORT. A key that [RemoteKey.holds] sends START_LONG after [HOLD_MS] and END_LONG on release. */
@Composable
private fun KeyButton(
    key: RemoteKey,
    label: String,
    onKey: KeyHandler,
    modifier: Modifier,
    shape: Shape = CircleShape,
    color: Color = MaterialTheme.colorScheme.secondaryContainer,
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    val currentOnKey by rememberUpdatedState(onKey)
    var pressed by remember { mutableStateOf(false) }
    Surface(
        shape = shape,
        color = if (pressed) MaterialTheme.colorScheme.primary else color,
        modifier = modifier
            .semantics {
                role = Role.Button
                contentDescription = label
                onClick { currentOnKey(key, KeyDirection.SHORT); true }
            }
            .pointerInput(key) {
                awaitEachGesture {
                    awaitFirstDown()
                    pressed = true
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    try {
                        if (!key.holds) {
                            if (waitForUpOrCancellation() != null) currentOnKey(key, KeyDirection.SHORT)
                        } else {
                            var released = false
                            var cancelled = false
                            withTimeoutOrNull(HOLD_MS) {
                                if (waitForUpOrCancellation() != null) released = true else cancelled = true
                            }
                            when {
                                released -> currentOnKey(key, KeyDirection.SHORT)
                                !cancelled -> {
                                    currentOnKey(key, KeyDirection.START_LONG)
                                    try {
                                        waitForUpOrCancellation()
                                    } finally {
                                        currentOnKey(key, KeyDirection.END_LONG)
                                    }
                                }
                            }
                        }
                    } finally {
                        pressed = false
                    }
                }
            },
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

private fun previewState(mode: Mode): RemoteState {
    val wifi = FakeTransport(TransportKind.WIFI, TransportStatus.Connected(tvPowerOn = true, textFieldFocused = true))
    val bluetooth = FakeTransport(TransportKind.BLUETOOTH, TransportStatus.Unavailable("Bluetooth permission needed"))
    return RemoteState(wifi.status.value, bluetooth.status.value, mode, tvPowerOn = true)
}

@Composable
private fun PreviewRemote(mode: Mode, sideBySide: Boolean) {
    val tvs = listOf(SavedTv("1", "Living room", null, null), SavedTv("2", "Bedroom", null, null))
    RemoteScreen(
        previewState(mode),
        sideBySide = sideBySide,
        currentTv = tvs[0],
        tvs = tvs,
        onSelectTv = {},
        onManageTvs = {},
        onKey = { _, _ -> },
        onText = { null },
        pointer = PointerActions({ _, _ -> }, {}, {}),
        onMode = {},
        onRetry = {},
        onSettings = {},
    )
}

@Preview(widthDp = 360, heightDp = 780)
@Composable
private fun RemoteCoverPreview() {
    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface { PreviewRemote(Mode.SIMPLE, sideBySide = false) }
    }
}

@Preview(widthDp = 840, heightDp = 760)
@Composable
private fun RemoteInnerPreview() {
    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface { PreviewRemote(Mode.KEYBOARD, sideBySide = true) }
    }
}
