// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0

package work.mailcraft.personal

import java.time.LocalDate

internal const val MAX_SEARCH_QUERY_LENGTH = 120

internal enum class SearchReadFilter {
    Unread,
    Read,
}

internal enum class SearchFilterField {
    From,
    Subject,
    After,
    Before,
}

internal data class ParsedSearchQuery(
    val from: List<String> = emptyList(),
    val subject: List<String> = emptyList(),
    val after: String? = null,
    val before: String? = null,
    val rawAfter: String? = null,
    val rawBefore: String? = null,
    val readFilter: SearchReadFilter? = null,
    val conflictingRead: Boolean = false,
    val invalidDate: Boolean = false,
    val invalidDateRange: Boolean = false,
    val plainText: String = "",
) {
    val hasFilters: Boolean
        get() =
            from.isNotEmpty() ||
                subject.isNotEmpty() ||
                after != null ||
                before != null ||
                rawAfter != null ||
                rawBefore != null ||
                readFilter != null ||
                conflictingRead ||
                invalidDate
}

private sealed interface SearchTokenKind {
    data class From(val value: String) : SearchTokenKind

    data class Subject(val value: String) : SearchTokenKind

    data class After(val rawValue: String, val date: LocalDate?) : SearchTokenKind

    data class Before(val rawValue: String, val date: LocalDate?) : SearchTokenKind

    data class ReadState(val state: SearchReadFilter) : SearchTokenKind

    data class Plain(val value: String) : SearchTokenKind
}

private data class SearchToken(val raw: String, val kind: SearchTokenKind)

internal fun parseIsoSearchDate(raw: String): LocalDate? {
    val s = raw.trim()
    if (s.length != 10) return null
    val sep = s[4]
    if ((sep != '-' && sep != '/') || s[7] != sep) return null
    val year = s.substring(0, 4).toIntOrNull() ?: return null
    val month = s.substring(5, 7).toIntOrNull() ?: return null
    val day = s.substring(8, 10).toIntOrNull() ?: return null
    if (year !in 1970..9999) return null
    return runCatching { LocalDate.of(year, month, day) }.getOrNull()
}

private fun unquoteSearchValue(s: String): String {
    if (s.isEmpty() || s[0] != '"') return s
    val out = StringBuilder(s.length)
    var i = 1
    while (i < s.length) {
        val ch = s[i]
        if (ch == '\\' && i + 1 < s.length && (s[i + 1] == '"' || s[i + 1] == '\\')) {
            out.append(s[i + 1])
            i += 2
            continue
        }
        if (ch == '"') break
        out.append(ch)
        i++
    }
    return out.toString()
}

private fun classifyToken(tok: String): SearchTokenKind {
    if (tok.startsWith('"')) {
        return SearchTokenKind.Plain(unquoteSearchValue(tok).trim())
    }
    val colon = tok.indexOf(':')
    if (colon <= 0) {
        return SearchTokenKind.Plain(tok)
    }
    val key = tok.substring(0, colon).lowercase()
    val valText = unquoteSearchValue(tok.substring(colon + 1)).trim()
    return when (key) {
        "from" -> SearchTokenKind.From(valText)
        "subject" -> SearchTokenKind.Subject(valText)
        "after" ->
            SearchTokenKind.After(
                valText,
                if (valText.isEmpty()) null else parseIsoSearchDate(valText),
            )
        "before" ->
            SearchTokenKind.Before(
                valText,
                if (valText.isEmpty()) null else parseIsoSearchDate(valText),
            )
        "is" ->
            when (valText.lowercase()) {
                "unread" -> SearchTokenKind.ReadState(SearchReadFilter.Unread)
                "read" -> SearchTokenKind.ReadState(SearchReadFilter.Read)
                else -> SearchTokenKind.Plain(tok)
            }
        else -> SearchTokenKind.Plain(tok)
    }
}

private fun tokenizeSearchQuery(raw: String): List<SearchToken> {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return emptyList()
    val tokens = mutableListOf<SearchToken>()
    var i = 0
    while (i < trimmed.length) {
        while (i < trimmed.length && trimmed[i].isWhitespace()) i++
        if (i >= trimmed.length) break
        val start = i
        var inQuotes = false
        while (i < trimmed.length) {
            val ch = trimmed[i]
            if (inQuotes) {
                if (
                    ch == '\\' &&
                        i + 1 < trimmed.length &&
                        (trimmed[i + 1] == '"' || trimmed[i + 1] == '\\')
                ) {
                    i += 2
                    continue
                }
                if (ch == '"') {
                    inQuotes = false
                }
                i++
                continue
            }
            if (ch == '"') {
                inQuotes = true
                i++
                continue
            }
            if (ch.isWhitespace()) break
            i++
        }
        val slice = trimmed.substring(start, i)
        tokens.add(SearchToken(slice, classifyToken(slice)))
    }
    return tokens
}

internal fun parseSearchQuery(raw: String): ParsedSearchQuery {
    val tokens = tokenizeSearchQuery(raw)
    if (tokens.isEmpty()) return ParsedSearchQuery()

    val from = mutableListOf<String>()
    val subject = mutableListOf<String>()
    val plain = mutableListOf<String>()
    var afterDate: LocalDate? = null
    var beforeDate: LocalDate? = null
    var rawAfter: String? = null
    var rawBefore: String? = null
    var wantUnread = false
    var wantRead = false
    var invalidDate = false

    for (token in tokens) {
        when (val kind = token.kind) {
            is SearchTokenKind.From -> if (kind.value.isNotEmpty()) from.add(kind.value)
            is SearchTokenKind.Subject -> if (kind.value.isNotEmpty()) subject.add(kind.value)
            is SearchTokenKind.After -> {
                if (kind.rawValue.isNotEmpty()) {
                    rawAfter = kind.rawValue
                    val d = kind.date
                    if (d == null) {
                        invalidDate = true
                    } else if (afterDate == null || d.isAfter(afterDate)) {
                        afterDate = d
                    }
                }
            }
            is SearchTokenKind.Before -> {
                if (kind.rawValue.isNotEmpty()) {
                    rawBefore = kind.rawValue
                    val d = kind.date
                    if (d == null) {
                        invalidDate = true
                    } else if (beforeDate == null || d.isBefore(beforeDate)) {
                        beforeDate = d
                    }
                }
            }
            is SearchTokenKind.ReadState -> {
                if (kind.state == SearchReadFilter.Unread) wantUnread = true else wantRead = true
            }
            is SearchTokenKind.Plain -> if (kind.value.isNotEmpty()) plain.add(kind.value)
        }
    }

    val conflictingRead = wantUnread && wantRead
    val readFilter =
        when {
            conflictingRead -> null
            wantUnread -> SearchReadFilter.Unread
            wantRead -> SearchReadFilter.Read
            else -> null
        }
    val invalidDateRange =
        afterDate != null && beforeDate != null && !afterDate.isBefore(beforeDate)

    return ParsedSearchQuery(
        from = from,
        subject = subject,
        after = afterDate?.toString(),
        before = beforeDate?.toString(),
        rawAfter = rawAfter,
        rawBefore = rawBefore,
        readFilter = readFilter,
        conflictingRead = conflictingRead,
        invalidDate = invalidDate,
        invalidDateRange = invalidDateRange,
        plainText = plain.joinToString(" "),
    )
}

internal fun formatSearchFilterToken(keyword: String, value: String): String {
    val clean = value.trim()
    val needsQuotes = clean.any { it.isWhitespace() || it == '"' || it == '\\' }
    if (!needsQuotes) return "$keyword:$clean"
    val escaped =
        buildString(clean.length + 4) {
            for (ch in clean) {
                if (ch == '"' || ch == '\\') append('\\')
                append(ch)
            }
        }
    return "$keyword:\"$escaped\""
}

private fun SearchTokenKind.matchesField(field: SearchFilterField): Boolean =
    when (field) {
        SearchFilterField.From -> this is SearchTokenKind.From
        SearchFilterField.Subject -> this is SearchTokenKind.Subject
        SearchFilterField.After -> this is SearchTokenKind.After
        SearchFilterField.Before -> this is SearchTokenKind.Before
    }

internal fun toggleReadFilter(query: String, target: SearchReadFilter): String {
    val parsed = parseSearchQuery(query)
    val alreadyActive = parsed.readFilter == target && !parsed.conflictingRead
    val kept =
        tokenizeSearchQuery(query)
            .filterNot { it.kind is SearchTokenKind.ReadState }
            .map { it.raw }
            .toMutableList()
    if (!alreadyActive) {
        kept.add(if (target == SearchReadFilter.Unread) "is:unread" else "is:read")
    }
    val candidate = kept.joinToString(" ")
    return if (candidate.length <= MAX_SEARCH_QUERY_LENGTH) candidate else query
}

internal fun clearSearchFilter(query: String, field: SearchFilterField): String =
    tokenizeSearchQuery(query)
        .filterNot { it.kind.matchesField(field) }
        .joinToString(" ") { it.raw }

internal fun setSearchFilter(query: String, field: SearchFilterField, rawValue: String): String? {
    val clean = rawValue.trim()
    if (clean.isEmpty()) return clearSearchFilter(query, field)

    val replacement =
        when (field) {
            SearchFilterField.From -> formatSearchFilterToken("from", clean)
            SearchFilterField.Subject -> formatSearchFilterToken("subject", clean)
            SearchFilterField.After -> {
                val date = parseIsoSearchDate(clean) ?: return null
                "after:$date"
            }
            SearchFilterField.Before -> {
                val date = parseIsoSearchDate(clean) ?: return null
                "before:$date"
            }
        }

    val tokens = tokenizeSearchQuery(query)
    val out = mutableListOf<String>()
    var replaced = false
    for (token in tokens) {
        if (token.kind.matchesField(field)) {
            if (!replaced) {
                out.add(replacement)
                replaced = true
            }
        } else {
            out.add(token.raw)
        }
    }
    if (!replaced) {
        out.add(replacement)
    }
    val candidate = out.joinToString(" ")
    return if (candidate.length <= MAX_SEARCH_QUERY_LENGTH) candidate else null
}

internal fun toggleQuickChip(query: String, term: String): String {
    val parsed = parseSearchQuery(query)
    val filterTokens =
        tokenizeSearchQuery(query)
            .filterNot { it.kind is SearchTokenKind.Plain }
            .map { it.raw }
            .toMutableList()
    if (!parsed.plainText.equals(term, ignoreCase = true)) {
        filterTokens.add(term)
    }
    val candidate = filterTokens.joinToString(" ")
    return if (candidate.length <= MAX_SEARCH_QUERY_LENGTH) candidate else query
}

internal fun formatSearchFilterChipLabel(
    prefix: String,
    values: List<String>,
    maxValueChars: Int = 14,
): String {
    val value = values.lastOrNull()?.takeIf { it.isNotBlank() } ?: return prefix
    val clipped = if (value.length > maxValueChars) value.take(maxValueChars - 1) + "…" else value
    return "$prefix: $clipped"
}

internal fun formatSearchDateChipLabel(
    prefix: String,
    isoDate: String?,
    maxValueChars: Int = 14,
): String {
    val clean = isoDate?.trim()?.takeIf { it.isNotEmpty() } ?: return prefix
    val clipped = if (clean.length > maxValueChars) clean.take(maxValueChars - 1) + "…" else clean
    return "$prefix: $clipped"
}

internal fun searchDatePresets(
    field: SearchFilterField,
    today: CalendarDay,
): List<Pair<String, String>> =
    when (field) {
        SearchFilterField.After ->
            listOf(
                "Today" to today.toString(),
                "Last 7d" to today.minusDays(7).toString(),
                "Last 30d" to today.minusDays(30).toString(),
            )
        SearchFilterField.Before ->
            listOf(
                "Today" to today.toString(),
                "7d ago" to today.minusDays(7).toString(),
                "30d ago" to today.minusDays(30).toString(),
            )
        else -> emptyList()
    }
