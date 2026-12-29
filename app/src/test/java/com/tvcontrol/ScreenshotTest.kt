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
import com.tvcontrol.ui.PointerActions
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
@Config(sdk = [34], application = Application::class, qualifiers = COVER)
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val out = File("../docs/screenshots").apply { mkdirs() }
    private val record = RoborazziOptions(taskType = RoborazziTaskType.Record)
    private val tvs = listOf(
        SavedTv("1", "Living room", null, "AA:BB:CC:DD:EE:01"),
        SavedTv("2", "Bedroom", null, null),
    )

    @Test
    fun coverConnected() = remote("remote-cover.png", Mode.SIMPLE, sideBySide = false, wifi = TransportStatus.Connected(tvPowerOn = true))

    @Test
    fun coverNotConnected() = remote(
        "remote-not-connected.png",
        Mode.SIMPLE,
        sideBySide = false,
        wifi = TransportStatus.Unavailable("TV not reachable; retrying in 10 s"),
        bluetooth = TransportStatus.Unavailable("TV not paired"),
    )

    @Test
    fun coverMouse() = remote(
        "remote-mouse.png",
        Mode.MOUSE,
        sideBySide = false,
        wifi = TransportStatus.Connected(tvPowerOn = true),
        bluetooth = TransportStatus.Connected(),
    )

    @Test
    fun coverMore() = remote("remote-more.png", Mode.MORE, sideBySide = false, wifi = TransportStatus.Connected(tvPowerOn = true))

    @Test
    @Config(qualifiers = INNER)
    fun innerMore() = remote("remote-inner-more.png", Mode.MORE, sideBySide = true, wifi = TransportStatus.Connected(tvPowerOn = true))

    @Test
    @Config(qualifiers = INNER)
    fun innerKeyboard() = remote(
        "remote-inner-keyboard.png",
        Mode.KEYBOARD,
        sideBySide = true,
        wifi = TransportStatus.Connected(tvPowerOn = true, textFieldFocused = true),
    )

    private fun remote(
        file: String,
        mode: Mode,
        sideBySide: Boolean,
        wifi: TransportStatus,
        bluetooth: TransportStatus = TransportStatus.Unavailable("TV not connected"),
    ) {
        val state = RemoteState(wifi, bluetooth, mode, (wifi as? TransportStatus.Connected)?.tvPowerOn)
        show {
            RemoteScreen(
                state = state,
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

// Galaxy Z Fold 7 in dp, roughly: the cover screen, and the inner screen held upright.
private const val COVER = "w411dp-h914dp-xxhdpi"
private const val INNER = "w840dp-h900dp-xhdpi"
