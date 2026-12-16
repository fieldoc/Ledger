package com.example.todowallapp.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class NightlyLogTest {

    private val move1 =
        """{"op":"move","taskId":"t1-new","title":"Brake cleaner","fromListId":"inbox","fromListTitle":"Inbox","toListId":"purchases","toListTitle":"Purchases"}"""
    private val move2 =
        """{"op":"move","taskId":"t2","title":"Oil filter","fromListId":"home","fromListTitle":"Home","toListId":"car","toListTitle":"Car repair"}"""

    @Test
    fun `human lines come before the undo line and moves after it`() {
        val notes = "Moved \"Brake cleaner\" from Inbox to Purchases\nLinked \"Oil filter\" to Car repair\n" +
            "--- undo ---\n$move1\n$move2"

        val parsed = parseNightlyNotes(notes)

        assertEquals(
            listOf("Moved \"Brake cleaner\" from Inbox to Purchases", "Linked \"Oil filter\" to Car repair"),
            parsed.humanLines
        )
        assertEquals(2, parsed.moves.size)
        assertEquals(
            NightlyMove("t1-new", "Brake cleaner", "inbox", "Inbox", "purchases", "Purchases"),
            parsed.moves[0]
        )
        assertEquals("t2", parsed.moves[1].taskId)
        assertEquals("car", parsed.moves[1].toListId)
    }

    @Test
    fun `a line that is not the exact undo line does not start the undo section`() {
        val notes = "Note about --- undo --- here\n--- undo --- extra\n$move1"

        val parsed = parseNightlyNotes(notes)

        assertTrue(parsed.moves.isEmpty())
        assertEquals(3, parsed.humanLines.size)
    }

    @Test
    fun `windows line endings and spaces around the undo line still split`() {
        val notes = "Moved one\r\n  --- undo ---  \r\n$move1\r\n"

        val parsed = parseNightlyNotes(notes)

        assertEquals(listOf("Moved one"), parsed.humanLines)
        assertEquals(listOf("t1-new"), parsed.moves.map { it.taskId })
    }

    @Test
    fun `an unknown op is ignored and the moves around it are kept`() {
        val unknown = """{"op":"retitle","taskId":"t9","title":"x"}"""
        val parsed = parseNightlyNotes("Did things\n--- undo ---\n$move1\n$unknown\n$move2")

        assertEquals(listOf("t1-new", "t2"), parsed.moves.map { it.taskId })
    }

    @Test
    fun `lines that are not JSON, not objects or missing ids are ignored`() {
        val notes = listOf(
            "Did things",
            "--- undo ---",
            "not json at all",
            "{\"op\":\"move\",\"taskId\":",
            "[1,2,3]",
            "\"just a string\"",
            "",
            """{"op":"move","title":"No ids"}""",
            """{"op":"move","taskId":"","fromListId":"a","toListId":"b"}""",
            """{"op":"move","taskId":"t3","fromListId":"a"}""",
            """{"op":"move","taskId":5,"fromListId":"a","toListId":"b"}""",
            move1
        ).joinToString("\n")

        val parsed = parseNightlyNotes(notes)

        assertEquals(listOf("t1-new"), parsed.moves.map { it.taskId })
        assertEquals(listOf("Did things"), parsed.humanLines)
    }

    @Test
    fun `a move without titles still parses, with empty titles`() {
        val parsed = parseNightlyNotes("--- undo ---\n" + """{"op":"move","taskId":"t3","fromListId":"a","toListId":"b"}""")

        assertEquals(NightlyMove("t3", "", "a", "", "b", ""), parsed.moves.single())
    }

    @Test
    fun `notes with no undo section are all human lines and nothing can be put back`() {
        val parsed = parseNightlyNotes("Filed 2 items\n\nLinked 1 item\n... and 4 more")

        assertEquals(listOf("Filed 2 items", "Linked 1 item", "... and 4 more"), parsed.humanLines)
        assertTrue(parsed.moves.isEmpty())
    }

    @Test
    fun `empty or missing notes give nothing`() {
        assertEquals(NightlyNotes(emptyList(), emptyList()), parseNightlyNotes(null))
        assertEquals(NightlyNotes(emptyList(), emptyList()), parseNightlyNotes(""))
        assertEquals(NightlyNotes(emptyList(), emptyList()), parseNightlyNotes("  \n "))
    }

    private fun logTask(
        id: String,
        title: String,
        notes: String? = null,
        completed: LocalDateTime? = null,
        parentId: String? = null
    ) = Task(id = id, title = title, notes = notes, isCompleted = true, completedAt = completed, parentId = parentId)

    @Test
    fun `entries are newest night first, by the date in the title`() {
        val entries = nightlyLogEntries(
            listOf(
                logTask("a", "Nightly 2026-12-14: filed 1, linked 0, moved 0, merged 0"),
                logTask("c", "Nightly 2026-12-16: filed 6, linked 4, moved 1, merged 0", notes = "Moved one\n--- undo ---\n$move1"),
                logTask("b", "Nightly 2026-12-15: filed 0, linked 0, moved 0, merged 0"),
                logTask("x", "Some other note"),
            )
        )

        assertEquals(listOf("c", "b", "a", "x"), entries.map { it.id })
        assertEquals(listOf("Moved one"), entries[0].humanLines)
        assertEquals(1, entries[0].moves.size)
    }

    @Test
    fun `two runs on one night put the later one first`() {
        val entries = nightlyLogEntries(
            listOf(
                logTask("early", "Nightly 2026-12-16: filed 1", completed = LocalDateTime.of(2026, 12, 16, 2, 0)),
                logTask("late", "Nightly 2026-12-16: filed 0", completed = LocalDateTime.of(2026, 12, 16, 9, 0)),
            )
        )

        assertEquals(listOf("late", "early"), entries.map { it.id })
    }

    @Test
    fun `only the last 30 nights show, and subtasks and untitled tasks are left out`() {
        val tasks = (1..40).map { day ->
            logTask("n$day", "Nightly 2026-11-%02d: filed 1".format(day.coerceAtMost(30)) + " #$day",
                completed = LocalDateTime.of(2026, 11, 1, 0, 0).plusDays(day.toLong()))
        } + listOf(
            logTask("child", "Nightly 2026-12-30: sub", parentId = "n1"),
            logTask("blank", "  ")
        )

        val entries = nightlyLogEntries(tasks)

        assertEquals(30, entries.size)
        assertTrue(entries.none { it.id == "child" || it.id == "blank" })
    }

    @Test
    fun `no tasks give no entries`() {
        assertTrue(nightlyLogEntries(emptyList()).isEmpty())
    }
}
