package com.example.vocabvault

import org.junit.Assert.*
import org.junit.Test

class NoteDateFormatTest {
    @Test fun defaultsToDayFirstEvenWhenModelSwapsDate() {
        assertEquals("2027-01-03", extractedNoteDate("2027-03-01", "Concert ticket D-3/1/27"))
        assertEquals("2027-01-03", extractedNoteDate("3/1/27", "Concert ticket"))
        assertEquals("2027-01-03", extractedNoteDate("2027-01-03", "3 January 2027"))
        assertEquals("03/01/2027", displayNoteDate("2027-01-03"))
    }

    @Test fun respectsExplicitFormatAndRejectsInvalidDates() {
        assertEquals("2027-03-01", extractedNoteDate("2027-03-01", "MM/DD/YY: 3/1/27"))
        assertNull(extractedNoteDate("31/02/2027", ""))
        assertNull(extractedNoteDate("2027-02-29", ""))
        assertEquals("2028-02-29", extractedNoteDate("29/02/2028", ""))
    }
}
