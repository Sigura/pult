package com.tvcontrol.ui

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.bluetooth.BluetoothAdapter
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowMetricsCalculator
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import com.tvcontrol.AppLog
import com.tvcontrol.BuildConfig
import com.tvcontrol.LogEvent
import com.tvcontrol.RemoteViewModel
import com.tvcontrol.Screen
import kotlinx.coroutines.launch

@Composable
fun App(viewModel: RemoteViewModel) {
    val screen by viewModel.screen.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tvs by viewModel.tvs.collectAsStateWithLifecycle()
    val currentTv by viewModel.currentTv.collectAsStateWithLifecycle()
    val tvShapedTouchpad by viewModel.tvShapedTouchpad.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    val openTvs = { afterUnlock(activity, "TVs screen") { viewModel.show(Screen.TVS) } }
    val scope = rememberCoroutineScope()
    var notificationPrompt by rememberSaveable { mutableStateOf(false) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.notificationPermissionResult(it)
    }
    val askNotifications: () -> Unit = {
        scope.launch {
            val granted = activity?.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!granted && viewModel.firstNotificationAsk()) notificationPrompt = true
        }
    }
    val bluetoothPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.bluetoothPermissionResult(it)
        askNotifications()
    }
    // Apps may not switch Bluetooth on themselves; Android asks the user in a dialog.
    val bluetoothEnable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        AppLog.info("turn on Bluetooth: ${if (it.resultCode == Activity.RESULT_OK) "allowed" else "declined"}")
    }
    var bluetoothPrompt by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Asked from the unlocked app only: Bluetooth before the service first registers the HID app, then notifications.
        val locked = activity?.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false
        if (!locked) {
            val granted = activity?.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            if (!granted && viewModel.firstBluetoothAsk()) bluetoothPrompt = true else askNotifications()
        }
        if (viewModel.hasNoTvs()) openTvs()
    }
    if (bluetoothPrompt) {
        val notNow = {
            bluetoothPrompt = false
            AppLog.info("Bluetooth permission not asked")
            askNotifications()
        }
        AlertDialog(
            onDismissRequest = notNow,
            title = { Text("Bluetooth") },
            text = {
                Text(
                    "With the \"Nearby devices\" permission, the phone can also act as a Bluetooth keyboard and mouse for the TV. " +
                        "That gives mouse mode, and keys for TVs without Android TV. Wi-Fi works without it.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    bluetoothPrompt = false
                    AppLog.info("asking for Bluetooth permission")
                    bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
                }) { Text("Continue") }
            },
            dismissButton = { TextButton(onClick = notNow) { Text("Not now") } },
        )
    }
    if (notificationPrompt) {
        AlertDialog(
            onDismissRequest = {
                notificationPrompt = false
                AppLog.info("notification permission not asked")
            },
            text = { Text("Notifications put OK, Back and Power on the lock screen.") },
            confirmButton = {
                TextButton(onClick = {
                    notificationPrompt = false
                    AppLog.info("asking for notification permission")
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = {
                    notificationPrompt = false
                    AppLog.info("notification permission not asked")
                }) { Text("Not now") }
            },
        )
    }
    BackHandler(enabled = screen != Screen.REMOTE) {
        viewModel.show(if (screen == Screen.LOG) Screen.SETTINGS else Screen.REMOTE)
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            when (screen) {
                Screen.REMOTE -> RemoteScreen(
                    state = state,
                    layout = rememberRemoteLayout(),
                    currentTv = currentTv,
                    tvs = tvs,
                    onSelectTv = viewModel::selectTv,
                    onManageTvs = openTvs,
                    onKey = viewModel::sendKey,
                    onText = viewModel::sendText,
                    pointer = PointerActions(viewModel::movePointer, viewModel::click, viewModel::scroll),
                    onMode = viewModel::setMode,
                    onRetry = viewModel::reconnect,
                    onSettings = { afterUnlock(activity, "settings") { viewModel.show(Screen.SETTINGS) } },
                    onBluetoothOn = {
                        afterUnlock(activity, "turn on Bluetooth") { bluetoothEnable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
                    },
                    tvShapedTouchpad = tvShapedTouchpad,
                    onKeyboardLayout = viewModel::setKeyboardLayout,
                )
                Screen.TVS -> TvsScreen(
                    wifiStatus = state.wifi,
                    bluetoothStatus = state.bluetooth,
                    onBluetoothPermission = viewModel::bluetoothPermissionResult,
                    onBack = { viewModel.show(Screen.REMOTE) },
                    onDone = { viewModel.show(Screen.REMOTE) },
                )
                Screen.SETTINGS -> SettingsScreen(
                    onBack = { viewModel.show(Screen.REMOTE) },
                    onTvs = openTvs,
                    tvShapedTouchpad = tvShapedTouchpad,
                    onTvShapedTouchpad = viewModel::setTvShapedTouchpad,
                    onLog = { viewModel.show(Screen.LOG) },
                )
                Screen.LOG -> LogScreen(onBack = { viewModel.show(Screen.SETTINGS) })
            }
        }
    }
}

/** Pairing and settings stay behind the lock screen: runs [open] only once the phone is unlocked. */
private fun afterUnlock(activity: Activity?, what: String, open: () -> Unit) {
    val keyguard = activity?.getSystemService(KeyguardManager::class.java)
    if (activity == null || keyguard?.isKeyguardLocked != true) {
        open()
        return
    }
    AppLog.info("$what: asking for unlock")
    keyguard.requestDismissKeyguard(
        activity,
        object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                AppLog.info("unlocked, opening $what")
                open()
            }

            override fun onDismissCancelled() = AppLog.info("unlock cancelled, $what stays closed")
            override fun onDismissError() = AppLog.error("unlock request failed, $what stays closed")
        },
    )
}

/** The remote's layout from the window size and the fold's posture only, never from the device model. */
@Composable
private fun rememberRemoteLayout(): RemoteLayout {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current.density
    val fold by remember(activity) {
        activity?.let { a ->
            WindowInfoTracker.getOrCreate(a).windowLayoutInfo(a).map { info -> info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull() }
        } ?: flowOf(null)
    }.collectAsStateWithLifecycle(null)
    return remember(configuration, density, fold) {
        val bounds = WindowMetricsCalculator.getOrCreate().computeCurrentWindowMetrics(context).bounds
        remoteLayout(bounds.width() / density, bounds.height() / density, fold, density)
    }
}

/** [fold] bounds are window pixels; [density] turns them into dp. */
internal fun remoteLayout(widthDp: Float, heightDp: Float, fold: FoldingFeature?, density: Float): RemoteLayout {
    if (fold?.state == FoldingFeature.State.HALF_OPENED) {
        val hinge = fold.bounds
        return if (fold.orientation == FoldingFeature.Orientation.HORIZONTAL) {
            RemoteLayout.Tabletop((hinge.top / density).dp, (hinge.bottom / density).dp)
        } else {
            RemoteLayout.Book((hinge.left / density).dp, (hinge.right / density).dp)
        }
    }
    val sizeClass = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp, heightDp)
    return when {
        !sizeClass.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND) -> RemoteLayout.Short
        sizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) -> RemoteLayout.Wide
        // Compact width but not tall enough for the D-pad below the other keys: Flip cover screen, pop-up window.
        heightDp < TALL_MIN_HEIGHT_DP || heightDp < widthDp * TALL_MIN_RATIO -> RemoteLayout.Short
        else -> RemoteLayout.Stacked
    }
}

private const val TALL_MIN_HEIGHT_DP = 640f
private const val TALL_MIN_RATIO = 1.4f

@Composable
internal fun Header(title: String, onBack: () -> Unit, action: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(4.dp)) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        action()
    }
}

@Composable
private fun SettingsScreen(
    onBack: () -> Unit,
    onTvs: () -> Unit,
    tvShapedTouchpad: Boolean,
    onTvShapedTouchpad: (Boolean) -> Unit,
    onLog: () -> Unit,
) {
    Column {
        Header("Settings", onBack)
        Column(Modifier.fillMaxWidth().clickable(onClick = onTvs).padding(16.dp)) {
            Text("TVs", style = MaterialTheme.typography.bodyLarge)
            Text("Pair, rename, remove and reorder", style = MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = tvShapedTouchpad, role = Role.Switch, onValueChange = onTvShapedTouchpad)
                .padding(16.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("Touchpad shaped like the TV", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Mouse mode: a 16:9 touchpad as wide as the screen, and a swipe across it crosses the TV",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = tvShapedTouchpad, onCheckedChange = null)
        }
        HorizontalDivider()
        Text(
            "Connection log",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onLog).padding(16.dp),
        )
        HorizontalDivider()
        Text(
            "Version ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(16.dp),
        )
    }
}

@Composable
private fun LogScreen(onBack: () -> Unit) {
    val events by AppLog.events.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Column {
        Header("Connection log", onBack) {
            TextButton(onClick = {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard.setPrimaryClip(ClipData.newPlainText("tvcontrol log", events.reversed().joinToString("\n")))
            }) { Text("Copy all") }
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
            items(events) { event -> LogRow(event) }
        }
    }
}

@Composable
private fun LogRow(event: LogEvent) {
    Text(
        event.toString(),
        style = MaterialTheme.typography.bodySmall,
        fontFamily = FontFamily.Monospace,
        color = if (event.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(vertical = 2.dp),
    )
}
