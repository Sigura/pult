package com.tvcontrol.protocol

import java.io.IOException
import java.security.PrivateKey
import java.security.cert.X509Certificate

const val PAIRING_PORT = 6467
const val CONTROL_PORT = 6466

/** The phone's identity. [privateKey] may be a non-exportable Android Keystore key. */
class ClientIdentity(val privateKey: PrivateKey, val certificate: X509Certificate)

/** Receives every protocol event. Messages never contain key material, secrets or the pairing code. */
interface ProtocolLogger {
    fun info(message: String)
    fun error(message: String, cause: Throwable? = null)
}

class ProtocolException(
    val reason: Reason,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause) {
    enum class Reason {
        BAD_CODE_FORMAT,

        /** The code failed the local check against both certificates: most likely mistyped. */
        CODE_MISMATCH,
        TV_REJECTED,
        TIMEOUT,

        /** TLS failed for a reason other than the pinned certificate, e.g. the TV forgot the pairing. */
        TLS_FAILED,
        SERVER_CERT_MISMATCH,
        CLOSED,
        UNEXPECTED_MESSAGE,

        /** The TV's certificate has a key the pairing secret cannot be built from (not RSA). */
        UNSUPPORTED_TV_KEY,

        /** The phone's own key could not be loaded or created. */
        CLIENT_KEY,
    }
}
