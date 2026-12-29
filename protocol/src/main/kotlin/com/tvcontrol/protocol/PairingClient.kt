package com.tvcontrol.protocol

import com.google.polo.wire.protobuf.PoloProto.Configuration
import com.google.polo.wire.protobuf.PoloProto.Options
import com.google.polo.wire.protobuf.PoloProto.OuterMessage
import com.google.polo.wire.protobuf.PoloProto.PairingRequest
import com.google.polo.wire.protobuf.PoloProto.Secret
import com.google.protobuf.ByteString
import com.tvcontrol.protocol.ProtocolException.Reason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import javax.net.ssl.SSLSocket

private const val PAIRING_TIMEOUT_MS = 10_000
private const val CODE_LENGTH = 6

/**
 * Pairs with a TV on [port]: [start] makes the TV show a code, [finish] sends the secret built
 * from it and returns the TV's certificate for [RemoteClient]. [socket] must already be connected.
 */
class PairingClient(
    private val socket: Socket,
    private val host: String,
    private val identity: ClientIdentity,
    private val clientName: String,
    private val logger: ProtocolLogger,
    private val port: Int = PAIRING_PORT,
) : Closeable {
    private var ssl: SSLSocket? = null
    private lateinit var input: InputStream
    private lateinit var output: OutputStream

    suspend fun start(): Unit = withContext(Dispatchers.IO) {
        val ssl = startTls(socket, host, port, identity, pinned = null, PAIRING_TIMEOUT_MS, logger)
        this@PairingClient.ssl = ssl
        input = ssl.inputStream
        output = BufferedOutputStream(ssl.outputStream)
        guarded {
            send(
                "pairing_request",
                message().setPairingRequest(
                    PairingRequest.newBuilder().setServiceName("atvremote").setClientName(clientName),
                ),
            )
            receive("pairing_request_ack") { it.hasPairingRequestAck() }
            send(
                "options",
                message().setOptions(
                    Options.newBuilder()
                        .setPreferredRole(Options.RoleType.ROLE_TYPE_INPUT)
                        .addInputEncodings(hexEncoding()),
                ),
            )
            receive("options") { it.hasOptions() }
            send(
                "configuration",
                message().setConfiguration(
                    Configuration.newBuilder()
                        .setClientRole(Options.RoleType.ROLE_TYPE_INPUT)
                        .setEncoding(hexEncoding()),
                ),
            )
            receive("configuration_ack") { it.hasConfigurationAck() }
            logger.info("pairing: TV should now show the code")
        }
    }

    /** A code that fails the local check throws [Reason.CODE_MISMATCH]; the connection stays open for another try. */
    suspend fun finish(code: String): X509Certificate = withContext(Dispatchers.IO) {
        val ssl = checkNotNull(ssl) { "start() first" }
        val normalized = code.trim().uppercase()
        if (normalized.length != CODE_LENGTH || normalized.any { it !in '0'..'9' && it !in 'A'..'F' }) {
            throw logged(logger, ProtocolException(Reason.BAD_CODE_FORMAT, "code must be $CODE_LENGTH hex characters"))
        }
        val server = guarded {
            ssl.session.peerCertificates.firstOrNull() as? X509Certificate
                ?: throw ProtocolException(Reason.UNEXPECTED_MESSAGE, "TV sent no X.509 certificate")
        }
        val secret = guarded { pairingSecret(identity.certificate, server, normalized) }
        if ((secret[0].toInt() and 0xFF) != normalized.substring(0, 2).toInt(16)) {
            throw logged(logger, ProtocolException(Reason.CODE_MISMATCH, "code does not match the TV; check it and try again"))
        }
        guarded {
            send("secret", message().setSecret(Secret.newBuilder().setSecret(ByteString.copyFrom(secret))))
            receive("secret_ack") { it.hasSecretAck() }
        }
        logger.info("pairing done")
        server
    }

    override fun close() {
        logger.info("pairing connection closed")
        try {
            socket.close()
        } catch (e: IOException) {
            logger.error("closing pairing socket failed", e)
        }
    }

    private fun message() = OuterMessage.newBuilder()
        .setProtocolVersion(2)
        .setStatus(OuterMessage.Status.STATUS_OK)

    private fun hexEncoding() = Options.Encoding.newBuilder()
        .setType(Options.Encoding.EncodingType.ENCODING_TYPE_HEXADECIMAL)
        .setSymbolLength(CODE_LENGTH)

    private fun send(kind: String, message: OuterMessage.Builder) {
        logger.info("pairing: send $kind")
        message.build().writeDelimitedTo(output)
        output.flush()
    }

    private fun receive(expected: String, matches: (OuterMessage) -> Boolean) {
        val message = OuterMessage.parseDelimitedFrom(input)
            ?: throw ProtocolException(Reason.CLOSED, "TV closed the pairing connection while waiting for $expected")
        val kind = message.kind()
        logger.info("pairing: received $kind, status ${message.status}")
        if (message.status != OuterMessage.Status.STATUS_OK) {
            val hint = if (message.status == OuterMessage.Status.STATUS_BAD_SECRET) " (wrong code)" else ""
            throw ProtocolException(Reason.TV_REJECTED, "TV answered ${message.status}$hint while waiting for $expected")
        }
        if (!matches(message)) {
            throw ProtocolException(Reason.UNEXPECTED_MESSAGE, "expected $expected, TV sent $kind")
        }
    }

    private inline fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (e: ProtocolException) {
        throw logged(logger, e)
    } catch (e: SocketTimeoutException) {
        throw logged(logger, ProtocolException(Reason.TIMEOUT, "no answer from the TV within ${PAIRING_TIMEOUT_MS / 1000} s", e))
    } catch (e: IOException) {
        throw logged(logger, ProtocolException(Reason.CLOSED, "pairing connection failed", e))
    }
}

private fun OuterMessage.kind(): String = when {
    hasPairingRequest() -> "pairing_request"
    hasPairingRequestAck() -> "pairing_request_ack"
    hasOptions() -> "options"
    hasConfiguration() -> "configuration"
    hasConfigurationAck() -> "configuration_ack"
    hasSecret() -> "secret"
    hasSecretAck() -> "secret_ack"
    else -> "empty message"
}

/**
 * SHA-256 over client modulus, client exponent, server modulus, server exponent (each as minimal
 * unsigned big-endian bytes), then the code's last four hex characters as two bytes.
 */
internal fun pairingSecret(client: X509Certificate, server: X509Certificate, code: String): ByteArray {
    val clientKey = client.publicKey as? RSAPublicKey
        ?: throw ProtocolException(Reason.UNSUPPORTED_TV_KEY, "the phone's key is ${client.publicKey.algorithm}, pairing needs RSA")
    val serverKey = server.publicKey as? RSAPublicKey
        ?: throw ProtocolException(Reason.UNSUPPORTED_TV_KEY, "the TV's key is ${server.publicKey.algorithm}, pairing needs RSA")
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update(clientKey.modulus.unsignedBytes())
    digest.update(clientKey.publicExponent.unsignedBytes())
    digest.update(serverKey.modulus.unsignedBytes())
    digest.update(serverKey.publicExponent.unsignedBytes())
    digest.update(code.substring(2).chunked(2).map { it.toInt(16).toByte() }.toByteArray())
    return digest.digest()
}

// BigInteger.toByteArray adds a sign byte when the top bit is set; Python's int.to_bytes does not.
private fun BigInteger.unsignedBytes(): ByteArray {
    val bytes = toByteArray()
    return if (bytes.size > 1 && bytes[0] == 0.toByte()) bytes.copyOfRange(1, bytes.size) else bytes
}
