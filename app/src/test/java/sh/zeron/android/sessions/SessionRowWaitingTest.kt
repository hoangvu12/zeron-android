package sh.zeron.android.sessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import sh.zeron.android.design.PrState

/** A chat waiting on its subagents: its second line says what on (iOS `SessionCell`). Plain JVM. */
class SessionRowWaitingTest {

    private fun vm(waitingOn: List<String>, branch: String? = "main") =
        SessionRowVM.from(testRow("c").copy(waitingOn = waitingOn, branch = branch, project = null, deviceName = "Mac"), homeColorIndex = 6)

    @Test
    fun theFirstThingWaitedOnReplacesTheProjectAndBranch() {
        val waiting = vm(listOf("Codex · Build box · Audit the parser", "Claude · Fix the tests"))
        assertEquals("Waiting on Codex · Build box · Audit the parser", metaName(waiting))
        assertFalse(showsBranch(waiting))
        assertEquals("+1 more", waitingMoreLabel(waiting))
    }

    @Test
    fun oneThingOrAPrBadgeLeavesNoCount() {
        assertNull(waitingMoreLabel(vm(listOf("Codex · Audit the parser"))))
        assertNull(waitingMoreLabel(vm(listOf("a", "b")).copy(pr = PrState.Open, prNumber = 7uL)))
    }

    @Test
    fun aChatWaitingOnNothingKeepsItsProjectLine() {
        val idle = vm(emptyList())
        assertEquals("Mac", metaName(idle))
        assertEquals(true, showsBranch(idle))
        assertNull(waitingMoreLabel(idle))
    }
}
