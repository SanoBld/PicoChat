package com.picochat.app.ui.theme

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

/** The field being typed in, so a touch anywhere else can close it. Its place is read at the moment of the touch. */
internal object FocusedField {
    var place: LayoutCoordinates? = null
}

/** Put on a text field, or on the box around it and its buttons: while it is focused, a touch outside it closes the keyboard and leaves the field. */
fun Modifier.leaveOnOutsideTouch(): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    var place by remember { mutableStateOf<LayoutCoordinates?>(null) }
    this
        .onFocusChanged {
            focused = it.hasFocus
            // The field may not move when it takes the focus: its place is already known
            if (it.hasFocus) FocusedField.place = place else if (FocusedField.place === place) FocusedField.place = null
        }
        .onGloballyPositioned {
            place = it
            if (focused) FocusedField.place = it
        }
}

/**
 * Put once on the root of the app: a touch outside the focused field (on a button, a card, empty space)
 * clears the focus and hides the keyboard, so it doesn't come back on its own later.
 * It only watches: the touch still reaches what was touched.
 */
fun Modifier.dismissFocusOnOutsideTouch(): Modifier = composed {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val b = FocusedField.place?.takeIf { it.isAttached }?.boundsInRoot() ?: return@awaitEachGesture
            if (!b.contains(down.position)) {
                keyboard?.hide()
                focus.clearFocus(force = true)
                FocusedField.place = null
            }
        }
    }
}

/**
 * Put once on the root of the app: when the keyboard closes (back gesture, app left, another window on top), the field
 * is left too. A field that keeps the focus makes Android bring the keyboard back by itself.
 */
@Composable
fun LeaveFieldWithKeyboard() {
    val focus = LocalFocusManager.current
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    LaunchedEffect(ime, density, focus) {
        var open = false
        snapshotFlow { ime.getBottom(density) > 0 }.collect { now ->
            if (open && !now) focus.clearFocus()
            open = now
        }
    }
}
