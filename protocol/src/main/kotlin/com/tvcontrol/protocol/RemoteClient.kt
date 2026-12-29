package com.tvcontrol.protocol

import com.tvcontrol.protocol.ProtocolException.Reason
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import remote.Remotemessage.RemoteConfigure
import remote.Remotemessage.RemoteDeviceInfo
import remote.Remotemessage.RemoteDirection
import remote.Remotemessage.RemoteEditInfo
import remote.Remotemessage.RemoteImeBatchEdit
import remote.Remotemessage.RemoteImeObject
import remote.Remotemessage.RemoteKeyCode
import remote.Remotemessage.RemoteKeyInject
import remote.Remotemessage.RemoteMessage
import remote.Remotemessage.RemotePingResponse
import remote.Remotemessage.RemoteSetActive
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.IOException
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket

private const val HANDSHAKE_TIMEOUT_MS = 10_000

// The TV pings every 5 s; the reference drops the connection after 16 s without a message.
private const val IDLE_TIMEOUT_MS = 16_000

private object Feature {
    const val PING = 1 shl 0
    const val KEY = 1 shl 1
    const val IME = 1 shl 2
    const val POWER = 1 shl 5
    const val VOLUME = 1 shl 6
    const val APP_LINK = 1 shl 9
}

enum class KeyDirection { SHORT, START_LONG, END_LONG }

enum class ConnectionState { CONNECTING, READY, CLOSED }

data class VolumeInfo(val level: Int, val max: Int, val muted: Boolean)

data class RemoteState(
    val connection: ConnectionState = ConnectionState.CONNECTING,
    /** Null until the TV reports it. */
    val isOn: Boolean? = null,
    val volume: VolumeInfo? = null,
    val textFieldFocused: Boolean = false,
    val error: ProtocolException? = null,
)

/**
 * Control connection on [port]. Accepts only [serverCertificate], the one [PairingClient.finish]
 * returned. [socket] must already be connected. Send calls never block and may come from any thread.
 */
class RemoteClient(
    private val socket: Socket,
    private val host: String,
    private val identity: ClientIdentity,
    private val serverCertificate: X509Certificate,
    private val logger: ProtocolLogger,
    private val port: Int = CONTROL_PORT,
) : Closeable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val outbox = Channel<Pair<String, RemoteMessage>>(Channel.UNLIMITED)
    private val _state = MutableStateFlow(RemoteState())
    val state: StateFlow<RemoteState> = _state.asStateFlow()

    private var activeFeatures =
        Feature.PING or Feature.KEY or Feature.POWER or Feature.VOLUME or Feature.APP_LINK or Feature.IME

    private val imeLock = Any()
    private var imeCounter = 0
    private var fieldCounter = 0
    private var hasImeCounter = false
    private var hasFieldCounter = false
    private var pingLogged = false

    /** Returns once the TV reports remote_start; throws [ProtocolException] if the connection ends first. */
    suspend fun connect() {
        val started = CompletableDeferred<Unit>()
        val ssl = withContext(Dispatchers.IO) {
            startTls(socket, host, port, identity, serverCertificate, HANDSHAKE_TIMEOUT_MS, logger)
        }
        scope.launch { writeLoop(ssl) }
        scope.launch { readLoop(ssl, started) }
        started.await()
    }

    /** [keyCode] is an Android KeyEvent code; RemoteKeyCode uses the same numbers. */
    fun sendKey(keyCode: Int, direction: KeyDirection = KeyDirection.SHORT) {
        val code = requireNotNull(RemoteKeyCode.forNumber(keyCode)) { "unknown key code $keyCode" }
        val dir = when (direction) {
            KeyDirection.SHORT -> RemoteDirection.SHORT
            KeyDirection.START_LONG -> RemoteDirection.START_LONG
            KeyDirection.END_LONG -> RemoteDirection.END_LONG
        }
        // Not logged: key presses would push the connection events out of the app's short log.
        send(
            "",
            RemoteMessage.newBuilder()
                .setRemoteKeyInject(RemoteKeyInject.newBuilder().setKeyCode(code).setDirection(dir))
                .build(),
        )
    }

    /** Inserts [text] at the cursor of the TV's focused field. */
    fun sendText(text: String) {
        require(text.isNotEmpty()) { "text is empty" }
        // The reference uses Python len(), which counts code points.
        val length = text.codePointCount(0, text.length)
        val (ime, field) = synchronized(imeLock) { imeCounter to fieldCounter }
        val edit = RemoteImeBatchEdit.newBuilder()
            .setImeCounter(ime)
            .setFieldCounter(field)
            .addEditInfo(
                RemoteEditInfo.newBuilder()
                    .setInsert(1)
                    .setTextFieldStatus(RemoteImeObject.newBuilder().setStart(length).setEnd(length).setValue(text)),
            )
        send(
            "remote_ime_batch_edit ($length chars, ime_counter $ime, field_counter $field)",
            RemoteMessage.newBuilder().setRemoteImeBatchEdit(edit).build(),
        )
    }

    override fun close() {
        if (_state.value.connection == ConnectionState.CLOSED) return
        logger.info("closing control connection")
        end(null)
    }

    private fun send(description: String, message: RemoteMessage) {
        if (outbox.trySend(description to message).isFailure) {
            logger.error("not connected, dropped $description")
        }
    }

    private suspend fun writeLoop(ssl: SSLSocket) {
        val output = BufferedOutputStream(ssl.outputStream)
        try {
            for ((description, message) in outbox) {
                if (description.isNotEmpty()) logger.info("send $description")
                message.writeDelimitedTo(output)
                output.flush()
            }
        } catch (e: SSLException) {
            end(ProtocolException(Reason.TLS_FAILED, "TLS failed while sending; the TV may need pairing again", e))
        } catch (e: IOException) {
            end(ProtocolException(Reason.CLOSED, "sending to the TV failed", e))
        }
    }

    private fun readLoop(ssl: SSLSocket, started: CompletableDeferred<Unit>) {
        val error = try {
            ssl.soTimeout = IDLE_TIMEOUT_MS
            readUntilClosed(ssl, started)
        } catch (e: ProtocolException) {
            e
        } catch (e: SocketTimeoutException) {
            ProtocolException(Reason.TIMEOUT, "no message from the TV for ${IDLE_TIMEOUT_MS / 1000} s", e)
        } catch (e: SSLException) {
            // TLS 1.3 checks the client certificate after the handshake, so the TV refusing it shows up here.
            ProtocolException(Reason.TLS_FAILED, "TLS failed; the TV may need pairing again", e)
        } catch (e: IOException) {
            ProtocolException(Reason.CLOSED, "connection to the TV lost", e)
        }
        end(error)
        started.completeExceptionally(_state.value.error ?: ProtocolException(Reason.CLOSED, "closed before the TV was ready"))
    }

    private fun readUntilClosed(ssl: SSLSocket, started: CompletableDeferred<Unit>): Nothing {
        val input = ssl.inputStream
        while (true) {
            val message = RemoteMessage.parseDelimitedFrom(input)
                ?: throw ProtocolException(Reason.CLOSED, "TV closed the connection")
            handle(message, started)
        }
    }

    private fun handle(message: RemoteMessage, started: CompletableDeferred<Unit>) {
        when {
            message.hasRemoteConfigure() -> {
                val device = message.remoteConfigure.deviceInfo
                val supported = message.remoteConfigure.code1
                logger.info(
                    "received remote_configure: ${device.vendor} ${device.model} app ${device.appVersion}, " +
                        "features 0x${supported.toString(16)}",
                )
                if (supported and Feature.KEY == 0) logger.error("TV does not support keys")
                activeFeatures = activeFeatures and supported
                send(
                    "remote_configure features 0x${activeFeatures.toString(16)}",
                    RemoteMessage.newBuilder().setRemoteConfigure(
                        RemoteConfigure.newBuilder()
                            .setCode1(activeFeatures)
                            .setDeviceInfo(
                                RemoteDeviceInfo.newBuilder()
                                    .setUnknown1(1)
                                    .setUnknown2("1")
                                    .setPackageName("atvremote")
                                    .setAppVersion("1.0.0"),
                            ),
                    ).build(),
                )
            }
            message.hasRemoteSetActive() -> {
                logger.info("received remote_set_active")
                send(
                    "remote_set_active 0x${activeFeatures.toString(16)}",
                    RemoteMessage.newBuilder()
                        .setRemoteSetActive(RemoteSetActive.newBuilder().setActive(activeFeatures))
                        .build(),
                )
            }
            message.hasRemoteImeKeyInject() -> {
                val inject = message.remoteImeKeyInject
                synchronized(imeLock) {
                    imeCounter = inject.appInfo.counter
                    fieldCounter = inject.textFieldStatus.counterField
                    hasImeCounter = imeCounter != 0
                    hasFieldCounter = fieldCounter != 0
                }
                logger.info(
                    "received remote_ime_key_inject: app ${inject.appInfo.appPackage}, " +
                        "ime_counter ${inject.appInfo.counter}, field_counter ${inject.textFieldStatus.counterField}",
                )
            }
            message.hasRemoteImeShowRequest() -> {
                val request = message.remoteImeShowRequest
                val focused = request.hasRemoteTextFieldStatus()
                if (focused) {
                    synchronized(imeLock) {
                        fieldCounter = request.remoteTextFieldStatus.counterField
                        hasFieldCounter = true
                    }
                }
                logger.info("received remote_ime_show_request: text field ${if (focused) "focused" else "not focused"}")
                _state.update { it.copy(textFieldFocused = focused) }
            }
            message.hasRemoteImeBatchEdit() -> {
                val edit = message.remoteImeBatchEdit
                synchronized(imeLock) {
                    if (!hasImeCounter) imeCounter = edit.imeCounter
                    if (!hasFieldCounter) fieldCounter = edit.fieldCounter
                }
                logger.info("received remote_ime_batch_edit: ime_counter ${edit.imeCounter}, field_counter ${edit.fieldCounter}")
            }
            message.hasRemoteSetVolumeLevel() -> {
                val v = message.remoteSetVolumeLevel
                logger.info("received remote_set_volume_level: ${v.volumeLevel}/${v.volumeMax}, muted ${v.volumeMuted}")
                _state.update { it.copy(volume = VolumeInfo(v.volumeLevel, v.volumeMax, v.volumeMuted)) }
            }
            message.hasRemoteStart() -> {
                val on = message.remoteStart.started
                logger.info("received remote_start: TV ${if (on) "on" else "off"}")
                _state.update { it.copy(connection = ConnectionState.READY, isOn = on) }
                started.complete(Unit)
            }
            message.hasRemotePingRequest() -> {
                // Pings come every 5 s; logging each would fill the log with nothing else.
                val first = !pingLogged
                pingLogged = true
                if (first) logger.info("received remote_ping_request (later pings and pongs are not logged)")
                send(
                    if (first) "remote_ping_response" else "",
                    RemoteMessage.newBuilder()
                        .setRemotePingResponse(RemotePingResponse.newBuilder().setVal1(message.remotePingRequest.val1))
                        .build(),
                )
            }
            message.hasRemoteError() -> logger.error("received remote_error: value ${message.remoteError.value}")
            else -> logger.info("received unhandled message, ${message.unhandledKinds()}")
        }
    }

    @Synchronized
    private fun end(error: ProtocolException?) {
        if (_state.value.connection == ConnectionState.CLOSED) return
        if (error != null) logged(logger, error) else logger.info("control connection closed")
        _state.update { it.copy(connection = ConnectionState.CLOSED, error = error) }
        outbox.close()
        try {
            socket.close()
        } catch (e: IOException) {
            logger.error("closing control socket failed", e)
        }
        scope.cancel()
    }
}

private fun RemoteMessage.unhandledKinds(): String = buildList {
    if (hasRemoteVoiceBegin()) add("remote_voice_begin")
    if (hasRemoteVoicePayload()) add("remote_voice_payload")
    if (hasRemoteVoiceEnd()) add("remote_voice_end")
    if (hasRemoteAdjustVolumeLevel()) add("remote_adjust_volume_level")
    if (hasRemoteSetPreferredAudioDevice()) add("remote_set_preferred_audio_device")
    if (hasRemoteResetPreferredAudioDevice()) add("remote_reset_preferred_audio_device")
    if (hasRemoteAppLinkLaunchRequest()) add("remote_app_link_launch_request")
    if (hasRemoteKeyInject()) add("remote_key_inject")
    if (hasRemotePingResponse()) add("remote_ping_response")
}.ifEmpty { listOf("none known") }.joinToString()
