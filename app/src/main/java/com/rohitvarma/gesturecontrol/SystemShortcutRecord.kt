package com.rohitvarma.gesturecontrol

import java.nio.charset.StandardCharsets
import java.util.Base64

internal data class SystemShortcutRecord(
    val packageName: String,
    val shortcutId: String,
    val label: String,
    val appLabel: String,
    val kind: String,
)

internal object SystemShortcutRecordCodec {
    fun encode(record: SystemShortcutRecord): String = listOf(
        record.packageName,
        record.shortcutId,
        record.label,
        record.appLabel,
        record.kind,
    ).joinToString(".") { value -> encodePart(value) }

    fun decode(value: String): SystemShortcutRecord? = runCatching {
        val parts = value.split('.')
        if (parts.size != 5) return@runCatching null
        val decoded = parts.map(::decodePart)
        SystemShortcutRecord(
            packageName = decoded[0],
            shortcutId = decoded[1],
            label = decoded[2],
            appLabel = decoded[3],
            kind = decoded[4],
        ).takeIf { record ->
            record.packageName.isNotBlank() &&
                record.shortcutId.isNotBlank() &&
                record.label.isNotBlank()
        }
    }.getOrNull()

    private fun encodePart(value: String): String = Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private fun decodePart(value: String): String = String(
        Base64.getUrlDecoder().decode(value),
        StandardCharsets.UTF_8,
    )
}
