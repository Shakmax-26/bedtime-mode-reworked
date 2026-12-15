package app.bedtimemode

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallersTest {
    @Test fun sameNumberIgnoresFormattingAndCountryCode() {
        assertTrue(Callers.sameNumber("+65 8123 4567", "81234567"))
        assertTrue(Callers.sameNumber("+380 (67) 123-45-67", "0671234567"))
        assertTrue(Callers.sameNumber("tel:81234567", "8123-4567"))
    }

    @Test fun differentNumbersDontMatch() {
        assertFalse(Callers.sameNumber("+65 8123 4567", "+65 8123 4568"))
        assertFalse(Callers.sameNumber("", "81234567"))
        assertFalse(Callers.sameNumber("Mum", "Dad"))
    }

    @Test fun matchesByNumberContactLinkOrName() {
        val mom = ChosenContact("Mom", "+65 8123 4567", "0r1-KEY")
        assertTrue(Callers.matches(mom, Callers.Caller(listOf("81234567"), emptyList(), emptyList())))
        assertTrue(Callers.matches(mom, Callers.Caller(emptyList(), listOf("content://com.android.contacts/contacts/lookup/0r1-KEY/7"), emptyList())))
        assertTrue(Callers.matches(mom, Callers.Caller(emptyList(), emptyList(), listOf("mom"))))
        assertFalse(Callers.matches(mom, Callers.Caller(listOf("81234568"), listOf("content://com.android.contacts/contacts/lookup/0r1-OTHER/7"), listOf("Bob"))))
    }

    @Test fun shortNumbersMustBeEqual() {
        assertTrue(Callers.sameNumber("995", "995"))
        assertFalse(Callers.sameNumber("4567", "81234567"))
    }
}
