package com.gatar.recipedealer.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Metadata shapes seen on public Instagram / Facebook reels (2026-11-30); the recipe text is made up. */
class SocialCaptionTest {
    private val caption = "Pancakes 🔥\n\nIngredients:\n-200 g flour\n-2 eggs\n\nInstructions:\n1. Mix.\n2. Fry. Enjoy! 🫡"

    @Test fun socialHosts() {
        assertTrue(SocialCaption.isSocialPost("https://www.instagram.com/reel/AbC123/"))
        assertTrue(SocialCaption.isSocialPost("https://instagram.com/p/AbC123/?igsh=x"))
        assertTrue(SocialCaption.isSocialPost("https://www.facebook.com/reel/495786475881060/"))
        assertTrue(SocialCaption.isSocialPost("https://m.facebook.com/somepage/videos/123/"))
        assertTrue(SocialCaption.isSocialPost("https://fb.watch/abc/"))
        assertFalse(SocialCaption.isSocialPost("https://www.kwestiasmaku.com/przepis/nalesniki"))
        assertFalse(SocialCaption.isSocialPost("https://notinstagram.com/reel/1"))
        assertFalse(SocialCaption.isSocialPost(null))
    }

    @Test fun instagramTitleWrapping() {
        assertEquals(caption, SocialCaption.clean("Jane Cook on Instagram: \"$caption\""))
    }

    @Test fun instagramDescriptionWrapping() {
        assertEquals(caption, SocialCaption.clean("1M likes, 20K comments - janecook on October 9, 2025: \"$caption\". "))
        assertEquals(caption, SocialCaption.clean("3,605 likes, 13 comments - janecook on November 19, 2026: \"$caption\""))
        // phones (2026-12-01): an en dash instead of "on"
        assertEquals(caption, SocialCaption.clean("1,060 likes, 20 comments - sprytne.patenty – January 22, 2026: \"$caption\""))
    }

    @Test fun facebookWrapping() {
        assertEquals(caption, SocialCaption.clean("$caption | Jane's Kitchen | Facebook"))
        assertEquals(caption, SocialCaption.clean("417K views · 997 reactions | $caption | Jane's Kitchen"))
        assertEquals(caption, SocialCaption.clean("$caption | Facebook"))
    }

    @Test fun bestPicksTheLongestCaptionAndSkipsTeasers() {
        val cut = caption.take(30) + "..."
        assertEquals(caption, SocialCaption.best(listOf("Instagram", cut, "Jane Cook on Instagram: \"$caption\"")))
        assertNull(SocialCaption.best(listOf("Instagram", "Jane's Kitchen Reels", "")))
        assertNull(SocialCaption.best(emptyList()))
    }

    @Test fun bulletsAreRemovedFromLineStartsOnly() {
        assertEquals("Ingredients:\n200 g flour\n2 eggs\n2-3 zucchini\n1. Mix.",
            SocialCaption.withoutBullets("Ingredients:\n-200 g flour\n • 2 eggs\n2-3 zucchini\n1. Mix."))
        assertEquals("---", SocialCaption.withoutBullets("---"))
    }

    @Test fun titleIsTheFirstLineWithoutTrailingEmojiAndPunctuation() {
        assertEquals("Pancakes", SocialCaption.title(caption))
        assertEquals("Scarpaccia", SocialCaption.title("Scarpaccia !\n\nTo toskański wypiek"))
        assertEquals("Ciasto (bez jajek)", SocialCaption.title("\n  Ciasto (bez jajek) 🍰\nreszta"))
        assertEquals("Pancakes", SocialCaption.title("🔥🔥🔥\nPancakes"))
        val long = "Very long first line " + "word ".repeat(30)
        assertTrue(SocialCaption.title(long)!!.endsWith("…"))
        assertTrue(SocialCaption.title(long)!!.length <= 81)
    }
}
