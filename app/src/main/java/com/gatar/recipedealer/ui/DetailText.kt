package com.gatar.recipedealer.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.material3.Typography
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import com.gatar.recipedealer.settings.DetailTextSize

/**
 * The typography of the recipe cards in [size]. The text styles are scaled, not the density's `fontScale`: a replaced
 * density would lose Android 14's non-linear scaling for people who also enlarged the system font. Headings grow half
 * as much as the text, so a long title still fits a phone.
 */
internal fun Typography.scaledFor(size: DetailTextSize): Typography {
    if (size == DetailTextSize.NORMAL) return this
    fun TextStyle.by(factor: Float) = copy(fontSize = fontSize * factor, lineHeight = lineHeight * factor)
    fun TextStyle.text() = by(size.scale)
    fun TextStyle.heading() = by(1 + (size.scale - 1) / 2)
    return copy(
        headlineLarge = headlineLarge.heading(), headlineMedium = headlineMedium.heading(), headlineSmall = headlineSmall.heading(),
        titleLarge = titleLarge.heading(), titleMedium = titleMedium.text(), titleSmall = titleSmall.text(),
        bodyLarge = bodyLarge.text(), bodyMedium = bodyMedium.text(), bodySmall = bodySmall.text(),
        labelLarge = labelLarge.text(), labelMedium = labelMedium.text(), labelSmall = labelSmall.text(),
    )
}

/** Turns the zoom of a pinch into whole steps: +1 per [STEP] apart, -1 per [STEP] together; a long pinch gives more. */
internal class PinchSteps {
    private var zoom = 1f

    fun add(change: Float): Int {
        zoom *= change
        return when {
            zoom >= STEP -> { zoom = 1f; 1 }
            zoom <= 1 / STEP -> { zoom = 1f; -1 }
            else -> 0
        }
    }

    companion object { const val STEP = 1.3f }
}

/**
 * Two fingers: [onStep] with +1 / -1 and the y between the fingers. Works in the initial pass and consumes only the
 * events with two or more fingers, so scrolling and taps with one finger stay as they are and nothing scrolls
 * during a pinch. The first [onStep] is kept (a new one would cut a running pinch): read changing state inside it.
 */
internal fun Modifier.pinchSteps(onStep: (step: Int, y: Float) -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val steps = PinchSteps()
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } >= 2) {
                val step = steps.add(event.calculateZoom())
                if (step != 0) onStep(step, event.calculateCentroid().y)
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}
