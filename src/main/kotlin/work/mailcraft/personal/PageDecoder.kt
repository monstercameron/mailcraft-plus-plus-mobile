// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

// Keep this order in sync with decode_page in src/lib.rs. The first three
// fields describe the page. Each folder has a name, unread and read fields before the message
// records.
private const val ROW_FIELDS = 16

internal fun decodePage(fields: Array<String>): Page {
    var index = 0
    fun invalid(): Nothing = throw RelayError(502)
    fun take() = fields.getOrNull(index++) ?: invalid()
    fun flag() = take().toBooleanStrictOrNull() ?: invalid()
    val snapshot = take()
    val next = take().toIntOrNull()?.takeIf { it in 0..100000 } ?: invalid()
    val folderCount = take().toIntOrNull()?.takeIf { it in 0..512 } ?: invalid()
    fun count(value: String) = value.toIntOrNull()?.takeIf { it in 0..100000 } ?: invalid()
    val folders =
        List(folderCount) {
            val name = take()
            val unread = take()
            val read = take()
            val counts =
                if (unread.isEmpty() && read.isEmpty()) null
                else FolderCounts(count(unread), count(read))
            ReaderFolder(name, counts)
        }
    val remaining = fields.size - index
    if (remaining % ROW_FIELDS != 0 || remaining / ROW_FIELDS > 30) invalid()
    val rows =
        List(remaining / ROW_FIELDS) {
            MailRow(
                id = take(),
                sender = take(),
                email = take(),
                subject = take(),
                preview = take(),
                body = take(),
                summary = take(),
                folder = take(),
                date = take().toLongOrNull() ?: invalid(),
                important = flag(),
                read = flag(),
                due = take(),
                code = take(),
                excluded = flag(),
                categories = take().split('\n').filter(String::isNotBlank),
                rich = take(),
            )
        }
    return Page(snapshot, next, folders, rows)
}
