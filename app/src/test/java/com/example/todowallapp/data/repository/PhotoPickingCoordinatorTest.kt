package com.example.todowallapp.data.repository

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Duration
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class PhotoPickingCoordinatorTest {

    private fun session(
        set: Boolean = false,
        poll: Duration? = Duration.ofSeconds(2),
        timeout: Duration? = Duration.ofSeconds(600)
    ) = PickingSession(
        id = "s1",
        pickerUri = "https://photos.google.com/picker/s1",
        pollInterval = if (set) null else poll,
        timeoutIn = if (set) null else timeout,
        // Google's own end time is deliberately far off: the screen must use the polling time instead.
        expireTime = Instant.parse("2026-12-15T19:00:00Z"),
        mediaItemsSet = set
    )

    private fun photo(id: String) = PickedPhoto(id, "https://lh3.example/$id", "image/jpeg", null, null, null)

    private class FakeRepository : PhotosPickerRepository {
        var create: Result<PickingSession> = Result.failure(IllegalStateException("not set"))

        /** Replies to polling, in order; the last one repeats once the queue is down to one. */
        val polls = ArrayDeque<Result<PickingSession>>()
        var items: Result<List<PickedPhoto>> = Result.success(emptyList())
        val deleted = mutableListOf<String>()
        var createCalls = 0
        var pollCalls = 0
        var deleteDelayMs = 0L

        override suspend fun createSession(): Result<PickingSession> {
            createCalls++
            return create
        }

        override suspend fun getSession(id: String): Result<PickingSession> {
            pollCalls++
            return if (polls.size > 1) polls.removeFirst() else polls.first()
        }

        override suspend fun listMediaItems(sessionId: String): Result<List<PickedPhoto>> = items

        override suspend fun downloadPhoto(baseUrl: String, dest: File): Result<Unit> = Result.success(Unit)

        override suspend fun deleteSession(id: String): Result<Unit> {
            if (deleteDelayMs > 0) kotlinx.coroutines.delay(deleteDelayMs)
            deleted += id
            return Result.success(Unit)
        }
    }

    private class FakeImporter(var saved: Int = 0) : PhotoImporter {
        var received: List<PickedPhoto>? = null

        override suspend fun replaceWith(
            photos: List<PickedPhoto>,
            download: suspend (baseUrl: String, dest: File) -> Result<Unit>,
            onProgress: (done: Int, total: Int) -> Unit
        ): Int {
            received = photos
            photos.forEachIndexed { index, _ -> onProgress(index + 1, photos.size) }
            return saved
        }
    }

    private fun TestScope.coordinator(
        repository: FakeRepository,
        importer: FakeImporter = FakeImporter(),
        permitted: Boolean = true
    ) = PhotoPickingCoordinator(
        // Not backgroundScope: advanceUntilIdle() would not wait for work running there.
        scope = this,
        repository = repository,
        importer = importer,
        hasPermission = { permitted },
        nowMs = { testScheduler.currentTime },
        // Ten minutes before the end of the test's session (see session()).
        wallClock = { Instant.parse("2026-12-14T18:50:00Z") }
    )

    @Test
    fun `without permission nothing is started`() = runTest {
        val repo = FakeRepository()
        val coordinator = coordinator(repo, permitted = false)

        coordinator.start()
        runCurrent()

        assertEquals(PhotoPickState.NeedsPermission, coordinator.state.value)
        assertEquals(0, repo.createCalls)
    }

    @Test
    fun `a full run waits for the pick, saves the photos and deletes the session`() = runTest {
        val repo = FakeRepository().apply {
            create = Result.success(session())
            polls += Result.success(session())
            polls += Result.success(session(set = true))
            items = Result.success(listOf(photo("a"), photo("b")))
        }
        val importer = FakeImporter(saved = 2)
        val coordinator = coordinator(repo, importer)

        coordinator.start()
        runCurrent()
        assertEquals(
            PhotoPickState.WaitingForPick("https://photos.google.com/picker/s1", Instant.parse("2026-12-14T19:00:00Z")),
            coordinator.state.value
        )

        advanceTimeBy(2_500)
        runCurrent()
        assertTrue(coordinator.state.value is PhotoPickState.WaitingForPick)
        assertEquals(1, repo.pollCalls)

        advanceUntilIdle()
        assertEquals(PhotoPickState.Done(2), coordinator.state.value)
        assertEquals(listOf("a", "b"), importer.received?.map { it.id })
        assertEquals(listOf("s1"), repo.deleted)
    }

    @Test
    fun `polling follows the interval Google asks for`() = runTest {
        val repo = FakeRepository().apply {
            create = Result.success(session(poll = Duration.ofMillis(3500)))
            polls += Result.success(session(poll = Duration.ofMillis(3500)))
        }
        val coordinator = coordinator(repo)

        coordinator.start()
        runCurrent()
        advanceTimeBy(3_400)
        assertEquals(0, repo.pollCalls)
        advanceTimeBy(200)
        runCurrent()
        assertEquals(1, repo.pollCalls)
        advanceTimeBy(3_500)
        runCurrent()
        assertEquals(2, repo.pollCalls)
        coordinator.cancel()
    }

    @Test
    fun `polling stops at the timeout and says so`() = runTest {
        val short = session(poll = Duration.ofSeconds(3), timeout = Duration.ofSeconds(10))
        val repo = FakeRepository().apply {
            create = Result.success(short)
            polls += Result.success(short)
        }
        val coordinator = coordinator(repo)

        coordinator.start()
        advanceUntilIdle()

        assertEquals(
            PhotoPickState.Failed("The picking link timed out. Start again to get a new code."),
            coordinator.state.value
        )
        assertEquals(listOf("s1"), repo.deleted)
        assertEquals(4, repo.pollCalls)
        assertEquals(10_000L, testScheduler.currentTime)
    }

    @Test
    fun `cancelling while waiting goes idle and deletes the session`() = runTest {
        val repo = FakeRepository().apply {
            create = Result.success(session())
            polls += Result.success(session())
        }
        val coordinator = coordinator(repo)

        coordinator.start()
        runCurrent()
        coordinator.cancel()
        advanceUntilIdle()

        assertEquals(PhotoPickState.Idle, coordinator.state.value)
        assertEquals(listOf("s1"), repo.deleted)
    }

    @Test
    fun `start while a run is going does not open a second session`() = runTest {
        val repo = FakeRepository().apply {
            create = Result.success(session())
            polls += Result.success(session())
        }
        val coordinator = coordinator(repo)

        coordinator.start()
        runCurrent()
        coordinator.start()
        runCurrent()

        assertEquals(1, repo.createCalls)
        coordinator.cancel()
    }

    @Test
    fun `a failure to open the session shows its message and has nothing to delete`() = runTest {
        val repo = FakeRepository().apply { create = Result.failure(PhotosPickerError.ApiNotEnabled()) }
        val coordinator = coordinator(repo)

        coordinator.start()
        advanceUntilIdle()

        assertEquals(PhotoPickState.Failed(PhotosPickerError.ApiNotEnabled().message!!), coordinator.state.value)
        assertTrue(repo.deleted.isEmpty())
    }

    @Test
    fun `a missing permission found by Google asks for permission when the scope is not held`() = runTest {
        val repo = FakeRepository().apply { create = Result.failure(PhotosPickerError.PermissionMissing()) }
        // The scope check passes at the start and fails by the time Google answers, as when it is revoked mid-run.
        var held = true
        val coordinator = PhotoPickingCoordinator(
            scope = this,
            repository = repo,
            importer = FakeImporter(),
            hasPermission = { held.also { held = false } },
            nowMs = { testScheduler.currentTime }
        )

        coordinator.start()
        advanceUntilIdle()

        assertEquals(PhotoPickState.NeedsPermission, coordinator.state.value)
    }

    @Test
    fun `Google refusing a scope the wall already holds fails instead of asking again`() = runTest {
        val repo = FakeRepository().apply { create = Result.failure(PhotosPickerError.PermissionMissing()) }
        val coordinator = coordinator(repo, permitted = true)

        coordinator.start()
        advanceUntilIdle()

        assertEquals(
            PhotoPickState.Failed("Google Photos access was refused. Try again, or sign out and back in."),
            coordinator.state.value
        )
    }

    @Test
    fun `the code's end time is the polling time counted from now`() = runTest {
        val repo = FakeRepository().apply {
            create = Result.success(session(timeout = Duration.ofSeconds(600)))
            polls += Result.success(session())
        }
        val coordinator = coordinator(repo)

        coordinator.start()
        runCurrent()

        assertEquals(
            Instant.parse("2026-12-14T19:00:00Z"),
            (coordinator.state.value as PhotoPickState.WaitingForPick).expiresAt
        )
    }

    @Test
    fun `no polling time means no end time is shown`() = runTest {
        val repo = FakeRepository().apply {
            create = Result.success(session(timeout = null))
            polls += Result.success(session(timeout = null))
        }
        val coordinator = coordinator(repo)

        coordinator.start()
        runCurrent()

        assertEquals(null, (coordinator.state.value as PhotoPickState.WaitingForPick).expiresAt)
    }

    @Test
    fun `the result shows at once and the session is closed after it`() = runTest {
        val repo = FakeRepository().apply {
            create = Result.success(session(set = true))
            items = Result.success(listOf(photo("a")))
            deleteDelayMs = 9_000
        }
        val coordinator = coordinator(repo, FakeImporter(saved = 1))

        coordinator.start()
        runCurrent()

        assertEquals(PhotoPickState.Done(1), coordinator.state.value)
        assertTrue(repo.deleted.isEmpty())

        advanceUntilIdle()
        assertEquals(listOf("s1"), repo.deleted)
        assertEquals(PhotoPickState.Done(1), coordinator.state.value)
    }

    @Test
    fun `a new run can start while the last session is still closing`() = runTest {
        val repo = FakeRepository().apply {
            create = Result.success(session(set = true))
            items = Result.success(emptyList())
            deleteDelayMs = 9_000
        }
        val coordinator = coordinator(repo)

        coordinator.start()
        runCurrent()
        assertTrue(coordinator.state.value is PhotoPickState.Failed)

        coordinator.start()
        runCurrent()
        assertEquals(2, repo.createCalls)
    }

    @Test
    fun `one dropped connection while polling is tolerated`() = runTest {
        val repo = FakeRepository().apply {
            create = Result.success(session())
            polls += Result.failure(PhotosPickerError.Network())
            polls += Result.success(session(set = true))
            items = Result.success(listOf(photo("a")))
        }
        val coordinator = coordinator(repo, FakeImporter(saved = 1))

        coordinator.start()
        advanceUntilIdle()

        assertEquals(PhotoPickState.Done(1), coordinator.state.value)
    }

    @Test
    fun `five dropped connections in a row fail the run`() = runTest {
        val repo = FakeRepository().apply {
            create = Result.success(session())
            polls += Result.failure(PhotosPickerError.Network())
        }
        val coordinator = coordinator(repo)

        coordinator.start()
        advanceUntilIdle()

        assertEquals(
            PhotoPickState.Failed(PhotosPickerError.Network().message!!),
            coordinator.state.value
        )
        assertEquals(5, repo.pollCalls)
        assertEquals(listOf("s1"), repo.deleted)
    }

    @Test
    fun `picking nothing fails and still deletes the session`() = runTest {
        val repo = FakeRepository().apply {
            create = Result.success(session(set = true))
            items = Result.success(emptyList())
        }
        val coordinator = coordinator(repo)

        coordinator.start()
        advanceUntilIdle()

        assertTrue(coordinator.state.value is PhotoPickState.Failed)
        assertEquals(listOf("s1"), repo.deleted)
    }

    @Test
    fun `when no photo can be saved the run fails and says the old ones are unchanged`() = runTest {
        val repo = FakeRepository().apply {
            create = Result.success(session(set = true))
            items = Result.success(listOf(photo("a")))
        }
        val coordinator = coordinator(repo, FakeImporter(saved = 0))

        coordinator.start()
        advanceUntilIdle()

        val state = coordinator.state.value
        assertTrue(state is PhotoPickState.Failed && state.message.contains("unchanged"))
        assertEquals(listOf("s1"), repo.deleted)
    }

    @Test
    fun `a run can be started again after it fails`() = runTest {
        val repo = FakeRepository().apply { create = Result.failure(PhotosPickerError.Network()) }
        val coordinator = coordinator(repo)

        coordinator.start()
        advanceUntilIdle()
        coordinator.start()
        advanceUntilIdle()

        assertEquals(2, repo.createCalls)
    }
}
