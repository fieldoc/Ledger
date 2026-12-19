package com.example.todowallapp.capture

/**
 * What a plan change can do, said the same way on the wall and the phone. The one-line hint shows
 * when Adjust has focus (wall) or under the change button (phone); the examples show while the
 * change is being heard, so he knows he can say several things in one go.
 */
internal const val PLAN_ADJUST_HINT =
    "Say it all in one go: add things, drop blocks, move times, or say what's already done."

internal const val PLAN_ADJUST_LISTENING = "Listening. Say everything you want changed, then click."

internal val PLAN_ADJUST_EXAMPLES = listOf(
    "\u201cDrop the 8:00 block, I don't need it\u201d",
    "\u201cI already picked up the groceries\u201d",
    "\u201cAdd 2 hours on the car and an hour packing\u201d",
    "\u201cMove lunch to 1, and nothing before 9\u201d"
)
