package com.example.todowallapp.capture

import com.example.todowallapp.capture.repository.ExistingTaskRef
import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.repository.ParsedVoiceTaskItem
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.isPurchasesList
import com.example.todowallapp.data.model.isPurchasesListTitle
import com.example.todowallapp.data.model.purchaseCountsByTask
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/*
 * "Save and plan my day". A spoken list of today's things is saved as tasks (it is an add, never
 * a day plan), and the draft card offers to plan the day with them straight after. Whether the
 * offer shows, what the planner is told and which tasks it is shown are decided here, so the wall
 * and the phone agree.
 */

/** The fewest items for today, with no clock time, before "Save and plan my day" is offered. */
internal const val MIN_SAVE_AND_PLAN_ITEMS = 2

/** The most open tasks the day planner is shown. */
internal const val DAY_PLAN_TASK_LIMIT = 40

/**
 * The draft's items the planner would schedule: a title, due on [today], no clock time (those
 * become calendar events) and not a subtask (the planner only sees top-level tasks).
 */
internal fun plannableTodayItems(response: ParsedVoiceResponse, today: LocalDate): List<ParsedVoiceTaskItem> =
    response.tasks.filter { task ->
        task.title.isNotBlank() &&
            task.dueDate == today &&
            task.startTime == null &&
            task.parentTaskId == null &&
            task.sharedParentName.isNullOrBlank()
    }

/**
 * True when the draft card should offer "Save and plan my day" next to the plain save: an add
 * holding at least [MIN_SAVE_AND_PLAN_ITEMS] items due [today] with no clock time. The wall also
 * needs calendar access before it shows the row; the phone's planner asks for access itself.
 */
fun offersSaveAndPlan(response: ParsedVoiceResponse, today: LocalDate): Boolean =
    response.intent == VoiceIntent.ADD &&
        plannableTodayItems(response, today).size >= MIN_SAVE_AND_PLAN_ITEMS

/**
 * The day a draft item lands on: its due date, or today for an item with a clock time and no
 * date, because the executor puts such an event on today's calendar. Null for an undated task.
 */
private fun ParsedVoiceTaskItem.landsOn(today: LocalDate): LocalDate? =
    dueDate ?: if (startTime != null) today else null

/**
 * The request the planner gets after "Save and plan my day" saved [response]. It covers today
 * only, since the planner reads only today's events:
 * - the untimed items due [today] are named as just-saved tasks to schedule, each linked to its task;
 * - today's items with a clock time are on the calendar already when [eventsOnCalendar] (so they
 *   come through as existing events and must not be scheduled again), otherwise saved as tasks
 *   with the time in the title, to be placed at that time;
 * - items for another day, or with no date, are named as saved and not to be scheduled today.
 * The spoken words are not repeated, because they also name the items for other days.
 */
fun saveAndPlanRequestText(
    response: ParsedVoiceResponse,
    today: LocalDate,
    eventsOnCalendar: Boolean,
): String {
    val untimed = plannableTodayItems(response, today).map { it.title.trim() }
    val named = response.tasks.filter { it.title.isNotBlank() }
    val timedToday = named.filter { it.startTime != null && it.landsOn(today) == today }
    val otherDays = named.filter { it.landsOn(today) != today }
    val clock = DateTimeFormatter.ofPattern("HH:mm")
    return buildString {
        append("Plan my day. I just saved these as tasks for today: ")
        append(untimed.joinToString(", "))
        append(". Schedule each of them, and link each block to its task by copying the ids from ")
        append("that task's line in EXISTING GOOGLE TASKS.")
        if (timedToday.isNotEmpty()) {
            val labels = timedToday.joinToString(", ") { "${it.title.trim()} at ${it.startTime!!.format(clock)}" }
            if (eventsOnCalendar) {
                append(" These have a set time today and were just added to the calendar, so they are ")
                append("already in EXISTING CALENDAR EVENTS. Keep them as existing events and do not ")
                append("schedule them a second time: $labels.")
            } else {
                append(" These were saved as tasks with the time in the title. Schedule each one at that ")
                append("time: $labels.")
            }
        }
        if (otherDays.isNotEmpty()) {
            append(" I also saved these for another day or with no date. Do not schedule them today: ")
            append(otherDays.joinToString(", ") { it.title.trim() })
            append(".")
        }
    }
}

/**
 * Whether "Save and plan my day" goes on to the planner after the save: only when everything
 * saved ([VoiceOutcome.Done]) and he is still on the draft. A partial or failed save puts the
 * unsaved items back on the draft instead, and a save that saved nothing opens nothing.
 */
fun plansAfterSave(outcome: VoiceOutcome, leftTheDraft: Boolean = false): Boolean =
    outcome is VoiceOutcome.Done && !leftTheDraft

/**
 * The order the planner is shown open tasks in, before the cap: the tasks [justSaved] by "Save
 * and plan my day" first, so they can never be cut off, then the tasks due [today], then the
 * rest, each group in its existing order. A just-saved task not yet in [open] (the refresh has
 * not brought it in) is still shown, from [justSaved]. Only top-level tasks due [today] count
 * as just saved: the planner sees only top-level tasks, and one saved for another day goes with
 * the rest.
 */
internal fun orderTasksForPlan(
    open: List<ExistingTaskRef>,
    today: LocalDate,
    justSaved: List<ExistingTaskRef> = emptyList(),
): List<ExistingTaskRef> {
    val openById = open.associateBy { it.id }
    val saved = justSaved
        .filter { it.parentId == null && it.dueDate == today }
        .map { openById[it.id] ?: it }
        .distinctBy { it.id }
    val savedIds = saved.mapTo(mutableSetOf()) { it.id }
    val (dueToday, other) = open.filter { it.id !in savedIds }.partition { it.dueDate == today }
    return saved + dueToday + other
}

/**
 * The open top-level tasks handed to the day planner, ordered by [orderTasksForPlan] and capped
 * at [limit]. Used by both the wall and the phone.
 *
 * Nothing from the Purchases list is handed over: purchases are never scheduled one by one. A task
 * that open purchases are linked to carries them in [ExistingTaskRef.waitingOn], so the planner can
 * treat it as held up. Only a link to the task itself counts: a purchase linked to a whole list is
 * for the project, and does not hold up every task in it.
 */
fun dayPlanTaskRefs(
    lists: List<TaskListWithTasks>,
    today: LocalDate,
    justSaved: List<ExistingTaskRef> = emptyList(),
    limit: Int = DAY_PLAN_TASK_LIMIT,
): List<ExistingTaskRef> {
    val byTask = purchaseCountsByTask(lists)
    val open = lists.filterNot { it.taskList.isPurchasesList() }.flatMap { list ->
        list.tasks.filter { it.parentId == null && !it.isCompleted }.map { task ->
            ExistingTaskRef(
                id = task.id,
                title = task.title,
                listId = list.taskList.id,
                listTitle = list.taskList.title,
                dueDate = task.dueDate,
                priority = task.priority,
                preferredTime = task.preferredTime,
                recurrenceInfo = task.recurrenceRule?.toHumanReadable(),
                waitingOn = byTask[task.id]
            )
        }
    }
    val titleOfList = lists.associate { it.taskList.id to it.taskList.title }
    val purchasesListIds = lists.filter { it.taskList.isPurchasesList() }.mapTo(mutableSetOf()) { it.taskList.id }
    val saved = justSaved
        .filter { it.listId !in purchasesListIds && !isPurchasesListTitle(it.listTitle) }
        .map { ref -> ref.copy(listTitle = ref.listTitle ?: titleOfList[ref.listId]) }
    return orderTasksForPlan(open, today, saved).take(limit)
}
