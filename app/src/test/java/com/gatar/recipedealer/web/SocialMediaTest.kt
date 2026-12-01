package com.gatar.recipedealer.web

import com.gatar.recipedealer.web.SocialMedia.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** URL shapes and subtitle formats of social videos (2026-12-01); the spoken text is made up. */
class SocialMediaTest {
    @Test
    fun platforms() {
        assertEquals(Platform.INSTAGRAM, SocialMedia.platform("https://www.instagram.com/reel/AbC123/?igsh=x"))
        assertEquals(Platform.FACEBOOK, SocialMedia.platform("https://www.facebook.com/reel/495786475881060/"))
        assertEquals(Platform.FACEBOOK, SocialMedia.platform("https://www.facebook.com/share/r/1AbC/"))
        assertEquals(Platform.FACEBOOK, SocialMedia.platform("https://fb.watch/abc/"))
        assertEquals(Platform.TIKTOK, SocialMedia.platform("https://www.tiktok.com/@cook/video/7448169436764212510"))
        assertEquals(Platform.TIKTOK, SocialMedia.platform("https://vm.tiktok.com/ZMabc/"))
        assertEquals(Platform.YOUTUBE, SocialMedia.platform("https://www.youtube.com/shorts/HduytF6T4e4"))
        assertEquals(Platform.YOUTUBE, SocialMedia.platform("https://m.youtube.com/watch?v=abc"))
        assertEquals(Platform.YOUTUBE, SocialMedia.platform("https://youtu.be/abc"))
        assertNull(SocialMedia.platform("https://www.youtube.com/@channel"))
        assertNull(SocialMedia.platform("https://notinstagram.com/reel/1"))
        assertNull(SocialMedia.platform("https://www.kwestiasmaku.com/przepis/x"))
    }

    @Test
    fun instagramLoadsWithL1AndTheCaptureKeepsThePostAddress() {
        assertEquals("https://www.instagram.com/reel/AbC/?l=1", SocialMedia.loadUrl("https://www.instagram.com/reel/AbC/"))
        assertEquals("https://www.instagram.com/reel/AbC/?igsh=x&l=1", SocialMedia.loadUrl("https://www.instagram.com/reel/AbC/?igsh=x"))
        assertEquals("https://www.instagram.com/reel/AbC/?l=1", SocialMedia.loadUrl("https://www.instagram.com/reel/AbC/?l=1"))
        assertEquals("https://www.facebook.com/reel/1/", SocialMedia.loadUrl("https://www.facebook.com/reel/1/"))

        assertEquals("https://www.instagram.com/reel/AbC/", SocialMedia.withoutLoadParam("https://www.instagram.com/reel/AbC/?l=1"))
        assertEquals("https://www.instagram.com/reel/AbC/?igsh=x", SocialMedia.withoutLoadParam("https://www.instagram.com/reel/AbC/?igsh=x&l=1"))
        assertEquals("https://www.instagram.com/reel/AbC/?a=b", SocialMedia.withoutLoadParam("https://www.instagram.com/reel/AbC/?l=1&a=b"))
        assertEquals("https://www.instagram.com/reel/AbC/?all=1", SocialMedia.withoutLoadParam("https://www.instagram.com/reel/AbC/?all=1"))
        assertNull(SocialMedia.withoutLoadParam(null))
    }

    @Test
    fun webVttBecomesPlainLines() {
        val vtt = "WEBVTT\n\n\n00:00:00.000 --> 00:00:01.980\nWhen you're hungry at night,\n\n" +
            "00:00:01.981 --> 00:00:06.101\nyou make <c>feta</c> pasta.\n\n2\n00:00:06.2 --> 00:00:07.0\nyou make <c>feta</c> pasta.\n"
        assertEquals("When you're hungry at night,\nyou make feta pasta.", SocialMedia.vttToText(vtt))
    }

    @Test
    fun youtubeJson3BecomesPlainLines() {
        val json = """{"wireMagic":"pb3","events":[{"tStartMs":0,"id":1},
            {"tStartMs":100,"segs":[{"utf8":"slice"},{"utf8":" two onions"}]},
            {"tStartMs":900,"aAppend":1,"segs":[{"utf8":"\n"}]},
            {"tStartMs":1000,"segs":[{"utf8":"fry them\nslowly"}]}]}"""
        assertEquals("slice two onions\nfry them slowly", SocialMedia.json3ToText(json))
        assertEquals("", SocialMedia.json3ToText("not json"))
    }

    @Test
    fun rawTextPutsTheTranscriptUnderItsHeading() {
        assertEquals("Caption", SocialMedia.rawText("Caption", null))
        assertEquals("Caption\n\n${SocialMedia.TRANSCRIPT_HEADING}\nsaid", SocialMedia.rawText("Caption", "said"))
        assertEquals("${SocialMedia.TRANSCRIPT_HEADING}\nsaid", SocialMedia.rawText(null, "said"))
        assertNull(SocialMedia.rawText(null, " "))
    }

    @Test
    fun titleSkipsLinksAndHashtags() {
        assertEquals("Onion Pasta", SocialCaption.title("Onion Pasta 🧅 #shorts #recipe"))
        assertEquals("Pasta night", SocialCaption.title("https://plantyou.com/one-pot\nPasta night #food"))
        assertNull(SocialCaption.title("https://plantyou.com/one-pot\n#shorts #recipe"))
    }
}
