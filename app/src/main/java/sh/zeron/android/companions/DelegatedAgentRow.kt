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
import sh.zeron.android.design.ZeronIcon
import sh.zeron.android.design.ZeronIcons
import sh.zeron.android.design.ZeronTheme
import sh.zeron.android.design.color
import sh.zeron.android.design.rememberSmoothRoundedShape
import sh.zeron.android.design.uiStyle
import sh.zeron.android.sessions.rememberRowHighlight
import sh.zeron.android.sidechats.DelegatedAsk
import sh.zeron.android.sidechats.DelegatedChat
import uniffi.zeron_core.ColorRole

private const val ASK_HOLD_MS = 4_000L

private val RowInset = 20.dp
private val TileSide = 30.dp
private val TileGap = 12.dp
private val AskStart = RowInset + TileSide + TileGap

private class StateLook(val tile: Color, val ink: Color?, val icon: ZeronIcon?, val iconInk: Color)

@Composable
private fun lookOf(state: DelegatedState): StateLook {
    val palette = ZeronTheme.palette
    return when (state) {
        DelegatedState.NeedsApproval ->
            StateLook(palette.warning.copy(alpha = 0.14f), palette.warning, ZeronIcons.CheckmarkShield, palette.warning)
        DelegatedState.HasQuestion ->
            StateLook(palette.accent.copy(alpha = 0.14f), palette.accent, ZeronIcons.QuestionmarkBubble, palette.accent)
        DelegatedState.Working -> StateLook(palette.accentSoft, null, null, palette.status.working)
        DelegatedState.Failed -> StateLook(
            Color(TranscriptPalette(ZeronTheme.isDark).color(ColorRole.DANGER_WASH)),
            palette.danger,
            ZeronIcons.Xmark,
            palette.danger,
        )
        DelegatedState.Done -> StateLook(palette.chip, null, ZeronIcons.Checkmark, palette.status.done)
    }
}

@Composable
internal fun DelegatedAgentRow(
    chat: DelegatedChat,
    ask: DelegatedAsk?,
    nowMs: Long,
    onOpen: () -> Unit,
    onStop: () -> Unit,
    onAnswer: (DelegatedAsk, String, onFailed: () -> Unit) -> Unit,
) {
    val palette = ZeronTheme.palette
    val ts = LocalTypeScale.current
    val feedback = LocalFeedback.current
    val src = remember { MutableInteractionSource() }
    val highlight = rememberRowHighlight(src)
    val shape = rememberSmoothRoundedShape(16.dp)
    val tileShape = rememberSmoothRoundedShape(8.dp)
    val text = delegatedRowText(chat, ask, nowMs)
    val look = lookOf(text.state)
    val title = chat.agent.title
    val harness = chat.delegation.harness
    val shownAsk = ask?.takeIf { chat.asking }
    Column(
        Modifier
            .fillMaxWidth()
            .pressedFill(shape, palette.controlFill) { highlight.value }
            .clickable(src, indication = null, role = Role.Button) {
                feedback.haptic(Haptic.Select)
                onOpen()
            }
            .semantics { contentDescription = text.a11y }
            .testTag("companion-delegated-${chat.chatId}"),
    ) {
        Row(
            Modifier.fillMaxWidth().height(ts.scaledDp(62f)).padding(horizontal = RowInset),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(TileSide).background(look.tile, tileShape), contentAlignment = Alignment.Center) {
                val icon = look.icon
                if (icon == null) {
                    StatusGlyph(StatusGlyphKind.Spinner)
                } else {
                    Icon(icon, look.iconInk, sizePt = 12f, weight = SymbolWeight.Bold)
                }
            }
            Spacer(Modifier.width(TileGap))
            val detailStyle = uiStyle(Face.Sans, ts.scaled(13.5f), palette.secondary)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!harness.isNullOrEmpty()) {
                        HarnessMark(harness, 15.dp, palette.text)
                        Spacer(Modifier.width(6.dp))
                    }
                    FadingText(title, uiStyle(Face.SansMedium, ts.scaled(16f), palette.text), Modifier.weight(1f))
                    val trailing = text.trailing
                    if (trailing != null) {
                        Spacer(Modifier.width(10.dp))
                        BasicText(
                            trailing,
                            style = uiStyle(
                                Face.SansMedium,
                                ts.scaled(13f),
                                if (chat.asking) palette.tertiary else palette.status.working,
                            ).copy(textAlign = TextAlign.End),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                FadingText(detailLine(text, look.ink, palette.tertiary), detailStyle)
            }
            if (chat.running) {
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier
                        .size(28.dp)
                        .background(palette.controlFill, CircleShape)
                        .clickable(role = Role.Button) {
                            feedback.haptic(Haptic.Light)
                            onStop()
                        }
                        .semantics { contentDescription = "Stop $title" }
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
                onAnswer = { label, onFailed -> onAnswer(shownAsk, label, onFailed) },
                modifier = Modifier.offset(y = (-4).dp).padding(start = AskStart, end = RowInset, bottom = 12.dp),
            )
        }
    }
}

private fun detailLine(text: DelegatedRowText, ink: Color?, dot: Color): AnnotatedString = buildAnnotatedString {
    val lead = text.state.lead
    if (lead != null && ink != null) {
        withStyle(SpanStyle(color = ink)) { append(lead) }
        if (text.source.isNotEmpty()) withStyle(SpanStyle(color = dot)) { append(" · ") }
    }
    append(text.source)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AskCard(ask: DelegatedAsk, onOpen: () -> Unit, onAnswer: (String, onFailed: () -> Unit) -> Unit, modifier: Modifier) {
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
            onAnswer(label) { held = false }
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
