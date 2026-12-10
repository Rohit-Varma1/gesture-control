package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LandscapeHomeJournalTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `a later success and reopening the store preserve an earlier rejection`() {
        val directory = temporary.newFolder()
        LandscapeHomeJournal(directory).apply {
            append("id=1 reason=start_above_edge")
            append("id=2 homeAccepted=true")
        }
        assertEquals(
            listOf("id=1 reason=start_above_edge", "id=2 homeAccepted=true"),
            LandscapeHomeJournal(directory).recent(20),
        )
    }

    @Test fun `rotation keeps recent records in order and caps both files by bytes`() {
        val directory = temporary.newFolder()
        val journal = LandscapeHomeJournal(directory, maxFileBytes = 64)
        for (index in 0..99) journal.append("record=$index ééééé")
        val files = directory.listFiles()!!.toList()
        assertEquals(2, files.size)
        assertTrue(files.all { it.length() <= 64 })
        val records = LandscapeHomeJournal(directory, 64).recent(100)
        val numbers = records.map { it.substringAfter("record=").substringBefore(' ').toInt() }
        assertEquals((numbers.first()..99).toList(), numbers)
        assertEquals(records.takeLast(2), journal.recent(2))
    }

    @Test fun `embedded line breaks cannot produce forged extra records`() {
        val journal = LandscapeHomeJournal(temporary.newFolder())
        journal.append("first\nforged\rentry")
        assertEquals(listOf("first forged entry"), journal.recent(10))
    }

    @Test fun `oversized entries are bounded and empty history is readable`() {
        val journal = LandscapeHomeJournal(temporary.newFolder())
        assertTrue(journal.recent(10).isEmpty())
        journal.append("x".repeat(10_000))
        assertEquals(2_000, journal.recent(1).single().length)
        assertTrue(journal.recent(0).isEmpty())
    }
}
