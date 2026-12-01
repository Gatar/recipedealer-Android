package com.gatar.recipedealer.capture

import com.gatar.recipedealer.model.ClientInfo
import com.gatar.recipedealer.model.Raw
import com.gatar.recipedealer.model.SourceType
import com.gatar.recipedealer.model.WebRaw
import com.gatar.recipedealer.share.Route
import com.gatar.recipedealer.share.ShareRequest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Social-video captures only the server can structure are sent regardless of the auto-send setting. */
class ResultNotifierTest {
    private fun capture(url: String, text: String?, type: SourceType = SourceType.WEB, readable: String? = null) = CaptureBuilder.build(
        ShareRequest(captureId = "3f6c1a52-8a0e-4c5e-9a43-2a1f0d6b7c11", capturedAt = "2026-12-01T10:00:00Z",
            action = "android.intent.action.SEND", mimeType = "text/plain", text = url, subject = null, title = null,
            referrer = null, files = emptyList()),
        Route(type, url, emptyList(), emptyList()), Extraction(raw = Raw(text = text, web = readable?.let { WebRaw(readableText = it) })), ClientInfo("test", 36, "test"))

    @Test fun socialVideoWithOnlyTextSendsItself() {
        assertTrue(ResultNotifier.sendsItself(capture("https://www.tiktok.com/@a/video/1", "Caption")))
        assertTrue(ResultNotifier.sendsItself(capture("https://www.instagram.com/reel/abc/", "Caption")))
    }

    @Test fun otherCapturesWaitForTheUser() {
        assertFalse(ResultNotifier.sendsItself(capture("https://www.tiktok.com/@a/video/1", null)))
        assertFalse(ResultNotifier.sendsItself(capture("https://www.kwestiasmaku.com/przepis/x", "Text")))
        val structured = capture("https://www.instagram.com/reel/abc/", "Caption")
        assertFalse(ResultNotifier.sendsItself(
            structured.copy(completeness = structured.completeness.copy(hasIngredients = true, hasSteps = true))))
    }

    @Test fun aiChatConversationSendsItself() {
        val chat = capture("https://chatgpt.com/share/abc", null, readable = "User:\nRosół?\n\nAssistant:\nPrzepis")
        assertTrue(ResultNotifier.isUsable(chat))
        assertTrue(ResultNotifier.sendsItself(chat))
        assertFalse(ResultNotifier.sendsItself(capture("https://chatgpt.com/share/abc", null)))
        assertFalse(ResultNotifier.sendsItself(capture("https://www.kwestiasmaku.com/przepis/x", null, readable = "Tekst")))
    }
}
