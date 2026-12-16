package com.example.todowallapp.viewmodel

import com.example.todowallapp.capture.VoiceAddSummary
import com.example.todowallapp.capture.repository.ExistingTaskRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LastSavedVoiceTaskTest {
    private var clock = 0L
    private val holder = LastSavedVoiceTask(now = { clock })
    private val dentist = ExistingTaskRef(id = "t1", title = "Dentist", listId = "work")

    @Test
    fun `keeps the task for two minutes and then forgets it`() {
        holder.set(dentist)
        clock = LastSavedVoiceTask.KEEP_FOR_MS
        assertEquals(dentist, holder.current())
        clock += 1
        assertNull(holder.current())
    }

    @Test
    fun `clear forgets the task`() {
        holder.set(dentist)
        holder.clear()
        assertNull(holder.current())
    }

    @Test
    fun `only an add that saved one task and no events is remembered`() {
        val one = VoiceAddSummary().apply { taskSaved("work", dentist) }
        val two = VoiceAddSummary().apply {
            taskSaved("work", dentist)
            taskSaved("work", dentist.copy(id = "t2"))
        }
        val withEvent = VoiceAddSummary().apply {
            taskSaved("work", dentist)
            events = 1
        }
        assertEquals(dentist, LastSavedVoiceTask.from(one))
        assertNull(LastSavedVoiceTask.from(two))
        assertNull(LastSavedVoiceTask.from(withEvent))
    }
}
