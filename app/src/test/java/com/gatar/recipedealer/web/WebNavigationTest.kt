package com.gatar.recipedealer.web

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebNavigationTest {
    @Test fun webPagesAreFollowed() {
        assertTrue(PageController.isWebNavigation("https://www.instagram.com/reel/DPmgrUUASpN/"))
        assertTrue(PageController.isWebNavigation("HTTP://example.com"))
        assertTrue(PageController.isWebNavigation("about:blank"))
        assertTrue(PageController.isWebNavigation("data:text/html,<p>x</p>"))
    }

    @Test fun appDeepLinksAreNotFollowed() {
        assertFalse(PageController.isWebNavigation("instagram://reels_share/?shortcode=DPmgrUUASpN&dl_source=rb"))
        assertFalse(PageController.isWebNavigation("fb://fullscreen_video/495786475881060?loop=false"))
        assertFalse(PageController.isWebNavigation("intent://reel/1#Intent;scheme=fb;package=com.facebook.katana;end"))
        assertFalse(PageController.isWebNavigation("market://details?id=com.instagram.android"))
    }
}
