package com.atmosphere.engine.core

import android.os.Handler
import android.os.Looper
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Общий фоновый поток для загрузки ресурсов и возврат результата
 * в главный поток.
 */
object Background {

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun run(block: () -> Unit) {
        executor.execute {
            try {
                block()
            } catch (e: Throwable) {
                // Ошибка загрузки не должна ронять приложение.
            }
        }
    }

    fun post(block: () -> Unit) {
        mainHandler.post { block() }
    }
}
