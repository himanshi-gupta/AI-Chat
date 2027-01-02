package com.example.vocabvault

import org.junit.Assert.*
import org.junit.Test

class GeneratedUiTest {
    private val note = Note(id = 1, kind = "Bill", title = "Electricity",
        text = "Electricity bill", date = "2027-01-17", amount = 1840.0, todos = "Pay bill")

    @Test fun factsComeFromRoomAndUnknownBlocksAreDropped() {
        val screen = parseDesignedScreen("""{"blocks":[
            {"type":"bill","noteId":1,"amount":99999,"text":"Fake"},
            {"type":"bill","noteId":77},
            {"type":"video","noteId":1},
            {"type":"countdown","noteId":1,"date":"2099-01-01"}
        ]}""", listOf(note))
        assertEquals(1840.0, (screen.blocks[0] as UiBlock.Bill).note.amount!!, 0.0)
        assertEquals("2027-01-17", (screen.blocks[1] as UiBlock.Countdown).date.toString())
        assertEquals(2, screen.dropped)
    }

    @Test fun limitsActionsAndBlocks() {
        val action = """{"type":"action","noteId":1,"action":"ADD_TASK"}"""
        val heading = """{"type":"heading","text":"Heading"}"""
        val screen = parseDesignedScreen("""{"blocks":[${List(5) { action }.plus(List(12) { heading }).joinToString()}]}""", listOf(note))
        assertEquals(10, screen.blocks.size)
        assertEquals(3, screen.blocks.filterIsInstance<UiBlock.Action>().size)
        assertEquals(7, screen.dropped)
    }

    @Test fun rejectsUnsupportedActionsAndMissingDates() {
        val screen = parseDesignedScreen("""{"blocks":[
            {"type":"action","noteId":1,"action":"DELETE_ALL"},
            {"type":"action","noteId":2,"action":"REMIND"},
            {"type":"countdown","noteId":2}
        ]}""", listOf(note, note.copy(id = 2, date = null)))
        assertTrue(screen.blocks.isEmpty())
        assertEquals(3, screen.dropped)
    }

    @Test fun linesMustExistInTheReferencedNote() {
        val screen = parseDesignedScreen("""{"blocks":[
            {"type":"line","noteId":1,"text":"Electricity bill"},
            {"type":"line","noteId":1,"text":"Pay 99999"}
        ]}""", listOf(note))
        assertEquals(1, screen.blocks.size)
        assertEquals(1, screen.dropped)
    }

    @Test fun noMatchDoesNotRenderHeadingsOrInventedNotes() {
        assertNull(matchedDesignedScreen("""{"found":false,"blocks":[{"type":"heading","text":"Electricity"}]}""", listOf(note)))
        assertNull(matchedDesignedScreen("""{"found":true,"blocks":[{"type":"heading","text":"Electricity"},{"type":"bill","noteId":77}]}""", listOf(note)))
        assertNotNull(matchedDesignedScreen("""{"found":true,"blocks":[{"type":"bill","noteId":1}]}""", listOf(note)))
    }

    @Test fun olderRelevantNotesAreConsidered() {
        val newer = (2L..40L).map { note.copy(id = it, title = "Groceries", text = "Milk", createdAt = it) }
        val older = note.copy(createdAt = 0)
        val candidates = designCandidates("electricity bill", newer + older)
        assertEquals(30, candidates.size)
        assertEquals(older.id, candidates.first().id)
    }

    @Test fun reportsRejectedNoteAndReason() {
        val screen = parseDesignedScreen("""{"blocks":[
            {"type":"countdown","noteId":1},
            {"type":"bill","noteId":77},
            {"type":"video","noteId":1}
        ]}""", listOf(note.copy(date = null)))
        assertEquals(3, screen.rejected.size)
        assertEquals(note.title, screen.rejected[0].noteTitle)
        assertEquals("The note has no valid date.", screen.rejected[0].reason)
        assertEquals(77L, screen.rejected[1].noteId)
        assertNull(screen.rejected[1].noteTitle)
        assertEquals("Unsupported component type.", screen.rejected[2].reason)
    }

    @Test(expected = Exception::class) fun malformedJsonFails() {
        parseDesignedScreen("not json", listOf(note))
    }
}
