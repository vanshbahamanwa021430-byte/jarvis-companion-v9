const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_stark_001";
const BOB_UID = "bob_banner_002";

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

test("Unauthenticated users are denied across all v9 and core collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/messages`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/approvals`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/workflows`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/workflowRuns`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/memories`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/conversations`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/builds`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/research`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/devices`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/handoffs`).get());
});

test("Approval Gate enforces PENDING create, single Allow Once transition, immutable target, and blocks replay", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 3000);
  const expiresAt = Date.now() + 120000;

  // Reject creating an already-ALLOWED approval directly
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/approvals`).doc("apr_bad").set({
      userId: ALICE_UID,
      status: "ALLOWED",
      category: "DEVICE_ACTION",
      target: "Rear Flashlight",
      resource: "Camera2 Torch",
      operation: "TOGGLE_FLASHLIGHT",
      purpose: "Turn flashlight on",
      expiresAtEpochMs: expiresAt,
      consumed: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Valid PENDING approval create
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/approvals`).doc("apr_1").set({
      userId: ALICE_UID,
      status: "PENDING",
      category: "DEVICE_ACTION",
      target: "Rear Flashlight",
      resource: "Camera2 Torch",
      operation: "TOGGLE_FLASHLIGHT",
      purpose: "Turn flashlight on",
      payloadJson: "{\"booleanFlag\":true}",
      expiresAtEpochMs: expiresAt,
      consumed: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject ALLOWED without consumed=true
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/approvals`).doc("apr_1").update({
      status: "ALLOWED",
      consumed: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject mutating target during approval decision
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/approvals`).doc("apr_1").update({
      status: "ALLOWED",
      consumed: true,
      target: "Different Target",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Valid single Allow Once consumption
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/approvals`).doc("apr_1").update({
      status: "ALLOWED",
      consumed: true,
      outcomeSummary: "Flashlight enabled",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Replay attempt after consumption MUST FAIL
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/approvals`).doc("apr_1").update({
      status: "REVOKED",
      consumed: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Anytime Workflows and Workflow Runs enforce schema and immutable occurrenceKey", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 3000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/workflows`).doc("wf_1").set({
      userId: ALICE_UID,
      title: "Friday Notes Summary",
      spokenBrief: "Every Friday at 6 p.m., summarize this week's dossiers in Jarvis.",
      triggerSchedule: "Every Friday at 18:00",
      timeZoneId: "America/Los_Angeles",
      sourceScope: "Workspace Dossiers (last 7 days)",
      outputFormat: "Bullet summary with citations",
      destination: "In-app Jarvis summary",
      status: "ACTIVE",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/workflows`).doc("wf_1").update({
      status: "PAUSED",
      lastRunStatus: "AWAITING_APPROVAL",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/workflowRuns`).doc("run_1").set({
      userId: ALICE_UID,
      workflowId: "wf_1",
      workflowTitle: "Friday Notes Summary",
      occurrenceKey: "wf_1_2026_12_06",
      status: "AWAITING_APPROVAL",
      lastStep: "Requested one-time scope approval",
      decision: "PENDING",
      approvalId: "apr_1",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/workflowRuns`).doc("run_1").update({
      status: "COMPLETED",
      lastStep: "Summary delivered in Jarvis",
      decision: "ALLOWED",
      resultSummary: "Three dossiers summarized.",
      citedSources: "Flight Test Telemetry; Lab Checklist",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Immutable occurrenceKey cannot be tampered
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/workflowRuns`).doc("run_1").update({
      occurrenceKey: "tampered_key",
      updatedAt: new Date(Date.now() - 200),
    })
  );
});

test("Consented Conversation Memory strictly requires consentConfirmed == true", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 3000);

  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/conversations`).doc("conv_no_consent").set({
      userId: ALICE_UID,
      title: "Covert attempt",
      participants: "Alice, Bob",
      consentConfirmed: false,
      rawTranscript: "Should be blocked",
      summary: "Blocked",
      unclearFlagged: false,
      retentionDays: 30,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/conversations`).doc("conv_ok").set({
      userId: ALICE_UID,
      title: "Design Sync",
      participants: "Alice, Pepper",
      consentConfirmed: true,
      rawTranscript: "[00:01] Alice: Confirming Android build checks.",
      summary: "Agreed on approval gate rollout. [unclear audio at 00:04]",
      unclearFlagged: true,
      retentionDays: 30,
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("Memories, Builds, Research Ledgers, Devices, and Handoffs allow valid owner CRUD", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 3000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/memories`).doc("mem_1").set({
      userId: ALICE_UID,
      label: "Primary Project",
      fact: "Jarvis Companion Android HUD uses cyan on deep obsidian.",
      scopeTag: "PROJECT",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/builds`).doc("bld_1").set({
      userId: ALICE_UID,
      title: "Pomodoro Focus Widget",
      brief: "Create a cyan HUD focus timer card",
      stack: "Jetpack Compose + Material 3",
      revisionNumber: 1,
      acceptanceChecks: "1. Starts 25m countdown\n2. Pause/Reset controls",
      artifactCode: "@Composable fun FocusTimer() { /* ... */ }",
      diffSummary: "Initial revision v1 generated",
      checkStatus: "PASS",
      checkReport: "All 2 acceptance checks verified.",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/research`).doc("res_1").set({
      userId: ALICE_UID,
      topic: "Battery impact of 24/7 microphone service",
      inputs: "Android 15 FGS microphone telemetry sample",
      hypothesis: "Silence backoff cuts wake-lock drain below 4%/hr",
      observedFindings: "Backoff loop reduces active recognizer wakeups by ~60%.",
      confidencePercent: 78,
      uncertaintyNotes: "Exact drain varies by OEM DSP hardware.",
      citations: "Android FGS Docs; Local telemetry run",
      gateStatus: "OPEN",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/devices`).doc("dev_1").set({
      userId: ALICE_UID,
      deviceName: "Pixel 9 Pro",
      platform: "Android 16",
      status: "ACTIVE",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/handoffs`).doc("ho_1").set({
      userId: ALICE_UID,
      sourceDevice: "Pixel 9 Pro",
      sessionSummary: "Continuing workflow setup from Core HUD",
      status: "PENDING",
      expiresAtEpochMs: Date.now() + 300000,
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("Cross-user isolation blocks Bob from reading or writing Alice's v9 collections", async () => {
  const created = new Date(Date.now() - 3000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection(`users/${ALICE_UID}/approvals`).doc("alice_apr").set({
      userId: ALICE_UID,
      status: "PENDING",
      category: "PRIVATE_READ",
      target: "Conversation Memory",
      resource: "Design Sync",
      operation: "SEARCH_CONVERSATIONS",
      purpose: "Find notes on Android build",
      expiresAtEpochMs: Date.now() + 120000,
      consumed: false,
      createdAt: created,
      updatedAt: created,
    });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection(`users/${ALICE_UID}/approvals`).get());
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/approvals`).doc("alice_apr").update({
      status: "ALLOWED",
      consumed: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(bobDb.collection(`users/${ALICE_UID}/workflows`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/memories`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/conversations`).get());
});
