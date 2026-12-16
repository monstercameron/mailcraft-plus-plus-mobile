// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import androidx.compose.foundation.Indication
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.isOutOfBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import kotlin.math.abs
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAP_INDICATION_DELAY_MS = 100L

internal enum class RowGestureDecision {
    Continue,
    Tap,
    Cancel,
}

internal fun exceedsTouchSlop(dx: Float, dy: Float, touchSlop: Float): Boolean {
    val slop = touchSlop.coerceAtLeast(0f)
    if (!dx.isFinite() || !dy.isFinite()) return true
    val ax = abs(dx)
    val ay = abs(dy)
    if (ax > slop || ay > slop) return true
    return ax * ax + ay * ay > slop * slop
}

// Tracks a single-pointer row press and permanently cancels tap/long-press once
// movement crosses touch slop, including horizontal drags that return to origin.
internal class RowGestureTracker(
    private val originX: Float,
    private val originY: Float,
    touchSlop: Float,
) {
    private val slop = touchSlop.coerceAtLeast(0f)
    private var minX = originX
    private var maxX = originX
    var cancelled: Boolean = false
        private set

    fun onMove(x: Float, y: Float): RowGestureDecision {
        if (cancelled) return RowGestureDecision.Cancel
        if (!x.isFinite() || !y.isFinite()) {
            cancelled = true
            return RowGestureDecision.Cancel
        }
        if (x < minX) minX = x
        if (x > maxX) maxX = x
        if (exceedsTouchSlop(x - originX, y - originY, slop) || maxX - minX > slop) {
            cancelled = true
            return RowGestureDecision.Cancel
        }
        return RowGestureDecision.Continue
    }

    fun onUp(x: Float, y: Float): RowGestureDecision =
        if (onMove(x, y) == RowGestureDecision.Cancel) RowGestureDecision.Cancel
        else RowGestureDecision.Tap

    fun onLongPressTimeout(): Boolean = !cancelled

    fun cancel(): RowGestureDecision {
        cancelled = true
        return RowGestureDecision.Cancel
    }
}

private sealed interface RowWaitResult {
    data class Up(val change: PointerInputChange) : RowWaitResult

    data object Cancelled : RowWaitResult
}

// Handles mail-row tap, long-press, press indication and accessibility without
// consuming move events, so LazyColumn vertical scroll and edge back swipes
// continue uninterrupted while any horizontal drag beyond touch slop cancels.
@Composable
internal fun Modifier.mailRowGestures(
    interactionSource: MutableInteractionSource,
    indication: Indication?,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    role: Role? = null,
    onClick: () -> Unit,
): Modifier {
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongClick by rememberUpdatedState(onLongClick)
    val haptic = LocalHapticFeedback.current
    val hasLongClick = onLongClick != null
    val keyPress = remember(interactionSource) { arrayOfNulls<PressInteraction.Press>(1) }

    DisposableEffect(interactionSource) {
        onDispose {
            keyPress[0]?.let {
                keyPress[0] = null
                interactionSource.tryEmit(PressInteraction.Cancel(it))
            }
        }
    }

    return this.indication(interactionSource, indication)
        .semantics(mergeDescendants = true) {
            if (role != null) this.role = role
            onClick(label = null) {
                currentOnClick()
                true
            }
            if (hasLongClick) {
                onLongClick(label = onLongClickLabel) {
                    currentOnLongClick?.invoke()
                    true
                }
            }
        }
        .onKeyEvent { event ->
            when (event.key) {
                Key.DirectionCenter,
                Key.Enter,
                Key.NumPadEnter,
                Key.Spacebar ->
                    when (event.type) {
                        KeyEventType.KeyDown -> {
                            if (keyPress[0] == null) {
                                val press = PressInteraction.Press(Offset.Zero)
                                keyPress[0] = press
                                interactionSource.tryEmit(press)
                            }
                            true
                        }
                        KeyEventType.KeyUp -> {
                            val press = keyPress[0]
                            if (press != null) {
                                keyPress[0] = null
                                interactionSource.tryEmit(PressInteraction.Release(press))
                                currentOnClick()
                                true
                            } else {
                                false
                            }
                        }
                        else -> false
                    }
                else -> false
            }
        }
        .focusable(interactionSource = interactionSource)
        .pointerInput(interactionSource) {
            coroutineScope {
                awaitEachGesture {
                    val down =
                        awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Main)
                    down.consume()
                    val tracker =
                        RowGestureTracker(
                            originX = down.position.x,
                            originY = down.position.y,
                            touchSlop = viewConfiguration.touchSlop,
                        )
                    var emittedPress: PressInteraction.Press? = null
                    var gestureEnded = false
                    val pressJob = launch {
                        delay(TAP_INDICATION_DELAY_MS)
                        if (!gestureEnded) {
                            val press = PressInteraction.Press(down.position)
                            emittedPress = press
                            interactionSource.emit(press)
                        }
                    }

                    fun cancelPress() {
                        gestureEnded = true
                        pressJob.cancel()
                        emittedPress?.let {
                            emittedPress = null
                            interactionSource.tryEmit(PressInteraction.Cancel(it))
                        }
                    }

                    fun releasePress(quickTap: Boolean) {
                        gestureEnded = true
                        pressJob.cancel()
                        val press = emittedPress
                        emittedPress = null
                        if (press != null) {
                            interactionSource.tryEmit(PressInteraction.Release(press))
                        } else if (quickTap) {
                            val quick = PressInteraction.Press(down.position)
                            interactionSource.tryEmit(quick)
                            interactionSource.tryEmit(PressInteraction.Release(quick))
                        }
                    }

                    try {
                        val result =
                            if (currentOnLongClick != null) {
                                withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                    waitForRowUpOrCancellation(down.id, tracker)
                                }
                            } else {
                                waitForRowUpOrCancellation(down.id, tracker)
                            }
                        when (result) {
                            is RowWaitResult.Up -> {
                                result.change.consume()
                                releasePress(quickTap = true)
                                currentOnClick()
                            }
                            RowWaitResult.Cancelled -> {
                                cancelPress()
                            }
                            null -> {
                                val longPress = currentOnLongClick
                                if (longPress != null && tracker.onLongPressTimeout()) {
                                    releasePress(quickTap = false)
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    longPress()
                                    consumeUntilUp()
                                } else {
                                    cancelPress()
                                }
                            }
                        }
                    } finally {
                        cancelPress()
                    }
                }
            }
        }
}

private suspend fun AwaitPointerEventScope.waitForRowUpOrCancellation(
    downId: PointerId,
    tracker: RowGestureTracker,
): RowWaitResult {
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Main)
        if (event.changes.any { it.id != downId && it.pressed }) {
            tracker.cancel()
            return RowWaitResult.Cancelled
        }
        val pointer =
            event.changes.firstOrNull { it.id == downId }
                ?: run {
                    tracker.cancel()
                    return RowWaitResult.Cancelled
                }
        if (pointer.isConsumed || pointer.isOutOfBounds(size, extendedTouchPadding)) {
            tracker.cancel()
            return RowWaitResult.Cancelled
        }
        if (pointer.changedToUp()) {
            return if (
                tracker.onUp(pointer.position.x, pointer.position.y) == RowGestureDecision.Tap
            ) {
                RowWaitResult.Up(pointer)
            } else {
                RowWaitResult.Cancelled
            }
        }
        if (!pointer.pressed) {
            tracker.cancel()
            return RowWaitResult.Cancelled
        }
        if (tracker.onMove(pointer.position.x, pointer.position.y) == RowGestureDecision.Cancel) {
            return RowWaitResult.Cancelled
        }
        val finalEvent = awaitPointerEvent(PointerEventPass.Final)
        val finalPointer = finalEvent.changes.firstOrNull { it.id == downId }
        if (
            finalPointer == null ||
                finalPointer.isConsumed ||
                finalEvent.changes.any { it.id != downId && it.pressed }
        ) {
            tracker.cancel()
            return RowWaitResult.Cancelled
        }
    }
}

private suspend fun AwaitPointerEventScope.consumeUntilUp() {
    if (currentEvent.changes.none { it.pressed }) return
    do {
        val event = awaitPointerEvent(PointerEventPass.Main)
        event.changes.forEach { it.consume() }
    } while (event.changes.any { it.pressed })
}
