// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.*
import org.junit.Test

class MailDraftTest {
    private val origin = "https://mail.example.org"

    private fun testKey(): SecretKey =
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private fun sampleDraft(
        id: String = "draft-synthetic-1",
        kind: String = "replyAll",
        subject: String = "Re: Synthetic quarterly schedule",
        body: String = "Synthetic reply body with unicode \u2713.",
        bcc: String = "archive@example.org",
        attachments: List<OutboundFile> =
            listOf(
                OutboundFile("notes.txt", "text/plain", "Synthetic attachment text".toByteArray()),
                OutboundFile("chart.bin", "application/octet-stream", byteArrayOf(0, 1, 2, 127, -1)),
            ),
        updatedAt: Long = 1_700_000_000_000L,
    ) =
        MailDraft(
            id = id,
            kind = kind,
            replyToId = "msg-synthetic-42",
            from = "owner@example.org",
            to = "alice@example.org",
            cc = "bob@example.org",
            bcc = bcc,
            subject = subject,
            body = body,
            includeOriginal = true,
            quotedOriginal = "alice@example.org wrote:\n> Original synthetic line",
            attachments = attachments,
            updatedAt = updatedAt,
        )

    private class EncryptedMemoryDraftStore(
        private val origin: String,
        private val key: SecretKey,
        private val clock: () -> Long,
    ) : DraftStore {
        private data class Record(val updated: Long, val sealed: ByteArray)

        private val rows = LinkedHashMap<String, Record>()
        var writeCount = 0

        override fun saveDraft(draft: MailDraft): MailDraft {
            val updated = clock()
            val stored = draft.copy(updatedAt = updated)
            val storageKey = draftStorageKey(origin, stored.id)
            val sealed = DraftCipher.seal(key, draftAad(storageKey, updated), stored)
            rows[storageKey] = Record(updated, sealed)
            writeCount++
            return stored
        }

        override fun draft(id: String): MailDraft? {
            val storageKey = draftStorageKey(origin, id)
            val record = rows[storageKey] ?: return null
            return DraftCipher.unseal(key, draftAad(storageKey, record.updated), record.sealed)
                .takeIf { it.id == id }
        }

        override fun listDrafts(): List<DraftSummary> =
            rows.entries
                .sortedByDescending { it.value.updated }
                .map { (storageKey, record) ->
                    DraftCipher.unsealSummary(
                        key,
                        draftAad(storageKey, record.updated),
                        record.sealed,
                    )
                }

        override fun deleteDraft(id: String) {
            rows.remove(draftStorageKey(origin, id))
        }

        fun rawBlob(id: String): ByteArray? = rows[draftStorageKey(origin, id)]?.sealed
    }

    @Test
    fun roundTripsAllFieldsBccAttachmentsAndSummary() {
        val original = sampleDraft()
        val encoded = DraftCodec.encode(original)
        val decoded = DraftCodec.decode(encoded)
        assertTrue(original.sameContentAs(decoded))
        assertEquals(original.updatedAt, decoded.updatedAt)
        assertEquals(original.bcc, decoded.bcc)
        assertEquals(2, decoded.attachments.size)
        assertEquals("notes.txt", decoded.attachments[0].name)
        assertEquals("text/plain", decoded.attachments[0].type)
        assertArrayEquals("Synthetic attachment text".toByteArray(), decoded.attachments[0].data)
        assertArrayEquals(byteArrayOf(0, 1, 2, 127, -1), decoded.attachments[1].data)

        val summary = DraftCodec.decodeSummary(encoded)
        assertEquals(original.toSummary(), summary)
        assertEquals("alice@example.org", summary.displayRecipients())
        assertEquals("Reply all", summary.kindLabel())
        assertEquals("2 attachments", summary.attachmentLabel())
    }

    @Test
    fun recipientDisplayFallsBackToCcAndBcc() {
        val ccOnly = sampleDraft().copy(to = "", cc = "team@example.org", bcc = "").toSummary()
        val bccOnly = sampleDraft().copy(to = "", cc = "", bcc = "hidden@example.org").toSummary()
        val none = sampleDraft().copy(to = "", cc = "", bcc = "").toSummary()
        assertEquals("Cc: team@example.org", ccOnly.displayRecipients())
        assertEquals("Bcc: hidden@example.org", bccOnly.displayRecipients())
        assertEquals("No recipients", none.displayRecipients())
    }

    @Test
    fun enforcesFiveFilesFiveMiBAttachmentsWithRoomForHeadersAndText() {
        val base =
            MailDraft(
                id = "draft-cap",
                kind = "replyAll",
                replyToId = "msg-cap-1",
                from = "owner@example.org",
                to = "alice@example.org, bob@example.org",
                cc = "team@example.org",
                bcc = "hidden@example.org",
                subject = "Re: Synthetic five-file attachment check",
                body = "Synthetic message text ".repeat(200),
                includeOriginal = true,
                quotedOriginal = "alice@example.org wrote:\n> Quoted text".repeat(50),
                updatedAt = 1_700_000_000_123L,
            )
        val partSize = MAX_DRAFT_ATTACHMENT_BYTES / MAX_DRAFT_ATTACHMENTS
        val lastSize = MAX_DRAFT_ATTACHMENT_BYTES - partSize * (MAX_DRAFT_ATTACHMENTS - 1)
        val fiveFiles =
            List(MAX_DRAFT_ATTACHMENTS) { index ->
                val size = if (index == MAX_DRAFT_ATTACHMENTS - 1) lastSize else partSize
                OutboundFile(
                    "file-$index.bin",
                    "application/octet-stream",
                    ByteArray(size) { index.toByte() },
                )
            }
        val exact = base.copy(attachments = fiveFiles)
        assertEquals(MAX_DRAFT_ATTACHMENTS, exact.attachments.size)
        assertEquals(MAX_DRAFT_ATTACHMENT_BYTES.toLong(), exact.attachmentByteSize())
        assertTrue(exact.textByteSize() > 0L)
        assertTrue(exact.contentByteSize() > MAX_DRAFT_ATTACHMENT_BYTES.toLong())
        assertFalse(exact.exceedsLimit())

        val key = testKey()
        val storageKey = draftStorageKey(origin, exact.id)
        val aad = draftAad(storageKey, exact.updatedAt)
        val sealed = DraftCipher.seal(key, aad, exact)
        val restored = DraftCipher.unseal(key, aad, sealed)
        assertTrue(exact.sameContentAs(restored))
        assertEquals(
            exact.contentByteSize().toInt(),
            DraftCipher.unsealSummary(key, aad, sealed).totalBytes,
        )

        val overAttachments =
            base.copy(
                attachments =
                    listOf(
                        OutboundFile(
                            "too-big.bin",
                            "application/octet-stream",
                            ByteArray(MAX_DRAFT_ATTACHMENT_BYTES + 1) { 7 },
                        )
                    )
            )
        assertTrue(overAttachments.exceedsLimit())
        assertThrows(DraftTooLargeException::class.java) { DraftCodec.encode(overAttachments) }

        val sixFiles =
            base.copy(
                attachments =
                    List(MAX_DRAFT_ATTACHMENTS + 1) { i ->
                        OutboundFile("f$i.txt", "text/plain", byteArrayOf(1))
                    }
            )
        assertTrue(sixFiles.exceedsLimit())
        assertThrows(DraftTooLargeException::class.java) { DraftCodec.encode(sixFiles) }

        val overText = base.copy(body = "x".repeat(MAX_DRAFT_TEXT_BYTES + 1))
        assertTrue(overText.exceedsLimit())
        assertThrows(DraftTooLargeException::class.java) { DraftCodec.encode(overText) }
    }

    @Test
    fun encryptsWithoutPlaintextLeakAndRejectsTampering() {
        val key = testKey()
        val draft =
            sampleDraft(
                subject = "Confidential-Synthetic-Subject-9812",
                bcc = "secret-bcc@example.org",
                body = "Private synthetic body content 44219",
                attachments =
                    listOf(
                        OutboundFile(
                            "synthetic-doc.txt",
                            "text/plain",
                            "Attachment-Plaintext-Marker-7712".toByteArray(),
                        )
                    ),
            )
        val storageKey = draftStorageKey(origin, draft.id)
        assertFalse(storageKey.contains(draft.id))
        assertNotEquals(storageKey, draftStorageKey("https://other.example.org", draft.id))

        val aad = draftAad(storageKey, draft.updatedAt)
        val sealed1 = DraftCipher.seal(key, aad, draft)
        val sealed2 = DraftCipher.seal(key, aad, draft)
        assertFalse(sealed1.contentEquals(sealed2))

        val textView = String(sealed1, Charsets.ISO_8859_1)
        for (needle in
            listOf(
                draft.id,
                draft.subject,
                draft.bcc,
                draft.body,
                "synthetic-doc.txt",
                "Attachment-Plaintext-Marker-7712",
            )) {
            assertFalse("Plaintext leaked: $needle", textView.contains(needle))
        }

        val restored = DraftCipher.unseal(key, aad, sealed1)
        assertTrue(draft.sameContentAs(restored))

        val flippedCiphertext =
            sealed1.copyOf().apply { this[size - 1] = (this[size - 1].toInt() xor 1).toByte() }
        assertThrows(AEADBadTagException::class.java) {
            DraftCipher.unseal(key, aad, flippedCiphertext)
        }

        val flippedIv = sealed1.copyOf().apply { this[0] = (this[0].toInt() xor 1).toByte() }
        assertThrows(AEADBadTagException::class.java) { DraftCipher.unseal(key, aad, flippedIv) }

        val wrongTimeAad = draftAad(storageKey, draft.updatedAt + 1)
        assertThrows(AEADBadTagException::class.java) {
            DraftCipher.unseal(key, wrongTimeAad, sealed1)
        }

        val wrongKeyAad = draftAad(draftStorageKey(origin, "other-draft"), draft.updatedAt)
        assertThrows(AEADBadTagException::class.java) {
            DraftCipher.unseal(key, wrongKeyAad, sealed1)
        }

        assertThrows(GeneralSecurityException::class.java) {
            DraftCipher.unseal(testKey(), aad, sealed1)
        }
    }

    @Test
    fun rejectsMalformedEncodedDrafts() {
        val valid = DraftCodec.encode(sampleDraft())
        val trailing = valid + byteArrayOf(0)
        val badMagic = valid.copyOf().apply { this[0] = 'X'.code.toByte() }
        val truncated = valid.copyOf(valid.size / 2)
        val negativeLen = ByteBuffer.allocate(8).put("MCD1".toByteArray()).putInt(-1).array()

        for (bad in
            listOf(ByteArray(0), byteArrayOf(1, 2), badMagic, truncated, trailing, negativeLen)) {
            assertThrows(DraftFormatException::class.java) { DraftCodec.decode(bad) }
            assertThrows(DraftFormatException::class.java) { DraftCodec.decodeSummary(bad) }
        }
        assertThrows(DraftFormatException::class.java) {
            DraftCodec.encode(sampleDraft(id = "   "))
        }
        assertThrows(DraftFormatException::class.java) {
            DraftCodec.encode(sampleDraft(kind = "invalid"))
        }
    }

    @Test
    fun supportsMultipleDraftIdsAndPersisterLifecycle() {
        var now = 1_700_000_000_000L
        val store = EncryptedMemoryDraftStore(origin, testKey()) { now }
        val queue = ArrayDeque<() -> Unit>()
        fun drainQueue() {
            while (queue.isNotEmpty()) queue.removeFirst().invoke()
        }

        val firstId = newDraftId()
        val secondId = newDraftId()
        assertNotEquals(firstId, secondId)

        val persister1 = DraftPersister(store, firstId, enqueue = { queue.addLast(it) })
        val persister2 = DraftPersister(store, secondId, enqueue = { queue.addLast(it) })

        val draft1v1 = sampleDraft(id = firstId, kind = "new", body = "First synthetic draft")
        val (saved1, changed1) = persister1.saveIfChanged(draft1v1)
        assertNotNull(saved1)
        assertTrue(changed1)
        assertEquals(1, store.writeCount)

        // Identical content skips redundant encryption and database writes.
        val (_, changedAgain) = persister1.saveIfChanged(draft1v1)
        assertFalse(changedAgain)
        assertEquals(1, store.writeCount)

        now += 5_000L
        val draft2 = sampleDraft(id = secondId, kind = "forward", body = "Second synthetic draft")
        persister2.enqueueFlush(draft2)
        drainQueue()

        val listed = store.listDrafts()
        assertEquals(listOf(secondId, firstId), listed.map { it.id })
        assertNotNull(store.rawBlob(firstId))
        assertNotNull(store.rawBlob(secondId))

        // Queued lock/close flush before explicit discard or confirmed send must never resurrect
        // it.
        now += 5_000L
        val draft1v2 = draft1v1.copy(body = "Updated before send")
        persister1.enqueueFlush(draft1v2)
        persister1.finalizeAndDelete()
        assertTrue(persister1.isFinalized)
        drainQueue()

        assertNull(store.draft(firstId))
        assertNull(persister1.saveNow(draft1v2))
        assertNull(store.draft(firstId))

        // Second draft remains completely untouched and restorable.
        val restored2 = store.draft(secondId)
        assertNotNull(restored2)
        assertTrue(draft2.sameContentAs(restored2!!))
    }
}
