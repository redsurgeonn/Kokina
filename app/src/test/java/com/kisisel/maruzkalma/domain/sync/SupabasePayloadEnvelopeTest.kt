package com.kisisel.maruzkalma.domain.sync

import com.kisisel.maruzkalma.data.backup.BackupTaskDto
import com.kisisel.maruzkalma.domain.model.TaskType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabasePayloadEnvelopeTest {

    @Test
    fun `envelope serializes snake_case columns and round trips payload cleanly`() {
        val payload = KokinaSyncPayload(
            schemaVersion = 1,
            exportedAtEpochMs = 1_700_000_000_000L,
            appVersionName = "0.9",
            tasks = listOf(
                BackupTaskDto(
                    id = 7L,
                    title = "Sabah Yürüyüşü",
                    type = TaskType.DAILY_ROUTINE,
                    resistanceScore = 4,
                    createdAt = 1000L,
                    updatedAt = 2000L
                )
            )
        )
        val envelope = SupabaseSyncEnvelope(
            userId = "user-uuid-123",
            payload = payload,
            updatedAt = "2026-12-08T19:00:00Z",
            deviceId = "android-abc123"
        )

        val encoded = SupabaseCodec.encodeEnvelope(envelope)
        assertTrue(encoded.contains("\"user_id\":\"user-uuid-123\""))
        assertTrue(encoded.contains("\"device_id\":\"android-abc123\""))
        assertTrue(encoded.contains("\"updated_at\":\"2026-12-08T19:00:00Z\""))

        val decoded = SupabaseCodec.decodeEnvelope(encoded)
        assertNotNull(decoded)
        assertEquals("user-uuid-123", decoded!!.userId)
        assertEquals("android-abc123", decoded.deviceId)
        assertEquals(1, decoded.payload.tasks.size)
        assertEquals("Sabah Yürüyüşü", decoded.payload.tasks.first().title)
    }
}
