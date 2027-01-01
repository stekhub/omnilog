package com.omnilog.app

import com.omnilog.app.data.repo.BasicFoods
import com.omnilog.app.data.repo.BlsTable
import com.omnilog.app.domain.Macros
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Searches the file that ships with the app. */
class BlsTableTest {
    private val table = File("src/main/assets/${BasicFoods.FILE}").useLines { BlsTable(it) }
    private fun names(query: String, german: Boolean = true) = table.search(query, german).map { it.name }

    @Test fun `all foods are read with their values`() {
        assertEquals(7137, table.size)
        val oats = table.search("Haferflocken", germanFirst = true).first()
        assertEquals("BLS:C133000", oats.key)
        assertEquals(Macros(348.0, 13.22, 53.3, 6.65), oats.per100g)
    }

    @Test fun `the plain food comes first`() {
        val expected = mapOf(
            "apfel" to "Apfel roh", "Banane" to "Banane roh", "reis" to "Reis gekocht", "haferflocken" to "Hafer Flocken",
            "hähnchenbrust" to "Hähnchen Brustfilet, roh", "Magerquark" to "Speisequark Magerstufe, Magerquark < 10 % Fett i. Tr.",
            "hackfleisch rind" to "Rind Hackfleisch, roh", "olivenöl" to "Olivenöl",
        )
        assertEquals(expected, expected.mapValues { (query, _) -> names(query).first() })
    }

    @Test fun `plurals, missing umlauts and everyday words are understood`() {
        assertEquals("Apfel roh", names("Äpfel").first())
        assertEquals("Banane roh", names("bananen").first())
        assertEquals("Hähnchen Brustfilet, roh", names("hahnchenbrust").first())
        assertTrue(names("nudeln").first().startsWith("Teigwaren"))
        assertTrue(names("brokkoli").first().startsWith("Broccoli"))
        assertTrue(names("hüttenkäse").first().startsWith("Körniger Frischkäse"))
        assertTrue(names("rinderhack").first().startsWith("Rind"))
        assertTrue(names("putenbrust").size > 1)
    }

    @Test fun `names come in the language that matches, the phone's first`() {
        assertEquals("Apple raw", names("apple").first())
        assertEquals("Apfel roh", names("apfel", german = false).first())
        assertTrue(names("butter").first().startsWith("Butter gesalzen"))
        assertTrue("Butter rusk" in names("butter", german = false))
    }

    @Test fun `every word has to match`() {
        assertEquals(emptyList<String>(), names("apfel xyz"))
        assertEquals(emptyList<String>(), names(" ,- "))
        assertEquals(40, names("e").size)
    }
}
