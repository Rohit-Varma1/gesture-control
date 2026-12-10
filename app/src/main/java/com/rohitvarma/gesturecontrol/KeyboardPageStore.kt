package com.rohitvarma.gesturecontrol

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Every keyboard page the theme draws, kept on disk as well as in memory (2026-11-09). The memory store holds 7
 * pages of about 9 MB each, and every install of a build empties it. Between 13:11 and 15:00 that day 11 of 107
 * keyboard openings on Rohit's Pixel had to draw their page first (0.15 to 0.8 s), and nothing covered Gboard's
 * plain keyboard meanwhile; he saw it in Claude and car. A page read back from here takes about 20 ms instead.
 *
 * Pages are kept under a folder named after the install's time ([stamp]): a new build may draw a page differently
 * under the same key, so pages from another install are thrown away. At most [maxFiles] are kept, the least
 * recently used going first.
 */
internal class KeyboardPageStore(root: File, stamp: Long, private val maxFiles: Int = 128) {
    val limit: Int get() = maxFiles
    private val base = File(root, "pages")
    private val dir = File(base, stamp.toString())

    init {
        base.listFiles()?.forEach { if (it != dir) it.deleteRecursively() }
        dir.mkdirs()
    }

    private fun fileFor(key: String) = File(dir, sha1(key) + ".page")

    fun has(key: String): Boolean = fileFor(key).isFile

    /** Marks [key]'s page as just used, so pages of another design go first when the store is full. Any thread. */
    fun touch(key: String) { runCatching { fileFor(key).setLastModified(System.currentTimeMillis()) } }

    /** The page drawn for [key] at this size, or null (not kept, another size, unreadable). Any thread. */
    fun load(key: String, width: Int, height: Int): IntArray? {
        val file = fileFor(key)
        if (!file.isFile) return null
        return runCatching {
            val px = FileInputStream(file).use { KeyboardPagePacking.decode(it.readBytes(), key, width, height) }
            if (px != null) file.setLastModified(System.currentTimeMillis())
            px
        }.getOrNull()
    }

    /** Keeps [pixels] (as drawn) for [key]; written whole or not at all. Any thread. */
    fun save(key: String, width: Int, height: Int, pixels: IntArray) {
        runCatching {
            val bytes = KeyboardPagePacking.encode(key, width, height, pixels)
            val file = fileFor(key)
            val part = File(dir, file.name + ".part")
            FileOutputStream(part).use { it.write(bytes) }
            if (!part.renameTo(file)) part.delete()
            prune()
        }
    }

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }

    /** How many pages are kept and their size in bytes (for the journal). */
    fun size(): Pair<Int, Long> {
        val files = dir.listFiles { f -> f.name.endsWith(".page") } ?: return 0 to 0L
        return files.size to files.sumOf { it.length() }
    }

    private fun prune() {
        val files = dir.listFiles { f -> f.name.endsWith(".page") } ?: return
        if (files.size <= maxFiles) return
        files.sortedBy { it.lastModified() }.take(files.size - maxFiles).forEach { it.delete() }
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

/** How a page is packed in its file: a header naming its key and size, then its pixels deflated. */
internal object KeyboardPagePacking {
    private const val MAGIC = 0x47434B50   // "GCKP"
    private const val VERSION = 1

    fun encode(key: String, width: Int, height: Int, pixels: IntArray): ByteArray {
        require(pixels.size == width * height)
        val raw = ByteBuffer.allocate(pixels.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        raw.asIntBuffer().put(pixels)
        val deflater = Deflater(Deflater.BEST_SPEED)
        val out = ByteArrayOutputStream(pixels.size)
        DataOutputStream(out).apply {
            writeInt(MAGIC); writeInt(VERSION); writeInt(width); writeInt(height); writeUTF(key)
            flush()
        }
        try {
            deflater.setInput(raw.array())
            deflater.finish()
            val chunk = ByteArray(64 * 1024)
            while (!deflater.finished()) {
                val n = deflater.deflate(chunk)
                out.write(chunk, 0, n)
            }
        } finally {
            deflater.end()
        }
        return out.toByteArray()
    }

    /** The pixels, or null if the bytes are not a page for this [key] at this size. */
    fun decode(bytes: ByteArray, key: String, width: Int, height: Int): IntArray? {
        val input = DataInputStream(bytes.inputStream())
        if (input.readInt() != MAGIC || input.readInt() != VERSION) return null
        if (input.readInt() != width || input.readInt() != height) return null
        if (input.readUTF() != key) return null
        val headerEnd = bytes.size - input.available()
        val raw = ByteArray(width * height * 4)
        val inflater = Inflater()
        try {
            inflater.setInput(bytes, headerEnd, bytes.size - headerEnd)
            var at = 0
            while (at < raw.size && !inflater.finished()) {
                val n = inflater.inflate(raw, at, raw.size - at)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) return null
                at += n
            }
            if (at != raw.size) return null
        } finally {
            inflater.end()
        }
        val px = IntArray(width * height)
        ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(px)
        return px
    }
}
