package sh.zeron.android.composer

import org.junit.Assert.assertEquals
import org.junit.Test
import sh.zeron.android.session.SessionChrome
import uniffi.zeron_core.QueueGate

class QueueRowTextTest {

    private fun row(gate: String? = null, steering: Boolean = false) =
        SessionChrome.QueuedItem(id = "q", text = "check the docs", gate = gate, steering = steering)

    @Test
    fun aRowTheAgentIsTakingSaysSoInsteadOfNeedsReview() {
        assertEquals("Being read", queueGateLabel(QueueGate.Delivering, actionPending = false))
    }

    @Test
    fun aRowSteerMarkedSaysSteeringAndAGateStillComesFirst() {
        assertEquals("Steering · check the docs", queueRowText(row(steering = true)))
        assertEquals("Being read · check the docs", queueRowText(row(gate = "Being read", steering = true)))
        assertEquals("check the docs", queueRowText(row()))
    }
}
