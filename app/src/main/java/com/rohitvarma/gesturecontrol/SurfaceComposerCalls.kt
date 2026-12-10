package com.rohitvarma.gesturecontrol

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * SurfaceFlinger's refresh rate overlay (Developer options' "Show refresh rate").
 *
 * Settings flips it with SurfaceFlinger's old debug call 1034, which needs HARDWARE_TEST; the
 * shell lost that (Android 17 on the Pixel logs "Permission Denial ... uid=2000"). SurfaceFlinger's
 * AIDL interface (service "SurfaceFlingerAIDL") has enableRefreshRateOverlay(boolean), which only
 * needs ACCESS_SURFACE_FLINGER, which the shell holds. That interface has no Java stub, so its
 * call number is read from Android's own client in libgui (BpSurfaceComposer's method loads it
 * into w1 just before transact) instead of being written down here: it can move between Android
 * versions, and a wrong number would call some other SurfaceFlinger method. Anything that doesn't
 * match exactly gives up (null), and the caller opens the switch in Developer options instead.
 * On the Pixel's Android 17 (CD1A.260905.001.B1) it is 63, checked against the disassembly.
 */
internal object SurfaceComposerCalls {
    const val SERVICE = "SurfaceFlingerAIDL"
    const val DESCRIPTOR = "android.gui.ISurfaceComposer"
    private const val SYMBOL = "_ZN7android3gui17BpSurfaceComposer24enableRefreshRateOverlayEb"
    private val LIBGUI = File("/system/lib64/libgui.so")

    @Volatile
    private var cached: Pair<String, Int?>? = null

    /** The call number of enableRefreshRateOverlay on this phone, or null if it can't be read safely. */
    fun enableRefreshRateOverlayCode(libgui: File = LIBGUI): Int? {
        // libgui only changes with a system update, which also changes its size or time.
        val key = "${libgui.length()}:${libgui.lastModified()}"
        cached?.takeIf { it.first == key }?.let { return it.second }
        val code = runCatching { functionBytes(libgui.readBytes(), SYMBOL)?.let(::transactCodeIn) }.getOrNull()
        cached = key to code
        return code
    }

    /**
     * The call number in an AArch64 binder proxy method: the `mov w1, #n` (MOVZ) that is followed,
     * within a few instructions, by the `blr` into IBinder::transact. Null if there is no such
     * pair or more than one different one, or if n isn't a plausible AIDL call number.
     */
    internal fun transactCodeIn(code: ByteArray): Int? {
        val buffer = ByteBuffer.wrap(code).order(ByteOrder.LITTLE_ENDIAN)
        val words = IntArray(code.size / 4) { buffer.getInt(it * 4) }
        val found = mutableSetOf<Int>()
        words.forEachIndexed { index, word ->
            // MOVZ Wd, #imm16, LSL #0 with Wd = w1.
            if (word and MOVZ_W_MASK.toInt() != MOVZ_W1.toInt()) return@forEachIndexed
            val value = (word ushr 5) and 0xFFFF
            val window = words.copyOfRange(index + 1, minOf(words.size, index + 1 + CALL_WINDOW))
            for (next in window) {
                // Anything else writing w1/x1 first means this isn't the code argument.
                if (next and 0x1F == 1 && next and BLR_MASK.toInt() != BLR.toInt()) break
                if (next and BLR_MASK.toInt() == BLR.toInt()) {
                    found += value
                    break
                }
            }
        }
        return found.singleOrNull()?.takeIf { it in 1..MAX_PLAUSIBLE_CODE }
    }

    /** The bytes of [symbol]'s code in a little-endian 64-bit ELF shared library, via .dynsym. */
    internal fun functionBytes(elf: ByteArray, symbol: String): ByteArray? {
        val b = ByteBuffer.wrap(elf).order(ByteOrder.LITTLE_ENDIAN)
        if (elf.size < 64 || b.getInt(0) != ELF_MAGIC || elf[4].toInt() != 2 || elf[5].toInt() != 1) return null
        val phoff = b.getLong(0x20).toInt()
        val shoff = b.getLong(0x28).toInt()
        val phentsize = b.getShort(0x36).toInt() and 0xFFFF
        val phnum = b.getShort(0x38).toInt() and 0xFFFF
        val shentsize = b.getShort(0x3A).toInt() and 0xFFFF
        val shnum = b.getShort(0x3C).toInt() and 0xFFFF
        var symbolAddress = -1L
        var symbolSize = 0L
        for (i in 0 until shnum) {
            val sh = shoff + i * shentsize
            if (b.getInt(sh + 4) != SHT_DYNSYM) continue
            val symOffset = b.getLong(sh + 0x18).toInt()
            val symSize = b.getLong(sh + 0x20).toInt()
            val entSize = b.getLong(sh + 0x38).toInt().takeIf { it > 0 } ?: 24
            val strSection = shoff + b.getInt(sh + 0x28) * shentsize
            val strOffset = b.getLong(strSection + 0x18).toInt()
            val wanted = symbol.toByteArray()
            for (entry in 0 until symSize / entSize) {
                val sym = symOffset + entry * entSize
                val name = strOffset + b.getInt(sym)
                if (name + wanted.size >= elf.size || elf[name + wanted.size].toInt() != 0) continue
                if ((wanted.indices).all { elf[name + it] == wanted[it] }) {
                    symbolAddress = b.getLong(sym + 8)
                    symbolSize = b.getLong(sym + 16)
                    break
                }
            }
        }
        if (symbolAddress <= 0L) return null
        val length = (if (symbolSize in 16L..4096L) symbolSize else 512L).toInt()
        for (i in 0 until phnum) {
            val ph = phoff + i * phentsize
            if (b.getInt(ph) != PT_LOAD) continue
            val offset = b.getLong(ph + 0x08)
            val vaddr = b.getLong(ph + 0x10)
            val fileSize = b.getLong(ph + 0x20)
            if (symbolAddress < vaddr || symbolAddress + length > vaddr + fileSize) continue
            val start = (symbolAddress - vaddr + offset).toInt()
            return elf.copyOfRange(start, start + length)
        }
        return null
    }

    private const val ELF_MAGIC = 0x464C457F
    private const val SHT_DYNSYM = 11
    private const val PT_LOAD = 1
    private const val MOVZ_W_MASK = 0xFFE0001FL
    private const val MOVZ_W1 = 0x52800001L
    private const val BLR_MASK = 0xFFFFFC1FL
    private const val BLR = 0xD63F0000L
    private const val CALL_WINDOW = 8
    private const val MAX_PLAUSIBLE_CODE = 1000
}
