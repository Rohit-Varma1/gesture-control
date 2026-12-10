package com.rohitvarma.gesturecontrol

import java.io.File

/** Two bounded, app-private files. Only the diagnostics worker writes them. */
internal class LandscapeHomeJournal(
    private val directory: File,
    private val maxFileBytes: Int = 512 * 1024,
) {
    private val current get() = File(directory, "current.log")
    private val previous get() = File(directory, "previous.log")

    @Synchronized
    fun append(entry: String) {
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create diagnostic directory" }
        // Bound records as well as files; never let line breaks forge extra records.
        val sanitized = entry.replace('\n', ' ').replace('\r', ' ').take(2_000)
        val bytes = (sanitized + "\n").toByteArray(Charsets.UTF_8)
        require(bytes.size <= maxFileBytes) { "Diagnostic record exceeds file limit" }
        if (current.length() + bytes.size > maxFileBytes) {
            check(!previous.exists() || previous.delete()) { "Cannot rotate previous diagnostics" }
            check(!current.exists() || current.renameTo(previous)) { "Cannot rotate diagnostics" }
        }
        current.appendBytes(bytes)
    }

    @Synchronized
    fun recent(limit: Int): List<String> = listOf(previous, current)
        .filter(File::isFile)
        .flatMap { it.readLines(Charsets.UTF_8) }
        .takeLast(limit.coerceAtLeast(0))
}
