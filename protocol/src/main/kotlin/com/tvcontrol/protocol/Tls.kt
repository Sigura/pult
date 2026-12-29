package com.tvcontrol.protocol

import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager

private const val CLIENT_ALIAS = "client"

/** Hands the passed key to TLS directly, so a key that cannot leave Android Keystore still works. */
private class FixedKeyManager(private val identity: ClientIdentity) : X509ExtendedKeyManager() {
    override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(CLIENT_ALIAS)
    override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = CLIENT_ALIAS
    override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = CLIENT_ALIAS
    override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
    override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
    override fun getCertificateChain(alias: String?) = arrayOf(identity.certificate)
    override fun getPrivateKey(alias: String?): PrivateKey = identity.privateKey
}

/**
 * TVs use self-signed certificates. Without [pinned] (pairing) any certificate is accepted and
 * pairing returns it; with [pinned] only that exact certificate is.
 */
private class ServerTrustManager(private val pinned: X509Certificate?) : X509ExtendedTrustManager() {
    @Volatile var mismatch = false

    private fun check(chain: Array<out X509Certificate>?) {
        val cert = chain?.firstOrNull() ?: throw CertificateException("TV sent no certificate")
        if (pinned != null && !cert.encoded.contentEquals(pinned.encoded)) {
            mismatch = true
            throw CertificateException("TV certificate differs from the one saved at pairing")
        }
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = check(chain)
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = check(chain)
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = check(chain)
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException("client mode only")
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = throw CertificateException("client mode only")
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = throw CertificateException("client mode only")
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

internal fun X509Certificate.fingerprint(): String =
    MessageDigest.getInstance("SHA-256").digest(encoded).joinToString(":") { "%02X".format(it) }

/** Layers TLS over the caller's connected [socket] and runs the handshake. */
internal fun startTls(
    socket: Socket,
    host: String,
    port: Int,
    identity: ClientIdentity,
    pinned: X509Certificate?,
    timeoutMs: Int,
    logger: ProtocolLogger,
): SSLSocket {
    val trust = ServerTrustManager(pinned)
    val context = SSLContext.getInstance("TLS")
    context.init(arrayOf(FixedKeyManager(identity)), arrayOf(trust), null)
    logger.info("TLS handshake with $host:$port")
    try {
        socket.soTimeout = timeoutMs
        val ssl = context.socketFactory.createSocket(socket, host, port, true) as SSLSocket
        ssl.useClientMode = true
        ssl.startHandshake()
        val session = ssl.session
        val server = session.peerCertificates.first() as X509Certificate
        logger.info(
            "TLS handshake ok: ${session.protocol} ${session.cipherSuite}, " +
                "TV certificate ${server.subjectX500Principal.name} SHA-256 ${server.fingerprint()}",
        )
        return ssl
    } catch (e: SocketTimeoutException) {
        throw logged(logger, ProtocolException(ProtocolException.Reason.TIMEOUT, "TLS handshake timed out", e))
    } catch (e: SSLException) {
        val error = if (trust.mismatch) {
            ProtocolException(ProtocolException.Reason.SERVER_CERT_MISMATCH, "TV certificate changed since pairing; pair again", e)
        } else {
            ProtocolException(ProtocolException.Reason.TLS_FAILED, "TLS handshake failed; the TV may need pairing again", e)
        }
        throw logged(logger, error)
    } catch (e: java.io.IOException) {
        throw logged(logger, ProtocolException(ProtocolException.Reason.CLOSED, "connection lost during TLS handshake", e))
    }
}

internal fun logged(logger: ProtocolLogger, error: ProtocolException): ProtocolException {
    logger.error("${error.reason}: ${error.message}", error.cause)
    return error
}
