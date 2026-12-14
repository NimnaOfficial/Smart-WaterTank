/**
 * AquaIntel IoT v13.0 — Reference Firebase Cloud Functions v2 Push Trigger
 *
 * Watches live ESP32 ultrasonic telemetry transitions at:
 *   devices/{deviceId}/live/telemetry
 * and dispatches high-priority FCM data payloads to every authorized user's
 * registered Android tokens under:
 *   users/{uid}/fcmTokens/{tokenId}
 *
 * Deploy with Firebase CLI (Node 20+):
 *   firebase deploy --only functions
 */

const { onDocumentWritten } = require("firebase-functions/v2/firestore");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");

initializeApp();

// Set your named Firestore database ID (matches app/src/main/res/values/firebase_applet_config.xml)
const DATABASE_ID =
  process.env.FIRESTORE_DATABASE_ID ||
  "ai-studio-android-aquainte-2cc17597-d7fd-418e-ba8a-a99cb62acfee";

exports.onAquaTelemetryTransition = onDocumentWritten(
  {
    document: "devices/{deviceId}/live/telemetry",
    database: DATABASE_ID,
    region: "asia-southeast1",
  },
  async (event) => {
    const deviceId = event.params.deviceId;
    const before = event.data?.before?.data() || null;
    const after = event.data?.after?.data() || null;
    if (!after) return;

    const payload = detectPushTransition(deviceId, before, after);
    if (!payload) return;

    const db = getFirestore(DATABASE_ID);
    const deviceSnap = await db.collection("devices").doc(deviceId).get();
    if (!deviceSnap.exists) return;

    const authorizedUids = Array.isArray(deviceSnap.data().authorizedUids)
      ? deviceSnap.data().authorizedUids
      : [];
    if (authorizedUids.length === 0) return;

    const tokenRecords = [];
    for (const uid of authorizedUids) {
      const snap = await db.collection("users").doc(uid).collection("fcmTokens").get();
      snap.forEach((doc) => {
        const token = doc.data()?.token;
        if (typeof token === "string" && token.length >= 20) {
          tokenRecords.push({ ref: doc.ref, token });
        }
      });
    }
    if (tokenRecords.length === 0) return;

    const response = await getMessaging().sendEachForMulticast({
      tokens: tokenRecords.map((r) => r.token),
      android: {
        priority: payload.type === "CRITICAL" ? "high" : "normal",
        ttl: payload.type === "CRITICAL" ? 60 * 1000 : 15 * 60 * 1000,
      },
      data: payload,
    });

    // Clean up unregistered/expired tokens automatically
    const staleDeletes = [];
    response.responses.forEach((res, idx) => {
      if (
        !res.success &&
        res.error &&
        (res.error.code === "messaging/registration-token-not-registered" ||
          res.error.code === "messaging/invalid-registration-token")
      ) {
        staleDeletes.push(tokenRecords[idx].ref.delete());
      }
    });
    if (staleDeletes.length > 0) {
      await Promise.allSettled(staleDeletes);
    }
  }
);

function detectPushTransition(deviceId, before, after) {
  const prevFaultCode = before?.faults?.active ? before.faults.code : "NONE";
  const nextFaultCode = after?.faults?.active ? after.faults.code : "NONE";
  const levelPct = Number(after.levelPercent ?? 0);
  const flowLpm = Number(after.flowRateLpm ?? 0);
  const nowStr = String(Date.now());

  // 1. Critical Safety Fault Transition
  if (nextFaultCode !== "NONE" && nextFaultCode !== prevFaultCode) {
    return {
      type: "CRITICAL",
      title: formatFaultTitle(nextFaultCode),
      body:
        after.faults?.message ||
        `Critical safety lockout (${nextFaultCode}) on ${deviceId}. Tap to inspect or trigger Emergency Stop.`,
      faultCode: nextFaultCode,
      levelPercent: levelPct.toFixed(1),
      flowRateLpm: flowLpm.toFixed(1),
      targetTab: "CONTROLS",
      deviceId,
      timestamp: nowStr,
    };
  }

  // 2. Tank Reached Full Completion Milestone
  if (after.fsmState === "FULL" && before?.fsmState !== "FULL") {
    return {
      type: "WATER_CYCLES",
      title: "Tank Reached Full",
      body: `${levelPct.toFixed(0)}% • ${Number(after.volumeLiters ?? 0).toFixed(0)} L ready. Auto-fill stopped safely.`,
      faultCode: "NONE",
      levelPercent: levelPct.toFixed(1),
      flowRateLpm: flowLpm.toFixed(1),
      targetTab: "DASHBOARD",
      deviceId,
      timestamp: nowStr,
    };
  }

  // 3. Auto-Fill Started Milestone
  if (after.fsmState === "FILLING" && before?.fsmState !== "FILLING") {
    return {
      type: "WATER_CYCLES",
      title: "Auto-Fill Cycle Started",
      body: `Tank at ${levelPct.toFixed(0)}% • Live flow ${flowLpm.toFixed(1)} L/min.`,
      faultCode: "NONE",
      levelPercent: levelPct.toFixed(1),
      flowRateLpm: flowLpm.toFixed(1),
      targetTab: "DASHBOARD",
      deviceId,
      timestamp: nowStr,
    };
  }

  // 4. Critical Low Level Crossing (<= 15%)
  const prevLevel = before ? Number(before.levelPercent ?? 100) : 100;
  if (levelPct <= 15 && prevLevel > 15) {
    return {
      type: "WATER_CYCLES",
      title: "Critical Low Water Reserve",
      body: `Tank dropped to ${levelPct.toFixed(0)}% (${Number(after.volumeLiters ?? 0).toFixed(0)} L remaining).`,
      faultCode: "NONE",
      levelPercent: levelPct.toFixed(1),
      flowRateLpm: flowLpm.toFixed(1),
      targetTab: "DASHBOARD",
      deviceId,
      timestamp: nowStr,
    };
  }

  return null;
}

function formatFaultTitle(code) {
  switch (code) {
    case "DRY_RUN_FAULT":
      return "Dry-Run Pump Lockout";
    case "ULTRASONIC_BLIND_SPOT":
      return "Ultrasonic Blind-Spot Alert";
    case "ULTRASONIC_TIMEOUT":
      return "Ultrasonic Echo Timeout";
    case "OVERFLOW_RISK":
      return "Overflow Risk Detected";
    default:
      return "Critical SCADA Fault";
  }
}
