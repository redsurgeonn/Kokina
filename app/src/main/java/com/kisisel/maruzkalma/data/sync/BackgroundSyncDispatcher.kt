package com.kisisel.maruzkalma.data.sync

import android.os.Process
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import okhttp3.Dispatcher
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger

/**
 * Android EAS (Energy-Aware Scheduling) için senkronizasyon, JSON birleştirme, WebSocket
 * dinleme ve arka plan Room yazma işlerini `THREAD_PRIORITY_BACKGROUND` önceliğiyle
 * LITTLE/verimlilik çekirdeklerine yönlendiren sınırlı iş parçacığı havuzu.
 */
object BackgroundSyncDispatcher {
    private val threadSeq = AtomicInteger(1)

    private val threadFactory = ThreadFactory { runnable ->
        Thread(
            {
                runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
                runnable.run()
            },
            "kokina-bg-sync-${threadSeq.getAndIncrement()}"
        ).apply {
            isDaemon = true
        }
    }

    private val executor = Executors.newFixedThreadPool(2, threadFactory)

    val dispatcher: CoroutineDispatcher = executor.asCoroutineDispatcher()

    fun createOkHttpDispatcher(): Dispatcher {
        val httpSeq = AtomicInteger(1)
        val httpFactory = ThreadFactory { runnable ->
            Thread(
                {
                    runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
                    runnable.run()
                },
                "kokina-ws-${httpSeq.getAndIncrement()}"
            ).apply {
                isDaemon = true
            }
        }
        return Dispatcher(Executors.newCachedThreadPool(httpFactory))
    }
}
