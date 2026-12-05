package sh.zeron.android.sidechats

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.zeron.android.session.SessionEventHub
import sh.zeron.android.sessions.SessionRowVM
import uniffi.zeron_core.ClientEvent
import uniffi.zeron_core.SubagentRow
import uniffi.zeron_core.SubagentState

/**
 * The side chats state holder (android-next #06): the sections a pull
 * yields ([SideChatsUi.of]), the companion counts, the FFI lifecycle mapping,
 * the engine-version gate, and [SideChatsModel]'s refresh shape — a pull
 * on start, one per hub event for the chat (a `SessionChanged` moves the
 * spawn chips, a `WorkspaceChanged` the children), the previous rows kept
 * on a failed pull, nothing after stop.
 *
 * Plain JUnit 4 on a [StandardTestDispatcher]: the hub posts inline and
 * the uniffi records/enums touch no JNA.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SideChatsModelTest {

    private fun agent(id: String, state: AgentState, at: Long = 0L) =
        SideChatsAgent(id = id, docId = "engine:v1:k:chat--sub--$id", title = "Agent $id", state = state, spawnedAtMs = at)

    private fun chat(id: String) = SessionRowVM(
        id = id,
        title = "Side $id",
        projectName = "zeron",
        hasProject = true,
        colorIndex = 6,
        harness = "claude-code",
        branch = "main",
        pr = null,
        prNumber = null,
        status = SessionRowVM.Status.Idle,
        timeLabel = "5m",
        unseen = false,
        pinned = false,
        sendFailed = false,
    )

    /** A scripted source: the next pull's rows, a failure switch and a pull counter. */
    private class FakeSource : SideChatsSource {
        var agents: List<SideChatsAgent> = emptyList()
        var children: List<SessionRowVM> = emptyList()
        var fail = false
        var pulls = 0
        val parents = mutableListOf<String>()
        var asks: Map<String, DelegatedAsk> = emptyMap()
        val answered = mutableListOf<String>()

        override fun agents(): List<SideChatsAgent> {
            pulls++
            if (fail) error("the session closed")
            return agents
        }

        override fun children(parentChatId: String): List<SessionRowVM> {
            parents += parentChatId
            return children
        }

        override fun ask(chatId: String): DelegatedAsk? = asks[chatId]

        override fun answer(chatId: String, ask: DelegatedAsk, label: String) {
            if (fail) error("the engine is gone")
            answered += "$chatId:${ask.requestId}:$label"
        }

        override fun stop(chatId: String) {}
    }

    private fun child(id: String, state: AgentState = AgentState.Running, asks: Boolean = false) =
        SideChatsAgent(id = id, docId = null, title = "Child $id", state = state, chatId = id, kind = "Codex", asks = asks)

    private val approval = DelegatedAsk("req-1", "q", isApproval = true, code = "cargo test", words = null, options = emptyList())

    // ------------------------------------------------------------ the sections

    @Test
    fun runningAndFinishedSplitNewestSpawnFirst() {
        val ui = SideChatsUi.of(
            listOf(
                agent("a", AgentState.Done),
                agent("b", AgentState.Running),
                agent("c", AgentState.Failed),
                agent("d", AgentState.Running),
            ),
            listOf(chat("x"), chat("y")),
        )
        assertEquals(listOf("d", "b"), ui.running.map { it.title.removePrefix("Agent ") })
        assertEquals(listOf("c", "a"), ui.finished.map { it.title.removePrefix("Agent ") })
        assertEquals(listOf("x", "y"), ui.chats.map { it.id })
        assertEquals(6, ui.total)
    }

    @Test
    fun theCompanionCountsCoverEverySpawnAndTheChats() {
        assertTrue("nothing hangs off the chat", SideChatsUi().companions.isEmpty)
        val ui = SideChatsUi.of(
            listOf(agent("a", AgentState.Running), agent("b", AgentState.Done).copy(docId = null)),
            listOf(chat("x")),
        )
        assertEquals(2, ui.companions.agents)
        assertEquals(1, ui.companions.runningAgents)
        assertEquals(1, ui.companions.sideChats)
    }

    @Test
    fun delegatedChatsAreSubagentsAfterTheSpawnsNeverSideChats() {
        val ui = SideChatsUi.of(
            listOf(agent("a", AgentState.Done), child("c1"), child("c2", asks = true), child("c3", AgentState.Done, asks = true)),
            listOf(chat("x"), chat("c1").copy(delegated = true)),
        )
        assertEquals(listOf("c1", "c2", "c3"), ui.delegated.map { it.chatId })
        assertEquals(listOf("a"), ui.finished.map { it.id })
        assertEquals("the delegated child isn't a side chat", listOf("x"), ui.chats.map { it.id })
        assertEquals(4, ui.companions.agents)
        assertEquals(2, ui.companions.runningAgents)
        assertEquals("a finished child's stale ask doesn't count", 1, ui.companions.askingAgents)
        assertEquals("1 needs you", ui.companions.agentsText)
        assertEquals("1 subagent needs you", ui.companions.agentsLabel)
    }

    @Test
    fun theFfiLifecycleMapsOneToOne() {
        assertEquals(AgentState.Running, agentState(SubagentState.RUNNING))
        assertEquals(AgentState.Done, agentState(SubagentState.DONE))
        assertEquals(AgentState.Failed, agentState(SubagentState.FAILED))
        val mirrored = SideChatsAgent.from(
            SubagentRow(
                id = "t1",
                chatId = null,
                deviceName = null,
                harness = null,
                asks = false,
                docId = "engine:v1:k:chat--sub--t1",
                title = "Audit the repo",
                model = "haiku",
                kind = "Explore",
                state = SubagentState.RUNNING,
                tail = null,
                startedAtMs = 1_000L,
            ),
        )
        assertEquals(
            SideChatsAgent(
                id = "t1",
                docId = "engine:v1:k:chat--sub--t1",
                title = "Audit the repo",
                state = AgentState.Running,
                tail = null,
                model = "haiku",
                kind = "Explore",
                spawnedAtMs = 1_000L,
            ),
            mirrored,
        )
        assertTrue(mirrored.running)
        val delegated = SideChatsAgent.from(
            SubagentRow(
                id = "engine:v1:k:child",
                chatId = "engine:v1:k:child",
                deviceName = "Build box",
                harness = "codex",
                asks = true,
                docId = null,
                title = "Audit the parser",
                model = null,
                kind = "Codex",
                state = SubagentState.RUNNING,
                tail = null,
                startedAtMs = 2_000L,
            ),
        )
        assertEquals("engine:v1:k:child", delegated.chatId)
        assertEquals("Build box", delegated.deviceName)
        assertEquals("codex", delegated.harness)
        assertTrue(delegated.asking)
    }

    @Test
    fun sideChatsNeedAnEngineFromHalfAYearAgoOrAnUnknownOne() {
        assertFalse("0.4.x predates ForkSideChat", sideChatsSupported("0.4.3"))
        assertTrue(sideChatsSupported("0.5.0"))
        assertTrue(sideChatsSupported("v0.9.2"))
        assertTrue(sideChatsSupported("1.0.0"))
        assertTrue("unknown version: offered (the engine answers)", sideChatsSupported(null))
        assertTrue(sideChatsSupported("dev"))
    }

    // ------------------------------------------------------------ the model

    @Test
    fun pullsOnStartOnTheChatsEventsAndStopsAfterStop() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val hub = SessionEventHub(post = { it.run() })
        val source = FakeSource().apply {
            agents = listOf(agent("a", AgentState.Running))
            children = listOf(chat("x"))
        }
        val model = SideChatsModel(
            parentChatId = "engine:v1:k:chat",
            source = source,
            hub = hub,
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            io = dispatcher,
        )
        assertEquals("no pull before start", 0, model.ui.value.total)

        model.start()
        advanceUntilIdle()
        assertEquals(1, source.pulls)
        assertEquals(listOf("engine:v1:k:chat"), source.parents)
        assertEquals(1, model.ui.value.running.size)
        assertEquals(1, model.ui.value.chats.size)

        // The chip settles: a SessionChanged for this chat re-pulls.
        source.agents = listOf(agent("a", AgentState.Done))
        hub.onClientEvent(ClientEvent.SessionChanged(chatId = "engine:v1:k:chat", revision = 2uL))
        advanceUntilIdle()
        assertEquals(2, source.pulls)
        assertTrue(model.ui.value.running.isEmpty())
        assertEquals(1, model.ui.value.finished.size)

        // Another chat's transcript changes nothing here.
        hub.onClientEvent(ClientEvent.SessionChanged(chatId = "engine:v1:k:other", revision = 3uL))
        advanceUntilIdle()
        assertEquals(2, source.pulls)

        // A new side chat lands with the workspace.
        source.children = listOf(chat("x"), chat("y"))
        hub.onClientEvent(ClientEvent.WorkspaceChanged(revision = 4uL))
        advanceUntilIdle()
        assertEquals(3, source.pulls)
        assertEquals(2, model.ui.value.chats.size)

        model.stop()
        hub.onClientEvent(ClientEvent.WorkspaceChanged(revision = 5uL))
        model.invalidate()
        advanceUntilIdle()
        assertEquals("stopped: no more pulls", 3, source.pulls)
    }

    @Test
    fun aFailedPullKeepsThePreviousRows() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val source = FakeSource().apply { agents = listOf(agent("a", AgentState.Running)) }
        val errors = mutableListOf<String>()
        val model = SideChatsModel(
            parentChatId = "engine:v1:k:chat",
            source = source,
            hub = SessionEventHub(post = { it.run() }),
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            io = dispatcher,
            logW = { message, _ -> errors += message },
        )
        model.start()
        advanceUntilIdle()
        assertEquals(1, model.ui.value.running.size)

        source.fail = true
        model.invalidate()
        advanceUntilIdle()
        assertEquals(2, source.pulls)
        assertEquals("the rows stay", 1, model.ui.value.running.size)
        assertEquals(listOf("side chats refresh failed"), errors)
        model.stop()
    }

    @Test
    fun anAskingChildsAskIsReadAndFollowsThatChatsOwnChanges() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val hub = SessionEventHub(post = { it.run() })
        val source = FakeSource().apply {
            agents = listOf(child("c1", asks = true), child("c2"))
            asks = mapOf("c1" to approval, "c2" to approval)
        }
        val model = SideChatsModel(
            parentChatId = "engine:v1:k:chat",
            source = source,
            hub = hub,
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            io = dispatcher,
        )
        model.start()
        advanceUntilIdle()
        assertEquals("only a child that asks is read", mapOf("c1" to approval), model.ui.value.asks)

        val next = approval.copy(requestId = "req-2")
        source.asks = mapOf("c1" to next)
        hub.onClientEvent(ClientEvent.ComposerChanged(chatId = "c1", revision = 2uL))
        advanceUntilIdle()
        assertEquals(mapOf("c1" to next), model.ui.value.asks)

        source.agents = listOf(child("c1"), child("c2"))
        model.invalidate()
        advanceUntilIdle()
        assertTrue(model.ui.value.asks.isEmpty())
        val pulls = source.pulls
        hub.onClientEvent(ClientEvent.ComposerChanged(chatId = "c1", revision = 3uL))
        advanceUntilIdle()
        assertEquals("no longer asking: its changes don't re-pull", pulls, source.pulls)
        model.stop()
    }

    @Test
    fun anAnswerReachesTheChildAndAFailedOneIsReported() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val source = FakeSource()
        val model = SideChatsModel(
            parentChatId = "engine:v1:k:chat",
            source = source,
            hub = SessionEventHub(post = { it.run() }),
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            io = dispatcher,
        )
        var failures = 0
        model.answer("c1", approval, DelegatedAsk.ALLOW) { failures++ }
        advanceUntilIdle()
        assertEquals(listOf("c1:req-1:Yes"), source.answered)
        assertEquals(0, failures)

        source.fail = true
        model.answer("c1", approval, DelegatedAsk.DENY) { failures++ }
        advanceUntilIdle()
        assertEquals(1, failures)
        model.stop()
    }
}
