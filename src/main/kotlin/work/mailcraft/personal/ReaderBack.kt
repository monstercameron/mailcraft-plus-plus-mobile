// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import kotlin.math.abs

// Android owns edges with system gesture insets. On button-navigation
// devices, accept a deliberate inward swipe only from an unreserved edge.
@Composable
internal fun Modifier.readerBackSwipe(onBack: () -> Unit): Modifier {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val gestures = WindowInsets.systemGestures
    val ime = WindowInsets.ime
    val keyboard = LocalSoftwareKeyboardController.current
    val back by rememberUpdatedState(onBack)
    return pointerInput(gestures, density, direction, keyboard) {
        val edge = 20.dp.toPx()
        val threshold = 72.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val sign =
                when {
                    down.position.x <= edge && gestures.getLeft(density, direction) == 0 -> 1f
                    down.position.x >= size.width - edge &&
                        gestures.getRight(density, direction) == 0 -> -1f
                    else -> return@awaitEachGesture
                }
            var claimed = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pointer = event.changes.singleOrNull() ?: break
                if (pointer.id != down.id || pointer.isConsumed) break
                val delta = pointer.position - down.position
                val inward = delta.x * sign
                if (!claimed) {
                    if (abs(delta.y) > viewConfiguration.touchSlop && abs(delta.y) >= inward) break
                    if (inward < -viewConfiguration.touchSlop) break
                    if (inward > viewConfiguration.touchSlop && inward > abs(delta.y) * 1.5f)
                        claimed = true
                }
                val released = pointer.changedToUp()
                if (claimed) pointer.consume()
                if (!pointer.pressed) {
                    if (
                        claimed && released && inward >= threshold && inward > abs(delta.y) * 1.5f
                    ) {
                        if (ime.getBottom(density) > 0) keyboard?.hide() else back()
                    }
                    break
                }
            }
        }
    }
}
