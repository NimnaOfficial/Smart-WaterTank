package com.example.util

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Headless ESP32 Rig Mobile Alarm Engine.
 * Since physical LEDs and the buzzer were removed from the hardware rig, this engine provides
 * intermittent audible alert tones + haptic pulses whenever a critical fault is active and unmuted.
 */
class AlarmEngine(private val context: Context) {

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var alarmJob: Job? = null
    private var toneGenerator: ToneGenerator? = null

    @Volatile
    private var isRunning: Boolean = false

    fun updateAlarmState(
        criticalActive: Boolean,
        isMuted: Boolean,
        soundEnabled: Boolean,
        hapticsEnabled: Boolean
    ) {
        val shouldPlay = criticalActive && !isMuted && (soundEnabled || hapticsEnabled)
        if (!shouldPlay) {
            stop()
            return
        }
        if (isRunning) return

        isRunning = true
        alarmJob?.cancel()
        alarmJob = scope.launch {
            while (isActive && isRunning) {
                if (soundEnabled) {
                    playBeepPulse()
                }
                if (hapticsEnabled) {
                    triggerHapticPulse()
                }
                delay(2_600L)
            }
        }
    }

    private fun playBeepPulse() {
        runCatching {
            val tg = toneGenerator ?: ToneGenerator(AudioManager.STREAM_ALARM, 85).also {
                toneGenerator = it
            }
            tg.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 320)
        }.onFailure {
            Log.w(TAG, "Audio alarm tone unavailable: ${it.message}")
        }
    }

    @Suppress("DEPRECATION")
    private fun triggerHapticPulse() {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val mgr = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                mgr?.defaultVibrator
            } else {
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return

            if (!vibrator.hasVibrator()) return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val pattern = longArrayOf(0L, 180L, 120L, 180L)
                val amps = intArrayOf(0, 220, 0, 220)
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, amps, -1))
            } else {
                vibrator.vibrate(longArrayOf(0L, 180L, 120L, 180L), -1)
            }
        }.onFailure {
            Log.w(TAG, "Haptic vibration unavailable: ${it.message}")
        }
    }

    fun stop() {
        isRunning = false
        alarmJob?.cancel()
        alarmJob = null
        runCatching { toneGenerator?.stopTone() }
    }

    fun destroy() {
        stop()
        runCatching { toneGenerator?.release() }
        toneGenerator = null
        scope.cancel()
    }

    companion object {
        private const val TAG = "AquaAlarmEngine"
    }
}
