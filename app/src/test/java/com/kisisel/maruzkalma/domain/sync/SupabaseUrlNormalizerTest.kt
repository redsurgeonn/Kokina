package com.kisisel.maruzkalma.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Test

class SupabaseUrlNormalizerTest {

    @Test
    fun `strips trailing slashes and rest v1 path`() {
        assertEquals(
            "https://abc123.supabase.co",
            SupabaseUrlNormalizer.normalizeRootUrl("https://abc123.supabase.co/rest/v1/")
        )
        assertEquals(
            "https://abc123.supabase.co",
            SupabaseUrlNormalizer.normalizeRootUrl("https://abc123.supabase.co/rest/v1")
        )
        assertEquals(
            "https://abc123.supabase.co",
            SupabaseUrlNormalizer.normalizeRootUrl("https://abc123.supabase.co///")
        )
    }

    @Test
    fun `adds https scheme when omitted and builds realtime websocket url`() {
        assertEquals(
            "https://myproj.supabase.co",
            SupabaseUrlNormalizer.normalizeRootUrl("myproj.supabase.co/rest/v1/")
        )
        assertEquals(
            "wss://myproj.supabase.co/realtime/v1/websocket?apikey=sb_publishable_test123&vsn=1.0.0",
            SupabaseUrlNormalizer.toRealtimeWebSocketUrl(
                "https://myproj.supabase.co/rest/v1/",
                "sb_publishable_test123"
            )
        )
    }
}
