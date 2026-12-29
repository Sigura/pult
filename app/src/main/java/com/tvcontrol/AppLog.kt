package com.tvcontrol

import com.tvcontrol.protocol.ProtocolLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalTime
import java.time.format.DateTimeFormatter

data class LogEvent(val time: LocalTime, val isError: Boolean, val text: String) {
    override fun toString() = "${time.format(TIME_FORMAT)} ${if (isError) "E" else "I"} $text"

    private companion object {
        val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    }
}

/** The app's one logger: the last [MAX_EVENTS] events, newest first. Never pass key material or pairing codes. */
object AppLog : ProtocolLogger {
    private const val MAX_EVENTS = 200
    private val _events = MutableStateFlow<List<LogEvent>>(emptyList())
    val events: StateFlow<List<LogEvent>> = _events.asStateFlow()

    override fun info(message: String) = add(LogEvent(LocalTime.now(), false, message))

    override fun error(message: String, cause: Throwable?) =
        add(LogEvent(LocalTime.now(), true, if (cause == null) message else "$message: ${describe(cause)}"))

    private fun add(event: LogEvent) {
        android.util.Log.println(if (event.isError) android.util.Log.ERROR else android.util.Log.INFO, "tvcontrol", event.text)
        _events.update { (listOf(event) + it).take(MAX_EVENTS) }
    }

    private fun describe(cause: Throwable): String =
        generateSequence(cause) { it.cause.takeIf { next -> next !== it } }
            .take(5)
            .joinToString(" <- ") { "${it.javaClass.simpleName}: ${it.message}" }
}
