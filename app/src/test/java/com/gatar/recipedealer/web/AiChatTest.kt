package com.gatar.recipedealer.web

import com.gatar.recipedealer.web.AiChat.Turn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiChatTest {
    @Test fun chatHosts() {
        assertTrue(AiChat.isChat("https://chatgpt.com/share/6b0eaf19-eb94"))
        assertTrue(AiChat.isChat("https://gemini.google.com/share/abc"))
        assertTrue(AiChat.isChat("https://g.co/gemini/share/abc"))
        assertTrue(AiChat.isChat("https://share.gemini.google/4LalFFu4sWEX"))
        assertTrue(AiChat.isChat("https://claude.ai/share/abc"))
        assertTrue(AiChat.isChat("https://www.perplexity.ai/search/abc"))
        assertFalse(AiChat.isChat("https://www.kwestiasmaku.com/przepis/x"))
        assertFalse(AiChat.isChat("https://notchatgpt.com/share/x"))
        assertFalse(AiChat.isChat(null))
    }

    @Test fun turnsAreMarkedWithRolesInOrder() {
        val text = AiChat.format(listOf(Turn("user", "Rosół?"), Turn("assistant", "Wersja 1\n- kurczak"),
            Turn("user", "Więcej grzybów"), Turn("assistant", "  Wersja 2  ")))
        assertEquals("User:\nRosół?\n\nAssistant:\nWersja 1\n- kurczak\n\nUser:\nWięcej grzybów\n\nAssistant:\nWersja 2", text)
    }

    @Test fun withoutBothRolesThereIsNoConversation() {
        assertNull(AiChat.format(listOf(Turn("assistant", "Przepis"))))
        assertNull(AiChat.format(listOf(Turn("user", "?"), Turn("assistant", " "))))
        assertNull(AiChat.format(emptyList()))
    }

    @Test fun moreThanOneQuestionMayHoldDrafts() {
        assertFalse(AiChat.hasDrafts(listOf(Turn("user", "a"), Turn("assistant", "b"))))
        assertTrue(AiChat.hasDrafts(listOf(Turn("user", "a"), Turn("assistant", "b"), Turn("user", "c"))))
    }

    @Test fun parsesTheEvaluateJavascriptResult() {
        val raw = "\"[{\\\"role\\\":\\\"user\\\",\\\"text\\\":\\\"Hej\\\\nty\\\"},{\\\"role\\\":\\\"assistant\\\",\\\"text\\\":\\\"Ok\\\"}]\""
        assertEquals(listOf(Turn("user", "Hej\nty"), Turn("assistant", "Ok")), AiChat.parse(raw))
        assertEquals(emptyList<Turn>(), AiChat.parse("null"))
        assertEquals(emptyList<Turn>(), AiChat.parse(null))
    }
}
