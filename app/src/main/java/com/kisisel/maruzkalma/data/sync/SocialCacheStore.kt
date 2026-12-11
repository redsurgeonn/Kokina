package com.kisisel.maruzkalma.data.sync

import android.content.Context
import com.kisisel.maruzkalma.domain.sync.SocialCacheState
import com.kisisel.maruzkalma.domain.sync.SocialJsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Room şemasına dokunmadan profil, arkadaş listesi, shared_items ve shared_completions
 * önbelleğini hafif yerel JSON dosyasında saklar (sıfır Room migration).
 */
class SocialCacheStore(context: Context) {
    private val cacheFile = File(context.applicationContext.filesDir, "kokina_social_cache.json")
    private val tempFile = File(context.applicationContext.filesDir, "kokina_social_cache.json.tmp")

    fun readSync(): SocialCacheState {
        return runCatching {
            if (!cacheFile.exists()) return SocialCacheState()
            SocialJsonParser.decodeCache(cacheFile.readText(Charsets.UTF_8))
        }.getOrDefault(SocialCacheState())
    }

    suspend fun write(state: SocialCacheState) = withContext(Dispatchers.IO) {
        runCatching {
            val encoded = SocialJsonParser.encodeCache(state)
            tempFile.writeText(encoded, Charsets.UTF_8)
            if (!tempFile.renameTo(cacheFile)) {
                cacheFile.writeText(encoded, Charsets.UTF_8)
                tempFile.delete()
            }
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        runCatching {
            cacheFile.delete()
            tempFile.delete()
        }
    }
}
