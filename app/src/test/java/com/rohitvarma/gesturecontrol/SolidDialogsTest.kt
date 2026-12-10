package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SolidDialogsTest {
    /**
     * Material's dialogs and menus take Settings' glass surface colours, so the rows behind them
     * showed through their text over gradient and wallpaper themes (2026-10-06). Every dialog and
     * menu goes through SolidDialogs.kt instead.
     */
    @Test
    fun dialogsAndMenusAreSolid() {
        val sources = listOf(File("src/main/java"), File("app/src/main/java")).first(File::isDirectory)
        val direct = Regex("""(?<![\w.])(AlertDialog|DropdownMenu|BasicAlertDialog|ModalBottomSheet)\(""")
        val offenders = sources.walk()
            .filter { it.extension == "kt" && it.name != "SolidDialogs.kt" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    "${file.name}:${index + 1}".takeIf { direct.containsMatchIn(line) }
                }
            }
            .toList()
        assertTrue("Use SolidAlertDialog / SolidDropdownMenu: $offenders", offenders.isEmpty())
    }
}
