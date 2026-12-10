package com.rohitvarma.gesturecontrol

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory

/** Lossless approved artwork, decoded only on the keyboard/preview worker that first needs it. */
internal object KeyboardThemeAssets {
    private val artworkIds = setOf("atrium", "amber", "nocturne", "ceramic", "dunes", "orchid", "clouds", "liquid_satin")
    private val loaded = HashSet<String>()

    @Synchronized
    fun ensureLoaded(context: Context, look: KeyboardThemeArt.Look) {
        val artworkId = if (look.id == "porcelain_studio") "ceramic" else look.id
        if (artworkId !in artworkIds) return
        if (artworkId in loaded) return
        val options = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = context.assets.open("keyboard/${artworkId}.png").use {
            requireNotNull(BitmapFactory.decodeStream(it, null, options)) { "Unreadable keyboard artwork: ${look.id}" }
        }
        try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val rgb = ByteArray(pixels.size * 3)
            for (i in pixels.indices) {
                rgb[i * 3] = (pixels[i] ushr 16).toByte()
                rgb[i * 3 + 1] = (pixels[i] ushr 8).toByte()
                rgb[i * 3 + 2] = pixels[i].toByte()
            }
            if (artworkId == "liquid_satin") {
                KeyboardLiquidSatin.registerImage(bitmap.width, bitmap.height, rgb)
            } else {
                KeyboardThemeArt.registerArchitectureImage(artworkId, bitmap.width, bitmap.height, rgb)
            }
            loaded.add(artworkId)
        } finally {
            bitmap.recycle()
        }
    }
}
