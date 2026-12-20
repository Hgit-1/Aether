package com.zhousl.aether.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zhousl.aether.R
import kotlin.math.abs

internal fun isViewerOpeningSwipe(dx: Float, dy: Float, threshold: Float): Boolean =
    dx <= -threshold && -dx >= abs(dy) * 1.35f

/** Coexists with LazyColumn scrolling and the left navigation drawer's opposite gesture. */
internal fun Modifier.chatViewerSwipe(onOpen: (() -> Unit)?): Modifier {
    if (onOpen == null) return this
    return composed {
        val open by rememberUpdatedState(onOpen)
        val label = stringResource(R.string.project_workspace_viewer)
        semantics {
            customActions = listOf(CustomAccessibilityAction(label) { open(); true })
        }.pointerInput(Unit) {
            val edgeGuard = 24.dp.toPx()
            val slop = viewConfiguration.touchSlop
            val trigger = 48.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
                if (down.position.x >= size.width - edgeGuard || down.position.x < 0) return@awaitEachGesture
                var locked = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val pointer = event.changes.singleOrNull()?.takeIf { it.id == down.id }
                        ?: return@awaitEachGesture
                    if (pointer.isConsumed) return@awaitEachGesture
                    val dx = pointer.position.x - down.position.x
                    val dy = pointer.position.y - down.position.y
                    if (!locked && maxOf(abs(dx), abs(dy)) >= slop) {
                        if (!isViewerOpeningSwipe(dx, dy, slop)) return@awaitEachGesture
                        locked = true
                    }
                    if (locked) pointer.consume()
                    if (!pointer.pressed) {
                        if (locked && isViewerOpeningSwipe(dx, dy, trigger)) open()
                        break
                    }
                }
            }
        }
    }
}

internal fun isWorkspaceReturnSwipe(dx: Float, dy: Float, threshold: Float): Boolean =
    dx >= threshold && dx >= abs(dy) * 1.35f

/** From workspace content only, leaving horizontal tab scrolling and input controls alone. */
internal fun Modifier.workspaceReturnSwipe(onClose: (() -> Unit)?): Modifier {
    if (onClose == null) return this
    return composed {
        val close by rememberUpdatedState(onClose)
        pointerInput(Unit) {
            val edgeGuard = 24.dp.toPx()
            val slop = viewConfiguration.touchSlop
            val trigger = 52.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
                if (down.position.x < edgeGuard || down.position.x > size.width - edgeGuard) return@awaitEachGesture
                var locked = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val pointer = event.changes.singleOrNull()?.takeIf { it.id == down.id }
                        ?: return@awaitEachGesture
                    if (pointer.isConsumed) return@awaitEachGesture
                    val dx = pointer.position.x - down.position.x
                    val dy = pointer.position.y - down.position.y
                    if (!locked && maxOf(abs(dx), abs(dy)) >= slop) {
                        if (!isWorkspaceReturnSwipe(dx, dy, slop)) return@awaitEachGesture
                        locked = true
                    }
                    if (locked) pointer.consume()
                    if (!pointer.pressed) {
                        if (locked && isWorkspaceReturnSwipe(dx, dy, trigger)) close()
                        break
                    }
                }
            }
        }
    }
}

internal fun Modifier.workspaceOpenShortcut(open: (() -> Unit)?): Modifier =
    if (open == null) this else onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyUp && event.key == Key.W && event.isCtrlPressed &&
            event.isAltPressed && !event.isShiftPressed
        ) { open(); true } else false
    }

internal data class WorkspaceOpeningTip(val visible: Boolean, val open: (() -> Unit)?, val dismiss: () -> Unit)

@Composable
internal fun rememberWorkspaceOpeningTip(open: (() -> Unit)?): WorkspaceOpeningTip {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("workspace_ui_hints", 0) }
    var acknowledged by remember(prefs) { mutableStateOf(prefs.getBoolean("opening_hint_acknowledged", false)) }
    fun dismiss() {
        if (!acknowledged) {
            acknowledged = true
            prefs.edit().putBoolean("opening_hint_acknowledged", true).apply()
        }
    }
    return WorkspaceOpeningTip(
        visible = open != null && !acknowledged,
        open = if (open == null) null else { { dismiss(); open() } },
        dismiss = ::dismiss,
    )
}

@Composable
internal fun WorkspaceOpeningHint(tip: WorkspaceOpeningTip) {
    val open = tip.open ?: return
    if (!tip.visible) return
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = open, modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.workspace_opening_hint), style = MaterialTheme.typography.labelSmall)
        }
        IconButton(onClick = tip.dismiss) {
            Icon(Icons.Rounded.Close, stringResource(R.string.workspace_dismiss_opening_hint))
        }
    }
}
