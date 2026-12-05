package sh.zeron.android.session

import sh.zeron.android.composer.ComposerChip
import uniffi.zeron_core.ChatIndicator
import uniffi.zeron_core.ComposerState
import uniffi.zeron_core.SessionRow
import uniffi.zeron_core.TranscriptLoad

/**
 * Composer-facing state of one open session (android-ui-parity #51) —
 * the port of `ios:Session/SessionSource.swift:5-55`. The transcript
 * itself flows Rust→Rust into the layout engine and never crosses FFI
 * as rows; this is everything the header (52), composer (54/78),
 * status pill (73), queue panel (82) and question panel (90/91)
 * render.
 *
 * Value equality drives recomposition: the controller publishes through
 * a `StateFlow`, which drops values equal to the current one, so **the
 * data-class `==` is what decides whether anything re-renders**. Every
 * field is therefore a value type (strings, booleans, lists of data
 * classes) — no `ImageBitmap`, `Painter`, `Drawable`, lambdas or arrays
 * (identity equality), and no theme-resolved colours (the chrome must
 * not depend on light/dark).
 *
 * Fields this ticket (51) derives: [title], [subtitle], [running],
 * [canSteer], [placeholder], [uploadProgress], [error]. The rest are
 * declared here but filled by their owners through a `ChromeFiller`
 * (see [SessionController]): 78 chips, 82 queue, 91 questions, 73
 * banner.
 */
data class SessionChrome(
    /** `composer.title` verbatim (the core already falls back to "New session"). */
    val title: String = "",
    /** `"<project> @ <engine device>"`, or just the project (`CoreSessionSource.swift:45-46`). */
    val subtitle: String = "",
    /** `composer.live.turnRunning && composer.live.canInterrupt`. */
    val running: Boolean = false,
    /** The turn is over and the agent waits on background work a Stop ends (`ChatIndicator.WAITING`). */
    val backgroundRunning: Boolean = false,
    /** `composer.host.capabilities.midTurnSteering ?: false`. */
    val canSteer: Boolean = false,
    /** `"Message <harness label>"` (`CoreSessionSource.swift:49`). */
    val placeholder: String = "Message",
    /** Ticket 78 (type owned by 54, reconciled by 59). */
    val chips: List<ComposerChip> = emptyList(),
    /** Ticket 73. */
    val banner: Banner = Banner.None,
    /** Ticket 91 (`composer.openInput`). */
    val questions: Questions? = null,
    /** Ticket 82 (`composer.queue`). */
    val queue: List<QueuedItem> = emptyList(),
    /** `composer.transferProgress` (0…1), drawn as a ring on pending thumbnails (67). */
    val uploadProgress: Double? = null,
    /** `composer.queueError`. Derived for iOS parity but never rendered (decision COMPOSER-D2). */
    val error: String? = null,
    /**
     * A side chat's parent title (#33, iOS `syncCompanions`,
     * `SessionViewController.swift:319-324`): the bar reads "Side chat"
     * over it. `null` = not a side chat; `""` = the parent row is not
     * known yet.
     */
    val sideChatParent: String? = null,
    val delegated: Boolean = false,
    /** What to say in place of an empty transcript (`composer.transcriptLoad`), if anything. */
    val emptyNotice: EmptyNotice? = null,
) {
    /**
     * iOS `SessionChrome.EmptyNotice` (`SessionSource.swift`): a chat this
     * device has nothing of. Anything it has stored always shows (the core
     * reports `READY`). The strings are the desktop's, verbatim
     * (docs/design/relay-mobile.md "Show the new state").
     */
    enum class EmptyNotice(val text: String) {
        Syncing("Syncing…"),
        Reconnecting("Reconnecting…"),
        Offline("Offline — this chat loads when you're back online"),
        HostAway("This chat lives on another device — it loads when that device is back online"),
        ;

        /**
         * Waiting on something this app is doing: a spinner. Otherwise a
         * spinner would promise progress that isn't happening, and it gets
         * the warning dot.
         */
        val isWorking: Boolean get() = this == Syncing || this == Reconnecting

        companion object {
            /** `CoreSessionSource.refresh`'s switch. */
            fun of(load: TranscriptLoad): EmptyNotice? = when (load) {
                TranscriptLoad.READY -> null
                TranscriptLoad.SYNCING -> Syncing
                TranscriptLoad.RECONNECTING -> Reconnecting
                TranscriptLoad.OFFLINE -> Offline
                TranscriptLoad.HOST_AWAY -> HostAway
            }
        }
    }

    /**
     * iOS `SessionChrome.Banner` (`SessionSource.swift`), derived in
     * [deriveBanner] by `CoreSessionSource.refresh`'s precedence (#28).
     */
    sealed interface Banner {
        data object None : Banner

        /**
         * Ported for completeness; never driven (working shows at the
         * transcript tail, `CoreSessionSource.swift:89`).
         */
        data class Working(val sinceMs: Long?, val word: String) : Banner

        data object Sending : Banner

        data object NotDelivered : Banner

        data class Failed(val message: String) : Banner

        data object Editing : Banner

        /** The device has no network: sends wait in the outbox. */
        data object Offline : Banner

        /**
         * The chat's room is down and redials at [retryAtMs] (epoch ms).
         * iOS stores the seconds left at refresh; the pill counts down
         * from the deadline instead, so an equal chrome stays equal.
         */
        data class Reconnecting(val retryAtMs: Long) : Banner
    }

    /** iOS `SessionChrome.Question` (`SessionSource.swift:17-26`), field for field. */
    data class Question(
        val id: String,
        val header: String,
        val text: String,
        val options: List<String>,
        val multiSelect: Boolean,
        val prefill: String? = null,
        val multiline: Boolean = false,
    )

    /**
     * iOS carries `questions` as a tuple `(requestId, items)`, so Swift
     * cannot synthesise `==`; the hand-written `==` compares it by
     * `requestId` **and** `items` (`SessionSource.swift:52`). A data
     * class over exactly those two fields is that rule.
     */
    data class Questions(val requestId: String, val items: List<Question>)

    /**
     * iOS `QueuedItem` (`SessionSource.swift:38-43`). iOS's
     * `thumbnail: UIImage?` is always `nil` for live sessions
     * (`CoreSessionSource.swift:101`), so the Kotlin type carries a
     * reference instead of an image (82 fills it if it ever needs to).
     */
    data class QueuedItem(
        val id: String,
        val text: String,
        val gate: String?,
        val thumbnailRef: String? = null,
        /** Steer marked it for the running turn's next tool boundary. */
        val steering: Boolean = false,
        /** Its send button would mark it for Steer (a turn runs that takes it). */
        val steers: Boolean = false,
    )
}

/**
 * This ticket's fill — `CoreSessionSource.refresh` lines 42-49, 88 and
 * 103, verbatim:
 * - `project` = `row?.project?.name ?: "No project"`;
 * - `subtitle` = `"<project> @ <host>"` when the host has a name
 *   (one space, `@`, one space; an empty but non-null name still yields
 *   `"<project> @ "`), else just the project. A Cloud chat's host is the
 *   row's device name ("Cloud"), not its machine's;
 * - `placeholder` = `"Message " + (row?.harnessLabel ?: "the agent")`;
 * - `running` = `turnRunning && canInterrupt` (Stop shows only when a
 *   stop can land);
 * - `canSteer` / `uploadProgress` / `error` straight from the composer state;
 * - `sideChatParent` = [parentTitle] for a side chat (#33);
 * - `emptyNotice` from `transcriptLoad` (`CoreSessionSource.swift:167-173`).
 *
 * Pure; unit-tested against the ticket's worked-examples table.
 */
internal fun baseChrome(c: ComposerState, row: SessionRow?, parentTitle: String? = null): SessionChrome {
    val project = row?.project?.name ?: "No project"
    val hostName = if (row?.isCloud == true) row.deviceName else c.host.name
    return SessionChrome(
        title = c.title,
        subtitle = hostName?.let { "$project @ $it" } ?: project,
        // A turn only counts as running while a stop can reach it
        // (`CoreSessionSource.swift:101`): otherwise Stop would land on a later turn.
        running = c.live.turnRunning && c.live.canInterrupt,
        backgroundRunning = c.live.canInterrupt && c.live.indicator == ChatIndicator.WAITING,
        canSteer = c.host.capabilities.midTurnSteering ?: false,
        placeholder = "Message ${row?.harnessLabel ?: "the agent"}",
        uploadProgress = c.transferProgress,
        error = c.queueError,
        sideChatParent = if (row?.parentChatId != null) parentTitle.orEmpty() else null,
        delegated = row?.delegated == true,
        emptyNotice = SessionChrome.EmptyNotice.of(c.transcriptLoad),
    )
}
