package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ManifestQueriesTest {
    /**
     * Without a HOME query Android hides launchers that have no LAUNCHER activity (the Pixel
     * Launcher), the home screen then resolves to Settings' FallbackHome, and Android's Settings app
     * was treated as the home screen (2026-10-05).
     */
    @Test
    fun homeScreenAppsAreVisible() {
        val manifest = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml"))
            .first(File::isFile)
        val document = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(manifest)
        val queries = document.getElementsByTagName("queries").item(0)
        val intents = (0 until queries.childNodes.length).map(queries.childNodes::item).filter { it.nodeName == "intent" }
        val names = intents.map { intent ->
            (0 until intent.childNodes.length).map(intent.childNodes::item)
                .mapNotNull { it.attributes?.getNamedItemNS("http://schemas.android.com/apk/res/android", "name")?.nodeValue }
                .toSet()
        }
        assertTrue(names.any { "android.intent.action.MAIN" in it && "android.intent.category.HOME" in it })
    }
}
