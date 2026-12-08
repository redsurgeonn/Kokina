package com.kisisel.maruzkalma.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.ProtocolException
import java.net.URL

class GitHubGistSyncClient {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchGistContent(
        token: String,
        gistId: String
    ): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = openConnection("https://api.github.com/gists/${gistId.trim()}", "GET", token)
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    val err = readStream(conn.errorStream)
                    error("Gist okunamadı (HTTP $code): ${err.take(120)}")
                }
                val body = readStream(conn.inputStream)
                val root = json.parseToJsonElement(body).jsonObject
                val files = root["files"]?.jsonObject ?: return@runCatching null
                val syncFile = files[SYNC_FILE_NAME]?.jsonObject ?: return@runCatching null
                syncFile["content"]?.jsonPrimitive?.content
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun createPrivateGist(
        token: String,
        contentJson: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val requestBody = buildJsonObject {
                put("description", "Kokina Offline-First Sync")
                put("public", false)
                put(
                    "files",
                    buildJsonObject {
                        put(
                            SYNC_FILE_NAME,
                            buildJsonObject {
                                put("content", JsonPrimitive(contentJson))
                            }
                        )
                    }
                )
            }.toString()

            val conn = openConnection("https://api.github.com/gists", "POST", token)
            try {
                conn.doOutput = true
                conn.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(requestBody) }

                val code = conn.responseCode
                if (code !in 200..299) {
                    val err = readStream(conn.errorStream)
                    error("Gizli Gist oluşturulamadı (HTTP $code): ${err.take(120)}")
                }
                val body = readStream(conn.inputStream)
                val root: JsonObject = json.parseToJsonElement(body).jsonObject
                root["id"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    ?: error("Gist ID yanıtı alınamadı.")
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun updateGistContent(
        token: String,
        gistId: String,
        contentJson: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val requestBody = buildJsonObject {
                put(
                    "files",
                    buildJsonObject {
                        put(
                            SYNC_FILE_NAME,
                            buildJsonObject {
                                put("content", JsonPrimitive(contentJson))
                            }
                        )
                    }
                )
            }.toString()

            val conn = openConnection("https://api.github.com/gists/${gistId.trim()}", "PATCH", token)
            try {
                conn.doOutput = true
                conn.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(requestBody) }

                val code = conn.responseCode
                if (code !in 200..299) {
                    val err = readStream(conn.errorStream)
                    error("Gist güncellenemedi (HTTP $code): ${err.take(120)}")
                }
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun openConnection(urlStr: String, method: String, token: String): HttpURLConnection {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Authorization", "Bearer ${token.trim()}")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("User-Agent", "Kokina-Android")
        }
        try {
            conn.requestMethod = method
        } catch (_: ProtocolException) {
            conn.requestMethod = "POST"
            conn.setRequestProperty("X-HTTP-Method-Override", method)
        }
        return conn
    }

    private fun readStream(stream: java.io.InputStream?): String {
        if (stream == null) return ""
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    companion object {
        const val SYNC_FILE_NAME = "kokina-sync.json"
    }
}
