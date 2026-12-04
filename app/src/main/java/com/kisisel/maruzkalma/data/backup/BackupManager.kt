package com.kisisel.maruzkalma.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.kisisel.maruzkalma.data.local.AppDatabase
import com.kisisel.maruzkalma.widget.WidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class BackupManager(
    private val database: AppDatabase
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun exportToUri(
        context: Context,
        uri: Uri,
        appVersionName: String
    ): BackupResult = withContext(Dispatchers.IO) {
        runCatching {
            val tasks = database.taskDao().getAllOnce().map { it.toBackupDto() }
            val logs = database.taskLogDao().getAllOnce().map { it.toBackupDto() }

            val payload = BackupPayload(
                schemaVersion = AppDatabase.SCHEMA_VERSION,
                exportedAtEpochMs = System.currentTimeMillis(),
                appVersionName = appVersionName,
                tasks = tasks,
                taskLogs = logs
            )

            val encoded = json.encodeToString(payload)
            val outputStream = context.contentResolver.openOutputStream(uri)
                ?: error("Hedef dosya açılamadı.")

            outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.write(encoded)
            }

            WidgetUpdater.refreshAll(context)
            BackupResult.Success(
                "Yedekleme tamamlandı (${tasks.size} görev, ${logs.size} kayıt)."
            )
        }.getOrElse { error ->
            BackupResult.Failure(
                error.message ?: "Yedek dosyası yazılırken beklenmeyen bir hata oluştu."
            )
        }
    }

    suspend fun importFromUri(
        context: Context,
        uri: Uri
    ): BackupResult = withContext(Dispatchers.IO) {
        runCatching {
            val inputStream = context.contentResolver.openInputStream(uri)
                ?: return@withContext BackupResult.Failure("Seçilen yedek dosyası okunamadı.")

            val rawJson = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (rawJson.isBlank()) {
                return@withContext BackupResult.Failure("Yedek dosyası boş.")
            }

            val payload = json.decodeFromString<BackupPayload>(rawJson)

            if (payload.schemaVersion <= 0) {
                return@withContext BackupResult.Failure(
                    "Geçersiz yedek şema sürümü: ${payload.schemaVersion}"
                )
            }
            if (payload.schemaVersion > AppDatabase.SCHEMA_VERSION) {
                return@withContext BackupResult.Failure(
                    "Bu yedek daha yeni bir uygulama sürümüyle oluşturulmuş (Şema v${payload.schemaVersion}). Önce uygulamayı güncelleyin."
                )
            }

            val taskEntities = payload.tasks.map { it.toEntity() }
            val taskIdSet = taskEntities.mapTo(HashSet(taskEntities.size)) { it.id }
            val logEntities = payload.taskLogs.map { it.toEntity() }

            val orphanLogCount = logEntities.count { it.taskId !in taskIdSet }
            if (orphanLogCount > 0) {
                return@withContext BackupResult.Failure(
                    "Yedek dosyasında karşılığı olmayan $orphanLogCount adet kayıt bulundu; geri yükleme güvenlik nedeniyle durduruldu."
                )
            }

            database.withTransaction {
                val taskDao = database.taskDao()
                val taskLogDao = database.taskLogDao()

                // Foreign Key sırasına uygun temizlik ve ekleme:
                // Önce child (task_logs) silinir, sonra parent (tasks) silinir;
                // ardından önce parent (tasks), sonra child (task_logs) yazılır.
                taskLogDao.deleteAllForRestore()
                taskDao.deleteAllForRestore()
                if (taskEntities.isNotEmpty()) {
                    taskDao.insertAll(taskEntities)
                }
                if (logEntities.isNotEmpty()) {
                    taskLogDao.insertAll(logEntities)
                }
            }

            WidgetUpdater.refreshAll(context)
            BackupResult.Success(
                "Geri yükleme tamamlandı (${taskEntities.size} görev, ${logEntities.size} kayıt)."
            )
        }.getOrElse { error ->
            BackupResult.Failure(
                "Yedek dosyası içe aktarılamadı: ${error.localizedMessage ?: "Bilinmeyen hata"}"
            )
        }
    }
}
