package sh.zeron.android.shell.tablet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import sh.zeron.android.design.ZeronIcons
import sh.zeron.android.design.glass.GlassCircleButton
import sh.zeron.android.session.SessionHeaderDefaults
import sh.zeron.android.shell.LocalAppRouter

/**
 * Brings back the split's hidden sidebar (iOS #1509, `SplitRootController.syncDetailChrome`):
 * provided around the detail column while the sidebar is hidden beside it, `null` otherwise.
 */
val LocalShowSidebar = compositionLocalOf<(() -> Unit)?> { null }

/**
 * The detail root's leading bar items while the sidebar is hidden: Show Sidebar, then
 * New Session unless [newSession] is false (the new-session page itself). Nothing when
 * [LocalShowSidebar] is `null`.
 */
@Composable
fun ShowSidebarButtons(newSession: Boolean, modifier: Modifier = Modifier) {
    val show = LocalShowSidebar.current ?: return
    val router = LocalAppRouter.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(SessionHeaderDefaults.TitleItemGap)) {
        GlassCircleButton(
            icon = ZeronIcons.SidebarLeft,
            contentDescription = "Show Sidebar",
            onClick = show,
            modifier = Modifier.testTag("sidebar-show"),
            size = SessionHeaderDefaults.ButtonSize,
            iconPt = SessionHeaderDefaults.IconPt,
        )
        if (newSession) {
            GlassCircleButton(
                icon = ZeronIcons.SquareAndPencil,
                contentDescription = "New session",
                onClick = { router.presentNewSession() },
                modifier = Modifier.testTag("detail-new-session"),
                size = SessionHeaderDefaults.ButtonSize,
                iconPt = SessionHeaderDefaults.IconPt,
            )
        }
    }
}
