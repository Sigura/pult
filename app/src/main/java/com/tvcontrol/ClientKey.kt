package com.tvcontrol

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.tvcontrol.protocol.ClientIdentity
import com.tvcontrol.protocol.ProtocolException
import java.io.IOException
import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.ProviderException
import java.security.cert.X509Certificate
import java.security.spec.RSAKeyGenParameterSpec
import javax.security.auth.x500.X500Principal

/** The phone's TLS identity: an RSA key in Android Keystore with the self-signed certificate the keystore makes for it. */
object ClientKey {
    // A key's paddings are fixed at creation; the first key lacked ENCRYPTION_PADDING_NONE, so it moved to a new alias.
    private const val ALIAS = "tvcontrol-client-2"
    private const val OLD_ALIAS = "tvcontrol-client"
    private const val KEYSTORE = "AndroidKeyStore"

    @Volatile private var cached: ClientIdentity? = null

    /** Blocking keystore work: call off the main thread. Throws [ProtocolException] when Android Keystore fails. */
    @Synchronized
    fun identity(): ClientIdentity {
        cached?.let { return it }
        return try {
            load()
        } catch (e: GeneralSecurityException) {
            throw keystoreFailed(e)
        } catch (e: ProviderException) {
            throw keystoreFailed(e)
        } catch (e: IOException) {
            throw keystoreFailed(e)
        }
    }

    private fun keystoreFailed(e: Exception): ProtocolException {
        AppLog.error("client key: Android Keystore failed", e)
        return ProtocolException(ProtocolException.Reason.CLIENT_KEY, "the phone's key in Android Keystore is unavailable: ${e.message}", e)
    }

    private fun load(): ClientIdentity {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(OLD_ALIAS)) {
            AppLog.info("deleting the old client key; TVs paired with it need pairing again")
            keyStore.deleteEntry(OLD_ALIAS)
        }
        if (!keyStore.containsAlias(ALIAS)) generate()
        val entry = keyStore.getEntry(ALIAS, null) as KeyStore.PrivateKeyEntry
        val certificate = entry.certificate as X509Certificate
        AppLog.info("client key ready, certificate ${certificate.subjectX500Principal.name}")
        return ClientIdentity(entry.privateKey, certificate).also { cached = it }
    }

    private fun generate() {
        AppLog.info("creating client key (RSA 2048) in Android Keystore")
        // No user authentication and no unlocked-device requirement: the remote runs on the lock screen.
        // PSS is needed because TLS 1.3 signs the client's CertificateVerify with RSA-PSS. Conscrypt pads
        // PSS itself and asks the key for a raw RSA operation (RSA/ECB/NoPadding), hence ENCRYPTION_PADDING_NONE.
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4))
            .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256)
            .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1, KeyProperties.SIGNATURE_PADDING_RSA_PSS)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1, KeyProperties.ENCRYPTION_PADDING_NONE)
            .setUserAuthenticationRequired(false)
            .setUnlockedDeviceRequired(false)
            .setCertificateSubject(X500Principal("CN=TV Control"))
            .setCertificateSerialNumber(BigInteger.ONE)
            .build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, KEYSTORE).apply { initialize(spec) }.generateKeyPair()
    }
}
