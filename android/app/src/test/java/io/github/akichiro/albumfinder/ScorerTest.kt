package io.github.akichiro.albumfinder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScorerTest {
    private val straySheep = Target(listOf("STRAY SHEEP"), "米津玄師", 15)

    @Test fun prefersFlacWithFreeSlotOverFasterQueuedMp3() {
        val rows = listOf(
            ResultRow("STRAY SHEEP", "a", "9000kbs", "mp3 (320)", "12", "15"),
            ResultRow("米津玄師 - STRAY SHEEP (2020) [FLAC]", "b", "800kbs", "flac", "", "15"),
            ResultRow("STRAY SHEEP", "c", "3000kbs", "flac", "40", "15"),
        )
        assertEquals(1, Scorer.pick(rows, straySheep, preferFlac = true)!!.first)
    }

    @Test fun mp3WinsWhenFlacNotPreferredAndItIsBetterOtherwise() {
        val rows = listOf(
            ResultRow("STRAY SHEEP [FLAC]", "a", "100kbs", "flac", "30", "15"),
            ResultRow("STRAY SHEEP", "b", "3000kbs", "mp3 (320)", "", "15"),
        )
        assertEquals(1, Scorer.pick(rows, straySheep, preferFlac = false)!!.first)
    }

    @Test fun rejectsFoldersOfOtherAlbums() {
        val rows = listOf(ResultRow("BOOTLEG", "a", "5000kbs", "flac", "", "16"), ResultRow("Diorama", "b", "5000kbs", "flac", "", "11"))
        assertNull(Scorer.pick(rows, straySheep, true))
    }

    @Test fun penalisesIncompleteFolders() {
        val rows = listOf(
            ResultRow("STRAY SHEEP", "a", "5000kbs", "flac", "", "2"),
            ResultRow("STRAY SHEEP", "b", "1000kbs", "flac", "", "15"),
        )
        assertEquals(1, Scorer.pick(rows, straySheep, true)!!.first)
    }

    @Test fun matchesJapaneseAndPunctuationVariants() {
        assertEquals(1.0, Scorer.match("YOASOBI - アイドル [FLAC 24bit]", listOf("アイドル")), 0.0)
        assertEquals(1.0, Scorer.match("E-SIDE 3 (2024)", listOf("E‐SIDE 3")), 0.0) // U+2010 hyphen from MusicBrainz
        assertEquals(1.0, Scorer.match("A Night At The Opera (2011 Remaster)", listOf("A Night at the Opera")), 0.0)
        assertTrue(Scorer.match("CD1", listOf("LEO-NiNE")) >= 0.6) // disc folder: album name is in the parent
    }

    @Test fun usesAlternateTitles() {
        val t = Target(listOf("超現実", "Cho-Genjitsu"), "YOASOBI", 1)
        assertNotNull(Scorer.score(ResultRow("YOASOBI - Cho-Genjitsu"), t, true))
    }

    @Test fun parsesNumbers() {
        assertEquals(1234, Scorer.firstInt("1,234kbs"))
        assertEquals(15, Scorer.firstInt("15"))
        assertNull(Scorer.firstInt(""))
    }
}
