const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const OWNER_UID = "owner_google_uid_001";
const ESP32_UID = "esp32_firmware_uid_001";
const INTRUDER_UID = "intruder_uid_999";
const DEVICE_ID = "aquaintel_01";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validTelemetry(overrides = {}) {
  return {
    levelPercent: 64.5,
    distanceCm: 42.8,
    waterDepthCm: 57.2,
    volumeLiters: 322.5,
    flowRateLpm: 4.8,
    sessionLiters: 18.4,
    dailyTotalLiters: 142.0,
    mode: "AUTO",
    fsmState: "FILLING",
    relays: {
      inValve: true,
      outValve: false,
      pump: true,
      aux: false,
    },
    faults: {
      active: false,
      code: "NONE",
      message: "",
    },
    system: {
      rssiDbm: -58,
      uptimeSec: 18420,
      core0LoadPct: 22,
      core1LoadPct: 14,
      localIp: "192.168.1.105",
      oledOnline: true,
      timestamp: 1765618500000,
    },
    updatedAt: new Date(Date.now() - 1000),
    ...overrides,
  };
}

function validCalibrationMap(overrides = {}) {
  return {
    tankHeightCm: 100,
    blindSpotCm: 22,
    tankCapacityLiters: 500,
    autoFillStartPct: 30,
    autoFillStopPct: 95,
    ...overrides,
  };
}

function validCommand(issuedBy, overrides = {}) {
  const now = new Date(Date.now() - 1000);
  return {
    cmdId: "550e8400-e29b-41d4-a716-446655440000",
    mode: "MANUAL",
    relays: {
      inValve: true,
      outValve: false,
      pump: true,
      aux: false,
    },
    emergencyStop: false,
    resetFault: false,
    calibration: validCalibrationMap(),
    status: "PENDING",
    issuedBy,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

async function seedDeviceRegistry() {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const created = new Date(Date.now() - 5000);
  await assertSucceeds(
    ownerDb.collection("devices").doc(DEVICE_ID).set({
      ownerUid: OWNER_UID,
      authorizedUids: [OWNER_UID, ESP32_UID],
      deviceName: "AquaIntel v13.0",
      createdAt: created,
      updatedAt: created,
    })
  );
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

test("1. Unauthenticated requests are strictly denied across all device paths", async () => {
  await seedDeviceRegistry();
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  await assertFails(unauthDb.collection("devices").doc(DEVICE_ID).get());
  await assertFails(
    unauthDb.collection("devices").doc(DEVICE_ID).collection("live").doc("telemetry").get()
  );
  await assertFails(
    unauthDb.collection("devices").doc(DEVICE_ID).collection("live").doc("telemetry").set(validTelemetry())
  );
  await assertFails(
    unauthDb.collection("devices").doc(DEVICE_ID).collection("live").doc("command").set(validCommand(OWNER_UID))
  );
});

test("2. Owner claims device registry, updates Multi-UID allowlist, and blocks ownerUid spoofing", async () => {
  await seedDeviceRegistry();
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const intruderDb = testEnv.authenticatedContext(INTRUDER_UID).firestore();

  // Owner updates authorizedUids safely
  await assertSucceeds(
    ownerDb.collection("devices").doc(DEVICE_ID).update({
      authorizedUids: [OWNER_UID, ESP32_UID],
      deviceName: "Main Roof Tank",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Owner cannot reassign immutable ownerUid
  await assertFails(
    ownerDb.collection("devices").doc(DEVICE_ID).update({
      ownerUid: INTRUDER_UID,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Intruder cannot read or hijack device registry
  await assertFails(intruderDb.collection("devices").doc(DEVICE_ID).get());
  await assertFails(
    intruderDb.collection("devices").doc(DEVICE_ID).update({
      authorizedUids: [OWNER_UID, INTRUDER_UID],
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("3. Authorized ESP32 publishes valid nested ultrasonic telemetry; invalid/shadow payloads rejected", async () => {
  await seedDeviceRegistry();
  const espDb = testEnv.authenticatedContext(ESP32_UID).firestore();
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const intruderDb = testEnv.authenticatedContext(INTRUDER_UID).firestore();

  const telRef = (db) => db.collection("devices").doc(DEVICE_ID).collection("live").doc("telemetry");

  // Valid nested AJ-SR04T ultrasonic telemetry succeeds
  await assertSucceeds(telRef(espDb).set(validTelemetry()));
  await assertSucceeds(telRef(ownerDb).get());

  // Intruder cannot read or overwrite live telemetry
  await assertFails(telRef(intruderDb).get());
  await assertFails(telRef(intruderDb).set(validTelemetry()));

  // Shadow field injection rejected
  await assertFails(telRef(espDb).set(validTelemetry({ ghostField: true })));

  // Invalid fault code rejected
  await assertFails(
    telRef(espDb).set(
      validTelemetry({
        faults: { active: true, code: "FAKE_FAULT", message: "bad" },
      })
    )
  );

  // Future tampered timestamp rejected
  await assertFails(
    telRef(espDb).set(validTelemetry({ updatedAt: new Date(Date.now() + 60000) }))
  );

  // Delete & list on live/telemetry rejected
  await assertFails(telRef(ownerDb).delete());
  await assertFails(ownerDb.collection("devices").doc(DEVICE_ID).collection("live").get());
});

test("4. Command dispatch, ESP32 PENDING->EXECUTED transition, and Tank Calibration rules enforced", async () => {
  await seedDeviceRegistry();
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const espDb = testEnv.authenticatedContext(ESP32_UID).firestore();
  const intruderDb = testEnv.authenticatedContext(INTRUDER_UID).firestore();

  const cmdRef = (db) => db.collection("devices").doc(DEVICE_ID).collection("live").doc("command");
  const calRef = (db) => db.collection("devices").doc(DEVICE_ID).collection("live").doc("calibration");

  // Owner dispatches valid PENDING command with nested relays + calibration
  await assertSucceeds(cmdRef(ownerDb).set(validCommand(OWNER_UID)));

  // ESP32 transitions PENDING -> EXECUTED mutating only status & updatedAt
  await assertSucceeds(
    cmdRef(espDb).update({
      status: "EXECUTED",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // ESP32 cannot tamper with relays during ACK transition
  await assertSucceeds(cmdRef(ownerDb).set(validCommand(OWNER_UID, { cmdId: "cmd-2-uuid" })));
  await assertFails(
    cmdRef(espDb).update({
      status: "EXECUTED",
      emergencyStop: true,
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Owner saves valid Tank & Ultrasonic Calibration
  await assertSucceeds(
    calRef(ownerDb).set({
      ...validCalibrationMap(),
      updatedBy: OWNER_UID,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Invalid calibration (autoFillStartPct >= autoFillStopPct or tankHeightCm <= blindSpotCm) rejected
  await assertFails(
    calRef(ownerDb).set({
      ...validCalibrationMap({ autoFillStartPct: 95, autoFillStopPct: 30 }),
      updatedBy: OWNER_UID,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    calRef(ownerDb).set({
      ...validCalibrationMap({ tankHeightCm: 20, blindSpotCm: 22 }),
      updatedBy: OWNER_UID,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Intruder cannot write calibration or commands
  await assertFails(cmdRef(intruderDb).set(validCommand(INTRUDER_UID)));
});

test("5. Immutable critical safety audit events enforce append-only and authorizedUids scoping", async () => {
  await seedDeviceRegistry();
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const intruderDb = testEnv.authenticatedContext(INTRUDER_UID).firestore();

  const eventsCol = (db) => db.collection("devices").doc(DEVICE_ID).collection("events");
  const evtDoc = {
    eventType: "DRY_RUN_FAULT",
    message: "Pump IN3 ON with flow < 0.2 L/min for > 5s",
    fsmState: "FAULT",
    levelPercent: 42.5,
    flowRateLpm: 0.05,
    issuedBy: OWNER_UID,
    authorizedUids: [OWNER_UID, ESP32_UID],
    createdAt: new Date(Date.now() - 1000),
  };

  await assertSucceeds(eventsCol(ownerDb).doc("evt_001").set(evtDoc));

  // Authorized filtered list succeeds; unfiltered list fails
  await assertSucceeds(eventsCol(ownerDb).where("authorizedUids", "array-contains", OWNER_UID).get());
  await assertFails(eventsCol(ownerDb).get());

  // Audit events are strictly immutable (update & delete denied even for owner)
  await assertFails(eventsCol(ownerDb).doc("evt_001").update({ message: "tampered" }));
  await assertFails(eventsCol(ownerDb).doc("evt_001").delete());

  // Intruder cannot read or forge events
  await assertFails(eventsCol(intruderDb).doc("evt_001").get());
  await assertFails(eventsCol(intruderDb).doc("evt_002").set({ ...evtDoc, issuedBy: INTRUDER_UID }));
});

test("6. Per-user FCM tokens enforce strict owner-only access and schema validation", async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const intruderDb = testEnv.authenticatedContext(INTRUDER_UID).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  const tokenRef = (db, uid = OWNER_UID, id = "android_install_01") =>
    db.collection("users").doc(uid).collection("fcmTokens").doc(id);

  const validTokenDoc = {
    token: "fcm_token_example_abcdefghijklmnopqrstuvwxyz_0123456789",
    platform: "android",
    deviceId: DEVICE_ID,
    updatedAt: new Date(Date.now() - 1000),
  };

  // Owner can create, read, update, and delete own FCM token
  await assertSucceeds(tokenRef(ownerDb).set(validTokenDoc));
  await assertSucceeds(tokenRef(ownerDb).get());
  await assertSucceeds(
    tokenRef(ownerDb).update({
      deviceId: "aquaintel_02",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Unauthenticated and intruder access strictly denied
  await assertFails(tokenRef(unauthDb).get());
  await assertFails(tokenRef(intruderDb).get());
  await assertFails(tokenRef(intruderDb).set(validTokenDoc));
  await assertFails(tokenRef(intruderDb).delete());

  // Schema validation rejects short tokens, invalid platforms, and shadow fields
  await assertFails(tokenRef(ownerDb, OWNER_UID, "bad_short").set({ ...validTokenDoc, token: "short" }));
  await assertFails(tokenRef(ownerDb, OWNER_UID, "bad_plat").set({ ...validTokenDoc, platform: "windows" }));
  await assertFails(tokenRef(ownerDb, OWNER_UID, "bad_shadow").set({ ...validTokenDoc, admin: true }));

  // Owner can clean up token on sign-out
  await assertSucceeds(tokenRef(ownerDb).delete());
});

