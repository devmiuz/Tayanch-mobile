package uz.tayanch.app.data.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.ProviderException
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * Pillar 26 — the key that ties the tokens to this phone.
 *
 * An EC P-256 key made inside the Android Keystore; the private half never leaves it.
 * The server writes its thumbprint into the tokens at sign-in and expects every later
 * request to be signed with it (server: security/device_proof.py). A token copied to
 * another device opens nothing there and blocks the account.
 *
 * Pillar 27 — each sign-in makes a new key with the server's challenge, and the secure
 * hardware certifies which app asked for it and who signed that app. The server reads it
 * there (security/attestation.py): a patched copy could skip any check made here.
 */
object DeviceKey {

    const val HEADER_KEY = "X-Device-Key"
    const val HEADER_PROOF = "X-Device-Proof"

    private const val KEYSTORE = "AndroidKeyStore"
    private val ALIASES = listOf("tayanch_device_key", "tayanch_device_key_2")

    /** A key made for a sign-in, with its certificates up to Google's root. */
    class Fresh(val alias: String, val chain: List<String>)

    private class Signer(val alias: String, val private: PrivateKey, val public: String)

    private var cached: Signer? = null

    private fun keystore() = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    /**
     * Makes a key beside the one [inUse]: a failed sign-in must leave the session that is
     * already on the phone with its own key. Null when this Keystore cannot make any.
     */
    @Synchronized
    fun create(inUse: String?, challenge: ByteArray): Fresh? {
        val alias = ALIASES.first { it != inUse }
        if (cached?.alias == alias) cached = null
        return try {
            generate(alias, challenge)
        } catch (_: ProviderException) {
            null     // this phone cannot certify keys; the server decides whether that is enough
        } catch (_: GeneralSecurityException) {
            null
        } ?: try {
            generate(alias, challenge = null)
        } catch (_: ProviderException) {
            null
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    private fun generate(alias: String, challenge: ByteArray?): Fresh {
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE).run {
            initialize(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setAttestationChallenge(challenge)
                    .build(),
            )
            generateKeyPair()
        }
        return Fresh(alias, keystore().getCertificateChain(alias).map { encode(it.encoded) })
    }

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)

    @Synchronized
    private fun signer(alias: String): Signer? = cached?.takeIf { it.alias == alias } ?: run {
        val store = keystore()
        val private = store.getKey(alias, null) as? PrivateKey ?: return null
        Signer(alias, private, encode(store.getCertificate(alias).publicKey.encoded)).also { cached = it }
    }

    class Headers(val key: String, val proof: String)

    /** [target] is the path with its query, exactly as it is sent. Null when the key is gone. */
    fun sign(alias: String, method: String, target: String, ts: String, nonce: String): Headers? {
        val signer = signer(alias) ?: return null
        val proof = Signature.getInstance("SHA256withECDSA").run {
            initSign(signer.private)
            update("$method\n$target\n$ts\n$nonce".toByteArray())
            sign()
        }
        return Headers(signer.public, encode(proof))
    }
}
