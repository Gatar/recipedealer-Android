package com.gatar.recipedealer.settings

import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.ClientConfig
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The server's switch: a fresh answer is kept; without one the last answer counts, `true` when there never was one. */
class ClientSwitchesTest {
    private class Memory(
        override var socialVideoMedia: Boolean? = null,
        override var crashReports: Boolean? = null,
        override var feedback: Boolean? = null,
    ) : ClientSwitches.Store

    @Test fun aFreshAnswerIsUsedAndRemembered() = runTest {
        val store = Memory()
        assertFalse(ClientSwitches(store) { ApiResult.Ok(ClientConfig(socialVideoMedia = false)) }.socialVideoMedia())
        assertEquals(false, store.socialVideoMedia)
        assertTrue(ClientSwitches(store) { ApiResult.Ok(ClientConfig(socialVideoMedia = true)) }.socialVideoMedia())
        assertEquals(true, store.socialVideoMedia)
    }

    @Test fun withoutAnAnswerTheLastOneCounts() = runTest {
        val offline = ClientSwitches(Memory(false)) { ApiResult.Retry("offline") }
        assertFalse(offline.socialVideoMedia())
        val oldBackend = ClientSwitches(Memory(false)) { ApiResult.Failed(404, "no_route") }
        assertFalse(oldBackend.socialVideoMedia())
    }

    @Test fun neverAnsweredMeansOn() = runTest {
        assertTrue(ClientSwitches(Memory()) { ApiResult.Retry("offline") }.socialVideoMedia())
    }

    @Test fun theCrashReportSwitchIsRememberedAndAnOldBackendMeansOn() = runTest {
        val store = Memory()
        assertTrue(ClientSwitches(store) { ApiResult.Failed(404, "no_route") }.crashReportsCached)
        assertFalse(ClientSwitches(store) { ApiResult.Ok(ClientConfig(crashReports = false)) }.crashReports())
        assertFalse(ClientSwitches(store) { ApiResult.Retry("offline") }.crashReportsCached)
        // an answer read for the social video switch keeps the crash switch current too
        assertTrue(ClientSwitches(store) { ApiResult.Ok(ClientConfig(crashReports = true)) }.socialVideoMedia())
        assertEquals(true, store.crashReports)
    }

    @Test fun feedbackIsOffUntilTheServerSaysOn() = runTest {
        val store = Memory()
        assertFalse(ClientSwitches(store) { ApiResult.Retry("offline") }.feedback())
        assertFalse(ClientSwitches(store) { ApiResult.Ok(ClientConfig()) }.feedback())
        assertTrue(ClientSwitches(store) { ApiResult.Ok(ClientConfig(feedback = true)) }.feedback())
        // remembered offline, and an answer read for another switch keeps it current
        assertTrue(ClientSwitches(store) { ApiResult.Retry("offline") }.feedbackCached)
        ClientSwitches(store) { ApiResult.Ok(ClientConfig(feedback = false)) }.crashReports()
        assertEquals(false, store.feedback)
    }

    @Test fun aSlowServerDoesNotHoldTheCapture() = runTest {
        val slow = ClientSwitches(Memory(false), timeoutMs = 100) { awaitCancellation() }
        assertFalse(slow.socialVideoMedia())
    }
}
