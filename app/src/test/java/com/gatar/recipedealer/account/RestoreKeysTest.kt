package com.gatar.recipedealer.account

import com.gatar.recipedealer.settings.AppEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RestoreKeysTest {
    @Test
    fun userHandleNamesTheEnvironment() {
        assertEquals(AppEnvironment.PROD, RestoreKeys.environmentOf("recipedealer.com"))
        assertEquals(AppEnvironment.STAGE, RestoreKeys.environmentOf("stage.recipedealer.com"))
        assertNull(RestoreKeys.environmentOf("localhost"))
        assertNull(RestoreKeys.environmentOf(null))
    }
}
