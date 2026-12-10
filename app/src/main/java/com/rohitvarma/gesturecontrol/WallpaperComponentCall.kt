package com.rohitvarma.gesturecontrol

/** Known binder signatures only: never guess which of several integers names a screen or user. */
internal object WallpaperComponentCall {
    enum class Argument { COMPONENT, DESCRIPTION, PACKAGE, WHICH, USER, EXTRAS }

    fun arguments(types: List<String>): List<Argument>? {
        val first = when (types.firstOrNull()) {
            "android.content.ComponentName" -> Argument.COMPONENT
            "android.app.wallpaper.WallpaperDescription" -> Argument.DESCRIPTION
            else -> return null
        }
        return when (types.drop(1)) {
            listOf("java.lang.String", "int") -> listOf(first, Argument.PACKAGE, Argument.USER)
            listOf("java.lang.String", "int", "int") -> listOf(first, Argument.PACKAGE, Argument.WHICH, Argument.USER)
            // Samsung One UI adds optional vendor metadata even for an ordinary live wallpaper.
            listOf("java.lang.String", "int", "int", "android.os.Bundle") ->
                listOf(first, Argument.PACKAGE, Argument.WHICH, Argument.USER, Argument.EXTRAS)
            else -> null
        }
    }

    fun homeWhich(samsung: Boolean, lid: Int?): Int = when {
        !samsung -> 1
        lid == 0 -> 17 // Samsung SUB (cover) + SYSTEM. Pin it before any read or write.
        lid == 1 -> 5 // Samsung PHONE (inner/main) + SYSTEM.
        lid == -1 -> 1 // Samsung device without a lid.
        else -> error("Cannot determine Samsung wallpaper screen (lid=$lid)")
    }

    fun validHomeWhich(which: Int) = which == 1 || which == 5 || which == 17
}

/** getWallpaperFile's binder arguments, including Samsung's Home (not lock) read mode. */
internal object WallpaperPhotoCall {
    enum class Argument { PACKAGE, ATTRIBUTION, CALLBACK, WHICH, PARAMS, USER, CROPPED, LOCK_READ, DISPLAY }

    fun arguments(types: List<String>): List<Argument>? {
        val prefix = listOf("java.lang.String", "java.lang.String", "android.app.IWallpaperManagerCallback", "int", "android.os.Bundle", "int")
        if (types.take(prefix.size) != prefix) return null
        val base = listOf(Argument.PACKAGE, Argument.ATTRIBUTION, Argument.CALLBACK, Argument.WHICH, Argument.PARAMS, Argument.USER)
        return when (types.drop(prefix.size)) {
            emptyList<String>() -> base
            listOf("boolean") -> base + Argument.CROPPED
            listOf("boolean", "boolean", "int") -> base + listOf(Argument.CROPPED, Argument.LOCK_READ, Argument.DISPLAY)
            else -> null
        }
    }
}
