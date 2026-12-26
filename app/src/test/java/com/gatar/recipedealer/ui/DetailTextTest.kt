package com.gatar.recipedealer.ui

import androidx.compose.material3.Typography
import com.gatar.recipedealer.settings.DetailTextSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class DetailTextTest {
    @Test fun `sizes stop at both ends`() {
        assertEquals(DetailTextSize.NORMAL, DetailTextSize.NORMAL.step(-1))
        assertEquals(DetailTextSize.LARGE, DetailTextSize.NORMAL.step(1))
        assertEquals(DetailTextSize.LARGEST, DetailTextSize.LARGE.step(1))
        assertEquals(DetailTextSize.LARGEST, DetailTextSize.LARGEST.step(1))
    }

    @Test fun `small finger movements do nothing, a long pinch gives more steps`() {
        val steps = PinchSteps()
        assertEquals(listOf(0, 0, 0), listOf(1.05f, 0.95f, 1.1f).map(steps::add))
        assertEquals(2, PinchSteps().let { p -> List(20) { p.add(1.03f) }.sum() })
        assertEquals(-2, PinchSteps().let { p -> List(20) { p.add(1 / 1.03f) }.sum() })
    }

    @Test fun `the normal size keeps the typography, headings grow less than the text`() {
        val base = Typography()
        assertSame(base, base.scaledFor(DetailTextSize.NORMAL))
        val largest = base.scaledFor(DetailTextSize.LARGEST)
        assertEquals(24f, largest.bodyLarge.fontSize.value, 0.01f)
        assertEquals(36f, largest.bodyLarge.lineHeight.value, 0.01f)
        assertEquals(30f, largest.headlineSmall.fontSize.value, 0.01f)
    }
}
