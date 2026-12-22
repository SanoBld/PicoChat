package com.picochat.app.data.sync

import com.picochat.app.data.model.AppJson
import dev.whyoleg.cryptography.BinarySize.Companion.bits
import dev.whyoleg.cryptography.BinarySize.Companion.bytes
import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.AES
import dev.whyoleg.cryptography.algorithms.HKDF
import dev.whyoleg.cryptography.algorithms.SHA256
import dev.whyoleg.cryptography.random.CryptographyRandom
import kotlinx.serialization.json.JsonObject

/**
 * Everything that travels is encrypted with AES-256-GCM, with a key made from the group code.
 * A frame is: 12 bytes nonce + ciphertext + 16 bytes tag, same as the Flutter app.
 */
internal class SyncCrypto private constructor(private val key: AES.GCM.Key) {
    private val cipher = key.cipher(tagSize = 128.bits)

    suspend fun seal(message: JsonObject): ByteArray = cipher.encrypt(message.toString().encodeToByteArray())

    /** Null for a wrong key or a damaged frame. */
    suspend fun open(frame: ByteArray): JsonObject? =
        runCatching { AppJson.parseToJsonElement(cipher.decrypt(frame).decodeToString()) as? JsonObject }.getOrNull()

    companion object {
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        const val CODE_LENGTH = 16

        fun newCode(): String = CharArray(CODE_LENGTH) { ALPHABET[CryptographyRandom.nextInt(ALPHABET.length)] }.concatToString()

        /** The code typed or pasted by the person, or null when it has the wrong shape. */
        fun cleanCode(input: String): String? =
            input.uppercase().filter { it in 'A'..'Z' || it in '2'..'9' }.takeIf { it.length == CODE_LENGTH }

        suspend fun of(code: String): SyncCrypto {
            val provider = CryptographyProvider.Default
            val raw = provider.get(HKDF)
                .secretDerivation(SHA256, 32.bytes, salt = "picochat-sync-v1".encodeToByteArray(), info = "aes-256-gcm".encodeToByteArray())
                .deriveSecretToByteArray(code.encodeToByteArray())
            return SyncCrypto(provider.get(AES.GCM).keyDecoder().decodeFromByteArray(AES.Key.Format.RAW, raw))
        }
    }
}
