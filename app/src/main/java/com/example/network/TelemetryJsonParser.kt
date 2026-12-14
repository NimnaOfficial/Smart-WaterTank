package com.example.network

import com.example.data.models.FaultCode
import com.example.data.models.FaultStatus
import com.example.data.models.FsmState
import com.example.data.models.RelayStates
import com.example.data.models.ScadaCommandPayload
import com.example.data.models.SystemMode
import com.example.data.models.SystemTelemetry
import com.example.data.models.TankCalibration
import com.example.data.models.TelemetryData
import org.json.JSONObject

data class CommandAckMessage(
    val cmdId: String,
    val status: String
)

/**
 * Pure JSON & Firestore Map parser/serializer for the unified ESP32 v13.0 data contract.
 */
object TelemetryJsonParser {

    fun parseCommandAck(rawJson: String): CommandAckMessage? {
        return runCatching {
            val obj = JSONObject(rawJson)
            if (obj.optString("type") != "command_ack") return null
            val cmdId = obj.optString("cmdId").trim()
            val status = obj.optString("status").trim().uppercase()
            if (cmdId.isEmpty() || (status != "EXECUTED" && status != "REJECTED")) return null
            CommandAckMessage(cmdId = cmdId, status = status)
        }.getOrNull()
    }

    fun parseJsonTelemetry(rawJson: String, calibration: TankCalibration): TelemetryData? {
        return runCatching {
            val obj = JSONObject(rawJson)
            if (obj.optString("type") == "command_ack") return null

            val distanceCm = obj.optDouble("distanceCm", 0.0).toFloat().coerceAtLeast(0f)
            val rawLevel = if (obj.has("levelPercent")) {
                obj.optDouble("levelPercent", 0.0).toFloat().coerceIn(0f, 100f)
            } else {
                calibration.computeLevelPercent(distanceCm)
            }
            val waterDepthCm = if (obj.has("waterDepthCm")) {
                obj.optDouble("waterDepthCm", 0.0).toFloat().coerceAtLeast(0f)
            } else {
                calibration.computeWaterDepthCm(distanceCm)
            }
            val volumeLiters = if (obj.has("volumeLiters")) {
                obj.optDouble("volumeLiters", 0.0).toFloat().coerceAtLeast(0f)
            } else {
                calibration.computeVolumeLiters(rawLevel)
            }

            val relaysObj = obj.optJSONObject("relays")
            val relays = RelayStates(
                inValve = relaysObj?.optBoolean("inValve", false) ?: obj.optBoolean("inValve", false),
                outValve = relaysObj?.optBoolean("outValve", false) ?: obj.optBoolean("outValve", false),
                pump = relaysObj?.optBoolean("pump", false) ?: obj.optBoolean("pump", false),
                aux = relaysObj?.optBoolean("aux", false) ?: obj.optBoolean("aux", false)
            )

            val faultsObj = obj.optJSONObject("faults")
            val faultCode = FaultCode.fromWire(faultsObj?.optString("code"))
            val faultActive = (faultsObj?.optBoolean("active", false) ?: false) || faultCode != FaultCode.NONE
            val faults = FaultStatus(
                active = faultActive,
                code = faultCode,
                message = faultsObj?.optString("message", "").orEmpty()
            )

            val sysObj = obj.optJSONObject("system")
            val system = SystemTelemetry(
                rssiDbm = sysObj?.optInt("rssiDbm", -60)?.coerceIn(-120, 0) ?: -60,
                uptimeSec = sysObj?.optLong("uptimeSec", 0L)?.coerceAtLeast(0L) ?: 0L,
                core0LoadPct = sysObj?.optInt("core0LoadPct", 0)?.coerceIn(0, 100) ?: 0,
                core1LoadPct = sysObj?.optInt("core1LoadPct", 0)?.coerceIn(0, 100) ?: 0,
                localIp = sysObj?.optString("localIp", "").orEmpty(),
                oledOnline = sysObj?.optBoolean("oledOnline", true) ?: true,
                timestamp = sysObj?.optLong("timestamp", System.currentTimeMillis()) ?: System.currentTimeMillis()
            )

            TelemetryData(
                levelPercent = rawLevel,
                smoothedLevelPercent = rawLevel,
                distanceCm = distanceCm,
                waterDepthCm = waterDepthCm,
                volumeLiters = volumeLiters,
                flowRateLpm = obj.optDouble("flowRateLpm", 0.0).toFloat().coerceAtLeast(0f),
                sessionLiters = obj.optDouble("sessionLiters", 0.0).toFloat().coerceAtLeast(0f),
                dailyTotalLiters = obj.optDouble("dailyTotalLiters", 0.0).toFloat().coerceAtLeast(0f),
                mode = SystemMode.fromWire(obj.optString("mode")),
                fsmState = FsmState.fromWire(obj.optString("fsmState")),
                relays = relays,
                faults = faults,
                system = system
            )
        }.getOrNull()
    }

    fun serializeCommandJson(payload: ScadaCommandPayload): String {
        val safeCal = payload.calibration.sanitized()
        return JSONObject().apply {
            put("cmdId", payload.cmdId)
            put("mode", if (payload.mode == SystemMode.MANUAL) "MANUAL" else "AUTO")
            put("relays", JSONObject().apply {
                put("inValve", payload.relays.inValve)
                put("outValve", payload.relays.outValve)
                put("pump", payload.relays.pump)
                put("aux", payload.relays.aux)
            })
            put("emergencyStop", payload.emergencyStop)
            put("resetFault", payload.resetFault)
            put("calibration", JSONObject().apply {
                put("tankHeightCm", safeCal.tankHeightCm.toDouble())
                put("blindSpotCm", safeCal.blindSpotCm.toDouble())
                put("tankCapacityLiters", safeCal.tankCapacityLiters.toDouble())
                put("autoFillStartPct", safeCal.autoFillStartPct.toDouble())
                put("autoFillStopPct", safeCal.autoFillStopPct.toDouble())
            })
        }.toString()
    }
}
