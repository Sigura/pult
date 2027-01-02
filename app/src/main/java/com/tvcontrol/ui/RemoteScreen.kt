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
import com.tvcontrol.KeyboardLayout
import com.tvcontrol.SavedTv
import com.tvcontrol.keyFor
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.filled.MoreVert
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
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
import com.tvcontrol.textTransport
import com.tvcontrol.bluetoothOff
import com.tvcontrol.protocol.KeyDirection

private const val HOLD_MS = 400L
private const val HINT_MS = 4_000L
// Long enough to read the message and tap its button.
private const val OFFER_MS = 10_000L
private const val DIMMED = 0.4f
private val MAX_DPAD = 300.dp
private val COMPACT_KEY_WIDTH = 64.dp
private val COMPACT_KEY_HEIGHT = 48.dp
private val COMPACT_GAP = 8.dp
// Space kept clear on each side of the hinge.
private val HINGE_MARGIN = 8.dp
// Above the hinge, less than this gets the one-line header with the mode button.
private val COMPACT_TOP = 220.dp
// A pane at least this wide below the hinge gets the full-size side keys.
private val WIDE_PANE = 560.dp

// Pointer speed: a full swipe across a phone screen about 360 dp wide crosses a 1080p TV.
private const val TV_WIDTH_PX = 1920f
private const val PHONE_WIDTH_DP = 360f
// Neither the TV Remote protocol nor Bluetooth HID tells the TV's screen size; TVs are 16:9.
private const val TV_ASPECT = 16f / 9f
private val SCROLL_STEP = 24.dp

typealias KeyHandler = (RemoteKey, KeyDirection) -> Unit

/** Mouse mode: [move] in TV pixels, [click] with true for the right button, [scroll] in wheel steps. */
class PointerActions(val move: (Int, Int) -> Unit, val click: (Boolean) -> Unit, val scroll: (Int) -> Unit)

/**
 * How the remote fills the window. Hinge edges are in dp from the window's top-left, so no pane runs
 * across the fold.
 */
sealed interface RemoteLayout {
    /** Compact width, tall: slab phone, Flip inner screen, Fold cover screen. */
    data object Stacked : RemoteLayout

    /** Short or nearly square: Flip cover screen, pop-up window, phone in landscape. Fits without scrolling. */
    data object Short : RemoteLayout

    /** Medium width and up: Fold inner screen, tablets. */
    data object Wide : RemoteLayout

    /** Half-opened with a horizontal hinge: the screen part above the hinge, keys below. */
    data class Tabletop(val hingeTop: Dp, val hingeBottom: Dp) : RemoteLayout

    /** Half-opened with a vertical hinge: D-pad on one side, keys on the other. */
    data class Book(val hingeLeft: Dp, val hingeRight: Dp) : RemoteLayout
}

@Composable
fun RemoteScreen(
    state: RemoteState,
    layout: RemoteLayout,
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
    onBluetoothOn: () -> Unit = {},
    tvShapedTouchpad: Boolean = false,
    onKeyboardLayout: (SavedTv, KeyboardLayout) -> Unit = { _, _ -> },
) {
    val modes = enabledModes(state)
    val serving = modes[state.mode]
    val status = (serving as? ModeAvailability.On)?.let { if (it.transport == TransportKind.WIFI) state.wifi else state.bluetooth }
    val connected = status is TransportStatus.Connected
    // A tap on an unavailable mode shows its reason here for a moment.
    var hint by remember { mutableStateOf<String?>(null) }
    // Text that Bluetooth skipped for want of a Russian layout: the hint then offers to switch this TV to it.
    var russianOffer by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(hint) {
        if (hint != null) {
            delay(if (russianOffer != null) OFFER_MS else HINT_MS)
            hint = null
            russianOffer = null
        }
    }
    val onHint: (String) -> Unit = {
        hint = it
        russianOffer = null
    }
    val onSendText: (String) -> Unit = { text ->
        val overBluetooth = textTransport(state) == TransportKind.BLUETOOTH
        onText(text)?.let { message ->
            onHint(message)
            val cyrillic = text.any { KeyboardLayout.US.keyFor(it) == null && KeyboardLayout.RUSSIAN.keyFor(it) != null }
            if (overBluetooth && cyrillic && currentTv?.keyboardLayout == KeyboardLayout.US) russianOffer = text
        }
    }
    // Here rather than in the text field, which leaves the screen when the TV closes its own field.
    var draft by rememberSaveable { mutableStateOf("") }
    var beforeMouse by rememberSaveable { mutableStateOf(Mode.SIMPLE) }
    LaunchedEffect(state.mode) { if (state.mode != Mode.MOUSE) beforeMouse = state.mode }
    val keyboard = textTransport(state) != null
    val mouse = state.mode == Mode.MOUSE && modes[Mode.MOUSE] is ModeAvailability.On
    val more = state.mode == Mode.MORE
    val overBluetooth = (serving as? ModeAvailability.On)?.transport == TransportKind.BLUETOOTH
    // Dimmed, not disabled: a press while disconnected still starts the service and the connection.
    val dim = Modifier.alpha(if (connected) 1f else DIMMED)

    @Composable
    fun Top(compact: Boolean) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TvPicker(currentTv, tvs, onSelectTv, onManageTvs, compact, Modifier.weight(1f))
            if (compact) {
                MouseToggle(state.mode, beforeMouse, modes, onMode, onHint)
                ModeButton(state.mode, modes, onMode, onHint)
            }
            IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, contentDescription = "Settings") }
        }
        if (!compact) ModeChips(state.mode, modes, onMode, onHint)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                hint ?: statusLine(serving, status, currentTv?.name, state.tvPowerOn),
                style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                color = if (connected || hint != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                maxLines = if (compact) 2 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            val offered = russianOffer
            if (offered != null && currentTv != null) {
                TextButton(onClick = {
                    onKeyboardLayout(currentTv, KeyboardLayout.RUSSIAN)
                    onHint("Bluetooth keyboard: Russian. Latin letters now need Wi-Fi or the US keyboard (TVs screen).")
                    // Nothing but spaces and punctuation reached the TV: back into the field, ready to send again.
                    if (offered.all { !it.isLetterOrDigit() || KeyboardLayout.US.keyFor(it) == null }) draft = offered
                }) { Text(if (compact) "Russian" else "Russian keyboard") }
            }
            // Also while Wi-Fi serves: mouse mode and the fallback need Bluetooth.
            if (state.bluetoothOff(currentTv)) TextButton(onClick = onBluetoothOn) { Text(if (compact) "BT on" else "Turn on Bluetooth") }
            if (!connected) TextButton(onClick = onRetry) { Text("Retry") }
        }
        if (keyboard) TextInput(draft, { draft = it }, onSendText, onKey)
    }

    // The content's top-left in the window, to stop the panes at the hinge.
    val density = LocalDensity.current
    var origin by remember { mutableStateOf(DpOffset.Zero) }
    val content = Modifier.fillMaxSize().padding(16.dp).onGloballyPositioned { coordinates ->
        val position = coordinates.positionInWindow()
        origin = with(density) { DpOffset(position.x.toDp(), position.y.toDp()) }
    }
    when (layout) {
        RemoteLayout.Stacked -> Column(content) {
            Top(compact = false)
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).then(dim), contentAlignment = Alignment.BottomCenter) {
                when {
                    more -> MoreKeys(withBasics = true, state.tvPowerOn, overBluetooth, onKey, Modifier.fillMaxSize())
                    mouse -> PadBeside(KeyBlock.SIDE, vertical = true, mouse = true, pointer, state.tvPowerOn, onKey, maxWidth, maxHeight, tvShapedTouchpad)
                    else -> ThumbKeys(state.tvPowerOn, onKey, maxWidth, maxHeight)
                }
            }
        }
        RemoteLayout.Short -> Column(content) {
            Top(compact = true)
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp).then(dim), contentAlignment = Alignment.Center) {
                val wide = maxWidth >= maxHeight
                if (more) {
                    MoreKeys(withBasics = true, state.tvPowerOn, overBluetooth, onKey, Modifier.fillMaxSize())
                } else {
                    val block = if (wide) KeyBlock.TWO_COLUMNS else KeyBlock.THREE_COLUMNS
                    PadBeside(block, vertical = !wide, mouse, pointer, state.tvPowerOn, onKey, maxWidth, maxHeight, tvShapedTouchpad)
                }
            }
        }
        RemoteLayout.Wide -> Column(content) {
            Top(compact = false)
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).then(dim), contentAlignment = Alignment.Center) {
                if (more) {
                    DPadAndMore(state.tvPowerOn, overBluetooth, onKey, maxWidth, maxHeight)
                } else {
                    PadBeside(KeyBlock.SIDE, vertical = false, mouse, pointer, state.tvPowerOn, onKey, maxWidth, maxHeight, tvShapedTouchpad)
                }
            }
        }
        is RemoteLayout.Tabletop -> Column(content) {
            val above = (layout.hingeTop - origin.y - HINGE_MARGIN).coerceAtLeast(0.dp)
            Column(Modifier.fillMaxWidth().height(above)) {
                Top(compact = above < COMPACT_TOP)
                if (mouse) Touchpad(pointer, Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp).then(dim), tvShapedTouchpad)
            }
            Spacer(Modifier.height(layout.hingeBottom - layout.hingeTop + HINGE_MARGIN * 2))
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).then(dim), contentAlignment = Alignment.Center) {
                val roomy = maxWidth >= WIDE_PANE
                when {
                    more && roomy -> DPadAndMore(state.tvPowerOn, overBluetooth, onKey, maxWidth, maxHeight)
                    more -> MoreKeys(withBasics = true, state.tvPowerOn, overBluetooth, onKey, Modifier.fillMaxSize())
                    mouse -> KeyBlockKeys(if (roomy) KeyBlock.SIDE else KeyBlock.THREE_COLUMNS, state.tvPowerOn, onKey)
                    else -> PadBeside(
                        if (roomy) KeyBlock.SIDE else KeyBlock.TWO_COLUMNS,
                        vertical = false,
                        mouse = false,
                        pointer,
                        state.tvPowerOn,
                        onKey,
                        maxWidth,
                        maxHeight,
                    )
                }
            }
        }
        // Absolute arrangement: the hinge is measured from the window's left edge, also in right-to-left languages.
        is RemoteLayout.Book -> Row(content, horizontalArrangement = Arrangement.Absolute.Left) {
            val start = (layout.hingeLeft - origin.x - HINGE_MARGIN).coerceAtLeast(0.dp)
            Column(Modifier.width(start).fillMaxHeight()) {
                Top(compact = false)
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).then(dim), contentAlignment = Alignment.Center) {
                    if (mouse) Touchpad(pointer, Modifier.fillMaxSize(), tvShapedTouchpad) else DPad(min(min(maxWidth, maxHeight), MAX_DPAD), onKey)
                }
            }
            Spacer(Modifier.width(layout.hingeRight - layout.hingeLeft + HINGE_MARGIN * 2))
            Box(Modifier.weight(1f).fillMaxHeight().then(dim), contentAlignment = Alignment.Center) {
                if (more) {
                    MoreKeys(withBasics = true, state.tvPowerOn, overBluetooth, onKey, Modifier.fillMaxSize())
                } else {
                    SideKeys(state.tvPowerOn, onKey)
                }
            }
        }
    }
}

/** More mode with room for both: the D-pad beside the scrolling extra keys, which include Back, Home, volume and power. */
@Composable
private fun DPadAndMore(tvPowerOn: Boolean?, overBluetooth: Boolean, onKey: KeyHandler, maxWidth: Dp, maxHeight: Dp) {
    Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
        DPad(min(min(maxHeight, maxWidth / 2), MAX_DPAD), onKey)
        MoreKeys(withBasics = true, tvPowerOn, overBluetooth, onKey, Modifier.size(width = (maxWidth / 2 - 32.dp).coerceAtLeast(0.dp), height = maxHeight))
    }
}

@Composable
private fun ModeChips(current: Mode, modes: Map<Mode, ModeAvailability>, onMode: (Mode) -> Unit, onHint: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Mode.entries.forEach { mode ->
            val availability = modes[mode]
            FilterChip(
                selected = current == mode,
                onClick = { pickMode(mode, availability, onMode, onHint) },
                label = { Text(mode.label, Modifier.alpha(if (availability is ModeAvailability.On) 1f else DIMMED)) },
            )
        }
    }
}

/** One tap into Mouse, and one back to the mode used before it. */
@Composable
private fun MouseToggle(current: Mode, beforeMouse: Mode, modes: Map<Mode, ModeAvailability>, onMode: (Mode) -> Unit, onHint: (String) -> Unit) {
    val target = if (current == Mode.MOUSE) beforeMouse else Mode.MOUSE
    FilterChip(
        selected = current == Mode.MOUSE,
        onClick = { pickMode(target, modes[target], onMode, onHint) },
        label = { Text(Mode.MOUSE.label, Modifier.alpha(if (modes[Mode.MOUSE] is ModeAvailability.On) 1f else DIMMED)) },
    )
}

/** The mode chips folded into one button, for screens too short for a row of chips. */
@Composable
private fun ModeButton(current: Mode, modes: Map<Mode, ModeAvailability>, onMode: (Mode) -> Unit, onHint: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        // Icon only: the Mouse chip beside it already names the mode, and the room goes to the TV name.
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Change mode") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Mode.entries.forEach { mode ->
                val availability = modes[mode]
                DropdownMenuItem(
                    text = {
                        Text(
                            if (mode == current) "${mode.label}  ✓" else mode.label,
                            Modifier.alpha(if (availability is ModeAvailability.On) 1f else DIMMED),
                        )
                    },
                    onClick = {
                        open = false
                        pickMode(mode, availability, onMode, onHint)
                    },
                )
            }
        }
    }
}

private fun pickMode(mode: Mode, availability: ModeAvailability?, onMode: (Mode) -> Unit, onHint: (String) -> Unit) = when (availability) {
    is ModeAvailability.Off -> onHint("${mode.label} unavailable. ${availability.reason}")
    else -> onMode(mode)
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
private fun TvPicker(
    current: SavedTv?,
    tvs: List<SavedTv>,
    onSelect: (SavedTv) -> Unit,
    onManage: () -> Unit,
    compact: Boolean,
    modifier: Modifier,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { open = true }.padding(vertical = 8.dp)) {
            Text(
                current?.name ?: "No TV",
                style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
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

/** Shown in remote mode while the TV can take text: typed text goes to the TV on Send. */
@Composable
private fun TextInput(text: String, onTextChange: (String) -> Unit, onText: (String) -> Unit, onKey: KeyHandler) {
    val send = {
        if (text.isNotEmpty()) {
            onText(text)
            onTextChange("")
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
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

private val SIDE_KEY = Modifier.size(width = 88.dp, height = 56.dp)
private val SIDE_SHAPE = RoundedCornerShape(16.dp)
private val SIDE_GAP = 12.dp

@Composable
private fun BackKey(onKey: KeyHandler, modifier: Modifier, shape: Shape) =
    KeyButton(RemoteKey.BACK, "Back", onKey, modifier, shape) { KeyIcon(Icons.AutoMirrored.Filled.ArrowBack) }

@Composable
private fun HomeKey(onKey: KeyHandler, modifier: Modifier, shape: Shape) =
    KeyButton(RemoteKey.HOME, "Home", onKey, modifier, shape) { KeyIcon(Icons.Filled.Home) }

@Composable
private fun SideKeys(tvPowerOn: Boolean?, onKey: KeyHandler) {
    Column(verticalArrangement = Arrangement.spacedBy(SIDE_GAP), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(SIDE_GAP)) {
            BackKey(onKey, SIDE_KEY, SIDE_SHAPE)
            HomeKey(onKey, SIDE_KEY, SIDE_SHAPE)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(SIDE_GAP)) {
            KeyButton(RemoteKey.VOLUME_DOWN, "Volume down", onKey, SIDE_KEY, SIDE_SHAPE) { Text("Vol −") }
            KeyButton(RemoteKey.VOLUME_UP, "Volume up", onKey, SIDE_KEY, SIDE_SHAPE) { Text("Vol +") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(SIDE_GAP)) {
            KeyButton(RemoteKey.MUTE, "Mute", onKey, SIDE_KEY, SIDE_SHAPE) { Text("Mute") }
            KeyButton(RemoteKey.PLAY_PAUSE, "Play or pause", onKey, SIDE_KEY, SIDE_SHAPE) { Text("Play ⏯") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(SIDE_GAP)) {
            PowerKey(tvPowerOn, onKey, SIDE_KEY, SIDE_SHAPE)
        }
    }
}

/**
 * Tall phone layout, bottom-aligned so the D-pad sits in the lower half within thumb reach:
 * volume, mute, play and power above it, Back and Home below it.
 */
@Composable
private fun ThumbKeys(tvPowerOn: Boolean?, onKey: KeyHandler, maxWidth: Dp, maxHeight: Dp) {
    // Two key rows above, one below, and the gaps between them.
    val keys = 56.dp * 3 + SIDE_GAP + 24.dp * 2
    Column(verticalArrangement = Arrangement.spacedBy(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(verticalArrangement = Arrangement.spacedBy(SIDE_GAP), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(horizontalArrangement = Arrangement.spacedBy(SIDE_GAP)) {
                KeyButton(RemoteKey.MUTE, "Mute", onKey, SIDE_KEY, SIDE_SHAPE) { Text("Mute") }
                KeyButton(RemoteKey.VOLUME_DOWN, "Volume down", onKey, SIDE_KEY, SIDE_SHAPE) { Text("Vol −") }
                KeyButton(RemoteKey.VOLUME_UP, "Volume up", onKey, SIDE_KEY, SIDE_SHAPE) { Text("Vol +") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(SIDE_GAP)) {
                KeyButton(RemoteKey.PLAY_PAUSE, "Play or pause", onKey, SIDE_KEY, SIDE_SHAPE) { Text("Play ⏯") }
                PowerKey(tvPowerOn, onKey, SIDE_KEY, SIDE_SHAPE)
            }
        }
        DPad(min(min(maxWidth * 0.85f, maxHeight - keys), MAX_DPAD).coerceAtLeast(0.dp), onKey)
        Row(horizontalArrangement = Arrangement.spacedBy(SIDE_GAP)) {
            BackKey(onKey, SIDE_KEY, SIDE_SHAPE)
            HomeKey(onKey, SIDE_KEY, SIDE_SHAPE)
        }
    }
}

/** A block of keys beside the D-pad, with its size so the D-pad gets the rest. */
private enum class KeyBlock(val width: Dp, val height: Dp) {
    SIDE(88.dp * 2 + SIDE_GAP, 56.dp * 4 + SIDE_GAP * 3),
    TWO_COLUMNS(COMPACT_KEY_WIDTH * 2 + COMPACT_GAP, COMPACT_KEY_HEIGHT * 3 + COMPACT_GAP * 2),
    THREE_COLUMNS(COMPACT_KEY_WIDTH * 3 + COMPACT_GAP * 2, COMPACT_KEY_HEIGHT * 2 + COMPACT_GAP),
}

@Composable
private fun KeyBlockKeys(block: KeyBlock, tvPowerOn: Boolean?, onKey: KeyHandler) {
    if (block == KeyBlock.SIDE) return SideKeys(tvPowerOn, onKey)
    val size = Modifier.size(width = COMPACT_KEY_WIDTH, height = COMPACT_KEY_HEIGHT)
    val shape = RoundedCornerShape(12.dp)
    val keys: List<@Composable () -> Unit> = listOf(
        { BackKey(onKey, size, shape) },
        { HomeKey(onKey, size, shape) },
        { PowerKey(tvPowerOn, onKey, size, shape) },
        { KeyButton(RemoteKey.VOLUME_DOWN, "Volume down", onKey, size, shape) { Text("Vol −") } },
        { KeyButton(RemoteKey.VOLUME_UP, "Volume up", onKey, size, shape) { Text("Vol +") } },
        { KeyButton(RemoteKey.MUTE, "Mute", onKey, size, shape) { Text("Mute") } },
    )
    // Two columns: Back and Home on top, then volume, then mute and power.
    val rows = if (block == KeyBlock.THREE_COLUMNS) keys.chunked(3) else listOf(listOf(keys[0], keys[1]), listOf(keys[3], keys[4]), listOf(keys[5], keys[2]))
    Column(verticalArrangement = Arrangement.spacedBy(COMPACT_GAP)) {
        rows.forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(COMPACT_GAP)) { row.forEach { it() } } }
    }
}

/**
 * The D-pad, or the touchpad in mouse mode, beside or above [block], filling [maxWidth] by [maxHeight].
 * A [tvShaped] touchpad goes above the keys when it is wider there, and is cut to 16:9.
 */
@Composable
private fun PadBeside(
    block: KeyBlock,
    vertical: Boolean,
    mouse: Boolean,
    pointer: PointerActions,
    tvPowerOn: Boolean?,
    onKey: KeyHandler,
    maxWidth: Dp,
    maxHeight: Dp,
    tvShaped: Boolean = false,
) {
    val gap = if (block == KeyBlock.SIDE) 32.dp else 16.dp
    val shaped = mouse && tvShaped
    // Above the keys, a 16:9 pad can take the full width; beside them it only gets what the keys leave.
    val above = vertical || shaped && maxWidth / TV_ASPECT + block.height + gap <= maxHeight
    // A window smaller than the keys gets a zero-size pad rather than a negative size, which Compose rejects.
    var padWidth = (if (above) maxWidth else maxWidth - block.width - gap).coerceAtLeast(0.dp)
    var padHeight = (if (above) maxHeight - block.height - gap else maxHeight).coerceAtLeast(0.dp)
    if (shaped) {
        padWidth = min(padWidth, padHeight * TV_ASPECT)
        padHeight = padWidth / TV_ASPECT
    }
    val pad = @Composable {
        if (mouse) {
            Touchpad(pointer, Modifier.size(width = padWidth, height = padHeight), tvShaped)
        } else {
            DPad(min(min(padWidth, padHeight), MAX_DPAD), onKey)
        }
    }
    if (above) {
        Column(verticalArrangement = Arrangement.spacedBy(gap), horizontalAlignment = Alignment.CenterHorizontally) {
            pad()
            KeyBlockKeys(block, tvPowerOn, onKey)
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
            pad()
            KeyBlockKeys(block, tvPowerOn, onKey)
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
 * Movement is in TV pixels, scaled by [TV_WIDTH_PX] / [PHONE_WIDTH_DP]. A [tvShaped] pad is the largest
 * 16:9 box in [modifier]'s area, and a swipe across its width crosses the TV.
 */
@Composable
private fun Touchpad(actions: PointerActions, modifier: Modifier, tvShaped: Boolean = false) {
    val view = LocalView.current
    val current by rememberUpdatedState(actions)
    Box(modifier, contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .then(if (tvShaped) Modifier.aspectRatio(TV_ASPECT) else Modifier.fillMaxSize())
                .semantics { contentDescription = "Touchpad" }
                .pointerInput(tvShaped) {
                    val scrollStepPx = SCROLL_STEP.toPx()
                    awaitEachGesture {
                        awaitFirstDown()
                        val tvPxPerPx = if (tvShaped && size.width > 0) {
                            TV_WIDTH_PX / size.width
                        } else {
                            TV_WIDTH_PX / (PHONE_WIDTH_DP * density)
                        }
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
private fun PreviewRemote(mode: Mode, layout: RemoteLayout) {
    val tvs = listOf(SavedTv("1", "Living room", null, null), SavedTv("2", "Bedroom", null, null))
    RemoteScreen(
        previewState(mode),
        layout = layout,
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
private fun RemotePhonePreview() {
    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface { PreviewRemote(Mode.SIMPLE, RemoteLayout.Stacked) }
    }
}

@Preview(widthDp = 840, heightDp = 760)
@Composable
private fun RemoteWidePreview() {
    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface { PreviewRemote(Mode.SIMPLE, RemoteLayout.Wide) }
    }
}
