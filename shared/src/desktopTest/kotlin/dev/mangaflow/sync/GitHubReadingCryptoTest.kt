package dev.mangaflow.sync

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class GitHubReadingCryptoTest {
    @Test
    fun authenticatedEncryptionRoundTripsWithFreshNonce() {
        val key = newGitHubReadingKey()
        val aad = "Kayo:reading:v1:1234:kayo-reading/ledger-v1.bin".encodeToByteArray()
        val record = """{"format":"kayo-github-reading-v1","manga":"example reading record"}""".encodeToByteArray()
        val first = sealGitHubReading(key, aad, record)
        val second = sealGitHubReading(key, aad, record)
        assertEquals(43, key.length)
        assertFalse(first.contentEquals(second))
        assertFalse(first.decodeToString().contains("example reading record"))
        assertContentEquals(record, openGitHubReading(key, aad, first))
        assertContentEquals(record, openGitHubReading(key, aad, second))
    }

    @Test
    fun wrongKeyTamperingAndDifferentRepositoryFailClosed() {
        val key = newGitHubReadingKey()
        val aad = "repository:123".encodeToByteArray()
        val bytes = sealGitHubReading(key, aad, "private record".encodeToByteArray())
        val otherKey = newGitHubReadingKey()
        assertNotEquals(key, otherKey)
        assertFailsWith<GitHubReadingSyncFailure> { openGitHubReading(otherKey, aad, bytes) }
        assertFailsWith<GitHubReadingSyncFailure> { openGitHubReading(key, "repository:456".encodeToByteArray(), bytes) }
        val changed = bytes.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertFailsWith<GitHubReadingSyncFailure> { openGitHubReading(key, aad, changed) }
        assertFailsWith<GitHubReadingSyncFailure> { openGitHubReading(key, aad, "ordinary file".encodeToByteArray()) }
        assertFailsWith<GitHubReadingSyncFailure> { sealGitHubReading("invalid", aad, bytes) }
    }

    @Test
    fun encryptedTransportProjectionRetainsRemoteSourcesOutsideLocalScope() {
        fun sample(actor: String, source: String): LanReadingLedger {
            val native = "book-1"
            val book = LanReadingBook(novelLanWorkId(source, native), "Example", source, "", novelId = native)
            val item = LanReadingItem(LanReadingKind.NOVEL_SAVED, book.id, novelFollowed = true)
            val snapshot = LanLibrarySnapshot(1L, mapOf(book.id to book), mapOf(item.key to item), null)
            return LanReadingLedger(actor).capture(snapshot, setOf(source), 10L)
        }
        val remote = sample("a".repeat(64), "wenku8")
        val local = sample("b".repeat(64), "copy")
        val union = remote.merge(local, setOf("copy"))
        val wire = LanReadingCodec.encode(union, local = false, novel = true)
        val reopened = LanReadingCodec.decode(wire, "b".repeat(64), local = false, novel = true)
        assertEquals(setOf("copy", "wenku8"), reopened.books.values.mapTo(mutableSetOf()) { it.sourceId })
        assertEquals(2, reopened.records.size)
        assertEquals(1, reopened.projection(setOf("copy")).size)
        assertEquals(1, reopened.projection(setOf("wenku8")).size)
    }

    @Test
    fun invalidCredentialOrRepositoryNeverConstructsAClient() {
        val key = newGitHubReadingKey()
        assertFailsWith<GitHubReadingSyncFailure> { GitHubReadingSession("https://example.org/owner/repo", "token", key) }
        assertFailsWith<GitHubReadingSyncFailure> { GitHubReadingSession("owner/repo", "token", "invalid") }
        assertFailsWith<GitHubReadingSyncFailure> { GitHubReadingSession("owner/repo", "token\nheader", key) }
        assertTrue(githubReadingSyncAvailable)
    }
}
