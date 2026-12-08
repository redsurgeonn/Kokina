package com.kisisel.maruzkalma.domain.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class UpdateCacheState(
    val lastUpdateCheckMillis: Long = 0L,
    val latestReleaseTag: String = "",
    val latestReleaseUrl: String = "",
    val lastNotifiedReleaseTag: String = "",
    val releaseEtag: String = ""
)

object UpdateCacheCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(state: UpdateCacheState): String = json.encodeToString(state)

    fun decode(raw: String?): UpdateCacheState {
        if (raw.isNullOrBlank()) return UpdateCacheState()
        return runCatching { json.decodeFromString<UpdateCacheState>(raw) }
            .getOrDefault(UpdateCacheState())
    }
}

object VersionComparator {
    fun parseParts(rawVersion: String): List<Int> {
        val cleaned = rawVersion
            .trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()

        if (cleaned.isEmpty()) return listOf(0)
        return cleaned.split('.').map { part ->
            part.filter(Char::isDigit).toIntOrNull() ?: 0
        }
    }

    fun compare(versionA: String, versionB: String): Int {
        val partsA = parseParts(versionA)
        val partsB = parseParts(versionB)
        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val a = partsA.getOrElse(i) { 0 }
            val b = partsB.getOrElse(i) { 0 }
            if (a != b) return a.compareTo(b)
        }
        return 0
    }

    fun isNewer(candidateTag: String, currentVersion: String): Boolean {
        if (candidateTag.isBlank()) return false
        return compare(candidateTag, currentVersion) > 0
    }
}
