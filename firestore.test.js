const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const OWNER_UID = "google_operator_01";
const ESP32_UID = "esp32_core0_uid_01";
const INTRUDER_UID = "intruder_999";
const DEVICE_ID = "aquaintel_01";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastTimestamp(msAgo = 1500) {
  return new Date(Date.now() - msAgo);
}

function validTelemetryPayload(seq = 1) {
  return {
    levelPercent: 40,
    probes: { p0: null, p1: true, p2: true, p3: false, p4: false },
    flowLPM: 4.6,
    totalLiters: 142.6,
    pulses: 64170,
    fsmState: "STATE_FILLING",
    inValve: true,
    outValve: true,
    pump: true,
    alarm: false,
    probeFault: false,
    dryRunFault: false,
    fullStabilitySec: 0,
    dryRunSec: 0,
    oledLines: ["FILLING: 40% 4.6L/m", "IN:ON PMP:ON OUT:ON"],
    bootSessionId: "esp32-a9f4c2",
    deviceIp: "192.168.1.45",
    heartbeatSeq: seq,
    uptimeMs: 3612000,
    updatedAt: pastTimestamp(),
  };
}

function validCommandPayload(command = "PUMP ON", issuedBy = OWNER_UID, status = "PENDING") {
  const ts = pastTimestamp();
  return {
    command,
    requestId: "cmd-1765001235100-1001",
    status,
    targetSessionId: "esp32-a9f4c2",
    issuedBy,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validAckPayload(command = "PUMP ON") {
  return {
    requestId: "cmd-1765001235100-1001",
    command,
    accepted: true,
    reason: "OK",
    fsmState: "STATE_MANUAL_OVERRIDE",
    processedAt: pastTimestamp(),
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user cannot read or write device registry or live SCADA docs", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("devices").doc(DEVICE_ID).get());
  await assertFails(unauthDb.doc(`devices/${DEVICE_ID}/live/telemetry`).get());
  await assertFails(unauthDb.doc(`devices/${DEVICE_ID}/live/command`).set(validCommandPayload()));
});

test("Owner claims device, registers ESP32 UID, and both share flat live paths", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const esp32Db = testEnv.authenticatedContext(ESP32_UID).firestore();
  const created = pastTimestamp(5000);

  // Owner creates device registry doc
  await assertSucceeds(
    ownerDb.collection("devices").doc(DEVICE_ID).set({
      ownerUid: OWNER_UID,
      authorizedUids: [OWNER_UID],
      deviceName: "AquaIntel v13.0",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Before adding ESP32 UID, ESP32 is blocked
  await assertFails(esp32Db.doc(`devices/${DEVICE_ID}/live/telemetry`).set(validTelemetryPayload(1)));

  // Owner adds ESP32 UID to authorizedUids
  await assertSucceeds(
    ownerDb.collection("devices").doc(DEVICE_ID).update({
      authorizedUids: [OWNER_UID, ESP32_UID],
      updatedAt: pastTimestamp(1000),
    })
  );

  // ESP32 writes flat live telemetry and owner reads it
  await assertSucceeds(esp32Db.doc(`devices/${DEVICE_ID}/live/telemetry`).set(validTelemetryPayload(1)));
  await assertSucceeds(ownerDb.doc(`devices/${DEVICE_ID}/live/telemetry`).get());

  // Owner dispatches valid PENDING command; ESP32 marks EXECUTED and writes ACK
  await assertSucceeds(ownerDb.doc(`devices/${DEVICE_ID}/live/command`).set(validCommandPayload("STOP ALL")));
  await assertSucceeds(
    esp32Db.doc(`devices/${DEVICE_ID}/live/command`).update({
      status: "EXECUTED",
      updatedAt: pastTimestamp(500),
    })
  );
  await assertSucceeds(esp32Db.doc(`devices/${DEVICE_ID}/live/command_ack`).set(validAckPayload("STOP ALL")));
  await assertSucceeds(ownerDb.doc(`devices/${DEVICE_ID}/live/command_ack`).get());
});

test("Intruder cannot read/write another user's device, telemetry, commands, or events", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const intruderDb = testEnv.authenticatedContext(INTRUDER_UID).firestore();
  const created = pastTimestamp(5000);

  await assertSucceeds(
    ownerDb.collection("devices").doc(DEVICE_ID).set({
      ownerUid: OWNER_UID,
      authorizedUids: [OWNER_UID, ESP32_UID],
      deviceName: "AquaIntel v13.0",
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(ownerDb.doc(`devices/${DEVICE_ID}/live/telemetry`).set(validTelemetryPayload(2)));

  await assertFails(intruderDb.collection("devices").doc(DEVICE_ID).get());
  await assertFails(intruderDb.doc(`devices/${DEVICE_ID}/live/telemetry`).get());
  await assertFails(intruderDb.doc(`devices/${DEVICE_ID}/live/command`).set(validCommandPayload("PUMP ON", INTRUDER_UID)));
  await assertFails(
    intruderDb.collection("devices").doc(DEVICE_ID).update({
      authorizedUids: [OWNER_UID, INTRUDER_UID],
      updatedAt: pastTimestamp(500),
    })
  );
});

test("Security rules reject invalid SCADA commands, shadow fields, and future timestamps", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const created = pastTimestamp(5000);

  await assertSucceeds(
    ownerDb.collection("devices").doc(DEVICE_ID).set({
      ownerUid: OWNER_UID,
      authorizedUids: [OWNER_UID],
      deviceName: "AquaIntel v13.0",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Invalid legacy/arbitrary command rejected
  await assertFails(ownerDb.doc(`devices/${DEVICE_ID}/live/command`).set(validCommandPayload("RESET_LEAK")));
  await assertFails(ownerDb.doc(`devices/${DEVICE_ID}/live/command`).set(validCommandPayload("DROP_TABLE")));

  // Shadow extra field rejected
  const shadowTelemetry = { ...validTelemetryPayload(3), isAdmin: true };
  await assertFails(ownerDb.doc(`devices/${DEVICE_ID}/live/telemetry`).set(shadowTelemetry));

  // Tampered future timestamp rejected
  const futureTelemetry = { ...validTelemetryPayload(4), updatedAt: new Date(Date.now() + 60000) };
  await assertFails(ownerDb.doc(`devices/${DEVICE_ID}/live/telemetry`).set(futureTelemetry));

  // Immutable createdAt mutation on registry rejected
  await assertFails(
    ownerDb.collection("devices").doc(DEVICE_ID).update({
      createdAt: pastTimestamp(500),
      updatedAt: pastTimestamp(500),
    })
  );
});

test("Critical safety events support authorized creation + filtered list query and block mutation", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const intruderDb = testEnv.authenticatedContext(INTRUDER_UID).firestore();
  const created = pastTimestamp(5000);

  await assertSucceeds(
    ownerDb.collection("devices").doc(DEVICE_ID).set({
      ownerUid: OWNER_UID,
      authorizedUids: [OWNER_UID, ESP32_UID],
      deviceName: "AquaIntel v13.0",
      createdAt: created,
      updatedAt: created,
    })
  );

  const eventRef = ownerDb.collection(`devices/${DEVICE_ID}/events`).doc("evt_001");
  await assertSucceeds(
    eventRef.set({
      eventType: "STOP ALL",
      message: "Emergency stop dispatched",
      fsmState: "STATE_MANUAL_OVERRIDE",
      levelPercent: 40,
      flowLPM: 0.0,
      bootSessionId: "esp32-a9f4c2",
      issuedBy: OWNER_UID,
      authorizedUids: [OWNER_UID, ESP32_UID],
      createdAt: pastTimestamp(1000),
    })
  );

  // Audit logs are immutable
  await assertFails(eventRef.update({ message: "Tampered" }));
  await assertFails(eventRef.delete());

  // Filtered list query succeeds for owner, unfiltered fails, intruder fails
  await assertSucceeds(
    ownerDb.collection(`devices/${DEVICE_ID}/events`).where("authorizedUids", "array-contains", OWNER_UID).get()
  );
  await assertFails(ownerDb.collection(`devices/${DEVICE_ID}/events`).get());
  await assertFails(intruderDb.collection(`devices/${DEVICE_ID}/events`).doc("evt_001").get());
  await assertFails(
    intruderDb.collection(`devices/${DEVICE_ID}/events`).where("authorizedUids", "array-contains", OWNER_UID).get()
  );
  const intruderSelfSnap = await assertSucceeds(
    intruderDb.collection(`devices/${DEVICE_ID}/events`).where("authorizedUids", "array-contains", INTRUDER_UID).get()
  );
  if (intruderSelfSnap.size !== 0) {
    throw new Error(`Expected 0 events for intruder, got ${intruderSelfSnap.size}`);
  }
});
