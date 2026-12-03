const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_user_123";
const BOB_UID = "bob_user_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

function validUserConfig(uid, now = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    displayName: "Aqua Operator",
    serverIp: "192.168.1.100",
    simulationMode: false,
    createdAt: now,
    updatedAt: now,
  };
}

function validTelemetrySnapshot(uid, now = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    waterLevelPct: 65.5,
    flowRateLpm: 2.5,
    totalLiters: 1250.0,
    pulses: 5000,
    leakDetected: false,
    pumpOn: true,
    createdAt: now,
  };
}

function validActivityLog(uid, now = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    message: "Sent command: PUMP_ON",
    type: "COMMAND",
    createdAt: now,
  };
}

// --- 1. UNAUTHENTICATED ACCESS DENIAL ---

test("Unauthenticated user cannot read or write any AquaIntel collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set(validUserConfig(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("telemetry_snapshots").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("telemetry_snapshots")
      .doc("snap_1")
      .set(validTelemetrySnapshot(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("activity_logs").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("activity_logs")
      .doc("log_1")
      .set(validActivityLog(ALICE_UID))
  );
});

// --- 2. USER CONFIG CRUD & SECURITY BOUNDS ---

test("Owner can create, read, and partially update their own UserConfig", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const createdAt = new Date(Date.now() - 10000);

  // Create without optional displayName (omitted via filterValues)
  const minimalConfig = validUserConfig(ALICE_UID, createdAt);
  delete minimalConfig.displayName;
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set(minimalConfig));

  // Get own config
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());

  // Partial update: serverIp + simulationMode + updatedAt (createdAt preserved)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      serverIp: "10.0.0.42:8080",
      simulationMode: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("UserConfig rejects ghost fields, immutable mutation, future timestamps, and cross-user access", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const createdAt = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validUserConfig(ALICE_UID, createdAt))
  );

  // Shadow update with ghost field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Immutable createdAt mutation
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Future timestamp tampering
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      serverIp: "192.168.1.9:8080",
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Blank serverIp rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      serverIp: "",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cross-user read/write & list users forbidden
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      serverIp: "1.2.3.4:8080",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

// --- 3. TELEMETRY SNAPSHOTS SUBCOLLECTION ---

test("Owner can create, list, and delete TelemetrySnapshots; out-of-range and cross-user fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  // Empty subcollection list query mirrors Kotlin repository query
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("telemetry_snapshots")
      .orderBy("createdAt", "desc")
      .limit(30)
      .get()
  );

  // Valid create (no @DocumentId `id` field)
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("telemetry_snapshots")
      .doc("snap_001")
      .set(validTelemetrySnapshot(ALICE_UID))
  );

  // Reject extra `id` field
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("telemetry_snapshots")
      .doc("snap_002")
      .set({
        ...validTelemetrySnapshot(ALICE_UID),
        id: "snap_002",
      })
  );

  // Out-of-bounds waterLevelPct (> 100) rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("telemetry_snapshots")
      .doc("snap_003")
      .set({
        ...validTelemetrySnapshot(ALICE_UID),
        waterLevelPct: 125.0,
      })
  );

  // Negative pulses rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("telemetry_snapshots")
      .doc("snap_004")
      .set({
        ...validTelemetrySnapshot(ALICE_UID),
        pulses: -1,
      })
  );

  // Spoofed userId rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("telemetry_snapshots")
      .doc("snap_005")
      .set(validTelemetrySnapshot(BOB_UID))
  );

  // Immutable update rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("telemetry_snapshots")
      .doc("snap_001")
      .update({ waterLevelPct: 99.0 })
  );

  // Cross-user list denied
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("telemetry_snapshots").get()
  );

  // Owner delete succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("telemetry_snapshots")
      .doc("snap_001")
      .delete()
  );
});

// --- 4. ACTIVITY LOGS SUBCOLLECTION ---

test("Owner can create, list, and delete ActivityLogs; updates and invalid payloads fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  // Empty subcollection list query mirrors Kotlin repository query
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("activity_logs")
      .orderBy("createdAt", "desc")
      .limit(50)
      .get()
  );

  // Valid create
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("activity_logs")
      .doc("log_001")
      .set(validActivityLog(ALICE_UID))
  );

  // Invalid log type rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("activity_logs")
      .doc("log_002")
      .set({
        ...validActivityLog(ALICE_UID),
        type: "INVALID_TYPE",
      })
  );

  // Immutable update rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("activity_logs")
      .doc("log_001")
      .update({ message: "Tampered" })
  );

  // Cross-user read/delete denied
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("activity_logs").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("activity_logs")
      .doc("log_001")
      .delete()
  );

  // Owner delete succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("activity_logs")
      .doc("log_001")
      .delete()
  );
});
