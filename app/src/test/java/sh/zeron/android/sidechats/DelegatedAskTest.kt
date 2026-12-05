package sh.zeron.android.sidechats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uniffi.zeron_core.InputRequest
import uniffi.zeron_core.UserInputQuestion

/** What a delegated subagent's open input reads as on its companion row (iOS `DelegatedAsk`). Plain JVM. */
class DelegatedAskTest {

    private fun question(text: String, options: List<String> = emptyList(), multi: Boolean = false, id: String = "q") =
        UserInputQuestion(id = id, header = "Header", question = text, options = options, multiSelect = multi, prefill = null, multiline = false)

    private fun input(vararg q: UserInputQuestion, approval: Boolean = false) =
        InputRequest(entryId = "e", requestId = "r", questions = q.toList(), isApproval = approval)

    @Test
    fun anApprovalShowsItsCommandAsCodeElseItsWords() {
        val run = DelegatedAsk.of(input(question("Allow it to run ` cargo test -p core `?"), approval = true))!!
        assertEquals(DelegatedAsk("r", "q", true, "cargo test -p core", null, emptyList()), run)
        assertEquals("Allow edits to src/", DelegatedAsk.of(input(question("Allow edits to src/"), approval = true))?.words)
        assertEquals("an empty span isn't code", null, DelegatedAsk.of(input(question("Run `` now?"), approval = true))?.code)
    }

    @Test
    fun aQuestionOffersItsOptionsOnlyWhenOneSinglePickOfAFew() {
        val few = listOf("a", "b", "c")
        assertEquals(few, DelegatedAsk.of(input(question("Which?", few)))?.options)
        assertEquals(emptyList<String>(), DelegatedAsk.of(input(question("Which?", few, multi = true)))?.options)
        assertEquals(emptyList<String>(), DelegatedAsk.of(input(question("Which?", (1..6).map { "$it" })))?.options)
        assertEquals(emptyList<String>(), DelegatedAsk.of(input(question("Which?", few), question("And?", few, id = "q2")))?.options)
        assertEquals("the header stands in for empty words", "Header", DelegatedAsk.of(input(question("", few)))?.words)
    }

    @Test
    fun nothingOpenAsksNothing() {
        assertNull(DelegatedAsk.of(null))
        assertNull(DelegatedAsk.of(input()))
    }
}
