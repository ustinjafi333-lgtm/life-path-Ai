const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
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

const past = () => new Date(Date.now() - 2000);
const future = () => new Date(Date.now() + 60000);

test("Unauthenticated user is denied on all collections", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.collection("users").doc(ALICE_UID).get());
  await assertFails(db.collection("users").doc(ALICE_UID).collection("goals").get());
  await assertFails(db.collection("users").doc(ALICE_UID).collection("tasks").get());
  await assertFails(db.collection("users").doc(ALICE_UID).collection("wellness_logs").get());
  await assertFails(db.collection("users").doc(ALICE_UID).collection("focus_records").get());
  await assertFails(db.collection("users").doc(ALICE_UID).collection("ai_reports").get());
  await assertFails(db.collection("users").doc(ALICE_UID).collection("coach_messages").get());
  await assertFails(db.collection("users").doc(ALICE_UID).collection("outdoor_activities").get());
});

test("UserProfile create, partial update, shadow field rejection, and cross-user isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = past();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice Lin",
      email: "alice@example.com",
      onboardingCompleted: true,
      availableDailyHours: 2.5,
      preferredTimeOfDay: "MORNING",
      ambition: "Become a Staff Android Engineer",
      focusAreas: ["Career", "Skills"],
      aiTone: "ENCOURAGING",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Partial update allowed
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      availableDailyHours: 3.0,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost/shadow field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject createdAt mutation
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user PII isolation
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").get());
});

test("Goal, Milestone, Task create/update/list & negative bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = past();

  // Valid Goal (no id key)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("goals").doc("goal_1").set({
      userId: ALICE_UID,
      title: "Master Kotlin & Compose",
      description: "Build production Android apps cleanly",
      category: "Skill Development",
      priority: "HIGH",
      status: "ACTIVE",
      startDateEpochDay: 20780,
      targetDateEpochDay: 20870,
      completionPercent: 20,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("goals").doc("goal_future").set({
      userId: ALICE_UID,
      title: "Future Goal",
      description: "",
      category: "Career",
      priority: "LOW",
      status: "ACTIVE",
      startDateEpochDay: 20780,
      targetDateEpochDay: 20810,
      completionPercent: 0,
      createdAt: future(),
      updatedAt: future(),
    })
  );

  // Reject redundant id field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("goals").doc("goal_bad_id").set({
      id: "goal_bad_id",
      userId: ALICE_UID,
      title: "Bad Goal",
      description: "",
      category: "Career",
      priority: "LOW",
      status: "ACTIVE",
      startDateEpochDay: 20780,
      targetDateEpochDay: 20810,
      completionPercent: 0,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Valid partial Goal update
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("goals").doc("goal_1").update({
      status: "PAUSED",
      completionPercent: 45,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Valid Milestone
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("milestones").doc("ms_1").set({
      userId: ALICE_UID,
      goalId: "goal_1",
      title: "Complete Compose Architecture",
      description: "Learn state hoisting and side effects",
      orderIndex: 0,
      completed: false,
      targetDateEpochDay: 20810,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Valid DailyTask
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("tasks").doc("task_1").set({
      userId: ALICE_UID,
      goalId: "goal_1",
      title: "Build reusable cards",
      description: "Practice M3 components",
      category: "Skill Development",
      scheduledDateEpochDay: 20785,
      scheduledTimeLabel: "09:00 AM",
      plannedMinutes: 45,
      actualMinutes: 0,
      priority: "HIGH",
      status: "PENDING",
      notes: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Owner list succeeds
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("goals").get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("tasks").get());

  // Cross-user access denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("goals").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("goals").doc("goal_1").delete());
});

test("Wellness, Focus, Activity, Report, and CoachMessage rules parity", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts = past();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("activity_logs").doc("act_1").set({
      userId: ALICE_UID,
      goalId: "goal_1",
      title: "Studied Jetpack Compose",
      category: "Education",
      dateEpochDay: 20785,
      plannedMinutes: 45,
      actualMinutes: 50,
      status: "COMPLETED",
      notes: "Great focus",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("wellness_logs").doc("well_1").set({
      userId: ALICE_UID,
      logType: "SLEEP",
      title: "Night Sleep",
      dateEpochDay: 20785,
      valueAmount: 7.5,
      unit: "hours",
      notes: "Felt rested",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("focus_records").doc("foc_1").set({
      userId: ALICE_UID,
      recordType: "FOCUS_SESSION",
      title: "Deep Coding Block",
      dateEpochDay: 20785,
      durationMinutes: 50,
      notes: "No distractions",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("ai_reports").doc("rep_1").set({
      userId: ALICE_UID,
      periodDays: 7,
      title: "7-Day Progress Report",
      summary: "Steady consistency across your primary skill goal.",
      completionRate: 80,
      completedCount: 8,
      pendingCount: 1,
      skippedCount: 1,
      totalFocusMinutes: 240,
      strengths: ["Morning focus consistency"],
      improvements: ["Reduce afternoon context switching"],
      obstacles: ["Late meetings"],
      recommendations: ["Keep morning blocks protected"],
      nextPeriodPlan: "Focus on milestone 2 projects.",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Reports are immutable after creation
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("ai_reports").doc("rep_1").update({
      completionRate: 100,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("coach_messages").doc("msg_1").set({
      userId: ALICE_UID,
      conversationId: "default",
      sender: "USER",
      content: "What should I focus on today?",
      createdAt: ts,
      updatedAt: ts,
    })
  );
});

test("Outdoor & Extracurricular activities owner-only rules, schema bounds, and privacy isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = past();

  // Valid GPS outdoor session
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("outdoor_activities").doc("out_gps_1").set({
      userId: ALICE_UID,
      recordKind: "GPS_OUTDOOR",
      activityType: "RUNNING",
      customTypeName: "",
      title: "Morning Park Run",
      startTimeMillis: Date.now() - 1800000,
      endTimeMillis: Date.now() - 5000,
      dateEpochDay: 20785,
      durationSeconds: 1795,
      distanceMeters: 4820.5,
      avgSpeedKmh: 9.67,
      avgPaceMinPerKm: 6.2,
      routePointsJson: "[[37.7749,-122.4194,1730000000000,8.0]]",
      locationLabel: "Golden Gate Park",
      description: "Steady aerobic run",
      attendanceStatus: "ATTENDED",
      notes: "Felt energized",
      completionStatus: "COMPLETED",
      linkedGoalId: "goal_1",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Valid manual Extracurricular entry
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("outdoor_activities").doc("out_extra_1").set({
      userId: ALICE_UID,
      recordKind: "EXTRACURRICULAR",
      activityType: "OTHER_OUTDOOR",
      customTypeName: "",
      title: "Community Coding Workshop",
      extracurricularCategory: "WORKSHOP",
      startTimeMillis: Date.now() - 3600000,
      endTimeMillis: Date.now() - 10000,
      dateEpochDay: 20785,
      durationSeconds: 3600,
      distanceMeters: 0,
      avgSpeedKmh: 0,
      avgPaceMinPerKm: 0,
      routePointsJson: "[]",
      locationLabel: "Downtown Library",
      description: "Mentored students in Kotlin",
      attendanceStatus: "ATTENDED",
      notes: "Great participation",
      completionStatus: "COMPLETED",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Owner partial update allowed
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("outdoor_activities").doc("out_gps_1").update({
      notes: "Updated post-run reflection",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject negative distance or invalid recordKind
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("outdoor_activities").doc("out_bad").set({
      userId: ALICE_UID,
      recordKind: "GPS_OUTDOOR",
      activityType: "RUNNING",
      customTypeName: "",
      title: "Invalid Run",
      startTimeMillis: Date.now() - 1000,
      endTimeMillis: Date.now(),
      dateEpochDay: 20785,
      durationSeconds: 100,
      distanceMeters: -50,
      avgSpeedKmh: 5,
      avgPaceMinPerKm: 6,
      routePointsJson: "[]",
      locationLabel: "",
      description: "",
      attendanceStatus: "ATTENDED",
      notes: "",
      completionStatus: "COMPLETED",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Reject cross-user read, list, or delete of private GPS routes
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("outdoor_activities").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("outdoor_activities").doc("out_gps_1").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("outdoor_activities").doc("out_gps_1").delete());

  // Owner delete succeeds
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("outdoor_activities").doc("out_gps_1").delete());
});

test("AI connections metadata, credential isolation, OAuth state lock-down, preferences, and usage rules", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = past();

  // Valid owner-scoped BACKEND_PROXY connection metadata (HTTPS, no secret fields)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("ai_connections").doc("conn_openai_1").set({
      userId: ALICE_UID,
      providerType: "OPENAI",
      authMethod: "API_KEY",
      executionMode: "BACKEND_PROXY",
      storageLocation: "BACKEND_ENCRYPTED",
      status: "CONNECTED",
      displayName: "My OpenAI",
      endpointUrl: "https://api.openai.com/v1",
      selectedModel: "gpt-4.1-mini",
      secretKeyHint: "••••4821",
      capabilities: { supportsText: true, supportsStructuredJson: true, supportsStreaming: true },
      isDefault: true,
      lastTestedAtMillis: 1730000000000,
      lastErrorSummary: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Valid owner-scoped LOCAL_LAN connection metadata (http LAN permitted on device-side policy only)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("ai_connections").doc("conn_ollama_1").set({
      userId: ALICE_UID,
      providerType: "LOCAL_LAN",
      authMethod: "NONE",
      executionMode: "LOCAL_LAN",
      storageLocation: "NONE",
      status: "UNVERIFIED",
      displayName: "Home Ollama",
      endpointUrl: "http://192.168.1.50:11434/v1",
      selectedModel: "llama3.1",
      secretKeyHint: "",
      isDefault: false,
      lastTestedAtMillis: 0,
      lastErrorSummary: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Reject BACKEND_PROXY with insecure http:// endpoint URL
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("ai_connections").doc("conn_http_bad").set({
      userId: ALICE_UID,
      providerType: "OPENAI_COMPATIBLE",
      authMethod: "API_KEY",
      executionMode: "BACKEND_PROXY",
      storageLocation: "BACKEND_ENCRYPTED",
      status: "UNVERIFIED",
      displayName: "Insecure Endpoint",
      endpointUrl: "http://evil.example.com/v1",
      selectedModel: "custom",
      secretKeyHint: "••••9999",
      isDefault: false,
      lastTestedAtMillis: 0,
      lastErrorSummary: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Reject plaintext or encrypted credential fields in client-writable ai_connections
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("ai_connections").doc("conn_leak_bad").set({
      userId: ALICE_UID,
      providerType: "GEMINI",
      authMethod: "API_KEY",
      executionMode: "BACKEND_PROXY",
      storageLocation: "BACKEND_ENCRYPTED",
      status: "UNVERIFIED",
      displayName: "Leaked",
      selectedModel: "gemini-3.5-flash-lite",
      secretKeyHint: "••••1234",
      apiKey: "AQ.should_be_rejected",
      isDefault: false,
      lastTestedAtMillis: 0,
      lastErrorSummary: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Reject updating ai_connections with accessToken/secret field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("ai_connections").doc("conn_openai_1").update({
      accessToken: "secret-oauth-token",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Owner update succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("ai_connections").doc("conn_openai_1").update({
      selectedModel: "gpt-4.1",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user and unauthenticated access to ai_connections denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("ai_connections").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("ai_connections").doc("conn_openai_1").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("ai_connections").doc("conn_openai_1").delete());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("ai_connections").get());

  // Server-only collections: ai_connection_secrets & ai_oauth_states MUST deny all client reads & writes (even owner!)
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("users").doc(ALICE_UID).collection("ai_connection_secrets").doc("conn_openai_1").set({
      userId: ALICE_UID,
      connectionId: "conn_openai_1",
      keyVersion: 1,
      algorithm: "AES-256-GCM",
      iv: "iv_b64",
      authTag: "tag_b64",
      ciphertext: "secret_ciphertext",
      updatedAt: ts,
    });
    await adminDb.collection("users").doc(ALICE_UID).collection("ai_oauth_states").doc("state_1").set({
      userId: ALICE_UID,
      connectionId: "conn_oauth_1",
      providerType: "GEMINI",
      stateHash: "hash123",
      pkceVerifierCiphertext: "enc123",
      expiresAt: ts,
      createdAt: ts,
    });
    await adminDb.collection("users").doc(ALICE_UID).collection("ai_usage").doc("2026-11").set({
      userId: ALICE_UID,
      periodKey: "2026-11",
      requestCount: 12,
      inputTokens: 4500,
      outputTokens: 1200,
      errorCount: 0,
      updatedAt: ts,
    });
  });

  await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection("ai_connection_secrets").doc("conn_openai_1").get());
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection("ai_connection_secrets").get());
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection("ai_connection_secrets").doc("conn_openai_2").set({
    ciphertext: "forged",
  }));
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("ai_connection_secrets").doc("conn_openai_1").get());

  await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection("ai_oauth_states").doc("state_1").get());
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection("ai_oauth_states").doc("state_2").set({ stateHash: "x" }));

  // ai_preferences: owner CRUD allowed, secret fields/unauthenticated/cross-user rejected
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("ai_preferences").doc("default").set({
      userId: ALICE_UID,
      defaultConnectionId: "conn_openai_1",
      fallbackConnectionIds: ["conn_ollama_1"],
      allowAutomaticFallback: false,
      preferLocalForPrivacy: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("ai_preferences").doc("default").get());
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("ai_preferences").doc("default").update({
      fallbackConnectionIds: ["a", "b", "c", "d"],
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // ai_usage: owner can read, nobody on client can write, cross-user read denied
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("ai_usage").doc("2026-11").get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("ai_usage").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("ai_usage").doc("2026-11").get());
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("ai_usage").doc("2026-11").set({
      userId: ALICE_UID,
      requestCount: 0,
    })
  );
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection("ai_usage").doc("2026-11").delete());
});

