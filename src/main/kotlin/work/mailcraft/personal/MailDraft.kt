// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal const val MAX_DRAFT_ATTACHMENTS = 5
internal const val MAX_DRAFT_ATTACHMENT_BYTES = 5 * 1024 * 1024
internal const val MAX_DRAFT_TEXT_BYTES = 512 * 1024
internal const val MAX_DRAFT_BYTES = MAX_DRAFT_ATTACHMENT_BYTES + MAX_DRAFT_TEXT_BYTES
internal const val MIN_DRAFT_SEALED_BYTES = 12 + 16 + 4
internal const val MAX_DRAFT_SEALED_BYTES = MAX_DRAFT_BYTES + 64 * 1024
internal const val DRAFT_TOO_LARGE =
    "Draft exceeds the limit (5 files, 5 MiB attachments plus text)."

internal val VALID_DRAFT_KINDS = setOf("new", "reply", "replyAll", "forward")

internal class DraftTooLargeException(message: String = DRAFT_TOO_LARGE) :
    IllegalArgumentException(message)

internal class DraftFormatException(message: String) : IllegalArgumentException(message)

internal fun newDraftId(): String = UUID.randomUUID().toString()

internal data class MailDraft(
    val id: String,
    val kind: String = "new",
    val replyToId: String = "",
    val from: String = "",
    val to: String = "",
    val cc: String = "",
    val bcc: String = "",
    val subject: String = "",
    val body: String = "",
    val includeOriginal: Boolean = false,
    val quotedOriginal: String = "",
    val attachments: List<OutboundFile> = emptyList(),
    val updatedAt: Long = 0L,
) {
    fun textByteSize(): Long {
        var total = 0L
        total += kind.utf8Size()
        total += replyToId.utf8Size()
        total += from.utf8Size()
        total += to.utf8Size()
        total += cc.utf8Size()
        total += bcc.utf8Size()
        total += subject.utf8Size()
        total += body.utf8Size()
        total += quotedOriginal.utf8Size()
        for (file in attachments) {
            total += file.name.utf8Size()
            total += file.type.utf8Size()
        }
        return total
    }

    fun attachmentByteSize(): Long {
        var total = 0L
        for (file in attachments) {
            total += file.data.size.toLong()
        }
        return total
    }

    fun contentByteSize(): Long = textByteSize() + attachmentByteSize()

    fun exceedsLimit(): Boolean =
        attachments.size > MAX_DRAFT_ATTACHMENTS ||
            attachmentByteSize() > MAX_DRAFT_ATTACHMENT_BYTES.toLong() ||
            textByteSize() > MAX_DRAFT_TEXT_BYTES.toLong()

    fun sameContentAs(other: MailDraft): Boolean {
        if (
            id != other.id ||
                kind != other.kind ||
                replyToId != other.replyToId ||
                from != other.from ||
                to != other.to ||
                cc != other.cc ||
                bcc != other.bcc ||
                subject != other.subject ||
                body != other.body ||
                includeOriginal != other.includeOriginal ||
                quotedOriginal != other.quotedOriginal ||
                attachments.size != other.attachments.size
        ) {
            return false
        }
        for (i in attachments.indices) {
            val a = attachments[i]
            val b = other.attachments[i]
            if (a.name != b.name || a.type != b.type || !a.data.contentEquals(b.data)) {
                return false
            }
        }
        return true
    }

    fun toSummary(): DraftSummary =
        DraftSummary(
            id = id,
            kind = kind,
            replyToId = replyToId,
            to = to,
            cc = cc,
            bcc = bcc,
            subject = subject,
            preview = draftPreview(body),
            attachmentCount = attachments.size,
            totalBytes = contentByteSize().coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            updatedAt = updatedAt,
        )
}

internal data class DraftSummary(
    val id: String,
    val kind: String,
    val replyToId: String,
    val to: String,
    val cc: String,
    val bcc: String,
    val subject: String,
    val preview: String,
    val attachmentCount: Int,
    val totalBytes: Int,
    val updatedAt: Long,
) {
    fun displayRecipients(): String =
        when {
            to.isNotBlank() -> to.trim()
            cc.isNotBlank() -> "Cc: ${cc.trim()}"
            bcc.isNotBlank() -> "Bcc: ${bcc.trim()}"
            else -> "No recipients"
        }

    fun kindLabel(): String =
        when (kind) {
            "reply" -> "Reply"
            "replyAll" -> "Reply all"
            "forward" -> "Forward"
            else -> "Draft"
        }

    fun attachmentLabel(): String =
        when (attachmentCount) {
            0 -> ""
            1 -> "1 attachment"
            else -> "$attachmentCount attachments"
        }
}

internal interface DraftStore {
    fun saveDraft(draft: MailDraft): MailDraft

    fun draft(id: String): MailDraft?

    fun listDrafts(): List<DraftSummary>

    fun deleteDraft(id: String)
}

internal fun draftStorageKey(origin: String, draftId: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest("$origin\ndraft/$draftId".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

internal fun draftAad(storageKey: String, updatedAt: Long): ByteArray =
    "draft/v1/$storageKey/$updatedAt".toByteArray(Charsets.UTF_8)

internal fun draftPreview(body: String): String = body.trim().replace(Regex("\\s+"), " ").take(160)

private fun String.utf8Size(): Long = toByteArray(Charsets.UTF_8).size.toLong()

/**
 * Compact binary codec for encrypted drafts. Uses raw attachment bytes instead of Base64 so the 5
 * MiB cap applies without inflation, and never stores session tokens or credentials.
 */
internal object DraftCodec {
    private val MAGIC =
        byteArrayOf('M'.code.toByte(), 'C'.code.toByte(), 'D'.code.toByte(), '1'.code.toByte())
    private const val MAX_ID_BYTES = 128

    fun encode(draft: MailDraft): ByteArray {
        val idBytes = draft.id.toByteArray(Charsets.UTF_8)
        if (draft.id.isBlank() || idBytes.size > MAX_ID_BYTES) {
            throw DraftFormatException("Invalid draft ID")
        }
        if (draft.kind !in VALID_DRAFT_KINDS) {
            throw DraftFormatException("Invalid draft kind")
        }
        if (draft.exceedsLimit()) {
            throw DraftTooLargeException()
        }
        val out = SecretBuffer()
        try {
            DataOutputStream(out).use { stream ->
                stream.write(MAGIC)
                stream.writeBytesWithLen(idBytes)
                stream.writeUtf8(draft.kind)
                stream.writeUtf8(draft.replyToId)
                stream.writeUtf8(draft.from)
                stream.writeUtf8(draft.to)
                stream.writeUtf8(draft.cc)
                stream.writeUtf8(draft.bcc)
                stream.writeUtf8(draft.subject)
                stream.writeUtf8(draft.body)
                stream.writeUtf8(draft.quotedOriginal)
                stream.writeByte(if (draft.includeOriginal) 1 else 0)
                stream.writeLong(draft.updatedAt)
                stream.writeInt(draft.attachments.size)
                for (file in draft.attachments) {
                    stream.writeUtf8(file.name)
                    stream.writeUtf8(file.type)
                    stream.writeBytesWithLen(file.data)
                }
            }
            return out.toByteArray()
        } finally {
            out.wipe()
        }
    }

    fun decode(bytes: ByteArray): MailDraft = decodeInternal(bytes, loadPayloads = true).first!!

    fun decodeSummary(bytes: ByteArray): DraftSummary =
        decodeInternal(bytes, loadPayloads = false).second

    private fun decodeInternal(
        bytes: ByteArray,
        loadPayloads: Boolean,
    ): Pair<MailDraft?, DraftSummary> {
        if (bytes.size < MAGIC.size) throw DraftFormatException("Truncated draft")
        val input = DataInputStream(ByteArrayInputStream(bytes))
        try {
            val magic = ByteArray(MAGIC.size)
            input.readFully(magic)
            if (!magic.contentEquals(MAGIC)) throw DraftFormatException("Unknown draft format")
            var remaining = bytes.size - MAGIC.size
            var textBytes = 0L
            var attachmentBytes = 0L

            fun readSized(
                maxAllowed: Int,
                countText: Boolean,
                countAttachment: Boolean = false,
            ): ByteArray {
                if (remaining < 4) throw DraftFormatException("Truncated length")
                val length = input.readInt()
                remaining -= 4
                if (length < 0 || length > remaining || length > maxAllowed) {
                    throw DraftFormatException("Invalid field length")
                }
                if (countText) {
                    textBytes += length.toLong()
                    if (textBytes > MAX_DRAFT_TEXT_BYTES.toLong()) {
                        throw DraftTooLargeException()
                    }
                }
                if (countAttachment) {
                    attachmentBytes += length.toLong()
                    if (attachmentBytes > MAX_DRAFT_ATTACHMENT_BYTES.toLong()) {
                        throw DraftTooLargeException()
                    }
                }
                val data = ByteArray(length)
                input.readFully(data)
                remaining -= length
                return data
            }

            fun skipAttachmentPayload() {
                if (remaining < 4) throw DraftFormatException("Truncated length")
                val length = input.readInt()
                remaining -= 4
                if (length < 0 || length > remaining || length > MAX_DRAFT_ATTACHMENT_BYTES) {
                    throw DraftFormatException("Invalid payload length")
                }
                attachmentBytes += length.toLong()
                if (attachmentBytes > MAX_DRAFT_ATTACHMENT_BYTES.toLong()) {
                    throw DraftTooLargeException()
                }
                var toSkip = length
                while (toSkip > 0) {
                    val skipped = input.skipBytes(toSkip)
                    if (skipped <= 0) throw DraftFormatException("Truncated payload")
                    toSkip -= skipped
                }
                remaining -= length
            }

            fun readString(maxAllowed: Int = MAX_DRAFT_TEXT_BYTES, countText: Boolean = true) =
                String(readSized(maxAllowed, countText), Charsets.UTF_8)

            val id = readString(MAX_ID_BYTES, countText = false)
            if (id.isBlank()) throw DraftFormatException("Missing draft ID")
            val kind = readString()
            if (kind !in VALID_DRAFT_KINDS) throw DraftFormatException("Invalid draft kind")
            val replyToId = readString()
            val from = readString()
            val to = readString()
            val cc = readString()
            val bcc = readString()
            val subject = readString()
            val body = readString()
            val quotedOriginal = readString()
            if (remaining < 1 + 8 + 4) throw DraftFormatException("Truncated metadata")
            val includeFlag = input.readUnsignedByte()
            if (includeFlag != 0 && includeFlag != 1) {
                throw DraftFormatException("Invalid include flag")
            }
            val includeOriginal = includeFlag == 1
            val updatedAt = input.readLong()
            val attachmentCount = input.readInt()
            remaining -= 1 + 8 + 4
            if (attachmentCount !in 0..MAX_DRAFT_ATTACHMENTS) {
                throw DraftFormatException("Invalid attachment count")
            }
            val attachments = if (loadPayloads) ArrayList<OutboundFile>(attachmentCount) else null
            repeat(attachmentCount) {
                val name = readString()
                val type = readString()
                if (loadPayloads) {
                    val data =
                        readSized(
                            MAX_DRAFT_ATTACHMENT_BYTES,
                            countText = false,
                            countAttachment = true,
                        )
                    attachments!!.add(OutboundFile(name, type, data))
                } else {
                    skipAttachmentPayload()
                }
            }
            if (remaining != 0) throw DraftFormatException("Trailing draft bytes")
            val summary =
                DraftSummary(
                    id = id,
                    kind = kind,
                    replyToId = replyToId,
                    to = to,
                    cc = cc,
                    bcc = bcc,
                    subject = subject,
                    preview = draftPreview(body),
                    attachmentCount = attachmentCount,
                    totalBytes = (textBytes + attachmentBytes).toInt(),
                    updatedAt = updatedAt,
                )
            val draft =
                if (loadPayloads) {
                    MailDraft(
                        id = id,
                        kind = kind,
                        replyToId = replyToId,
                        from = from,
                        to = to,
                        cc = cc,
                        bcc = bcc,
                        subject = subject,
                        body = body,
                        includeOriginal = includeOriginal,
                        quotedOriginal = quotedOriginal,
                        attachments = attachments!!,
                        updatedAt = updatedAt,
                    )
                } else {
                    null
                }
            return draft to summary
        } catch (e: EOFException) {
            throw DraftFormatException("Truncated draft")
        }
    }

    private fun DataOutputStream.writeUtf8(value: String) {
        writeBytesWithLen(value.toByteArray(Charsets.UTF_8))
    }

    private fun DataOutputStream.writeBytesWithLen(bytes: ByteArray) {
        writeInt(bytes.size)
        write(bytes)
    }

    private class SecretBuffer : ByteArrayOutputStream() {
        fun wipe() {
            buf.fill(0)
        }
    }
}

internal object DraftCipher {
    private const val IV_LEN = 12
    private const val TAG_BITS = 128

    fun seal(key: SecretKey, aad: ByteArray, draft: MailDraft): ByteArray {
        val plain = DraftCodec.encode(draft)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(aad)
            val iv = cipher.iv
            check(iv.size == IV_LEN)
            val sealed = iv + cipher.doFinal(plain)
            if (sealed.size > MAX_DRAFT_SEALED_BYTES) throw DraftTooLargeException()
            sealed
        } finally {
            plain.fill(0)
        }
    }

    fun unseal(key: SecretKey, aad: ByteArray, sealed: ByteArray): MailDraft {
        val plain = decrypt(key, aad, sealed)
        return try {
            DraftCodec.decode(plain)
        } finally {
            plain.fill(0)
        }
    }

    fun unsealSummary(key: SecretKey, aad: ByteArray, sealed: ByteArray): DraftSummary {
        val plain = decrypt(key, aad, sealed)
        return try {
            DraftCodec.decodeSummary(plain)
        } finally {
            plain.fill(0)
        }
    }

    private fun decrypt(key: SecretKey, aad: ByteArray, sealed: ByteArray): ByteArray {
        if (sealed.size !in MIN_DRAFT_SEALED_BYTES..MAX_DRAFT_SEALED_BYTES) {
            throw DraftFormatException("Invalid sealed draft length")
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed, 0, IV_LEN))
        cipher.updateAAD(aad)
        return cipher.doFinal(sealed, IV_LEN, sealed.size - IV_LEN)
    }
}

/**
 * Serializes autosaves, lock/close flushes and final deletion for one draft ID so a background
 * flush can never resurrect a draft after confirmed send or explicit discard.
 */
internal class DraftPersister(
    private val store: DraftStore,
    val draftId: String,
    initial: MailDraft? = null,
    private val enqueue: (() -> Unit) -> Unit,
) {
    private val lock = Any()
    private var finalized = false
    private var lastSaved: MailDraft? = initial

    val isFinalized: Boolean
        get() = synchronized(lock) { finalized }

    fun saveIfChanged(snapshot: MailDraft): Pair<MailDraft?, Boolean> =
        synchronized(lock) {
            if (finalized) return null to false
            val current = lastSaved
            if (current != null && current.sameContentAs(snapshot)) return current to false
            val saved = store.saveDraft(snapshot)
            lastSaved = saved
            saved to true
        }

    fun saveNow(snapshot: MailDraft): MailDraft? = saveIfChanged(snapshot).first

    fun enqueueFlush(snapshot: MailDraft, onSaved: ((MailDraft) -> Unit)? = null) {
        if (isFinalized) return
        enqueue {
            val result = runCatching { saveIfChanged(snapshot) }.getOrNull()
            if (result != null && result.second) {
                result.first?.let { onSaved?.invoke(it) }
            }
        }
    }

    fun finalizeAndDelete() {
        synchronized(lock) {
            finalized = true
            lastSaved = null
            store.deleteDraft(draftId)
        }
    }
}
