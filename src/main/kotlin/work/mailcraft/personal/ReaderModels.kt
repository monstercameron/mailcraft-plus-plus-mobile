// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

data class ReaderState(
    val alerts: Boolean = false,
    val lockEnabled: Boolean = false,
    val screen: String = "inbox",
    val rows: List<MailRow> = emptyList(),
    val detail: MailRow? = null,
    val query: String = "",
    val more: Boolean = false,
    val busy: Boolean = false,
    val notice: String = "",
    val folders: List<String> = emptyList(),
    val folder: String = "",
)

class MailRow(
    val id: String,
    val sender: String,
    val email: String,
    val subject: String,
    val preview: String,
    val body: String,
    val summary: String,
    val folder: String,
    val date: Long,
    val important: Boolean,
    val read: Boolean,
    val due: String,
    val code: String,
    val excluded: Boolean,
    val categories: List<String>,
    val rich: String = "",
)

class Page(val snapshot: String, val next: Int, val folders: List<String>, val rows: List<MailRow>)
