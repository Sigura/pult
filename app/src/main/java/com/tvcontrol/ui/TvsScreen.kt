package com.tvcontrol.ui

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tvcontrol.AppLog
import com.tvcontrol.BondedDevice
import com.tvcontrol.KeyboardLayout
import com.tvcontrol.Pairing
import com.tvcontrol.PairingStep
import com.tvcontrol.SavedTv
import com.tvcontrol.TransportStatus
import com.tvcontrol.TvsViewModel
import com.tvcontrol.nameDistance
import com.tvcontrol.parseMac

private const val CODE_LENGTH = 6
private const val DISCOVERABLE_S = 120

/** Saved and discovered TVs, and the only place pairing happens. [onDone] returns to the remote. */
@Composable
fun TvsScreen(
    wifiStatus: TransportStatus,
    bluetoothStatus: TransportStatus,
    onBluetoothPermission: (Boolean) -> Unit,
    onBack: () -> Unit,
    onDone: () -> Unit,
    viewModel: TvsViewModel = viewModel(),
) {
    val context = LocalContext.current
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    val current by viewModel.current.collectAsStateWithLifecycle()
    val found by viewModel.found.collectAsStateWithLifecycle()
    val bonded by viewModel.bonded.collectAsStateWithLifecycle()
    val pairing by viewModel.pairing.collectAsStateWithLifecycle()
    val onWifi by viewModel.onWifi.collectAsStateWithLifecycle()
    val wifiOffer by viewModel.wifiOffer.collectAsStateWithLifecycle()
    var renaming by remember { mutableStateOf<SavedTv?>(null) }
    var editingMac by remember { mutableStateOf<SavedTv?>(null) }
    var removing by remember { mutableStateOf<SavedTv?>(null) }
    var enteringAddress by rememberSaveable { mutableStateOf(false) }
    var btGranted by remember { mutableStateOf(context.hasPermission(Manifest.permission.BLUETOOTH_CONNECT)) }
    var btPicking by remember { mutableStateOf<BluetoothTarget?>(null) }
    var btPending by remember { mutableStateOf<BluetoothTarget?>(null) }

    val connectPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        btGranted = granted
        onBluetoothPermission(granted)
        viewModel.refreshBluetooth()
        if (granted) btPicking = btPending else if (btPending?.thenDone == true) onDone()
        btPending = null
    }
    val discoverable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_CANCELED) {
            AppLog.info("discoverable request refused")
        } else {
            AppLog.info("phone discoverable for ${result.resultCode} s")
        }
    }
    val advertisePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        AppLog.info("Bluetooth advertise permission ${if (granted) "granted" else "denied"}")
        if (granted) {
            discoverable.launch(
                Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, DISCOVERABLE_S),
            )
        }
    }
    val pickBluetooth = { target: BluetoothTarget ->
        if (btGranted) {
            btPicking = target
        } else {
            AppLog.info("asking for Bluetooth permission")
            btPending = target
            connectPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
        }
    }
    val unsaved = found.filter { tv -> saved.none { it.wifi?.host == tv.host } }

    Column(Modifier.fillMaxSize()) {
        Header("TVs", onBack)
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(saved, key = { _, tv -> tv.id }) { index, tv ->
                val isCurrent = tv.id == current?.id
                val wifiBadge = when {
                    tv.wifi == null -> "not added"
                    isCurrent && wifiStatus is TransportStatus.Connected -> "connected"
                    found.any { it.host == tv.wifi.host } -> "paired"
                    else -> "paired, not seen on this network"
                }
                val bluetoothBadge = when {
                    tv.bluetoothAddress == null -> "not added"
                    !btGranted -> "permission needed"
                    isCurrent && bluetoothStatus is TransportStatus.Connected -> "connected"
                    bonded.any { it.address == tv.bluetoothAddress } -> "paired"
                    else -> "not found"
                }
                SavedRow(
                    tv = tv,
                    wifiBadge = wifiBadge,
                    bluetoothBadge = bluetoothBadge,
                    isCurrent = isCurrent,
                    onClick = {
                        viewModel.select(tv)
                        onDone()
                    },
                    onRename = { renaming = tv },
                    onWakeMac = { editingMac = tv },
                    onBluetooth = { pickBluetooth(BluetoothTarget(tv)) },
                    onKeyboardLayout = { viewModel.setKeyboardLayout(tv, it) },
                    onPairAgain = { viewModel.pairAgain(tv) },
                    onRemove = { removing = tv },
                    onMoveUp = if (index > 0) ({ viewModel.move(tv, -1) }) else null,
                    onMoveDown = if (index < saved.lastIndex) ({ viewModel.move(tv, 1) }) else null,
                )
                HorizontalDivider()
            }
            items(unsaved, key = { "found:${it.host}" }) { tv ->
                TvRow(tv.name, "${tv.host}  ·  Wi-Fi: found, tap to pair", onClick = { viewModel.pairFound(tv) })
                HorizontalDivider()
            }
            item {
                if (onWifi) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Column {
                            Text("Looking for TVs on this Wi-Fi…", style = MaterialTheme.typography.bodyLarge)
                            Text("Android TV and Google TV devices show up here", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    TvRow("Wi-Fi is not connected", "Join the TV's network to find it", onClick = {})
                }
                HorizontalDivider()
            }
            item {
                TvRow("Add Bluetooth-only TV", "For a TV without Android TV, controlled as a keyboard and mouse", onClick = {
                    pickBluetooth(BluetoothTarget(null))
                })
                HorizontalDivider()
            }
            item {
                TvRow("Enter IP address", "For a TV that does not show up here", onClick = { enteringAddress = true })
            }
        }
    }

    btPicking?.let { target ->
        BluetoothPicker(
            target = target,
            devices = bonded,
            onPick = {
                viewModel.setBluetooth(target.tv, it)
                btPicking = null
                if (target.thenDone) onDone()
            },
            onOpenSettings = {
                AppLog.info("opening the phone's Bluetooth settings")
                context.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
            },
            onDiscoverable = { advertisePermission.launch(Manifest.permission.BLUETOOTH_ADVERTISE) },
            onDismiss = {
                btPicking = null
                if (target.thenDone) onDone()
            },
        )
    }
    renaming?.let { tv ->
        TextDialog(
            title = "Rename TV",
            initial = tv.name,
            confirm = "Rename",
            onConfirm = {
                viewModel.rename(tv, it)
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }
    editingMac?.let { tv ->
        TextDialog(
            title = "Wake-on-LAN for ${tv.name}",
            initial = tv.wakeMac.orEmpty(),
            confirm = "Save",
            onConfirm = {
                viewModel.setWakeMac(tv, it)
                editingMac = null
            },
            onDismiss = { editingMac = null },
            keyboardType = KeyboardType.Ascii,
            capitalization = KeyboardCapitalization.Characters,
            isValid = { it.isBlank() || parseMac(it) != null },
            hint = "The TV's MAC address, e.g. AA:BB:CC:DD:EE:FF. If set, Power also sends a wake-up packet " +
                "when the TV is off. Leave empty to turn it off.",
        )
    }
    removing?.let { tv ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${tv.name}?") },
            text = { Text("Its pairing is deleted. To use it again, pair with a new code from the TV.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.remove(tv)
                    removing = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
    if (enteringAddress) {
        TextDialog(
            title = "TV IP address",
            initial = "",
            confirm = "Pair",
            keyboardType = KeyboardType.Uri,
            onConfirm = {
                enteringAddress = false
                viewModel.pairAddress(it)
            },
            onDismiss = { enteringAddress = false },
        )
    }
    wifiOffer?.let { offer ->
        AlertDialog(
            onDismissRequest = viewModel::dismissWifiOffer,
            title = { Text("Pair ${offer.tv.name} over Wi-Fi too?") },
            text = {
                Text(
                    "It is on this network at ${offer.found.host}. Wi-Fi adds the TV's power state and typing into the " +
                        "TV's text fields. The TV shows a code to type here.",
                )
            },
            confirmButton = { TextButton(onClick = viewModel::acceptWifiOffer) { Text("Pair") } },
            dismissButton = { TextButton(onClick = viewModel::dismissWifiOffer) { Text("Not now") } },
        )
    }
    pairing?.let { p ->
        val step = p.step
        if (step is PairingStep.Done) {
            if (step.tv.bluetoothAddress != null) {
                LaunchedEffect(p) {
                    viewModel.cancelPairing()
                    onDone()
                }
            } else {
                val notNow = {
                    AppLog.info("Bluetooth for ${step.tv.name} not now")
                    viewModel.cancelPairing()
                    onDone()
                }
                AlertDialog(
                    onDismissRequest = notNow,
                    title = { Text("Paired. Add Bluetooth too?") },
                    text = {
                        Text(
                            "Bluetooth adds mouse mode, and keys keep working when the TV drops off Wi-Fi. " +
                                "It needs the TV bonded with this phone first; the next screen shows how.",
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            viewModel.cancelPairing()
                            pickBluetooth(BluetoothTarget(step.tv, thenDone = true))
                        }) { Text("Add Bluetooth") }
                    },
                    dismissButton = { TextButton(onClick = notNow) { Text("Not now") } },
                )
            }
        } else {
            PairingDialog(p, onCode = viewModel::submitCode, onRetry = viewModel::retryPairing, onCancel = viewModel::cancelPairing)
        }
    }
}

@Composable
private fun TvRow(title: String, subtitle: String, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        trailing()
    }
}

@Composable
private fun SavedRow(
    tv: SavedTv,
    wifiBadge: String,
    bluetoothBadge: String,
    isCurrent: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onWakeMac: () -> Unit,
    onBluetooth: () -> Unit,
    onKeyboardLayout: (KeyboardLayout) -> Unit,
    onPairAgain: () -> Unit,
    onRemove: () -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
) {
    var menu by remember { mutableStateOf(false) }
    val title = if (isCurrent) "${tv.name}  (current)" else tv.name
    val subtitle = listOfNotNull(
        tv.wifi?.host,
        "Wi-Fi: $wifiBadge",
        "Bluetooth: $bluetoothBadge",
        tv.wakeMac?.let { "Wake-on-LAN" },
        "${tv.keyboardLayout.label} keyboard".takeIf { tv.keyboardLayout != KeyboardLayout.US },
    ).joinToString("  ·  ")
    TvRow(title, subtitle, onClick) {
        // Buttons rather than drag and drop: a drag in the list would fight its scrolling.
        if (onMoveUp != null || onMoveDown != null) {
            IconButton(onClick = { onMoveUp?.invoke() }, enabled = onMoveUp != null) {
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move ${tv.name} up")
            }
            IconButton(onClick = { onMoveDown?.invoke() }, enabled = onMoveDown != null) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move ${tv.name} down")
            }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More for ${tv.name}") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text("Wake-on-LAN MAC") }, onClick = { menu = false; onWakeMac() })
                DropdownMenuItem(
                    text = { Text(if (tv.bluetoothAddress == null) "Add Bluetooth" else "Change Bluetooth") },
                    onClick = { menu = false; onBluetooth() },
                )
                if (tv.bluetoothAddress != null) {
                    // The TV's own setting decides the letters; this only has to match it.
                    val next = if (tv.keyboardLayout == KeyboardLayout.US) KeyboardLayout.RUSSIAN else KeyboardLayout.US
                    DropdownMenuItem(
                        text = { Text("Bluetooth keyboard: ${next.label}") },
                        onClick = { menu = false; onKeyboardLayout(next) },
                    )
                }
                if (tv.wifi != null) DropdownMenuItem(text = { Text("Pair again") }, onClick = { menu = false; onPairAgain() })
                DropdownMenuItem(text = { Text("Remove") }, onClick = { menu = false; onRemove() })
            }
        }
    }
}

/**
 * [tv] is the saved TV that gets the Bluetooth device, or null for a new Bluetooth-only TV.
 * [thenDone] returns to the remote once the picker closes, as it does after pairing.
 */
private data class BluetoothTarget(val tv: SavedTv?, val thenDone: Boolean = false)

/** Bonded devices, closest name match first, and the two ways to bond a TV that is missing. */
@Composable
private fun BluetoothPicker(
    target: BluetoothTarget,
    devices: List<BondedDevice>,
    onPick: (BondedDevice) -> Unit,
    onOpenSettings: () -> Unit,
    onDiscoverable: () -> Unit,
    onDismiss: () -> Unit,
) {
    val name = target.tv?.name
    val sorted = if (name == null) devices.sortedBy { it.name.lowercase() } else devices.sortedBy { nameDistance(name, it.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (name == null) "Bluetooth-only TV" else "Bluetooth for $name") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sorted.isEmpty()) Text("No devices are bonded with this phone yet.")
                LazyColumn(Modifier.heightIn(max = 240.dp)) {
                    items(sorted, key = { it.address }) { device ->
                        Column(Modifier.fillMaxWidth().clickable { onPick(device) }.padding(vertical = 8.dp)) {
                            Text(device.name, style = MaterialTheme.typography.bodyLarge)
                            Text(device.address, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                HorizontalDivider()
                Text("TV not in the list? Bond it first, either way:", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onOpenSettings) { Text("Pair from the phone's Bluetooth settings") }
                TextButton(onClick = onDiscoverable) { Text("Make this phone discoverable") }
                Text(
                    "After making the phone discoverable, on the TV open Settings, then Remotes & Accessories, " +
                        "then Add accessory, and pick this phone.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun Context.hasPermission(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

@Composable
private fun TextDialog(
    title: String,
    initial: String,
    confirm: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    keyboardType: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    isValid: (String) -> Boolean = String::isNotBlank,
    hint: String? = null,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val valid = isValid(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                isError = !valid && text.isNotBlank(),
                supportingText = hint?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(capitalization = capitalization, keyboardType = keyboardType, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (valid) onConfirm(text) }),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text) }, enabled = valid) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PairingDialog(pairing: Pairing, onCode: (String) -> Unit, onRetry: () -> Unit, onCancel: () -> Unit) {
    val step = pairing.step
    AlertDialog(
        onDismissRequest = onCancel,
        // A stray tap while reading the code off the TV must not end the pairing; Back and Cancel still do.
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text("Pair with ${pairing.target.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (step) {
                    PairingStep.Connecting -> Busy("Connecting to ${pairing.target.host}…")
                    PairingStep.Checking -> Busy("Checking the code…")
                    is PairingStep.EnterCode -> CodeField(step, onCode)
                    is PairingStep.Failed -> Text(step.message, color = MaterialTheme.colorScheme.error)
                    is PairingStep.Done -> Unit
                }
            }
        },
        confirmButton = {
            if (step is PairingStep.Failed) TextButton(onClick = onRetry) { Text("Try again") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
private fun Busy(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(24.dp))
        Text(text)
    }
}

/** The sixth character submits. A new [step] (e.g. after a wrong code) starts with an empty field. */
@Composable
private fun CodeField(step: PairingStep.EnterCode, onCode: (String) -> Unit) {
    var code by remember(step) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    Text("Type the $CODE_LENGTH-character code shown on the TV.")
    OutlinedTextField(
        value = code,
        onValueChange = { input ->
            code = input.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(CODE_LENGTH)
            if (code.length == CODE_LENGTH) onCode(code)
        },
        singleLine = true,
        isError = step.error != null,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii),
        modifier = Modifier.focusRequester(focus),
    )
    step.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    LaunchedEffect(step) { focus.requestFocus() }
}
