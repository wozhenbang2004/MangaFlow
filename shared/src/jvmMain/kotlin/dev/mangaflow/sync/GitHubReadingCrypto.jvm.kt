package dev.mangaflow.sync

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal actual val githubReadingSyncAvailable: Boolean = true

private val random = SecureRandom()
private val magic = byteArrayOf(0x4b, 0x41, 0x59, 0x4f, 0x47, 0x43, 0x4d, 0x01)
private const val NONCE_BYTES = 12
private const val TAG_BITS = 128

internal actual fun newGitHubReadingKey(): String = ByteArray(32).let { seed ->
    try {
        random.nextBytes(seed)
        Base64.getUrlEncoder().withoutPadding().encodeToString(seed)
    } finally { seed.fill(0) }
}

private fun <T> withKey(encoded: String, block: (SecretKeySpec) -> T): T {
    val key = try { Base64.getUrlDecoder().decode(encoded.trim()) }
        catch (_: IllegalArgumentException) { throw GitHubReadingSyncFailure("同步密钥无效，请使用应用生成的完整密钥。") }
    try {
        if (key.size != 32) throw GitHubReadingSyncFailure("同步密钥无效，请使用应用生成的完整密钥。")
        return block(SecretKeySpec(key, "AES"))
    } finally { key.fill(0) }
}

internal actual fun sealGitHubReading(key: String, associated: ByteArray, plaintext: ByteArray): ByteArray =
    withKey(key) { secret ->
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secret, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(magic)
        cipher.updateAAD(associated)
        magic + nonce + cipher.doFinal(plaintext)
    }

internal actual fun openGitHubReading(key: String, associated: ByteArray, ciphertext: ByteArray): ByteArray =
    withKey(key) { secret ->
        if (ciphertext.size < magic.size + NONCE_BYTES + TAG_BITS / 8 ||
            !ciphertext.copyOfRange(0, magic.size).contentEquals(magic))
            throw GitHubReadingSyncFailure("远端文件不是 Kayo 加密记录；不会覆盖现有文件。")
        try {
            val nonce = ciphertext.copyOfRange(magic.size, magic.size + NONCE_BYTES)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(TAG_BITS, nonce))
            cipher.updateAAD(magic)
            cipher.updateAAD(associated)
            cipher.doFinal(ciphertext, magic.size + NONCE_BYTES, ciphertext.size - magic.size - NONCE_BYTES)
        } catch (_: Exception) {
            throw GitHubReadingSyncFailure("远端加密记录校验失败或同步密钥不同；不会覆盖现有文件。")
        }
    }
