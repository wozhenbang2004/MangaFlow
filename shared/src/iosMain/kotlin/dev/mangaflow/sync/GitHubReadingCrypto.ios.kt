package dev.mangaflow.sync

internal actual val githubReadingSyncAvailable: Boolean = false
internal actual fun newGitHubReadingKey(): String = throw GitHubReadingSyncFailure("此平台暂不支持 GitHub 加密同步。")
internal actual fun sealGitHubReading(key: String, associated: ByteArray, plaintext: ByteArray): ByteArray =
    throw GitHubReadingSyncFailure("此平台暂不支持 GitHub 加密同步。")
internal actual fun openGitHubReading(key: String, associated: ByteArray, ciphertext: ByteArray): ByteArray =
    throw GitHubReadingSyncFailure("此平台暂不支持 GitHub 加密同步。")
