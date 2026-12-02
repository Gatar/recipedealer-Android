package com.gatar.recipedealer.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NormalizeUrlTest {
    @Test
    fun keepsFullAddress() = assertEquals("https://kwestiasmaku.com/a?b=1", normalizeUrl("  https://kwestiasmaku.com/a?b=1 "))

    @Test
    fun addsHttpsToBareHost() = assertEquals("https://kwestiasmaku.com/przepis", normalizeUrl("kwestiasmaku.com/przepis"))

    @Test
    fun rejectsTextAndHostsWithoutDot() {
        assertNull(normalizeUrl("pierogi ruskie"))
        assertNull(normalizeUrl("localhost"))
        assertNull(normalizeUrl(""))
    }
}
