package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchIndexTest {
    private fun titles(query: String) = SettingsSearchIndex.search(query).map { it.title }

    @Test
    fun blankQueriesFindNothing() {
        assertTrue(titles("").isEmpty())
        assertTrue(titles("   ").isEmpty())
    }

    @Test
    fun titleMatchesComeFirst() {
        assertEquals("Haptic strength", titles("haptic").first())
        assertEquals("Fit to keyboard", titles("fit").first())
    }

    @Test
    fun keywordsFindSettingsByOtherNames() {
        assertTrue("Haptic strength" in titles("vibration"))
        assertTrue("Handle opacity" in titles("transparent"))
        assertTrue("Appearance" in titles("dark mode"))
    }

    @Test
    fun everyWordMustMatchAndCaseAndPunctuationAreIgnored() {
        assertEquals(listOf("Short along-edge swipe distance"), titles("ALONG edge DISTANCE"))
        assertTrue(titles("haptic keyboard").isEmpty())
    }

    @Test
    fun britishSpellingFindsColourSettings() {
        assertTrue("Feedback colors" in titles("colour"))
        assertTrue("Handle color" in titles("handle colour"))
    }

    @Test
    fun resultsAreCapped() {
        assertTrue(SettingsSearchIndex.search("e", limit = 5).size <= 5)
    }

    @Test
    fun everyEntryHasAPlaceToOpen() {
        SettingsSearchIndex.entries.forEach { entry ->
            assertTrue(entry.title, entry.where.isNotBlank())
            assertTrue(
                entry.title,
                entry.destination != SettingsDestination.MAIN || entry.onHandlePage ||
                    entry.where.startsWith("Home"),
            )
        }
    }
}
