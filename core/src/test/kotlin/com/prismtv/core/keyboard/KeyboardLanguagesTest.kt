package com.prismtv.core.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The keyboard's other four languages (the launcher's, Trung's pick A7): their word lists, accents and layouts. */
class KeyboardLanguagesTest {
    private companion object {
        val lists = HashMap<KeyboardLanguage, WordPredictor>()
        fun words(l: KeyboardLanguage) = synchronized(lists) { lists.getOrPut(l) { WordPredictor.bundled(WordPredictor.MemoryStore(), l) } }
    }

    @Test
    fun accentsLeftOutArePutBack() {
        assertEquals("también", words(KeyboardLanguage.Spanish).autoCorrection("tambien"))
        assertEquals("año", words(KeyboardLanguage.Spanish).autoCorrection("ano"))
        assertEquals("école", words(KeyboardLanguage.French).autoCorrection("ecole"))
        assertEquals("für", words(KeyboardLanguage.German).autoCorrection("fur"))
        assertEquals("Straße", words(KeyboardLanguage.German).autoCorrection("strasse"))
        assertEquals("não", words(KeyboardLanguage.Portuguese).autoCorrection("nao"))
        assertEquals("você", words(KeyboardLanguage.Portuguese).autoCorrection("voce"))
    }

    @Test
    fun bothSpellingsStayWhenBothAreWords() {
        val es = words(KeyboardLanguage.Spanish)
        assertNull(es.autoCorrection("esta"))
        assertTrue("está" in es.complete("esta", 3))
        assertNull(words(KeyboardLanguage.Portuguese).autoCorrection("esta"))
    }

    @Test
    fun slipsAreFixedInEveryLanguage() {
        assertEquals("quiero", words(KeyboardLanguage.Spanish).autoCorrection("qiero"))
        assertEquals("bonjour", words(KeyboardLanguage.French).autoCorrection("bonjoir"))
        assertEquals("obrigado", words(KeyboardLanguage.Portuguese).autoCorrection("obrigafo"))
    }

    @Test
    fun germanNounsGetTheirCapital() {
        val de = words(KeyboardLanguage.German)
        assertEquals("Haus", de.autoCorrection("haus"))
        assertNull(de.autoCorrection("Haus"))
        // Leben is also the verb leben: offered, never forced
        assertNull(de.autoCorrection("leben"))
        assertTrue(de.complete("stra", 3).any { it.startsWith("Stra") })
    }

    @Test
    fun frenchElisionsWithoutTheApostrophe() {
        val fr = words(KeyboardLanguage.French)
        assertEquals("c'est", fr.autoCorrection("cest"))
        assertTrue("aujourd'hui" in fr.complete("aujourd", 3))
    }

    @Test
    fun eachLanguagePredictsItsNextWords() {
        assertTrue("la" in words(KeyboardLanguage.Spanish).nextWords(null, "de", 3))
        assertTrue("suis" in words(KeyboardLanguage.French).nextWords(null, "je", 3))
        assertTrue("habe" in words(KeyboardLanguage.German).nextWords(null, "ich", 3))
        assertTrue("não" in words(KeyboardLanguage.Portuguese).nextWords(null, "eu", 3))
    }

    @Test
    fun whatIsTaughtToOneLanguageStaysThere() {
        val store = WordPredictor.MemoryStore()
        val es = WordPredictor.bundled(store, KeyboardLanguage.Spanish)
        assertEquals("teléfono", es.autoCorrection("telefono"))
        es.learn("telefono")
        assertNull(es.autoCorrection("telefono"))
        WordPredictor.bundled(store, KeyboardLanguage.French).learn("yoi")
        assertEquals("you", WordPredictor.bundled(store, KeyboardLanguage.English).autoCorrection("yoi"))
        // English keeps its old keys, so what it learnt before the languages came is still there
        assertTrue(store.strings("userWords").isEmpty())
        assertEquals(setOf("yoi"), store.strings("userWords_fr"))
    }

    @Test
    fun englishWordsAreKnownButNeverACorrection() {
        val es = words(KeyboardLanguage.Spanish)
        assertTrue(es.isWord("the"))
        assertNull(es.autoCorrection("the"))
        // "fot" is foto (a missed letter), not the English "for" (a slip)
        assertEquals("foto", es.autoCorrection("fot"))
    }

    @Test
    fun englishStaysAsItWas() {
        val en = words(KeyboardLanguage.English)
        assertEquals("the", en.autoCorrection("teh"))
        assertEquals("I", en.autoCorrection("i"))
        assertEquals("don't", en.autoCorrection("dont"))
        assertNull(en.autoCorrection("café"))
        assertEquals("the", en.autoCorrection("rhe"))
    }

    @Test
    fun neighboursFollowEachLayout() {
        val fr = KeyboardLanguage.French.rows
        assertTrue(WordPredictor.keyNeighbours(fr, 'a', 'z'))
        assertTrue(WordPredictor.keyNeighbours(fr, 'a', 'q'))
        assertFalse(WordPredictor.keyNeighbours(fr, 'a', 'w'))
        val de = KeyboardLanguage.German.rows
        assertTrue(WordPredictor.keyNeighbours(de, 't', 'z'))
        assertTrue(WordPredictor.keyNeighbours(de, 'y', 'x'))
    }

    @Test
    fun theLanguageFollowsTheMenusUnlessOneIsChosen() {
        assertEquals(KeyboardLanguage.German, KeyboardLanguage.chosen("auto", "de"))
        assertEquals(KeyboardLanguage.Portuguese, KeyboardLanguage.chosen("", "pt-BR"))
        assertEquals(KeyboardLanguage.English, KeyboardLanguage.chosen("auto", "vi"))
        assertEquals(KeyboardLanguage.French, KeyboardLanguage.chosen("fr", "de"))
        assertEquals(KeyboardLanguage.English, KeyboardLanguage.chosen("en", "es"))
    }

    @Test
    fun heldLettersOfferTheLanguagesAccentsFirst() {
        assertEquals("á", Accents.of("a", false, KeyboardLanguage.Spanish.accentsFirst)!!.first())
        assertEquals("à", Accents.of("a", false, KeyboardLanguage.French.accentsFirst)!!.first())
        assertEquals("ã", Accents.of("a", false, KeyboardLanguage.Portuguese.accentsFirst)!!.first())
        assertEquals("É", Accents.of("e", true, KeyboardLanguage.Spanish.accentsFirst)!!.first())
        assertEquals(Accents.of("a", false), Accents.of("a", false, ""))
        assertEquals(Accents.of("a", false)!!.toSet(), Accents.of("a", false, KeyboardLanguage.Spanish.accentsFirst)!!.toSet())
    }
}
