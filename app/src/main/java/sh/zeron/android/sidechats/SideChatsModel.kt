package sh.zeron.android.sidechats

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.zeron.android.companions.CompanionCounts
import sh.zeron.android.session.SessionEventHub
import sh.zeron.android.sessions.SessionRowVM
import uniffi.zeron_core.CoreClient
import uniffi.zeron_core.SessionHandle
import uniffi.zeron_core.SubagentRow
import uniffi.zeron_core.SubagentState
import uniffi.zeron_core.UserInputAnswer

/** Where a subagent stands — its spawn chip's lifecycle, never `resolved` alone. */
enum class AgentState { Running, Done, Failed }

/**
 * One subagent of an open chat, as the sheet lists it (the port of
 * upstream #899's `SubagentInfo`; Zeron's `SubagentRow`). A plain mirror of the FFI record so
 * the sheet and its tests never touch the generated types.
 */
@Immutable
data class SideChatsAgent(
    /** The spawn's tool part id (stable before a doc is bound). */
    val id: String,
    /** Its transcript doc (`{chatId}--sub--{id}`, scoped): the viewer's id; `null` until the host binds one. */
    val docId: String?,
    /** What the spawn asked for. */
    val title: String,
    val state: AgentState,
    /** One-line live tail of its output, while it runs. */
    val tail: String? = null,
    /** The model the spawn picked, when it named one. */
    val model: String? = null,
    /** The subagent type the spawn named (`Explore`, …). */
    val kind: String? = null,
    /** When the spawning reply was written (epoch ms). */
    val spawnedAtMs: Long = 0L,
    /** A chat its agent delegated to: opened, stopped and answered as a chat of its own. */
    val chatId: String? = null,
    /** A delegated chat's device, when it isn't the parent's. */
    val deviceName: String? = null,
    /** A delegated chat's harness, for its mark. */
    val harness: String? = null,
    /** A delegated chat asks the person something. */
    val asks: Boolean = false,
) {
    val running: Boolean get() = state == AgentState.Running

    val asking: Boolean get() = asks && running

    companion object {
        /** Every spawn counts (#40), with or without a doc yet; only one with a doc opens. */
        fun from(info: SubagentRow): SideChatsAgent = SideChatsAgent(
            id = info.id,
            docId = info.docId,
            title = info.title,
            state = agentState(info.state),
            tail = info.tail,
            model = info.model,
            kind = info.kind,
            spawnedAtMs = info.startedAtMs,
            chatId = info.chatId,
            deviceName = info.deviceName,
            harness = info.harness,
            asks = info.asks,
        )
    }
}

/** The FFI lifecycle → [AgentState]. Exhaustive: a new case fails to compile. */
fun agentState(state: SubagentState): AgentState = when (state) {
    SubagentState.RUNNING -> AgentState.Running
    SubagentState.DONE -> AgentState.Done
    SubagentState.FAILED -> AgentState.Failed
}

/** Everything the sheet and the header button render for one chat. */
@Immutable
data class SideChatsUi(
    /** Running subagents, newest spawn first. */
    val running: List<SideChatsAgent> = emptyList(),
    /** Side chats (and agent-spawned chats) hanging off the chat, unarchived, recency order. */
    val chats: List<SessionRowVM> = emptyList(),
    /** Finished (done or failed) subagents, newest spawn first. */
    val finished: List<SideChatsAgent> = emptyList(),
    /** The chats its agent delegated to, oldest first (as the core lists them), after its own spawns. */
    val delegated: List<SideChatsAgent> = emptyList(),
    /** What each asking delegated chat asks, by chat id. */
    val asks: Map<String, DelegatedAsk> = emptyMap(),
    /** The chat is itself a side chat: its siblings live with the parent, so the strip counts none. */
    val isSideChat: Boolean = false,
) {
    val total: Int get() = running.size + chats.size + finished.size + delegated.size

    val runningAgents: Int get() = running.size + delegated.count { it.running }

    val askingAgents: Int get() = delegated.count { it.asking }

    /**
     * The strip and the nav badge (#40, iOS `syncCompanions`). The
     * terminal counts come from the terminal store; the session route
     * fills them in (#44).
     */
    val companions: CompanionCounts
        get() = CompanionCounts(
            agents = running.size + finished.size + delegated.size,
            runningAgents = runningAgents,
            askingAgents = askingAgents,
            sideChats = if (isSideChat) 0 else chats.size,
        )

    companion object {
        /**
         * The sections from one pull: the spawn chips split by lifecycle,
         * each newest first (the chips arrive in spawn order), the
         * delegated chats in the core's order, and the children as the
         * workspace orders them, less the delegated ones. Pure.
         */
        fun of(agents: List<SideChatsAgent>, children: List<SessionRowVM>, isSideChat: Boolean = false): SideChatsUi {
            val (delegated, spawned) = agents.partition { it.chatId != null }
            return SideChatsUi(
                running = spawned.filter { it.running }.asReversed(),
                chats = children.filter { !it.delegated },
                finished = spawned.filter { !it.running }.asReversed(),
                delegated = delegated,
                isSideChat = isSideChat,
            )
        }
    }
}

/**
 * The pull seam behind [SideChatsModel]: the generated `CoreClient` and
 * `SessionHandle` are JNA objects the JVM cannot construct, so tests fake
 * this. Blocking FFI — the model calls it on its IO dispatcher only.
 */
interface SideChatsSource {
    /** The subagents the chat's open transcript spawned, in spawn order, then the chats it delegated to. */
    fun agents(): List<SideChatsAgent>

    /**
     * `CoreClient.childSessions(parentId)` — the side chats hanging off
     * [parentChatId], archived ones left out, as session-row view models.
     */
    fun children(parentChatId: String): List<SessionRowVM>

    /** Whether [chatId] is itself a side chat (its row has a parent). */
    fun isSideChat(chatId: String): Boolean = false

    /** What delegated chat [chatId] asks, read from its own session. */
    fun ask(chatId: String): DelegatedAsk?

    /** Answers [ask] of delegated chat [chatId] with [label]. Throws when it doesn't land. */
    fun answer(chatId: String, ask: DelegatedAsk, label: String)

    /** Stops delegated chat [chatId] (its own interrupt). Throws when it doesn't land. */
    fun stop(chatId: String)
}

/**
 * A [SideChatsSource] over the client: the workspace's children of the
 * chat, and the delegated chats' own sessions (opened when not warm, each
 * wrapper closed after use; the core's warm cache lets them go).
 */
abstract class ClientChildrenSource(private val client: () -> CoreClient?) : SideChatsSource {
    override fun children(parentChatId: String): List<SessionRowVM> =
        client()?.childSessions(parentChatId).orEmpty()
            .filter { !it.archived }
            .map { SessionRowVM.from(it) }

    override fun isSideChat(chatId: String): Boolean = client()?.sessionRow(chatId)?.parentChatId != null

    override fun ask(chatId: String): DelegatedAsk? = withSession(chatId) { DelegatedAsk.of(it.composer().openInput) }

    override fun answer(chatId: String, ask: DelegatedAsk, label: String) = withSession(chatId) {
        it.respondInput(ask.requestId, listOf(UserInputAnswer(ask.questionId, listOf(label))))
    }

    override fun stop(chatId: String) = withSession(chatId) { it.interrupt() }

    private fun <T> withSession(chatId: String, use: (SessionHandle) -> T): T {
        val c = client() ?: error("signed out")
        val handle = c.session(chatId) ?: c.openSession(chatId)
        return try {
            use(handle)
        } finally {
            handle.close()
        }
    }
}

/**
 * The live [SideChatsSource]: the spawn chips of the route's own open
 * handle (the chip IS the index — no listing RPC) and the workspace's
 * children of the chat.
 */
class CoreSideChatsSource(
    client: () -> CoreClient?,
    private val handle: SessionHandle,
) : ClientChildrenSource(client) {
    override fun agents(): List<SideChatsAgent> = handle.subagents().map { SideChatsAgent.from(it) }
}

/**
 * One chat's side chats and subagents (android-next #06): the header
 * button's badge and the sheet's rows, as [ui].
 *
 * The refresh shape is the session controller's (the #609/#621 rules):
 * [SessionEventHub] events only `trySend` a conflated token (a
 * `SessionChanged` for the chat moves the spawn chips, a
 * `WorkspaceChanged` the children — both reach the same refresh), the
 * pulls run on [io], and [ui] is written from [scope]'s dispatcher (main
 * in production). A failed pull keeps the previous rows. While a delegated
 * chat asks, the model also listens for that chat's own changes and reads
 * its ask into [SideChatsUi.asks].
 *
 * [start] once when the screen first composes; [stop] on the route's
 * release (idempotent; a stopped model never restarts).
 */
@Stable
class SideChatsModel(
    private val parentChatId: String,
    private val source: SideChatsSource,
    private val hub: SessionEventHub,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val logW: (String, Throwable?) -> Unit = { _, _ -> },
) {
    private val trigger = Channel<Unit>(Channel.CONFLATED)
    private val _ui = MutableStateFlow(SideChatsUi())

    /** The current sections; empty (badge hidden) until the first pull lands. */
    val ui: StateFlow<SideChatsUi> = _ui.asStateFlow()

    private var started = false
    private var stopped = false
    private var unregister: (() -> Unit)? = null
    private val askers = HashMap<String, () -> Unit>()

    /** Register on the hub and pull once. Main thread; idempotent. */
    fun start() {
        if (started || stopped) return
        started = true
        unregister = hub.register(parentChatId) { trigger.trySend(Unit) }
        trigger.trySend(Unit)
        scope.launch {
            for (token in trigger) {
                refresh()
                // Streaming fires a session change per frame; the chips
                // settle at most four times a second (iOS 0.25 s).
                delay(SETTLE_MS)
            }
        }
    }

    /** Another pull, coalesced with any pending one (e.g. right after a fork). */
    fun invalidate() {
        if (!stopped) trigger.trySend(Unit)
    }

    /** Answers delegated chat [chatId]'s [ask] with [label] off main; [onFailed] on main when it doesn't land. */
    fun answer(chatId: String, ask: DelegatedAsk, label: String, onFailed: () -> Unit) =
        land("answer subagent failed", onFailed) { source.answer(chatId, ask, label) }

    /** Stops delegated chat [chatId] off main; [onFailed] on main when it doesn't land. */
    fun stopChat(chatId: String, onFailed: () -> Unit) =
        land("stop subagent failed", onFailed) { source.stop(chatId) }

    private fun land(what: String, onFailed: () -> Unit, call: () -> Unit) {
        scope.launch {
            try {
                withContext(io) { call() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                logW(what, t)
                onFailed()
            }
        }
    }

    /** Unregister and stop pulling. Main thread; idempotent. */
    fun stop() {
        if (stopped) return
        stopped = true
        unregister?.invoke()
        unregister = null
        askers.values.forEach { it() }
        askers.clear()
        trigger.close()
        scope.cancel()
    }

    private companion object {
        const val SETTLE_MS = 250L
    }

    private suspend fun refresh() {
        val next = try {
            withContext(io) {
                val ui = SideChatsUi.of(source.agents(), source.children(parentChatId), source.isSideChat(parentChatId))
                val asks = ui.delegated.filter { it.asking }.mapNotNull { a ->
                    val id = a.chatId ?: return@mapNotNull null
                    val ask = try {
                        source.ask(id)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (t: Throwable) {
                        logW("read subagent ask failed", t)
                        null
                    }
                    ask?.let { id to it }
                }.toMap()
                ui.copy(asks = asks)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            logW("side chats refresh failed", t)
            return
        }
        listenToAskers(next.delegated.filter { it.asking }.mapNotNullTo(HashSet()) { it.chatId })
        _ui.value = next
    }

    private fun listenToAskers(asking: Set<String>) {
        askers.keys.filter { it !in asking }.forEach { askers.remove(it)?.invoke() }
        for (id in asking) {
            if (id !in askers) askers[id] = hub.register(id) { trigger.trySend(Unit) }
        }
    }
}

/**
 * Whether an engine serves side chats (`ForkSideChat`, `createChat` with
 * `parentChatId`), from its reported version: they shipped in Zeron
 * 0.5.0. An unknown or unparsable version reads as supported (a fork on
 * an engine without the RPC then fails with the engine's own reason).
 * Pure.
 */
fun sideChatsSupported(engineVersion: String?): Boolean {
    // `major.minor` of a lenient semver: a leading `v`, build metadata and
    // the pre-release are ignored, a missing minor reads as 0.
    val parts = engineVersion?.trim()?.removePrefix("v")
        ?.substringBefore('+')?.substringBefore('-')?.split('.')
        ?: return true
    val major = parts[0].toLongOrNull() ?: return true
    val minor = parts.getOrElse(1) { "0" }.toLongOrNull() ?: return true
    return major > 0L || minor >= 5L
}
