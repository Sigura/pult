package com.tvcontrol

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.tvcontrol.ui.PointerActions
import com.tvcontrol.ui.RemoteLayout
import com.tvcontrol.ui.RemoteScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * README screenshots, rendered on the JVM without a device:
 * `./gradlew :app:testDebugUnitTest --tests '*ScreenshotTest*'` writes them to docs/screenshots.
 * The plain Application skips TvControlApp's crash handler and exit-reason lookup.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = PHONE)
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val out = File("../docs/screenshots").apply { mkdirs() }
    private val record = RoborazziOptions(taskType = RoborazziTaskType.Record)
    private val tvs = listOf(
        SavedTv("1", "Living room", null, "AA:BB:CC:DD:EE:01"),
        SavedTv("2", "Bedroom", null, null),
    )

    @Test
    fun phoneConnected() = remote("remote-phone.png", Mode.SIMPLE, RemoteLayout.Stacked, wifi = TransportStatus.Connected(tvPowerOn = true))

    @Test
    fun phoneNotConnected() = remote(
        "remote-not-connected.png",
        Mode.SIMPLE,
        RemoteLayout.Stacked,
        wifi = TransportStatus.Unavailable("TV not reachable; retrying in 10 s"),
        bluetooth = TransportStatus.Unavailable("TV not paired"),
    )

    @Test
    fun phoneMouse() = remote(
        "remote-mouse.png",
        Mode.MOUSE,
        RemoteLayout.Stacked,
        wifi = TransportStatus.Connected(tvPowerOn = true),
        bluetooth = TransportStatus.Connected(),
    )

    @Test
    fun phoneMore() = remote("remote-phone-more.png", Mode.MORE, RemoteLayout.Stacked, wifi = TransportStatus.Connected(tvPowerOn = true))

    @Test
    @Config(qualifiers = FLIP_COVER)
    fun flipCover() = remote("remote-flip-cover.png", Mode.SIMPLE, RemoteLayout.Short, wifi = TransportStatus.Connected(tvPowerOn = true))

    @Test
    @Config(qualifiers = POPUP)
    fun popUp() = remote("remote-popup.png", Mode.SIMPLE, RemoteLayout.Short, wifi = TransportStatus.Connected(tvPowerOn = true))

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun landscape() = remote("remote-landscape.png", Mode.SIMPLE, RemoteLayout.Short, wifi = TransportStatus.Connected(tvPowerOn = true))

    @Test
    @Config(qualifiers = WIDE)
    fun wideMore() = remote("remote-wide-more.png", Mode.MORE, RemoteLayout.Wide, wifi = TransportStatus.Connected(tvPowerOn = true))

    @Test
    @Config(qualifiers = WIDE)
    fun wideKeyboard() = remote(
        "remote-wide-keyboard.png",
        Mode.KEYBOARD,
        RemoteLayout.Wide,
        wifi = TransportStatus.Connected(tvPowerOn = true, textFieldFocused = true),
    )

    @Test
    fun tabletop() = remote("remote-tabletop.png", Mode.SIMPLE, FLIP_TABLETOP, wifi = TransportStatus.Connected(tvPowerOn = true))

    @Test
    fun tabletopMouse() = remote(
        "remote-tabletop-mouse.png",
        Mode.MOUSE,
        FLIP_TABLETOP,
        wifi = TransportStatus.Connected(tvPowerOn = true),
        bluetooth = TransportStatus.Connected(),
    )

    @Test
    @Config(qualifiers = WIDE)
    fun book() = remote("remote-book.png", Mode.SIMPLE, FOLD_BOOK, wifi = TransportStatus.Connected(tvPowerOn = true))

    // The size Samsung's Flex Window codelab gives for a cover screen widget.
    @Test
    @Config(qualifiers = FLIP_COVER)
    fun coverWidget() {
        show {
            AndroidView(
                factory = { RemoteWidget.views(it, tvs[0].name, connected = true).apply(it, null) },
                modifier = Modifier.size(352.dp, 339.dp),
            )
        }
        compose.onRoot().captureRoboImage(File(out, "widget-cover.png").path, record)
    }

    private fun remote(
        file: String,
        mode: Mode,
        layout: RemoteLayout,
        wifi: TransportStatus,
        bluetooth: TransportStatus = TransportStatus.Unavailable("TV not connected"),
    ) {
        val state = RemoteState(wifi, bluetooth, mode, (wifi as? TransportStatus.Connected)?.tvPowerOn)
        show {
            RemoteScreen(
                state = state,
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
        compose.onRoot().captureRoboImage(File(out, file).path, record)
    }

    private fun show(content: @Composable () -> Unit) {
        // A blinking text cursor never lets the clock go idle; a fixed clock makes every frame the same.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface { content() }
            }
        }
        compose.mainClock.advanceTimeBy(1_000)
    }
}

// Window sizes in dp, roughly. PHONE: a slab phone or a flip's inner screen. FLIP_COVER: a 4.1-inch cover
// screen (948 x 1048 px). POPUP: a pop-up window. WIDE: a fold's inner screen held upright.
private const val PHONE = "w411dp-h914dp-xxhdpi"
private const val FLIP_COVER = "w360dp-h400dp-xxhdpi"
private const val POPUP = "w360dp-h560dp-xhdpi"
private const val LANDSCAPE = "w914dp-h411dp-land-xxhdpi"
private const val WIDE = "w840dp-h900dp-xhdpi"

// Half-opened, with the hinge across the middle of the window.
private val FLIP_TABLETOP = RemoteLayout.Tabletop(457.dp, 457.dp)
private val FOLD_BOOK = RemoteLayout.Book(420.dp, 420.dp)
