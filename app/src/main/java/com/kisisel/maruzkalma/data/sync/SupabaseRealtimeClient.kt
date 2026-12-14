package com.kisisel.maruzkalma.data.sync

import com.kisisel.maruzkalma.domain.sync.RealtimeConnectionState
import com.kisisel.maruzkalma.domain.sync.SupabaseCodec
import com.kisisel.maruzkalma.domain.sync.SupabaseSyncEnvelope
import com.kisisel.maruzkalma.domain.sync.SupabaseUrlNormalizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Yalnızca uygulama ön plandayken (`ON_RESUME` -> `ON_PAUSE`) çalışan minimum pil tüketimli
 * Supabase Realtime WebSocket istemcisi. Arka planda sıfır soket tutar.
 */
class SupabaseRealtimeClient(
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(BackgroundSyncDispatcher.createOkHttpDispatcher())
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + BackgroundSyncDispatcher.dispatcher)
    private val refCounter = AtomicLong(1L)

    private val _connectionState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
    val connectionState: StateFlow<RealtimeConnectionState> = _connectionState.asStateFlow()

    @Volatile
    private var activeSocket: WebSocket? = null
    private var heartbeatJob: Job? = null

    fun connect(
        rawRootUrl: String,
        publishableKey: String,
        accessToken: String,
        userId: String,
        localDeviceId: String,
        onRemoteEnvelope: (SupabaseSyncEnvelope) -> Unit,
        onSocialTableChanged: (String) -> Unit = {}
    ) {
        disconnect()
        val wsUrl = SupabaseUrlNormalizer.toRealtimeWebSocketUrl(rawRootUrl, publishableKey)
        if (wsUrl.isBlank() || accessToken.isBlank() || userId.isBlank()) return

        _connectionState.value = RealtimeConnectionState.CONNECTING

        val request = Request.Builder()
            .url(wsUrl)
            .build()

        activeSocket = okHttpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    _connectionState.value = RealtimeConnectionState.CONNECTED
                    webSocket.send(buildPhxJoinMessage(userId = userId, accessToken = accessToken))
                    webSocket.send(buildSocialPhxJoinMessage(accessToken = accessToken))
                    startHeartbeat(webSocket)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleIncomingMessage(
                        raw = text,
                        localDeviceId = localDeviceId,
                        onRemoteEnvelope = onRemoteEnvelope,
                        onSocialTableChanged = onSocialTableChanged
                    )
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    stopHeartbeat()
                    _connectionState.value = RealtimeConnectionState.DISCONNECTED
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    stopHeartbeat()
                    _connectionState.value = RealtimeConnectionState.DISCONNECTED
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    stopHeartbeat()
                    _connectionState.value = RealtimeConnectionState.DISCONNECTED
                }
            }
        )
    }

    fun disconnect() {
        stopHeartbeat()
        runCatching { activeSocket?.close(1000, "App backgrounded") }
        activeSocket = null
        _connectionState.value = RealtimeConnectionState.DISCONNECTED
    }

    private fun startHeartbeat(socket: WebSocket) {
        stopHeartbeat()
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(25_000L)
                val ref = refCounter.incrementAndGet().toString()
                val msg = buildJsonObject {
                    put("topic", "phoenix")
                    put("event", "heartbeat")
                    put("payload", buildJsonObject {})
                    put("ref", ref)
                }.toString()
                val sent = runCatching { socket.send(msg) }.getOrDefault(false)
                if (!sent) break
            }
        }
    }

    private fun stopHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = null
    }

    private fun buildPhxJoinMessage(userId: String, accessToken: String): String {
        val ref = refCounter.incrementAndGet().toString()
        val changeFilter = buildJsonObject {
            put("event", "*")
            put("schema", "public")
            put("table", "kokina_sync")
            put("filter", "user_id=eq.$userId")
        }
        return buildJsonObject {
            put("topic", "realtime:public:kokina_sync")
            put("event", "phx_join")
            put(
                "payload",
                buildJsonObject {
                    put(
                        "config",
                        buildJsonObject {
                            put("broadcast", buildJsonObject { put("self", false) })
                            put("presence", buildJsonObject { put("key", "") })
                            put("postgres_changes", JsonArray(listOf(changeFilter)))
                        }
                    )
                    put("access_token", accessToken)
                }
            )
            put("ref", ref)
        }.toString()
    }

    private fun buildSocialPhxJoinMessage(accessToken: String): String {
        val ref = refCounter.incrementAndGet().toString()
        val tables = listOf("friendships", "shared_items", "shared_completions", "profiles")
        val filters = tables.map { tableName ->
            buildJsonObject {
                put("event", "*")
                put("schema", "public")
                put("table", tableName)
            }
        }
        return buildJsonObject {
            put("topic", "realtime:public:kokina_social")
            put("event", "phx_join")
            put(
                "payload",
                buildJsonObject {
                    put(
                        "config",
                        buildJsonObject {
                            put("broadcast", buildJsonObject { put("self", false) })
                            put("presence", buildJsonObject { put("key", "") })
                            put("postgres_changes", JsonArray(filters))
                        }
                    )
                    put("access_token", accessToken)
                }
            )
            put("ref", ref)
        }.toString()
    }

    private fun handleIncomingMessage(
        raw: String,
        localDeviceId: String,
        onRemoteEnvelope: (SupabaseSyncEnvelope) -> Unit,
        onSocialTableChanged: (String) -> Unit
    ) {
        runCatching {
            val root = json.parseToJsonElement(raw).jsonObject
            val event = root["event"]?.jsonPrimitive?.content ?: return
            if (event != "postgres_changes") return

            val dataObj = root["payload"]
                ?.jsonObject
                ?.get("data")
                ?.jsonObject
                ?: return

            val table = dataObj["table"]?.jsonPrimitive?.content.orEmpty()
            if (table == "friendships" || table == "shared_items" || table == "shared_completions" || table == "profiles") {
                onSocialTableChanged(table)
                return
            }

            val recordObj = dataObj["record"]?.jsonObject ?: return

            val envelope = SupabaseCodec.decodeEnvelope(recordObj.toString()) ?: return
            if (envelope.deviceId.isNotBlank() && envelope.deviceId == localDeviceId) {
                // Kendi cihazımızın yazdığı güncelleme — tekrar birleştirme yapma
                return
            }
            onRemoteEnvelope(envelope)
        }
    }
}
