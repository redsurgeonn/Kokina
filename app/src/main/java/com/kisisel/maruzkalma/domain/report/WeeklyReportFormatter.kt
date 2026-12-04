package com.kisisel.maruzkalma.domain.report

import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity
import com.kisisel.maruzkalma.domain.model.LogStatus
import java.util.Locale

object WeeklyReportFormatter {
    fun format(
        startDateKey: String,
        endDateKey: String,
        logs: List<TaskLogEntity>
    ): String {
        val completed = logs.filter { it.status == LogStatus.COMPLETED }
        val skipped = logs.filter { it.status == LogStatus.SKIPPED }

        val sb = StringBuilder()
        sb.appendLine("MARUZ KALMA — SON 7 GÜN ÖZETİ ($startDateKey / $endDateKey)")
        sb.appendLine()

        if (logs.isEmpty()) {
            sb.appendLine("Bu 7 günlük aralıkta henüz kaydedilmiş bir maruz kalma veya pas geçme yok.")
            return sb.toString().trim()
        }

        val pairedScores = completed.mapNotNull { log ->
            val pre = log.preTensionScore
            val post = log.postDifficultyScore
            if (pre != null && post != null) pre to post else null
        }

        sb.appendLine("GENEL BAKIŞ")
        sb.appendLine("- Tamamlanan: ${completed.size}")
        sb.appendLine("- Bugün Pas: ${skipped.size}")
        if (pairedScores.isNotEmpty()) {
            val avgPre = pairedScores.map { it.first }.average()
            val avgPost = pairedScores.map { it.second }.average()
            val avgViolation = pairedScores.map { it.first - it.second }.average()
            sb.appendLine("- Ortalama Öncesi Gerginlik: ${formatDecimal(avgPre)}/10")
            sb.appendLine("- Ortalama Sonrası Zorluk: ${formatDecimal(avgPost)}/10")
            sb.appendLine(
                "- Ortalama Beklenti İhlali Farkı (Öncesi - Sonrası): ${formatSignedDecimal(avgViolation)}"
            )
        }
        sb.appendLine()

        if (completed.isNotEmpty()) {
            sb.appendLine("TAMAMLANANLAR (ÖNCESİ / SONRASI)")
            completed
                .sortedWith(compareByDescending<TaskLogEntity> { it.dateKey }.thenByDescending { it.loggedAt })
                .forEach { log ->
                    val scoreText = formatScorePair(log.preTensionScore, log.postDifficultyScore)
                    val timerText = log.usedTimerMinutes?.let { " | Sayaç: $it dk" } ?: ""
                    sb.appendLine(
                        "- [${log.dateKey}] ${log.taskTitleSnapshot} (${log.taskTypeSnapshot.labelTr}) — $scoreText$timerText"
                    )
                }
            sb.appendLine()
        }

        if (skipped.isNotEmpty()) {
            sb.appendLine("PAS GEÇME NEDENLERİ DAĞILIMI")
            skipped
                .groupingBy { it.skipReason?.labelTr ?: "Belirtilmedi" }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .forEach { (reason, count) ->
                    sb.appendLine("- $reason: $count kez")
                }
            sb.appendLine()

            sb.appendLine("PAS GEÇİLEN KAYITLAR")
            skipped
                .sortedWith(compareByDescending<TaskLogEntity> { it.dateKey }.thenByDescending { it.loggedAt })
                .forEach { log ->
                    val reason = log.skipReason?.labelTr ?: "Neden belirtilmedi"
                    sb.appendLine(
                        "- [${log.dateKey}] ${log.taskTitleSnapshot} (${log.taskTypeSnapshot.labelTr}) — Neden: $reason"
                    )
                }
            sb.appendLine()
        }

        sb.appendLine("YAPAY ZEKA ANALİZ NOTU")
        sb.append(
            "Yukarıdaki verileri yargılamadan analiz et: Beklenen gerginlik ile gerçekleşen zorluk arasındaki farkları, en çok hangi nedenlerle pas geçildiğini ve gelecek hafta için daha küçük ilk adım önerilerini özetle."
        )

        return sb.toString().trim()
    }

    private fun formatScorePair(pre: Int?, post: Int?): String {
        return when {
            pre != null && post != null -> {
                val diff = pre - post
                val diffLabel = when {
                    diff > 0 -> "beklenenden $diff puan daha kolay"
                    diff < 0 -> "beklenenden ${-diff} puan daha zor"
                    else -> "beklendiği gibi"
                }
                "Öncesi $pre/10 -> Sonrası $post/10 ($diffLabel)"
            }
            pre != null -> "Öncesi $pre/10"
            post != null -> "Sonrası $post/10"
            else -> "Puan kaydı yok"
        }
    }

    private fun formatDecimal(value: Double): String {
        return String.format(Locale.US, "%.1f", value)
    }

    private fun formatSignedDecimal(value: Double): String {
        val sign = if (value > 0) "+" else ""
        return "$sign${formatDecimal(value)}"
    }
}
