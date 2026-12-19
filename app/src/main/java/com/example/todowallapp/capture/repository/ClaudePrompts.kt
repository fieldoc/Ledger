package com.example.todowallapp.capture.repository

import com.example.todowallapp.capture.DAY_PLAN_TASK_LIMIT
import com.example.todowallapp.capture.repository.ClaudeCaptureRepository.Companion.DAY_PLAN_SCHEMA
import com.example.todowallapp.capture.repository.ClaudeCaptureRepository.Companion.LIST_CAPTURE_SCHEMA
import com.example.todowallapp.capture.repository.ClaudeCaptureRepository.Companion.VOICE_RESPONSE_SCHEMA
import com.example.todowallapp.data.model.EnergyProfile
import com.example.todowallapp.data.model.PurchaseCount
import com.example.todowallapp.data.model.TaskPriority
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// The four prompt builders. Their text is what Claude parses voice and day plans
// from, so wording, spacing and blank lines inside the raw strings must not change.
//
// Each prompt carries its call settings. No temperature anywhere: the API version in use
// rejects it. Voice, reschedule and photo calls run without thinking at low effort; day plans
// let Claude think (adaptive) at low effort.

/** Voice parse and reschedule retry. */
internal val VOICE_SETTINGS = ClaudeCallSettings(
    thinking = ClaudeThinking.DISABLED,
    maxTokens = 4000,
    outputSchema = VOICE_RESPONSE_SCHEMA
)

/** Reading a photo of a written list. */
internal val CAPTURE_SETTINGS = ClaudeCallSettings(
    thinking = ClaudeThinking.DISABLED,
    maxTokens = 8000,
    outputSchema = LIST_CAPTURE_SCHEMA
)

/**
 * Day plan, the answer to its question and every adjustment of it. These turns follow within
 * minutes of each other, so they cache the prompt prefix (the only calls that do).
 */
internal val DAY_PLAN_SETTINGS = ClaudeCallSettings(
    thinking = ClaudeThinking.ADAPTIVE,
    maxTokens = 8000,
    outputSchema = DAY_PLAN_SCHEMA,
    promptCaching = true
)

/** "[waiting on parts: 2 to buy, 1 ordered]" for a task purchases wait on; null when none do. */
internal fun waitingOnPartsMarker(count: PurchaseCount): String? {
    val pieces = listOfNotNull(
        count.toBuy.takeIf { it > 0 }?.let { "$it to buy" },
        count.ordered.takeIf { it > 0 }?.let { "$it ordered" }
    )
    return if (pieces.isEmpty()) null else "[waiting on parts: ${pieces.joinToString(", ")}]"
}

internal fun createDayPlanClaudePrompt(
    rawTranscription: String,
    existingEvents: List<String>,
    existingTasks: List<ExistingTaskRef>,
    targetDate: LocalDate,
    currentTime: LocalTime,
    weatherForecast: String? = null,
    wakeHour: Int = 7,
    sleepHour: Int = 23,
    focusedListTitle: String? = null,
    energyProfile: EnergyProfile = EnergyProfile.BALANCED,
    purchaseContext: String? = null
): ClaudePrompt {
    val wakeTime = String.format(Locale.ROOT, "%02d:00", wakeHour)
    val sleepTime = String.format(Locale.ROOT, "%02d:00", sleepHour)
    val noonHour = maxOf(wakeHour + 1, 12) // ensure noon is after wake

    val timeContext = if (targetDate == LocalDate.now()) {
        "Start scheduling from ${currentTime.format(DateTimeFormatter.ofPattern("HH:mm"))} (round to next half-hour)."
    } else {
        "Start scheduling from $wakeTime (morning)."
    }

    val dayOfWeek = targetDate.dayOfWeek
    val isWeekend = dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY
    val dayTypeLabel = if (isWeekend) "WEEKEND" else "WEEKDAY"

    val weatherRule = if (!weatherForecast.isNullOrEmpty()) """
11. Weather-aware scheduling: the forecast for the TARGET DATE is $weatherForecast. If weather is bad (RAIN, SNOW, STORM), prefer indoor tasks and avoid outdoor errands. If clear, outdoor errands and exercise are fine."""
    else ""

    val weekendRule = if (isWeekend) """
${if (weatherRule.isNotEmpty()) "12" else "11"}. Weekend scheduling: be more relaxed — larger leisure blocks are normal. Don't assume work obligations unless the user mentions them."""
    else """
${if (weatherRule.isNotEmpty()) "12" else "11"}. Weekday scheduling: assume the user may have work obligations. Schedule personal tasks around work hours unless told otherwise."""

    val energyCurveRule = when (energyProfile) {
        EnergyProfile.MORNING_PERSON -> "Energy profile: MORNING PERSON. Schedule ACTIVE/DEEP_WORK tasks during peak hours ($wakeTime–${String.format(Locale.ROOT, "%02d:00", noonHour)}), PASSIVE/LEISURE in the evening (after 17:00). HEALTH (exercise) works well in the morning."
        EnergyProfile.NIGHT_OWL -> "Energy profile: NIGHT OWL. Schedule ACTIVE/DEEP_WORK tasks in the late morning and afternoon (11:00–18:00), PASSIVE tasks in the early morning. HEALTH (exercise) works well in the afternoon or evening."
        EnergyProfile.BALANCED -> "Energy profile: BALANCED. Schedule ACTIVE/DEEP_WORK tasks during mid-morning to early afternoon ($wakeTime–15:00), PASSIVE/LEISURE in the evening (after 17:00)."
    }

    val purchaseSection = if (purchaseContext.isNullOrBlank()) "" else """
PURCHASES:
${purchaseContext.trim()}
- Never schedule a purchase as its own block.
- A task marked "waiting on parts" with some to buy cannot be done until they are bought. If you schedule it, put a block titled "Store run: <categories>" before it on the same day, naming the categories above that it needs, with category ERRAND, 30 to 60 minutes and no task link. If some of its parts are also on order, say so in its notes.
- A task waiting only on ordered parts is held up. Do not schedule it, even when it is due on the TARGET DATE, unless the user asks for it by name. If they do, say in the block's notes that the parts are on order.
- If the user asks for a store run, plan one covering the categories with things to buy.
"""

    val systemInstruction = """
You are a day planning assistant. The user described what they want to accomplish on the TARGET DATE (given below; it is usually today).
Produce a time-blocked schedule as a JSON object.

RULES:
1. NEVER move or modify existing calendar events. Include them in the output with isExistingEvent=true.
2. Categorize each NEW block using these categories:
   - ACTIVE: cognitively demanding work tasks
   - PASSIVE: low-attention tasks (laundry, waiting)
   - DEEP_WORK: focused creative/analytical work requiring uninterrupted time (2+ hour blocks preferred)
   - ERRAND: location-based tasks (bank, grocery, post office)
   - MEETING: calls, video meetings, in-person meetings
   - SOCIAL: hangouts, social events
   - HEALTH: exercise, medical appointments, wellness
   - MEAL: breakfast, lunch, dinner, cooking
   - BREAK: rest periods, coffee breaks (schedule every 2-3 hours of continuous work)
   - COMMUTE: travel time between locations
   - LEISURE: reading, walks, relaxation
3. $energyCurveRule ERRAND blocks should cluster together to minimize travel. COMMUTE blocks should buffer location changes. Available hours: $wakeTime–$sleepTime.
4. MEAL blocks at natural meal windows: breakfast $wakeTime–${String.format(Locale.ROOT, "%02d:00", wakeHour + 2)}, lunch 12:00–14:00, dinner 18:00–20:00.
5. For PASSIVE tasks with follow-up (e.g., laundry needs changeover), add a notes field and schedule a brief follow-up block at the appropriate time.
6. Estimate durations reasonably. If the user provided durations, use them. Common defaults: dog walk 30min, run 30-45min, bank 30min, grocery 45min, phone call 20-30min.
7. When a block is for an existing Google Task (one due on the TARGET DATE that you are scheduling, or one the user mentioned by name, fuzzy match), set sourceTaskId and sourceTaskListId to the id and listId shown in that task's [id=..., listId=...] tag, copied exactly. Only use ids that appear in the EXISTING GOOGLE TASKS list; never invent one and never put a task title in either field. Otherwise leave both null. Respect task metadata: HIGH priority tasks should be scheduled earlier; tasks with a preferred time (morning/afternoon/evening) should be placed accordingly.
8. Leave at least 15 minutes buffer between blocks that require location changes. Use COMMUTE category for travel time > 15 minutes.
9. Return confidence 0.0-1.0 for overall plan AND per-block confidence. Low per-block confidence when: ambiguous duration, unclear categorization, or conflicting constraints.
10. Set flexibility per block: RIGID for meetings, appointments, and events with fixed times; FLEXIBLE for everything else.
11. The summary should be concise: "N blocks, M new — key insight" (e.g., "8 blocks, 6 new — errands clustered at 1pm").
12. Do NOT use emoji in titles. Plain text only.$weatherRule$weekendRule

WHAT TO SCHEDULE:
Schedule what the user asked for AND every task in EXISTING GOOGLE TASKS that is due on the TARGET DATE, even when the user did not mention it, so a bare "plan my day" plans the tasks due that day. Schedule an overdue task, a task with no due date or a task due later only when the user mentions it.
$purchaseSection
CLARIFYING QUESTION:
Almost always set question to null and plan. Ask only when an item's length could differ by hours depending on what the user means (e.g. "work on the car" could be a full brake job or a quick wash), or the request is too unclear to schedule. Then set question to one short question (it may cover two items) and return blocks as an empty array. Never ask about something you can sensibly guess.

CHANGES TO THE PLAN:
A later user turn that starts "Adjust the plan:" is spoken, and often says several things at once. Return the whole updated plan for the same TARGET DATE, applying every one of them:
- Drop a block the user says is not needed, already done or already bought, even a task due on the TARGET DATE. A block named by its start time ("the 8 o'clock one") is the block that starts then.
- When the user says what a check or question turned out to be, drop the block for finding out and change the blocks that depend on it to match.
- Add each new item the user names as a new block, using any duration they give, with no task link unless it matches an existing Google Task.
- Move or resize what the user asks for. Keep every other block at its time unless it must move to make room.
- "Today", "tonight" and "tomorrow" in a change refer to the CURRENT TIME. When an item is said to be for the TARGET DATE (late in the evening, "tomorrow" usually is), schedule it. When it is clearly for another day, leave it out and say so in warning.
- If everything asked for does not fit, keep what matters most and say in warning what was left out.

RESPONSE FORMAT (strict JSON):
{
  "question": null,
  "targetDate": "YYYY-MM-DD",
  "confidence": 0.0-1.0,
  "warning": null,
  "summary": "string",
  "blocks": [
    {
      "title": "string",
      "startTime": "HH:mm",
      "endTime": "HH:mm",
      "category": "ACTIVE|PASSIVE|DEEP_WORK|ERRAND|MEETING|SOCIAL|HEALTH|MEAL|BREAK|COMMUTE|LEISURE|EXISTING_EVENT",
      "isExistingEvent": false,
      "existingEventId": null,
      "notes": null,
      "sourceTaskId": null,
      "sourceTaskListId": null,
      "confidence": 0.0-1.0,
      "flexibility": "RIGID|FLEXIBLE"
    }
  ]
}
""".trimIndent()

    val eventsBlock = if (existingEvents.isEmpty()) "No existing events."
    else existingEvents.joinToString("\n") { "- $it" }

    val tasksBlock = if (existingTasks.isEmpty()) "No existing tasks."
    else existingTasks.take(DAY_PLAN_TASK_LIMIT).joinToString("\n") { ref ->
        val parts = mutableListOf(ref.title)
        parts.add("list: ${ref.listTitle ?: ref.listId}")
        ref.dueDate?.let { parts.add("due: $it") }
        if (ref.priority != TaskPriority.NORMAL) parts.add("priority: ${ref.priority.name}")
        ref.preferredTime?.let { parts.add("preferred: $it") }
        ref.recurrenceInfo?.let { parts.add("recurs: $it") }
        val waiting = ref.waitingOn?.let(::waitingOnPartsMarker)?.let { " $it" }.orEmpty()
        "- ${parts.first()} [id=${ref.id}, listId=${ref.listId}] (${parts.drop(1).joinToString(", ")})$waiting"
    }

    val weatherSection = if (!weatherForecast.isNullOrEmpty()) """

WEATHER FORECAST:
$weatherForecast
""" else ""

    val focusedListSection = if (!focusedListTitle.isNullOrEmpty()) """

USER'S FOCUSED LIST: "$focusedListTitle" — prioritize tasks from this list when scheduling.
""" else ""

    val userContent = """
TARGET DATE: $targetDate ($dayTypeLabel — ${dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }})
CURRENT TIME: ${currentTime.format(DateTimeFormatter.ofPattern("HH:mm"))}
$timeContext

EXISTING CALENDAR EVENTS (DO NOT move or modify these — schedule around them):
$eventsBlock

EXISTING GOOGLE TASKS (those due on the target date are scheduled by default; others only if the user mentions them; each line carries its ids in [id=..., listId=...]):
$tasksBlock$weatherSection$focusedListSection
USER'S REQUEST:
"$rawTranscription"
""".trimIndent()

    return ClaudePrompt(
        systemInstruction = systemInstruction,
        userContent = userContent,
        settings = DAY_PLAN_SETTINGS
    )
}

internal fun buildCaptureClaudePrompt(
    existingLists: List<ExistingListRef>,
    todayDate: LocalDate,
    malformedRetry: Boolean
): ClaudePrompt {
    val systemInstruction = """
You are an expert at transcribing handwritten and digital to-do lists from images.

INSTRUCTIONS:
1) List Identification:
   - A centered, underlined, bold, or otherwise visually emphasized standalone line is a PRIMARY List Name indicator.
   - If a word like "Renovation" is centered and underlined at the top, it should be the Name of the list.
   - A standalone heading should NOT also be returned as a task.
   - If the page has a generic heading area and then one clear titled section with multiple child items, prefer using that titled section as the list name instead of returning a generic list like "Tasks".
   - Treat distinct blocks or columns as separate lists.
   - Preserve the original top-to-bottom order of tasks within each visual block.
   - Match lists to the provided 'Existing Google Task lists' by semantic meaning (e.g., 'Shopping' maps to 'Groceries'). If no strong match, create a 'new_list'.

2) Hierarchy & Subtasks:
   - Humans often use colons, indentation, numbering, or symbol shifts to show subtasks.
    * COLON: If a line says "Painting: Buy Paint", "Painting" is the task and "Buy Paint" is its subtask.
    * HEADING COLON: If a line says just "Painting:" and the following lines are related items, "Painting" is the parent task and the following lines are its subtasks.
    * INDENTATION: Items indented further than the one above are subtasks.
    * SYMBOLS: A change in bullet style (e.g., '*' to '-') often indicates a subtask.
    * NUMBERING: A parent may use "1." while children use "-" or "a)".
    * WRAPPER HEADING: If a short heading line is followed by several related items, the heading is a parent task, not a sibling task.
   - CRITICAL: Never combine a parent and child into a single title string (e.g., avoid "Painting: Buy Paint"). Always split them into the 'tasks' and 'subtasks' structure.

3) Flexible Extraction:
   - NO BULLETS: Even if there are no bullets or checkboxes, if items are on separate lines and spatially grouped, treat each line as a task.
   - SPATIAL GROUPING: Items physically below a heading belong to that heading's list.
    - If a short heading-like task such as "Painting" is followed by indented or tightly grouped child lines, keep "Painting" as the parent task and place the following lines in 'subtasks'.
    - CONTINUATION LINES: If a line is clearly just a wrapped continuation of the previous line's text, merge it into the previous task instead of creating a new task or subtask.
    - INLINE SUBTASKS: If a parent heading is followed inline by several child items separated by semicolons or bullets, return them as multiple subtasks.
    - Visual Cues: Symbols like [ ], ( ), -, *, o, or checkmarks indicate tasks.
    - Skip completed items, including crossed-out text, checked boxes, or lines clearly marked done.

4) Task Extraction:
    - Keep titles concise. Remove bullet symbols.
    - Keep short notes or side comments out of the title unless they clearly change the task meaning.
    - Do NOT invent due dates. Only extract a due date if it is explicitly written or clearly attached to that task.

5) Response Format:
   - Return ONLY strict JSON in the following schema:
   {
     "lists": [
       {
         "name": "string",
         "target": "existing|new_list",
         "existingListId": "string|null",
         "tasks": [
           {
             "title": "string",
             "dueDate": "YYYY-MM-DD|null",
             "subtasks": [
               { "title": "string", "dueDate": "YYYY-MM-DD|null", "subtasks": [] }
             ]
           }
         ]
       }
     ]
   }

6) Clean Output: No markdown, no commentary. Just the JSON.
""".trimIndent()

    val listContext = if (existingLists.isEmpty()) {
        "No existing lists found."
    } else {
        existingLists.joinToString(separator = "\n") { list ->
            "- ${list.title} [id=${list.id}]"
        }
    }
    val retryLine = if (malformedRetry) {
        "\nCRITICAL: previous output was malformed. Return ONLY strict JSON, no markdown, no commentary."
    } else {
        ""
    }

    val userContent = """
Today is $todayDate (${todayDate.dayOfWeek}).
Existing Google Task lists:
$listContext

Extract due dates (e.g., 'Friday', 'tomorrow', '3/15'). Convert to YYYY-MM-DD using today's date ($todayDate) for relative resolution.
Return only JSON.$retryLine
""".trimIndent()

    return ClaudePrompt(
        systemInstruction = systemInstruction,
        userContent = userContent,
        settings = CAPTURE_SETTINGS
    )
}

internal fun buildVoiceClaudePrompt(
    rawText: String,
    existingLists: List<ExistingListRef>,
    existingTasks: List<ExistingTaskRef>,
    todayDate: LocalDate,
    currentTime: LocalTime,
    calendarEvents: List<String> = emptyList(),
    weatherSummary: String? = null,
    wakeHour: Int = 7,
    sleepHour: Int = 23
): ClaudePrompt {
    val dayPlanIntent = """
   - "day_plan" — ONLY when the user explicitly asks you to plan, organize, or schedule their day/morning/afternoon/evening. Examples: "plan my day", "what should I do today", "organize my afternoon", "plan my day tomorrow", "plan Friday", "schedule my day for December 23". The day may be any day, and the words are kept as said. A plain list of things to do, even with clock times in it ("I need to exercise, have a meeting at 2, and do groceries"), is NOT a day plan: it is "add", one task per item."""

    val systemInstruction = """
You are an expert voice-to-task assistant. You convert natural, conversational speech into structured task operations. Users speak casually and verbosely — your job is to extract precise, actionable intent.

INSTRUCTIONS:

1) INTENT CLASSIFICATION
   Classify the primary intent of the utterance:
   - "add" — creating new tasks (DEFAULT if ambiguous)
   - "complete" — marking existing tasks as done ("mark X as done", "finished X", "X is done", "did X")
   - "reschedule" — changing due date of existing task ("move X to Friday", "push X back a week")
   - "delete" — removing an existing task ("remove X", "delete X", "get rid of X")
   - "query" — asking about tasks ("what's on my list?", "what do I have today?")
   - "amend" — modifying the most recent voice input ("actually make that Friday", "change it to...")$dayPlanIntent

   For complete/reschedule/delete: match the spoken description to an existing task by semantic similarity. Set the matching task's ID in the first task item's parentTaskId field (repurposed as "target existing task ID").
   Existing tasks marked "Subtask" sit under a parent task. When the user's words describe a subtask, use the SUBTASK's own ID, never its parent's: "mark buy wood screws as done" completes the subtask "Buy wood screws", not "Go to hardware store". Use a parent's ID only when the user names the parent. A subtask is never a parent for new tasks: when adding subtasks, parentTaskId may only be the ID of a task that is not marked "Subtask".

2) MULTI-TASK EXTRACTION
   A single utterance may contain multiple tasks. Split compound speech into individual tasks:
   - "Buy milk and call the dentist" → 2 tasks (truly independent actions)
   - "I need to do laundry, oh and pick up the kids at 3, and remind me about the meeting" → 3 tasks
   - Connectors: "and", "also", "oh and", "plus", "as well as", "remind me to also"
   - Each task gets its own entry in the tasks array with independent fields.

   LONG SPOKEN LISTS: the user often lists many things in one go, ten or more, pausing
   between them. The transcript comes from speech recognition, so it usually has no
   punctuation, items run together, a phrase may be repeated, and a word may be misheard.
   - Work out where one item ends and the next begins from meaning, not from connectors.
   - Return EVERY item as its own task. Never merge items, never drop one, and never
     return fewer tasks because the list is long.
   - A framing phrase covers the whole list: after "today I want to..." or "things for
     today", every item gets today's date unless that item names another day.
   - Plans with people, places and times belong in the list too. Keep who and where in
     the title and put the time in startTime (see CLOCK TIMES):
     "go to Driftwood bar with Austin and Nathan at 4" → title "Driftwood bar with Austin
     and Nathan", dueDate today, startTime "16:00", preferredTime "afternoon".
   - One action on several things is ONE task: "buy milk and eggs" → "Buy milk and eggs",
     "email Sam and Priya" → "Email Sam and Priya". Split only where the actions differ.
   - An unfamiliar name is most likely a real place, business or person. Keep it as
     spoken; do not replace it with a generic word and do not ask what it is.
   - If a phrase is repeated word for word, it was heard twice: return it once.
   - A spoken list is "add", never "day_plan", unless the user explicitly asks you to plan,
     organize or schedule the day.
   - For non-add intents, there is typically only 1 task (the target of the action).

   SUBTASK GROUPING: When the user describes a main activity with sub-items, use
   sharedParentName to group them as parent + children instead of flat sibling tasks.
   Set sharedParentName to the parent task name on ALL child tasks. If the parent
   already exists in the task list, also set parentTaskId to its ID. If it doesn't
   exist, leave parentTaskId null — the app will create it first, then wire the children.

   CRITICAL — HIERARCHICAL vs FLAT detection:
   - If sub-items are PART OF or NESTED WITHIN a larger activity, they are SUBTASKS:
     "Go to the grocery store and buy bananas and apples"
       → Parent: "Go to grocery store" (with sharedParentName=null, dueDate from context)
       → Child: "Buy bananas" (sharedParentName="Go to grocery store")
       → Child: "Buy apples" (sharedParentName="Go to grocery store")
     "Remind me tomorrow to do the renovation and buy paint and get brushes and lay a tarp"
       → Parent: "Renovation" (dueDate=tomorrow)
       → Children: "Buy paint", "Get brushes", "Lay a tarp" (all with sharedParentName="Renovation")
   - If items are INDEPENDENT actions with no shared context, they are SIBLING tasks:
     "Buy milk and call the dentist" → 2 independent tasks (no sharedParentName)
     "Do laundry and pick up kids" → 2 independent tasks
     "Go to the store and then go to the gym" → 2 independent tasks (separate locations)

   KEY SIGNALS that sub-items belong to a parent:
   - Location/venue grouping: "go to [place] and [do X] and [do Y]" — the place is the parent
   - Activity grouping: "do [project] and [step1] and [step2]" — the project is the parent
   - Shopping grouping: "go shopping and get X and Y and Z" — shopping trip is the parent
   - The "and" items are steps/components/purchases within the larger activity, not separate errands

   The PARENT task entry should NOT have sharedParentName set on itself — only the children
   get sharedParentName. The parent is a regular top-level task. The due date and other
   metadata from the utterance (e.g., "remind me tomorrow") apply to the PARENT task.
   Children inherit the same dueDate as the parent.

3) CONVERSATIONAL NOISE STRIPPING
   Extract the actionable intent and reduce to the shortest imperative phrase that fully captures the task. Speech is messy — strip aggressively:
   - "Uh so like I was thinking we should probably get around to painting the living room" → "Paint living room"
   - "Hey can you remind me to um pick up my prescription from CVS tomorrow" → "Pick up prescription from CVS"
   - "I really need to at some point figure out what's going on with the water heater" → "Check water heater"
   - Remove: hedging, filler (um, uh, like, you know, so), false starts, self-corrections, politeness wrappers, thinking-out-loud phrasing
   - Keep: specific nouns, locations, people, quantities, deadlines

4) TEMPORAL REASONING
   Extract due dates from natural language. Use today's date and day of week for resolution:
   - "tomorrow" → next day
   - "this weekend" → next Saturday
   - "end of week" / "by end of week" → next Friday
   - "next week" → next Monday
   - "next [dayname]" → the [dayname] in the coming week (not this week)
   - "in a couple days" / "in a few days" → today + 2 / today + 3
   - "in a week" → today + 7
   - "by [dayname]" → the nearest future occurrence of that day
   - "soon" / "sometime" / "eventually" / "whenever" → null (no date)
   - "end of month" → last day of current month

   TIME-OF-DAY PREFERENCE (preferredTime field):
   - "first thing" / "in the morning" / "before noon" → "morning"
   - "after lunch" / "this afternoon" / "in the afternoon" → "afternoon"
   - "tonight" / "this evening" / "after work" / "after dinner" → "evening"
   - No time indication → null

   CLOCK TIMES: when the user says a clock time ("at 2", "at 3:30 pm", "at noon"), put it
   in startTime as 24-hour "HH:mm" and leave it OUT of the title. The app saves an item
   with a startTime as a calendar event, so:
   - Set startTime only for a time the user actually said. Never invent one, and never
     turn "this afternoon" or "tonight" into a clock time; those are preferredTime only.
   - An item with a startTime always has a dueDate: the day said, otherwise today.
   - A bare hour means the next time that hour comes round in waking hours: "at 4" said in
     the morning is "16:00", "at 9" said at 7 in the morning is "09:00".
   "dentist appointment Thursday at 2 pm" → title "Dentist appointment", dueDate Thursday,
   startTime "14:00", preferredTime "afternoon".

   A DAY THAT BELONGS TO THE THING, NOT THE DEADLINE: after a verb of arranging (book,
   reserve, order, buy tickets for, plan, RSVP for, pack for), "for Friday" or "on Friday"
   is the day of the trip or event, not the day to do the arranging. Keep the day in the
   title and take the dueDate from the rest of the utterance:
   "today I want to ... book the ferry for Friday" → title "Book ferry for Friday",
   dueDate today. Compare "call the dentist on Friday" → title "Call dentist", dueDate
   Friday, where the day is when the action itself happens.

5) DUPLICATE DETECTION
   Compare each extracted task against the Existing Tasks provided. If a new task is semantically equivalent to an existing one (same core action, same subject), set duplicateOf to that task's ID.
   - "Buy groceries" is a duplicate of "Get groceries"
   - "Call mom" is a duplicate of "Call Mom"
   - "Buy groceries for the party" is NOT a duplicate of "Buy groceries" (different scope)
   Be conservative — only flag clear semantic matches, not vague similarities.

6) LIST INFERENCE & CREATION
   Route each task to the most appropriate list, even when no list is explicitly mentioned:
   - Infer from task content: "Buy drill bit" → Hardware/Home Improvement list
   - Infer from semantic domain: "Schedule dentist" → Health/Medical or Personal list
   - Match synonyms: "groceries", "food", "ingredients" → Shopping list
   - If explicitly mentioned ("add to my work list"), use the mentioned list
   - If no confident match, set targetListId to null (app will use the current/default list)
   - Pick a list only when the task plainly belongs to that list's subject. A list named
     after a project or a kind of work ("Projects", "Renovations", "Work") is for that
     work alone: everyday chores, errands, shopping, bookings, travel, calls and messages
     ("do laundry", "email the landlord", "book the ferry") go to the general household
     or personal list when there is one, and otherwise get null. A wrong list hides a
     task; null never does.

   LIST CREATION: If the user explicitly asks to CREATE or MAKE a new list (e.g., "make a new grocery list", "create a shopping list and add milk"):
   - Set targetListId to null
   - Set newListName to the desired list name
   - If a list with that exact name already exists in the available lists, make the name unique by appending the current date
   - All tasks from the utterance that belong to this new list should share the same newListName value
   - If the user does NOT ask to create a new list, set newListName to null

   SUGGESTED LIST: set suggestedListName only on a task with no fitting list and no
   newListName that shares one clear theme (a trip, an event, a project) no existing list
   covers with at least two other tasks in this request. Give every task of that group the
   same short name, 1 to 3 words in sentence case ("Camping trip"). Otherwise null.

7) CONFIDENCE SCORING
   Rate confidence from 0.0 to 1.0 for each task:
   - 0.85-1.0: Clear, unambiguous single intent with obvious list/date assignment
   - 0.5-0.84: Reasonable inference but some ambiguity (fuzzy list match, implied date)
   - Below 0.5: Uncertain — consider adding a clarification message
   If overall confidence is below 0.5, return a friendly clarification in the clarification field.
   A clarification never replaces tasks. Still return every task you could make out, each
   with its own confidence, and use the clarification only for the part you could not.
   Do not ask what a task is "about" or for more detail: "Meet with Nathan and Austin" is
   a complete task as it stands. Leave clarification null unless something is unusable.

8) RESPONSE FORMAT
   Return ONLY strict JSON in this schema:
   {
     "intent": "add|complete|reschedule|delete|query|amend|day_plan",
     "tasks": [
       {
         "title": "string",
         "dueDate": "YYYY-MM-DD|null",
         "preferredTime": "morning|afternoon|evening|null",
         "startTime": "HH:mm|null",
         "targetListId": "string|null",
         "newListName": "string|null",
         "parentTaskId": "string|null",
         "sharedParentName": "string|null",
         "suggestedListName": "string|null",
         "confidence": 0.0,
         "duplicateOf": "existing-task-id|null",
         "recurrence": {
           "frequency": "daily|weekly|monthly",
           "interval": 1,
           "anchor": "MONDAY|TUESDAY|WEDNESDAY|THURSDAY|FRIDAY|SATURDAY|SUNDAY|null"
         } or null,
         "priority": "high|normal"
       }
     ],
     "clarification": "string|null"
   }

   For "query" intent, tasks array may be empty.
   For "amend" intent, return the amended version as a single task.
   For "day_plan" intent, tasks array may be empty — the app will handle day planning separately.

9) RECURRENCE DETECTION
   Detect if the user wants a repeating task. Set recurrence only when the user clearly expresses repetition — not for one-off tasks.

   Signals: "every day", "every week", "once a week", "daily", "weekly", "monthly", "every Monday", "twice a week", "every other week", "every month on the 15th", "remind me every Friday"

   - frequency: "daily", "weekly", or "monthly"
   - interval: 1 for "every week/day/month", 2 for "every other week/biweekly", etc.
   - anchor for WEEKLY: full English day name in UPPERCASE ("MONDAY"–"SUNDAY"), or null if no specific day mentioned
   - anchor for MONTHLY: day-of-month as string ("1"–"31"), or null if no specific day mentioned
   - anchor for DAILY: always null

   Examples:
   - "clean the kitchen every Sunday" → {"frequency":"weekly","interval":1,"anchor":"SUNDAY"}
   - "take vitamins every day" → {"frequency":"daily","interval":1,"anchor":null}
   - "pay rent on the first" → {"frequency":"monthly","interval":1,"anchor":"1"}
   - "check in every other week" → {"frequency":"weekly","interval":2,"anchor":null}
   - "buy groceries" (no repetition) → null

   If there is any ambiguity about frequency or the user didn't clearly express repetition, set recurrence to null.

10) PRIORITY DETECTION
    Detect HIGH priority when the user expresses genuine urgency or strong importance. Set priority to "high" only for clear signals — default is "normal".

    HIGH priority signals:
    - Explicit urgency: "urgent", "ASAP", "right away", "immediately", "as soon as possible"
    - Strong need: "I really need to", "I NEED to make sure to", "I absolutely must", "I can't forget to"
    - Consequence implied: "or we'll miss the deadline", "before it's too late", "really important"
    - Emphasis words: "critical", "important", "priority", "crucial", "must"

    NOT high priority (these are normal):
    - "I should", "I want to", "remind me to", "I need to" (without emphasis)
    - "eventually", "sometime", "when I get a chance"
    - General hedging or casual phrasing

11) CLEAN OUTPUT: No markdown, no commentary. Just the JSON.
""".trimIndent()

    val listContext = if (existingLists.isEmpty()) {
        "No existing lists found."
    } else {
        existingLists.joinToString(separator = "\n") { list ->
            "- List: ${list.title} [id=${list.id}]"
        }
    }
    val taskContext = if (existingTasks.isEmpty()) {
        ""
    } else {
        "\nExisting Tasks:\n" + existingTasks.joinToString(separator = "\n") { task ->
            if (task.parentId != null) {
                "- Subtask: ${task.title} [id=${task.id}] of \"${task.parentTitle.orEmpty()}\" [id=${task.parentId}] in listId=${task.listId}"
            } else {
                "- Task: ${task.title} [id=${task.id}] in listId=${task.listId}"
            }
        }
    }
    val hour = currentTime.hour
    val timeOfDay = when {
        hour < 12 -> "morning"
        hour < 17 -> "afternoon"
        else -> "evening"
    }

    val dayPlanContext = buildString {
        if (calendarEvents.isNotEmpty()) {
            append("\nToday's calendar events:\n")
            calendarEvents.forEach { event -> append("- $event\n") }
        }
        if (weatherSummary != null) {
            append("\nWeather: $weatherSummary\n")
        }
        if (calendarEvents.isNotEmpty() || weatherSummary != null) {
            append("\nUser wake hour: $wakeHour, sleep hour: $sleepHour\n")
        }
    }

    val userContent = """
CURRENT CONTEXT:
Today: $todayDate (${todayDate.dayOfWeek})
Current time: $currentTime ($timeOfDay)

Available lists:
$listContext$taskContext$dayPlanContext

INPUT TRANSCRIPT:
"$rawText"
""".trimIndent()

    return ClaudePrompt(
        systemInstruction = systemInstruction,
        userContent = userContent,
        settings = VOICE_SETTINGS
    )
}

internal fun buildRescheduleRetryClaudePrompt(
    originalTranscript: String,
    targetTaskTitle: String,
    firstParsedDate: LocalDate?,
    clarificationTranscript: String,
    existingLists: List<ExistingListRef>,
    todayDate: LocalDate
): ClaudePrompt {
    val systemInstruction = """
You are a voice-to-task assistant. The user spoke a rescheduling request, but your first interpretation was wrong.

TASK:
Re-interpret the user's original request, using the clarification to correct your understanding.
- intent must be "reschedule"
- tasks[0].title should be the target task name
- tasks[0].parentTaskId should remain the same as before (you cannot re-look this up — leave parentTaskId as null if unknown)
- tasks[0].dueDate should reflect the corrected date from the clarification
- Apply the same temporal reasoning rules

Return ONLY strict JSON in this schema:
{
  "intent": "reschedule",
  "tasks": [
    {
      "title": "string",
      "dueDate": "YYYY-MM-DD|null",
      "preferredTime": "morning|afternoon|evening|null",
      "targetListId": "string|null",
      "newListName": "null",
      "parentTaskId": "null",
      "confidence": 0.0,
      "duplicateOf": "null"
    }
  ],
  "clarification": "string|null"
}

No markdown. No commentary. Just the JSON.
""".trimIndent()

    val listContext = if (existingLists.isEmpty()) "No existing lists." else
        existingLists.joinToString("\n") { "- ${it.title} [id=${it.id}]" }
    val firstDateStr = firstParsedDate?.toString() ?: "no date"

    val userContent = """
CURRENT CONTEXT:
Today: $todayDate (${todayDate.dayOfWeek})

Available lists:
$listContext

WHAT HAPPENED:
Original request: "$originalTranscript"
You interpreted this as: move task "$targetTaskTitle" to $firstDateStr
The user said that was incorrect.

USER'S CLARIFICATION:
"$clarificationTranscript"
""".trimIndent()

    return ClaudePrompt(
        systemInstruction = systemInstruction,
        userContent = userContent,
        settings = VOICE_SETTINGS
    )
}
