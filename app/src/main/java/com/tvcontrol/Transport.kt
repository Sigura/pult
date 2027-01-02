package com.tvcontrol

import android.view.KeyEvent
import com.tvcontrol.protocol.KeyDirection
import com.tvcontrol.protocol.ProtocolLogger
import com.tvcontrol.protocol.VolumeInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class TransportKind(val label: String) { WIFI("Wi-Fi"), BLUETOOTH("Bluetooth") }

sealed interface TransportStatus {
    data class Unavailable(val reason: String) : TransportStatus
    data object Available : TransportStatus
    data object Connecting : TransportStatus
    /** [volume]: the TV's level, reported over Wi-Fi only. */
    data class Connected(
        val tvPowerOn: Boolean? = null,
        val textFieldFocused: Boolean = false,
        val volume: VolumeInfo? = null,
    ) : TransportStatus
}

/** [holds]: a press longer than the hold time is sent as START_LONG and END_LONG, so the TV sees a long press. */
enum class RemoteKey(val keyCode: Int, val repeats: Boolean = false, val holds: Boolean = repeats) {
    UP(KeyEvent.KEYCODE_DPAD_UP, repeats = true),
    DOWN(KeyEvent.KEYCODE_DPAD_DOWN, repeats = true),
    LEFT(KeyEvent.KEYCODE_DPAD_LEFT, repeats = true),
    RIGHT(KeyEvent.KEYCODE_DPAD_RIGHT, repeats = true),
    OK(KeyEvent.KEYCODE_DPAD_CENTER, holds = true),
    BACK(KeyEvent.KEYCODE_BACK, holds = true),
    HOME(KeyEvent.KEYCODE_HOME, holds = true),
    VOLUME_UP(KeyEvent.KEYCODE_VOLUME_UP, repeats = true),
    VOLUME_DOWN(KeyEvent.KEYCODE_VOLUME_DOWN, repeats = true),
    MUTE(KeyEvent.KEYCODE_VOLUME_MUTE),
    PLAY_PAUSE(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE),
    POWER(KeyEvent.KEYCODE_POWER),
    DELETE(KeyEvent.KEYCODE_DEL, repeats = true),
    ENTER(KeyEvent.KEYCODE_ENTER),
    INPUT(KeyEvent.KEYCODE_TV_INPUT),
    HDMI_1(KeyEvent.KEYCODE_TV_INPUT_HDMI_1),
    HDMI_2(KeyEvent.KEYCODE_TV_INPUT_HDMI_2),
    HDMI_3(KeyEvent.KEYCODE_TV_INPUT_HDMI_3),
    HDMI_4(KeyEvent.KEYCODE_TV_INPUT_HDMI_4),
    DIGIT_0(KeyEvent.KEYCODE_0),
    DIGIT_1(KeyEvent.KEYCODE_1),
    DIGIT_2(KeyEvent.KEYCODE_2),
    DIGIT_3(KeyEvent.KEYCODE_3),
    DIGIT_4(KeyEvent.KEYCODE_4),
    DIGIT_5(KeyEvent.KEYCODE_5),
    DIGIT_6(KeyEvent.KEYCODE_6),
    DIGIT_7(KeyEvent.KEYCODE_7),
    DIGIT_8(KeyEvent.KEYCODE_8),
    DIGIT_9(KeyEvent.KEYCODE_9),
    CHANNEL_UP(KeyEvent.KEYCODE_CHANNEL_UP, repeats = true),
    CHANNEL_DOWN(KeyEvent.KEYCODE_CHANNEL_DOWN, repeats = true),
    RED(KeyEvent.KEYCODE_PROG_RED),
    GREEN(KeyEvent.KEYCODE_PROG_GREEN),
    YELLOW(KeyEvent.KEYCODE_PROG_YELLOW),
    BLUE(KeyEvent.KEYCODE_PROG_BLUE),
    GUIDE(KeyEvent.KEYCODE_GUIDE),
    INFO(KeyEvent.KEYCODE_INFO),
    CAPTIONS(KeyEvent.KEYCODE_CAPTIONS),
    AUDIO_TRACK(KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK),
    MENU(KeyEvent.KEYCODE_MENU),
    SETTINGS(KeyEvent.KEYCODE_SETTINGS),
    TV(KeyEvent.KEYCODE_TV),
    REWIND(KeyEvent.KEYCODE_MEDIA_REWIND, repeats = true),
    PLAY(KeyEvent.KEYCODE_MEDIA_PLAY),
    FAST_FORWARD(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, repeats = true),
    PREVIOUS(KeyEvent.KEYCODE_MEDIA_PREVIOUS),
    PAUSE(KeyEvent.KEYCODE_MEDIA_PAUSE),
    NEXT(KeyEvent.KEYCODE_MEDIA_NEXT),
    STOP(KeyEvent.KEYCODE_MEDIA_STOP),
    RECORD(KeyEvent.KEYCODE_MEDIA_RECORD),
}

/** The UI talks only to this. */
interface Transport {
    val kind: TransportKind
    val status: StateFlow<TransportStatus>
    suspend fun connect()
    fun disconnect()
    fun sendKey(key: RemoteKey, direction: KeyDirection = KeyDirection.SHORT)
    /** Returns a line for the status bar naming what it could not send, or null once all of [text] is sent. */
    fun sendText(text: String): String?
    fun movePointer(dx: Int, dy: Int)
    fun click(right: Boolean)
    fun scroll(steps: Int)
}

class FakeTransport(
    override val kind: TransportKind,
    initial: TransportStatus,
    private val logger: ProtocolLogger = AppLog,
) : Transport {
    private val _status = MutableStateFlow(initial)
    override val status: StateFlow<TransportStatus> = _status.asStateFlow()

    fun setStatus(status: TransportStatus) {
        logger.info("fake ${kind.label}: status $status")
        _status.value = status
    }

    override suspend fun connect() {
        if (_status.value !is TransportStatus.Available) return
        setStatus(TransportStatus.Connecting)
        delay(300)
        setStatus(TransportStatus.Connected(tvPowerOn = true))
    }

    override fun disconnect() {
        if (_status.value is TransportStatus.Unavailable) return
        setStatus(TransportStatus.Available)
    }

    override fun sendKey(key: RemoteKey, direction: KeyDirection) = logger.info("fake ${kind.label}: key $key $direction")
    override fun sendText(text: String): String? {
        logger.info("fake ${kind.label}: text, ${text.length} chars")
        return null
    }
    override fun movePointer(dx: Int, dy: Int) = logger.info("fake ${kind.label}: pointer $dx,$dy")
    override fun click(right: Boolean) = logger.info("fake ${kind.label}: ${if (right) "right" else "left"} click")
    override fun scroll(steps: Int) = logger.info("fake ${kind.label}: scroll $steps")
}
