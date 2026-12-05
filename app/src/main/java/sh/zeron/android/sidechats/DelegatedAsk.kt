package sh.zeron.android.sidechats

import androidx.compose.runtime.Immutable
import uniffi.zeron_core.InputRequest

@Immutable
data class DelegatedAsk(
    val requestId: String,
    val questionId: String,
    val isApproval: Boolean,
    val code: String?,
    val words: String?,
    val options: List<String>,
) {
    companion object {
        const val ALLOW = "Yes"
        const val DENY = "No"

        fun of(input: InputRequest?): DelegatedAsk? {
            val q = input?.questions?.firstOrNull() ?: return null
            val text = q.question.ifEmpty { q.header }
            if (input.isApproval) {
                val code = backticked(text)
                return DelegatedAsk(input.requestId, q.id, true, code, if (code == null) text else null, emptyList())
            }
            val few = input.questions.size == 1 && !q.multiSelect && q.options.size in 1..5
            return DelegatedAsk(input.requestId, q.id, false, null, text, if (few) q.options else emptyList())
        }

        private fun backticked(text: String): String? {
            val open = text.indexOf('`')
            if (open < 0) return null
            val close = text.indexOf('`', open + 1)
            if (close < 0) return null
            return text.substring(open + 1, close).trim().ifEmpty { null }
        }
    }
}
