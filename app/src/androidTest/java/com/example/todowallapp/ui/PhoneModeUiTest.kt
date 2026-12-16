package com.example.todowallapp.ui

import androidx.activity.ComponentActivity
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.todowallapp.capture.model.ListTarget
import com.example.todowallapp.capture.model.ParsedCapture
import com.example.todowallapp.capture.model.ParsedListDraft
import com.example.todowallapp.capture.model.ParsedTaskDraft
import com.example.todowallapp.capture.repository.PendingCaptureRecord
import com.example.todowallapp.data.model.AppMode
import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.PurchaseKind
import com.example.todowallapp.ui.screens.ModeSelectorScreen
import com.example.todowallapp.ui.screens.ParsedCapturePreviewScreen
import com.example.todowallapp.ui.screens.PhoneListsScreen
import com.example.todowallapp.ui.screens.PhoneTodayScreen
import com.example.todowallapp.ui.theme.LedgerTheme
import com.example.todowallapp.viewmodel.PhoneCaptureUiState
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Before
import org.junit.Assume.assumeTrue
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class PhoneModeUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun skipOnAndroidSix() {
        assumeTrue(
            "Compose host tests are skipped on API 23 due known compose host instability",
            Build.VERSION.SDK_INT > Build.VERSION_CODES.M
        )
    }

    @Test
    fun modeSelectorShowsBothModes() {
        composeRule.setContent {
            LedgerTheme(phone = true) {
                ModeSelectorScreen(
                    onSelectMode = { _: AppMode -> },
                    onSignOut = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Wall").assertIsDisplayed()
        composeRule.onNodeWithText("Phone").assertIsDisplayed()
    }

    @Test
    fun phoneTodayShowsPendingRetrySection() {
        setTodayContent(
            PhoneCaptureUiState(
                taskLists = listOf(
                    TaskListWithTasks(
                        taskList = TaskList("inbox", "Inbox"),
                        tasks = emptyList()
                    )
                ),
                pendingCaptures = listOf(
                    PendingCaptureRecord(
                        id = "pending-1",
                        filePath = "/tmp/pending-1.jpg",
                        createdAtEpochMs = 0L,
                        lastError = "Offline"
                    )
                )
            )
        )

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Waiting to retry", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertIsDisplayed()
    }

    @Test
    fun phoneTodayShowsOverdueAndDueTodaySections() {
        val today = LocalDate.now()
        setTodayContent(
            PhoneCaptureUiState(
                taskLists = listOf(
                    TaskListWithTasks(
                        taskList = TaskList("inbox", "Inbox"),
                        tasks = listOf(
                            Task(id = "late", title = "Pay invoice", dueDate = today.minusDays(1)),
                            Task(id = "now", title = "Call dentist", dueDate = today)
                        )
                    )
                )
            )
        )

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Overdue", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Due today", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Pay invoice").assertIsDisplayed()
        composeRule.onNodeWithText("Call dentist").assertIsDisplayed()
    }

    @Test
    fun phoneTodayShowsNothingDueWhenNoTaskIsDue() {
        setTodayContent(
            PhoneCaptureUiState(
                taskLists = listOf(
                    TaskListWithTasks(
                        taskList = TaskList("inbox", "Inbox"),
                        tasks = listOf(Task(id = "someday", title = "Sort the garage"))
                    )
                )
            )
        )

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Nothing due today").assertIsDisplayed()
    }

    @Test
    fun phoneListsShowsListTitleAndOpenCount() {
        val groceries = TaskListWithTasks(
            taskList = TaskList("groceries", "Groceries"),
            tasks = listOf(
                Task(id = "milk", title = "Milk"),
                Task(id = "eggs", title = "Eggs"),
                Task(id = "bread", title = "Bread", isCompleted = true)
            )
        )
        composeRule.setContent {
            LedgerTheme(phone = true) {
                PhoneListsScreen(
                    taskLists = listOf(groceries),
                    openList = null,
                    onOpenList = {},
                    onCloseList = {},
                    onTaskToggle = {},
                    onDeleteTask = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Groceries").assertIsDisplayed()
        composeRule.onNodeWithText("2 open tasks").assertIsDisplayed()
    }

    @Test
    fun phonePurchasesPageShowsQuantityCategoryAndFoldedSections() {
        val purchases = TaskListWithTasks(
            taskList = TaskList("purchases", "Purchases"),
            tasks = listOf(
                Task(id = "pads", title = "Brake pads", purchase = PurchaseInfo(quantity = 2, category = "Hardware")),
                Task(id = "candle", title = "Candle", purchase = PurchaseInfo(kind = PurchaseKind.WISH)),
                Task(id = "oil", title = "Oil", isCompleted = true)
            )
        )
        composeRule.setContent {
            LedgerTheme(phone = true) {
                PhoneListsScreen(
                    taskLists = listOf(purchases),
                    openList = purchases,
                    onOpenList = {},
                    onCloseList = {},
                    onTaskToggle = {},
                    onDeleteTask = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Brake pads × 2").assertIsDisplayed()
        composeRule.onNodeWithText("Hardware").assertIsDisplayed()
        composeRule.onNodeWithText("1 wish").assertIsDisplayed()
        composeRule.onNodeWithText("Bought").assertIsDisplayed()
    }

    private fun setTodayContent(uiState: PhoneCaptureUiState) {
        composeRule.setContent {
            LedgerTheme(phone = true) {
                PhoneTodayScreen(
                    uiState = uiState,
                    isOnline = true,
                    onTaskToggle = {},
                    onDeleteTask = {},
                    onRetryPendingCapture = {},
                    onRemovePendingCapture = {},
                    onCameraClick = {},
                    onVoiceClick = {},
                    onPlanDayClick = {},
                    onRefreshClick = {},
                    onSaveCaptureForRetry = {},
                    onDismissMessage = {}
                )
            }
        }
    }

    @Test
    fun parsedCapturePreviewShowsAddTasksAction() {
        composeRule.setContent {
            LedgerTheme(phone = true) {
                ParsedCapturePreviewScreen(
                    parsedCapture = ParsedCapture(
                        lists = listOf(
                            ParsedListDraft(
                                name = "Inbox",
                                target = ListTarget.NEW_LIST,
                                tasks = listOf(ParsedTaskDraft(title = "Task A"))
                            )
                        )
                    ),
                    existingLists = emptyList(),
                    isCommitting = false,
                    onUpdateListName = { _, _ -> },
                    onAssignListToExisting = { _, _ -> },
                    onUpdateTaskTitle = { _, _ -> },
                    onRemoveTask = {},
                    onCancel = {},
                    onAddAll = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Add Tasks").assertIsDisplayed()
    }
}
