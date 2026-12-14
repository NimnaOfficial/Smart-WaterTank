package com.example

import android.app.Application
import android.util.Log
import com.example.notifications.AquaNotificationChannels
import com.google.firebase.FirebaseApp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Custom Application class initializing Firebase safely, registering notification channels
 * off the main thread, and installing a global crash logger.
 */
class AquaIntelApp : Application() {

    private val TAG = "AquaIntelApp"
    private val appScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun onCreate() {
        super.onCreate()
        installGlobalCrashHandler()
        initializeFirebaseSafely()
        appScope.launch {
            AquaNotificationChannels.registerAll(this@AquaIntelApp)
        }
    }

    private fun initializeFirebaseSafely() {
        try {
            if (FirebaseApp.getApps(this).isEmpty()) {
                val app = FirebaseApp.initializeApp(this)
                if (app != null) {
                    Log.d(TAG, "Firebase initialized for project: ${app.options.projectId}")
                } else {
                    Log.w(TAG, "FirebaseApp.initializeApp returned null; local LAN/Simulator modes remain available")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Firebase initialization warning: ${e.message}", e)
        }
    }

    private fun installGlobalCrashHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                Log.e(TAG, "=== UNCAUGHT EXCEPTION ===")
                Log.e(TAG, "Thread: ${thread.name}")
                Log.e(TAG, "Exception: ${throwable.javaClass.simpleName}: ${throwable.message}")
                Log.e(TAG, "Stack trace:", throwable)

                throwable.cause?.let { cause ->
                    Log.e(TAG, "Root cause: ${cause.javaClass.simpleName}: ${cause.message}")
                }
            } catch (_: Exception) {
                // Preserve original crash propagation
            } finally {
                defaultHandler?.uncaughtException(thread, throwable)
            }
        }

        Log.d(TAG, "Global crash handler installed")
    }
}
