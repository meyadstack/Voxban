package com.voicekanban.app.security

import com.voicekanban.app.data.PasswordEntry
import com.voicekanban.app.data.newId

data class GoogleCsvParseResult(
    val entries: List<PasswordEntry>,
    val skippedEmpty: Int,
)

data class VaultMergePlan(
    val toAdd: List<PasswordEntry>,
    val duplicateCount: Int,
)

/**
 * RFC 4180 compliant Google Password Manager CSV importer and exporter.
 *
 * Standard Google Password Manager CSV columns:
 *   name,url,username,password,note
 *
 * Also handles legacy 4-column Chrome exports (name,url,username,password) and
 * common column aliases (title/site, website/origin, login/email, notes).
 */
object GooglePasswordCsv {

    const val HEADER = "name,url,username,password,note"

    /** Exports [entries] to a Google Password Manager compatible UTF-8 CSV string. */
    fun export(entries: List<PasswordEntry>): String {
        val sb = StringBuilder()
        sb.append(HEADER).append("\r\n")
        for (e in entries) {
            sb.append(escapeCell(e.title.trim())).append(',')
            sb.append(escapeCell(normalizeExportUrl(e.url))).append(',')
            sb.append(escapeCell(e.username.trim())).append(',')
            sb.append(escapeCell(e.password)).append(',')
            sb.append(escapeCell(e.notes)).append("\r\n")
        }
        return sb.toString()
    }

    /** Parses a Google Password Manager CSV into [PasswordEntry] records. */
    fun parse(rawCsv: String): GoogleCsvParseResult {
        val text = rawCsv.removePrefix("\uFEFF")
        val rows = parseRfc4180Rows(text)
        if (rows.isEmpty()) {
            throw IllegalArgumentException("The CSV file is empty.")
        }

        val headerRow = rows.first().map { it.trim().lowercase() }
        val nameIdx = findColumn(headerRow, listOf("name", "title", "site", "service", "website name", "account"))
        val urlIdx = findColumn(headerRow, listOf("url", "website", "origin", "uri", "hostname", "domain"))
        val userIdx = findColumn(headerRow, listOf("username", "user", "login", "email", "login_username", "user name"))
        val passIdx = findColumn(headerRow, listOf("password", "pass", "login_password", "secret"))
        val noteIdx = findColumn(headerRow, listOf("note", "notes", "extra", "comment", "comments", "description"))

        val hasHeader = passIdx >= 0 && (urlIdx >= 0 || nameIdx >= 0 || userIdx >= 0)
        val dataRows = if (hasHeader) rows.drop(1) else rows

        // Fallback positional layout when a CSV omits the header row: name,url,username,password,note
        val cName = if (hasHeader) nameIdx else 0
        val cUrl = if (hasHeader) urlIdx else 1
        val cUser = if (hasHeader) userIdx else 2
        val cPass = if (hasHeader) passIdx else 3
        val cNote = if (hasHeader) noteIdx else 4

        if (hasHeader && passIdx < 0) {
            throw IllegalArgumentException("Could not find a 'password' column. Make sure this is a Google Passwords CSV file.")
        }

        val now = System.currentTimeMillis()
        val entries = mutableListOf<PasswordEntry>()
        var skippedEmpty = 0

        for (row in dataRows) {
            if (row.all { it.isBlank() }) continue
            val rawName = cell(row, cName).trim()
            val rawUrl = cell(row, cUrl).trim()
            val rawUser = cell(row, cUser).trim()
            val rawPass = cell(row, cPass)
            val rawNote = cell(row, cNote).trim()

            if (rawPass.isEmpty() && rawName.isEmpty() && rawUrl.isEmpty() && rawUser.isEmpty()) {
                skippedEmpty++
                continue
            }
            if (rawPass.isEmpty()) {
                skippedEmpty++
                continue
            }

            val resolvedTitle = rawName.ifBlank { deriveTitle(rawUrl, rawUser) }
            entries += PasswordEntry(
                id = newId("p"),
                title = resolvedTitle,
                username = rawUser,
                password = rawPass,
                url = rawUrl,
                notes = rawNote,
                createdAt = now,
                updatedAt = now,
            )
        }

        return GoogleCsvParseResult(entries = entries, skippedEmpty = skippedEmpty)
    }

    /**
     * Plans a non-destructive merge into [existing] vault entries.
     * Existing entries are NEVER deleted or overwritten; exact duplicates are skipped.
     */
    fun planMerge(existing: List<PasswordEntry>, incoming: List<PasswordEntry>): VaultMergePlan {
        val seenKeys = existing.map { dedupeKey(it) }.toMutableSet()
        val toAdd = mutableListOf<PasswordEntry>()
        var duplicates = 0
        for (item in incoming) {
            val key = dedupeKey(item)
            if (key in seenKeys) {
                duplicates++
            } else {
                seenKeys += key
                toAdd += item
            }
        }
        return VaultMergePlan(toAdd = toAdd, duplicateCount = duplicates)
    }

    private fun dedupeKey(e: PasswordEntry): String {
        val site = normalizeHost(e.url).ifBlank { e.title.trim().lowercase() }
        return "$site\u0000${e.username.trim().lowercase()}\u0000${e.password}"
    }

    private fun findColumn(headers: List<String>, candidates: List<String>): Int {
        for (cand in candidates) {
            val exact = headers.indexOfFirst { it == cand }
            if (exact >= 0) return exact
        }
        return -1
    }

    private fun cell(row: List<String>, index: Int): String =
        if (index in row.indices) row[index] else ""

    private fun deriveTitle(url: String, username: String): String {
        val host = normalizeHost(url)
        if (host.isNotBlank()) return host
        if (username.isNotBlank()) return username
        return "Imported login"
    }

    internal fun normalizeHost(rawUrl: String): String {
        val u = rawUrl.trim()
        if (u.isEmpty()) return ""
        if (u.startsWith("android://", ignoreCase = true)) {
            val pkg = u.substringAfter("@", "").trimEnd('/')
            if (pkg.isNotBlank()) return pkg.lowercase()
        }
        val withoutScheme = u.substringAfter("://", u)
        val hostPort = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        return hostPort.substringBefore(':').removePrefix("www.").lowercase()
    }

    internal fun normalizeExportUrl(rawUrl: String): String {
        val u = rawUrl.trim()
        if (u.isEmpty()) return ""
        if (u.contains("://")) return u
        // Google Password Manager expects a scheme on web URLs when importing CSVs.
        return if (!u.contains(' ') && u.contains('.')) "https://$u" else u
    }

    private fun escapeCell(value: String): String {
        val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuotes) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }

    /** Parses RFC 4180 CSV text handling quoted commas, escaped quotes (""), and multiline quoted cells. */
    internal fun parseRfc4180Rows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        val len = text.length

        while (i < len) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < len && text[i + 1] == '"') {
                        field.append('"')
                        i += 2
                    } else {
                        inQuotes = false
                        i++
                    }
                } else {
                    field.append(ch)
                    i++
                }
            } else {
                when (ch) {
                    '"' -> {
                        if (field.isEmpty()) {
                            inQuotes = true
                        } else {
                            field.append(ch)
                        }
                        i++
                    }
                    ',' -> {
                        row += field.toString()
                        field.setLength(0)
                        i++
                    }
                    '\r' -> {
                        row += field.toString()
                        field.setLength(0)
                        rows += row
                        row = mutableListOf()
                        i += if (i + 1 < len && text[i + 1] == '\n') 2 else 1
                    }
                    '\n' -> {
                        row += field.toString()
                        field.setLength(0)
                        rows += row
                        row = mutableListOf()
                        i++
                    }
                    else -> {
                        field.append(ch)
                        i++
                    }
                }
            }
        }

        if (field.isNotEmpty() || row.isNotEmpty()) {
            row += field.toString()
            rows += row
        }
        return rows
    }
}
