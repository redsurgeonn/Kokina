package com.kisisel.maruzkalma.domain.sync

/**
 * RLS korumalı istemci Supabase proje sabitleri.
 * KRİTİK: `PUBLISHABLE_KEY` yalnızca `apikey` HTTP başlığı ve WebSocket `?apikey=` sorgusunda
 * kullanılır; `Authorization: Bearer` başlığına yalnızca giriş sonrası dönen JWT `access_token` konur.
 */
object SupabaseConstants {
    const val PROJECT_URL = "https://ejyhrrusyottzmakiibc.supabase.co"
    const val PUBLISHABLE_KEY = "sb_publishable_mggbz-s5Z6YyCT5oFPcA5g_ZDvBR7Zj"
}
