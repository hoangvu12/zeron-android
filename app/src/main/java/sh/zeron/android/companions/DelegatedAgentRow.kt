package sh.zeron.android.companions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import sh.zeron.android.core.Face
import sh.zeron.android.design.FadingText
import sh.zeron.android.design.Haptic
import sh.zeron.android.design.HarnessMark
import sh.zeron.android.design.Icon
import sh.zeron.android.design.LocalFeedback
import sh.zeron.android.design.LocalTypeScale
import sh.zeron.android.design.StatusGlyph
import sh.zeron.android.design.StatusGlyphKind
import sh.zeron.android.design.SymbolWeight
import sh.zeron.android.design.TranscriptPalette
import sh.zeron.android.design.ZeronIcons
import sh.zeron.android.design.ZeronTheme
import sh.zeron.android.design.color
import sh.zeron.android.design.rememberSmoothRoundedShape
import sh.zeron.android.design.uiStyle
import sh.zeron.android.sessions.rememberRowHighlight
import sh.zeron.android.sidechats.AgentState
import sh.zeron.android.sidechats.DelegatedAsk
import sh.zeron.android.sidechats.SideChatsAgent
import uniffi.zeron_core.ColorRole

/** A pressed answer holds the others until its ask clears or this passes (iOS 4 s). */
private const val ASK_HOLD_MS = 4_000L

/** The tile, its gap and the row's inset: where the title and the ask start (iOS `textX`). */
private val TextX = 62.dp

/**
 * A chat the session's agent delegated to (iOS `DelegatedAgentCell`): its
 * state tile (working, needs approval, has a question, done, failed), its
 * harness mark and title, "Needs approval · Codex · Build box", the
 * elapsed time and Stop while it runs (a chevron once it ends) — and,
 * while it asks, the ask under it with its answers. Tapping the row opens
 * the chat.
 */
@Composable
internal fun DelegatedAgentRow(
    agent: SideChatsAgent,
    ask: DelegatedAsk?,
    nowMs: Long,
    onOpen: () -> Unit,
    onStop: () -> Unit,
    onAnswer: (DelegatedAsk, String) -> Unit,
) {
    val palette = ZeronTheme.palette
    val ts = LocalTypeScale.current
    val feedback = LocalFeedback.current
    val src = remember { MutableInteractionSource() }
    val highlight = rememberRowHighlight(src)
    val shape = rememberSmoothRoundedShape(16.dp)
    val tileShape = rememberSmoothRoundedShape(8.dp)
    val text = delegatedRowText(agent, ask, nowMs)
    val ink = when (text.tone) {
        DelegatedTone.Approval -> palette.warning
        DelegatedTone.Question -> palette.accent
        DelegatedTone.Failed -> palette.danger
        null -> null
    }
    val shownAsk = ask?.takeIf { agent.asking }
    Column(
        Modifier
            .fillMaxWidth()
            .pressedFill(shape, palette.controlFill) { highlight.value }
            .clickable(src, indication = null, role = Role.Button) {
                feedback.haptic(Haptic.Select)
                onOpen()
            }
            .semantics { contentDescription = text.a11y }
            .testTag("companion-delegated-${agent.chatId}"),
    ) {
        Row(
            Modifier.fillMaxWidth().height(ts.scaledDp(62f)).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tile = when {
                agent.asking -> (ink ?: palette.warning).copy(alpha = 0.14f)
                agent.running -> palette.accentSoft
                agent.state == AgentState.Failed -> Color(TranscriptPalette(ZeronTheme.isDark).color(ColorRole.DANGER_WASH))
                else -> palette.chip
            }
            Box(Modifier.size(30.dp).background(tile, tileShape), contentAlignment = Alignment.Center) {
                when {
                    agent.asking -> Icon(
                        if (text.tone == DelegatedTone.Question) ZeronIcons.QuestionmarkBubble else ZeronIcons.CheckmarkShield,
                        ink ?: palette.warning,
                        sizePt = 12f,
                        weight = SymbolWeight.Bold,
                    )
                    agent.running -> StatusGlyph(StatusGlyphKind.Spinner)
                    agent.state == AgentState.Failed -> Icon(ZeronIcons.Xmark, palette.danger, sizePt = 12f, weight = SymbolWeight.Bold)
                    else -> Icon(ZeronIcons.Checkmark, palette.status.done, sizePt = 12f, weight = SymbolWeight.Bold)
                }
            }
            Spacer(Modifier.width(12.dp))
            val detailStyle = uiStyle(Face.Sans, ts.scaled(13.5f), palette.secondary)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!agent.harness.isNullOrEmpty()) {
                        HarnessMark(agent.harness, 15.dp, palette.text)
                        Spacer(Modifier.width(6.dp))
                    }
                    FadingText(agent.title, uiStyle(Face.SansMedium, ts.scaled(16f), palette.text), Modifier.weight(1f))
                    val trailing = text.trailing
                    if (trailing != null) {
                        Spacer(Modifier.width(10.dp))
                        BasicText(
                            trailing,
                            style = uiStyle(
                                Face.SansMedium,
                                ts.scaled(13f),
                                if (agent.asking) palette.tertiary else palette.status.working,
                            ).copy(textAlign = TextAlign.End),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                FadingText(detailLine(text, ink, palette.tertiary), detailStyle)
            }
            if (agent.running) {
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier
                        .size(28.dp)
                        .background(palette.controlFill, CircleShape)
                        .clickable(role = Role.Button) {
                            feedback.haptic(Haptic.Light)
                            onStop()
                        }
                        .semantics { contentDescription = "Stop ${agent.title}" }
                        .testTag("delegated-stop"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(ZeronIcons.StopFill, palette.secondary, sizePt = 10f, weight = SymbolWeight.Bold)
                }
            } else {
                Spacer(Modifier.width(6.dp))
                Box(Modifier.width(12.dp), contentAlignment = Alignment.Center) {
                    Icon(ZeronIcons.ChevronRight, palette.tertiary, sizePt = 12f, weight = SymbolWeight.Semibold)
                }
            }
        }
        if (shownAsk != null) {
            AskCard(
                shownAsk,
                onOpen = onOpen,
                onAnswer = { label -> onAnswer(shownAsk, label) },
                modifier = Modifier.offset(y = (-4).dp).padding(start = TextX, end = 20.dp, bottom = 12.dp),
            )
        }
    }
}

private fun detailLine(text: DelegatedRowText, ink: Color?, dot: Color): AnnotatedString = buildAnnotatedString {
    val lead = text.lead
    if (lead != null && ink != null) {
        withStyle(SpanStyle(color = ink)) { append(lead) }
        if (text.source.isNotEmpty()) withStyle(SpanStyle(color = dot)) { append(" · ") }
    }
    append(text.source)
}

/**
 * The ask under a delegated row (iOS `DelegatedAskView`): an approval's
 * command on a code wash with Deny and Allow once at its end, or a
 * question's words with its options and "Answer in its chat". After a
 * press the answers wait until the ask clears or [ASK_HOLD_MS] pass.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AskCard(ask: DelegatedAsk, onOpen: () -> Unit, onAnswer: (String) -> Unit, modifier: Modifier) {
    val palette = ZeronTheme.palette
    val ts = LocalTypeScale.current
    val feedback = LocalFeedback.current
    var held by remember(ask.requestId) { mutableStateOf(false) }
    LaunchedEffect(held) {
        if (held) {
            delay(ASK_HOLD_MS)
            held = false
        }
    }
    val answer: (String) -> Unit = { label ->
        if (!held) {
            feedback.haptic(Haptic.Select)
            held = true
            onAnswer(label)
        }
    }
    Column(modifier.fillMaxWidth().testTag("delegated-ask"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val code = ask.code
        if (code != null) {
            BasicText(
                code,
                Modifier
                    .fillMaxWidth()
                    .background(palette.codeBackground, rememberSmoothRoundedShape(10.dp))
                    .border(1.dp, palette.codeBorder, rememberSmoothRoundedShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                style = uiStyle(Face.Mono, ts.scaled(13f), Color(TranscriptPalette(ZeronTheme.isDark).color(ColorRole.CODE_TEXT))),
            )
        }
        val words = ask.words
        if (words != null) {
            BasicText(words, style = uiStyle(Face.Sans, ts.scaled(14.5f), palette.text))
        }
        if (ask.isApproval) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)) {
                AskButton("Deny", AskButtonStyle.Ghost, enabled = !held, tag = "delegated-deny") { answer(DelegatedAsk.DENY) }
                AskButton("Allow once", AskButtonStyle.Primary, enabled = !held, tag = "delegated-allow") { answer(DelegatedAsk.ALLOW) }
            }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (option in ask.options) {
                    AskButton(option, AskButtonStyle.Choice, enabled = !held, tag = "delegated-option") { answer(option) }
                }
                AskButton("Answer in its chat", AskButtonStyle.Ghost, enabled = true, tag = "delegated-open") {
                    feedback.haptic(Haptic.Select)
                    onOpen()
                }
            }
        }
    }
}

private enum class AskButtonStyle { Primary, Ghost, Choice }

/** iOS `DelegatedAskView.button`: a capsule 30 pt × TypeScale tall, Medium 13.5, 12 dp in. */
@Composable
private fun AskButton(title: String, style: AskButtonStyle, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val palette = ZeronTheme.palette
    val ts = LocalTypeScale.current
    val (fill, ink) = when (style) {
        AskButtonStyle.Primary -> palette.text to palette.background
        AskButtonStyle.Ghost -> Color.Transparent to palette.secondary
        AskButtonStyle.Choice -> palette.controlFill to palette.text
    }
    Box(
        Modifier
            .height(ts.scaledDp(30f))
            .alpha(if (enabled) 1f else 0.45f)
            .background(fill, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            title,
            style = uiStyle(Face.SansMedium, ts.scaled(13.5f), ink),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
