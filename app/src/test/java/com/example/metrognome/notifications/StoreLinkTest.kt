package com.example.metrognome.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StoreLinkTest {

    @Test
    fun aPlayStorePageBecomesItsMarketForm() {
        assertEquals(
            "market://details?id=com.jwl.faith",
            StoreLink.marketUriOf("https://play.google.com/store/apps/details?id=com.jwl.faith"),
        )
    }

    @Test
    fun theReferrerIsCarriedThrough() {
        val link = "https://play.google.com/store/apps/details?id=com.jwl.faith" +
            "&referrer=utm_source%3Dmetrognome%26utm_medium%3Dpush"
        assertEquals(
            "market://details?id=com.jwl.faith&referrer=utm_source%3Dmetrognome%26utm_medium%3Dpush",
            StoreLink.marketUriOf(link),
        )
    }

    @Test
    fun aMarketLinkIsAccepted() {
        assertEquals(
            "market://details?id=com.jwl.faith",
            StoreLink.marketUriOf("  market://details?id=com.jwl.faith "),
        )
    }

    @Test
    fun theWebFormRoundTrips() {
        assertEquals(
            "https://play.google.com/store/apps/details?id=com.jwl.faith&hl=en",
            StoreLink.webUriOf("market://details?id=com.jwl.faith&hl=en"),
        )
    }

    @Test
    fun anythingElseIsRefused() {
        listOf(
            null,
            "",
            "https://example.com/store/apps/details?id=com.jwl.faith",
            "https://play.google.com.evil.com/store/apps/details?id=com.jwl.faith",
            "https://evil.com@play.google.com/store/apps/details?id=com.jwl.faith",
            "https://play.google.com:8443/store/apps/details?id=com.jwl.faith",
            "http://play.google.com/store/apps/details?id=com.jwl.faith",
            "https://play.google.com/store/apps/dev?id=123",
            "https://play.google.com/store/apps/details",
            "https://play.google.com/store/apps/details?id=",
            "https://play.google.com/store/apps/details?id=faith",
            "https://play.google.com/store/apps/details?id=com.jwl.faith%26x",
            "market://search?q=metronome",
            "javascript:alert(1)",
            "not a url at all",
        ).forEach { assertNull(it, StoreLink.marketUriOf(it)) }
    }
}
