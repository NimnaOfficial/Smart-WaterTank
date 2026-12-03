package com.example

import android.app.Application
import android.util.Log

/**
 * Custom Application class that installs a global uncaught exception handler.
 * This prevents silent crashes and ensures the app logs critical errors
 * before terminating gracefully.
 */
class AquaIntelApp : Application() {

    private val TAG = "AquaIntelApp"

    override fun onCreate() {
        super.onCreate()
        installGlobalCrashHandler()
    }

    private fun installGlobalCrashHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                Log.e(TAG, "=== UNCAUGHT EXCEPTION ===")
                Log.e(TAG, "Thread: ${thread.name}")
                Log.e(TAG, "Exception: ${throwable.javaClass.simpleName}: ${throwable.message}")
                Log.e(TAG, "Stack trace:", throwable)

                // Log the root cause if available
                throwable.cause?.let { cause ->
                    Log.e(TAG, "Root cause: ${cause.javaClass.simpleName}: ${cause.message}")
                }
            } catch (e: Exception) {
                // If even our handler fails, at least don't hide the original crash
            } finally {
                // Delegate to the default handler so the OS can handle the crash report
                defaultHandler?.uncaughtException(thread, throwable)
            }
        }

        Log.d(TAG, "Global crash handler installed")
    }
}
