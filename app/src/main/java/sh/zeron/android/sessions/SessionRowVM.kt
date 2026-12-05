package sh.zeron.android.sessions

import androidx.compose.runtime.Immutable
import sh.zeron.android.design.PrState
import sh.zeron.android.design.prBadgeA11yLabel
import uniffi.zeron_core.ChatIndicator
import uniffi.zeron_core.SendState
import uniffi.zeron_core.SessionRow

/**
 * One session row's view model — the port of `SessionRowVM`
 * (`ios:Threads/SessionCell.swift:3-32`). Every list (Sessions front page,
 * folders, search, the tablet sidebar) draws the same two-line row from
 * this one record; [SessionRow] is its composable.
 *
 * [Status], [pr] and the rest map 1:1 from the FFI [SessionRow] by
 * [from] (`AppModel.vm`, `ios:App/AppModel.swift:450-474`). The FFI's
 * `engineId`/`engineOnline` additions (android-app#07) are deliberately
 * **not** carried: this stays a 1:1 port of the iOS view model, and the
 * tickets that need the owning engine (42 row actions, 50 offline
 * indication) look the FFI row up by id. A later ticket that must add a
 * field appends it with a default so this ticket's fixtures keep compiling.
 * The composable that draws it is [sh.zeron.android.sessions.SessionRow].
 */
@Immutable
data class SessionRowVM(
    val id: String,
    val title: String,
    val projectName: String,
    /** False for project-less sessions (the tile reads "H" for Home, like desktop). */
    val hasProject: Boolean,
    val colorIndex: Int,
    val harness: String?,
    val branch: String?,
    val pr: PrState?,
    val prNumber: ULong?,
    val status: Status,
    val timeLabel: String,
    val unseen: Boolean,
    val pinned: Boolean,
    val sendFailed: Boolean,
    /**
     * Waiting on background work that will wake its agent (drawn as
     * Working: [status] reads [Status.Working]).
     */
    val waiting: Boolean = false,
    /** …on a process its agent said it waits on: Stop Waiting is offered. */
    val canStopWaiting: Boolean = false,
    /** The first thing it waits on ("Codex · Build box · Audit the parser"), for its second line. */
    val waitingOn: String? = null,
    /** How many more it waits on ("+1 more"). */
    val waitingMore: Int = 0,
    /** A chat its parent's agent delegated to: one of the parent's subagents, not a side chat. */
    val delegated: Boolean = false,
    /** Asleep until then, Unix ms (Activity's Asleep). */
    val sleepUntilMs: Long? = null,
    /** Woke from sleep then, Unix ms, and not seen since. */
    val wokeAtMs: Long? = null,
    /** Its last move, Unix ms (Activity's recency sort key). */
    val lastActivityMs: Long = 0L,
) {
    /**
     * `SessionRowVM.Status` (`SessionCell.swift:4-13`). Not the FFI enum:
     * [from] maps [ChatIndicator] into it via [statusOf]. [Woke] is
     * Activity's alone (woken from sleep and not looked at since), set
     * only while Activity is on by [ActivityList.decorate].
     */
    enum class Status { Idle, Completed, Working, Awaiting, Errored, Woke }

    companion object {
        /**
         * The FFI row → view model (`AppModel.vm`, `AppModel.swift:450-474`).
         * Pure and cheap enough for any thread.
         *
         * [homeColorIndex] defaults to the core's `projectColorIndex("home")`
         * (teal 6), resolved once. Plain-JVM tests must pass `6` explicitly:
         * the lazy default calls into the native core.
         */
        fun from(r: SessionRow, homeColorIndex: Int = HomeColorIndex.value): SessionRowVM =
            SessionRowVM(
                id = r.id,
                title = r.title,
                projectName = r.project?.name ?: r.deviceName ?: "No project",
                hasProject = r.project != null,
                // Project-less sessions tone like the desktop's "home" tile.
                colorIndex = r.project?.colorIndex?.toInt() ?: homeColorIndex,
                harness = r.harness,
                branch = r.branch,
                pr = r.pullRequest?.let { PrState.from(it.state) },
                prNumber = r.pullRequest?.number,
                // The staleness-gated display status, never hostIndicator:
                // a local in-flight send reads Working (types.rs:490-493).
                status = statusOf(r.indicator),
                timeLabel = r.timeLabel,
                unseen = r.unseen,
                pinned = r.pinned,
                sendFailed = r.sendState == SendState.FAILED,
                // Zeron's SessionRow has no running-subagent count; D11
                // drops the "● N" pill, so it stays 0.
                waiting = r.indicator == ChatIndicator.WAITING,
                canStopWaiting = r.waitsOnProcess,
                waitingOn = r.waitingOn.firstOrNull(),
                waitingMore = (r.waitingOn.size - 1).coerceAtLeast(0),
                delegated = r.delegated,
                sleepUntilMs = r.sleepUntilMs,
                wokeAtMs = r.wokeAtMs,
                lastActivityMs = r.lastActivityMs,
            )
    }
}

/**
 * `AppModel.status` (`AppModel.swift:440-448`). Exhaustive on purpose: a
 * new FFI case fails to compile instead of silently reading Idle.
 * Waiting (on background work or child chats) is under way, never done:
 * drawn as Working, like iOS (`AppModel.swift` `.working, .waiting`) and
 * upstream Android (`Components.kt`).
 */
fun statusOf(i: ChatIndicator): SessionRowVM.Status = when (i) {
    ChatIndicator.WORKING, ChatIndicator.WAITING -> SessionRowVM.Status.Working
    ChatIndicator.AWAITING_INPUT -> SessionRowVM.Status.Awaiting
    ChatIndicator.ERRORED -> SessionRowVM.Status.Errored
    ChatIndicator.COMPLETED -> SessionRowVM.Status.Completed
    ChatIndicator.IDLE -> SessionRowVM.Status.Idle
}

/**
 * `projectColorIndex("home")` — the 32-bit FNV-1a of the UTF-8 bytes of
 * `"home"` (3536372366) mod 8 = 6 (teal) — resolved once. Touches the
 * native core; never read from a plain-JVM test (pass `6` instead).
 */
object HomeColorIndex {
    val value: Int by lazy { uniffi.zeron_core.projectColorIndex("home").toInt() }
}

/**
 * The row's accessibility label — `SessionCell.swift:152`: title, project
 * name, the corner word (never the time label), and the PR badge's label
 * only when both `pr` and `prNumber` are non-nil.
 */
fun sessionRowA11yLabel(vm: SessionRowVM): String {
    val pr = vm.pr
    val number = vm.prNumber
    return listOfNotNull(
        vm.title,
        vm.projectName,
        corner(vm)?.word,
        if (pr != null && number != null) prBadgeA11yLabel(number, pr) else null,
    ).joinToString(", ")
}
