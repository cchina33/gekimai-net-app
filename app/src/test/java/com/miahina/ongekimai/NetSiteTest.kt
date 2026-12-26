package com.miahina.ongekimai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetSiteTest {
    @Test
    fun fromModeId_mapsAllSitesAndDefaultsToOngeki() {
        assertEquals(NetSite.ONGEKI, NetSite.fromModeId(0))
        assertEquals(NetSite.MAIMAI, NetSite.fromModeId(1))
        assertEquals(NetSite.CHUNITHM, NetSite.fromModeId(2))
        assertEquals(NetSite.ONGEKI, NetSite.fromModeId(99))
        assertEquals(NetSite.ONGEKI, NetSite.fromModeId(-1))
    }

    @Test
    fun fromUrl_detectsValidSitesAndRejectsSpoofedHosts() {
        assertEquals(NetSite.ONGEKI, NetSite.fromUrl("https://ongeki-net.com/ongeki-mobile/record/playlog/"))
        assertEquals(NetSite.MAIMAI, NetSite.fromUrl("https://maimaidx.jp/maimai-mobile/home/"))
        assertEquals(NetSite.CHUNITHM, NetSite.fromUrl("https://new.chunithm-net.com/chuni-mobile/html/mobile/record/playlog"))
        assertEquals(NetSite.CHUNITHM, NetSite.fromUrl("https://chunithm-net.com/"))

        assertNull(NetSite.fromUrl("https://evil.com/?ongeki-net.com"))
        assertNull(NetSite.fromUrl("https://fake-chunithm-net.com/"))
        assertNull(NetSite.fromUrl("https://evil.maimaidx.jp.attacker.example/"))
        assertNull(NetSite.fromUrl("javascript:alert(1)"))
        assertNull(NetSite.fromUrl(null))
        assertNull(NetSite.fromUrl(""))
    }

    @Test
    fun isTrustedSegaDomain_requiresHttpsAndStrictSuffix() {
        assertTrue(NetSite.isTrustedSegaDomain("https://ongeki-net.com/ongeki-mobile/"))
        assertTrue(NetSite.isTrustedSegaDomain("https://maimaidx.jp/maimai-mobile/"))
        assertTrue(NetSite.isTrustedSegaDomain("https://new.chunithm-net.com/"))
        assertTrue(NetSite.isTrustedSegaDomain("https://lng-tgk-aime-gw.am-all.net/common_auth/login"))
        assertTrue(NetSite.isTrustedSegaDomain("https://gw.sega.jp/"))
        assertTrue(NetSite.isTrustedSegaDomain("https://auth.sega-id.com/"))

        assertFalse(NetSite.isTrustedSegaDomain("http://new.chunithm-net.com/"))
        assertFalse(NetSite.isTrustedSegaDomain("https://evil.com/?sega-id.com"))
        assertFalse(NetSite.isTrustedSegaDomain("https://fake-chunithm-net.com/"))
    }

    @Test
    fun isAutoLoginAllowed_matchesExpectedHosts() {
        assertTrue(NetSite.isAutoLoginAllowed("https://new.chunithm-net.com/"))
        assertTrue(NetSite.isAutoLoginAllowed("https://ongeki-net.com/ongeki-mobile/"))
        assertTrue(NetSite.isAutoLoginAllowed("https://maimaidx.jp/maimai-mobile/"))
        assertTrue(NetSite.isAutoLoginAllowed("https://lng-tgk-aime-gw.am-all.net/common_auth/login"))
        assertTrue(NetSite.isAutoLoginAllowed("https://gw.sega.jp/login"))

        assertFalse(NetSite.isAutoLoginAllowed("http://ongeki-net.com/"))
        assertFalse(NetSite.isAutoLoginAllowed("https://evil.example/?new.chunithm-net.com"))
        assertFalse(NetSite.isAutoLoginAllowed("https://sega-id.com.evil.example/"))
    }
}
