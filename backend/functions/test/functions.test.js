const test = require("node:test");
const assert = require("node:assert/strict");
const http = require("node:http");

// Enable Firebase Functions local emulator token decoding before loading firebase-functions
process.env.FIREBASE_DEBUG_MODE = "true";
process.env.FIREBASE_DEBUG_FEATURES = JSON.stringify({ skipTokenVerification: true });

const functionsIndex = require("../index");
const { throwGeminiHttpError, generateCoachReply, redactSecrets } = require("../services/geminiService");
const { throwZaiHttpError, generateStructuredJson: generateZaiStructuredJson } = require("../services/zaiService");
const { requireAuth, isAppCheckEnforced, requireAppCheckIfEnforced } = require("../validators/inputValidators");
const { resolveConfiguredDatabaseId } = require("../utils/firestoreContext");

function makeJwtForUid(uid) {
  const header = Buffer.from(JSON.stringify({ alg: "none", typ: "JWT" })).toString("base64url");
  const payload = Buffer.from(JSON.stringify({ sub: uid, user_id: uid, uid })).toString("base64url");
  return `${header}.${payload}.sig`;
}

function invokeHttpCallable(fn, { data = {}, authToken = null } = {}) {
  return new Promise((resolve, reject) => {
    const server = http.createServer((req, res) => {
      const chunks = [];
      req.on("data", (c) => chunks.push(c));
      req.on("end", () => {
        const raw = Buffer.concat(chunks).toString("utf8");
        req.body = raw ? JSON.parse(raw) : {};
        req.header = (name) => req.headers[String(name).toLowerCase()];
        const expressRes = {
          statusCode: 200,
          headers: {},
          setHeader(k, v) {
            this.headers[k.toLowerCase()] = v;
          },
          getHeader(k) {
            return this.headers[k.toLowerCase()];
          },
          status(code) {
            this.statusCode = code;
            return this;
          },
          send(body) {
            res.writeHead(this.statusCode, { "Content-Type": "application/json", ...this.headers });
            res.end(typeof body === "string" ? body : JSON.stringify(body));
            return this;
          },
          write(chunk) {
            res.write(chunk);
            return true;
          },
          end(body) {
            res.end(body);
          },
          on(ev, cb) {
            res.on(ev, cb);
          }
        };
        Promise.resolve(fn(req, expressRes)).catch(reject);
      });
    });

    server.listen(0, "127.0.0.1", () => {
      const port = server.address().port;
      const headers = { "Content-Type": "application/json" };
      if (authToken) headers.Authorization = `Bearer ${authToken}`;
      const req = http.request(
        {
          hostname: "127.0.0.1",
          port,
          path: "/",
          method: "POST",
          headers
        },
        (resp) => {
          const out = [];
          resp.on("data", (d) => out.push(d));
          resp.on("end", () => {
            server.close(() => {
              const rawText = Buffer.concat(out).toString("utf8");
              resolve({ status: resp.statusCode, body: rawText ? JSON.parse(rawText) : {} });
            });
          });
        }
      );
      req.on("error", (err) => server.close(() => reject(err)));
      req.write(JSON.stringify({ data }));
      req.end();
    });
  });
}

test("unauthenticated HTTP requests are rejected with 401 UNAUTHENTICATED across all 8 endpoints", async () => {
  const endpoints = [
    ["breakdownGoal", { title: "Learn Python" }],
    ["generateDailyPlan", { dateLabel: "2026-11-30" }],
    ["analysePerformance", { periodDays: 7 }],
    ["coachChat", { message: "Hello" }],
    ["generateReport", { periodDays: 7 }],
    ["predictProgress", { goalId: "g1" }],
    ["suggestRecovery", {}],
    ["analyseOutdoorActivities", {}]
  ];

  for (const [name, payload] of endpoints) {
    const resp = await invokeHttpCallable(functionsIndex[name], { data: payload });
    assert.equal(resp.status, 401, `${name} should reject unauthenticated call`);
    assert.equal(resp.body.error?.status, "UNAUTHENTICATED");
  }
});

test("missing GEMINI_API_KEY fails explicitly with 400 FAILED_PRECONDITION", async () => {
  const prevGemini = process.env.GEMINI_API_KEY;
  const prevZai = process.env.ZAI_API_KEY;
  delete process.env.GEMINI_API_KEY;
  delete process.env.ZAI_API_KEY;
  try {
    const resp = await invokeHttpCallable(functionsIndex.coachChat, {
      data: { message: "I want to learn Python." },
      authToken: makeJwtForUid("user_test_1")
    });
    assert.equal(resp.status, 400);
    assert.equal(resp.body.error?.status, "FAILED_PRECONDITION");
    assert.match(resp.body.error?.message || "", /GEMINI_API_KEY/);
  } finally {
    if (prevGemini === undefined) delete process.env.GEMINI_API_KEY;
    else process.env.GEMINI_API_KEY = prevGemini;
    if (prevZai === undefined) delete process.env.ZAI_API_KEY;
    else process.env.ZAI_API_KEY = prevZai;
  }
});

test("coachChat forwards distinct prompts, sends x-goog-api-key, honors mode and search fallback cleanly", async () => {
  const capturedCalls = [];
  const mockGemini = http.createServer((req, res) => {
    const chunks = [];
    req.on("data", (c) => chunks.push(c));
    req.on("end", () => {
      const body = JSON.parse(Buffer.concat(chunks).toString("utf8"));
      capturedCalls.push({
        url: req.url,
        apiKeyHeader: req.headers["x-goog-api-key"],
        body
      });

      // Simulate Free Tier search grounding 429 on first attempt when google_search tool is sent
      if (Array.isArray(body.tools) && body.tools.length > 0) {
        res.writeHead(429, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ error: { message: "Search grounding quota exceeded" } }));
        return;
      }

      const lastMsg = body.contents[body.contents.length - 1].parts[0].text;
      const reply = lastMsg.includes("Python")
        ? "Python plan: Week 1 syntax & basics."
        : `Custom response for: ${lastMsg}`;
      res.writeHead(200, { "Content-Type": "application/json" });
      res.end(JSON.stringify({
        candidates: [{ content: { parts: [{ text: reply }], role: "model" } }]
      }));
    });
  });

  await new Promise((r) => mockGemini.listen(0, "127.0.0.1", r));
  const prevUrl = process.env.GEMINI_API_BASE_URL;
  const prevKey = process.env.GEMINI_API_KEY;
  process.env.GEMINI_API_BASE_URL = `http://127.0.0.1:${mockGemini.address().port}/v1beta`;
  process.env.GEMINI_API_KEY = "AQ.test-local-only";

  try {
    const token = makeJwtForUid("user_test_1");
    const r1 = await invokeHttpCallable(functionsIndex.coachChat, {
      authToken: token,
      data: {
        message: "I want to learn Python.",
        history: [{ sender: "USER", content: "Hi" }, { sender: "COACH", content: "Hello!" }],
        contextSummary: "Goals (1): Learn Python",
        model: "gemini-3.6-flash",
        mode: "DEEP",
        useGoogleSearch: true
      }
    });
    const r2 = await invokeHttpCallable(functionsIndex.coachChat, {
      authToken: token,
      data: {
        message: "I cannot manage my study time.",
        history: [],
        model: "gemini-3.5-flash-lite",
        mode: "FAST",
        useGoogleSearch: false
      }
    });

    assert.equal(r1.status, 200);
    assert.equal(r1.body.result?.reply, "Python plan: Week 1 syntax & basics.");
    assert.equal(r2.status, 200);
    assert.equal(r2.body.result?.reply, "Custom response for: I cannot manage my study time.");
    assert.equal(capturedCalls[0].apiKeyHeader, "AQ.test-local-only");
    assert.match(capturedCalls[0].url, /gemini-3\.6-flash:generateContent/);
    assert.match(capturedCalls[1].url, /gemini-3\.6-flash:generateContent/);
    assert.match(capturedCalls[2].url, /gemini-3\.5-flash-lite:generateContent/);
    assert.match(capturedCalls[1].body.systemInstruction.parts[0].text, /Study Resources requested/i);
  } finally {
    if (prevUrl === undefined) delete process.env.GEMINI_API_BASE_URL;
    else process.env.GEMINI_API_BASE_URL = prevUrl;
    if (prevKey === undefined) delete process.env.GEMINI_API_KEY;
    else process.env.GEMINI_API_KEY = prevKey;
    mockGemini.close();
  }
});

test("remaining 7 backend functions return valid contracts with client context", async () => {
  const mockGemini = http.createServer((req, res) => {
    const chunks = [];
    req.on("data", (c) => chunks.push(c));
    req.on("end", () => {
      const body = JSON.parse(Buffer.concat(chunks).toString("utf8"));
      const prompt = body.contents[body.contents.length - 1].parts[0].text;
      let jsonOut = {};
      if (prompt.includes("Break down this goal")) {
        jsonOut = {
          suggestedTimeline: "4 weeks",
          weeklyPlanSummary: ["Week 1 basics"],
          milestones: [{ title: "M1", description: "Start", targetWeek: 1, tasks: [{ title: "T1", description: "Do", plannedMinutes: 30, priority: "HIGH", dayOffset: 0, scheduledTimeLabel: "09:00 AM" }] }]
        };
      } else if (prompt.includes("daily schedule")) {
        jsonOut = {
          summary: "Focused schedule",
          tasks: [{ title: "Study", description: "Loops", plannedMinutes: 30, priority: "HIGH", scheduledTimeLabel: "09:00 AM" }]
        };
      } else if (prompt.includes("performance strictly")) {
        jsonOut = {
          hasSufficientData: true,
          strengths: ["Consistent focus"],
          improvementAreas: ["Trim distractions"],
          productivityPatterns: ["Morning peak"],
          recommendations: ["Block 45m daily"]
        };
      } else if (prompt.includes("progress report")) {
        jsonOut = {
          title: "7-Day Report",
          summary: "Measured summary",
          strengths: ["Good"],
          improvements: ["Pacing"],
          obstacles: ["Meetings"],
          recommendations: ["Focus"],
          nextPeriodPlan: "Keep steady"
        };
      } else if (prompt.includes("pace commentary")) {
        jsonOut = {
          potentialProblems: ["Slipping target date"],
          suggestedAdjustments: ["Add 15m/day"],
          confidenceExplanation: "Based on logged tasks"
        };
      } else if (prompt.includes("Smart Recovery")) {
        jsonOut = {
          explanation: "Lightened recovery schedule",
          adjustedTasks: [{ title: "Catch up", description: "Short block", plannedMinutes: 20, priority: "MEDIUM", dayOffset: 0, scheduledTimeLabel: "10:00 AM" }]
        };
      } else {
        jsonOut = {
          summary: "Outdoor summary",
          strengths: ["Regular walks"],
          paceAndConsistencyTrends: ["Steady"],
          participationPatterns: ["Weekends"],
          recommendations: ["Continue"]
        };
      }
      res.writeHead(200, { "Content-Type": "application/json" });
      res.end(JSON.stringify({
        candidates: [{ content: { parts: [{ text: JSON.stringify(jsonOut) }], role: "model" } }]
      }));
    });
  });

  await new Promise((r) => mockGemini.listen(0, "127.0.0.1", r));
  const prevUrl = process.env.GEMINI_API_BASE_URL;
  const prevKey = process.env.GEMINI_API_KEY;
  process.env.GEMINI_API_BASE_URL = `http://127.0.0.1:${mockGemini.address().port}/v1beta`;
  process.env.GEMINI_API_KEY = "AQ.test-local-only";

  try {
    const token = makeJwtForUid("user_test_2");

    const rBreakdown = await invokeHttpCallable(functionsIndex.breakdownGoal, {
      authToken: token,
      data: { title: "Learn Python", description: "Start from scratch", category: "Skills", targetDate: "30 days" }
    });
    assert.equal(rBreakdown.status, 200);
    assert.equal(rBreakdown.body.result.milestones.length, 1);

    const rPlan = await invokeHttpCallable(functionsIndex.generateDailyPlan, {
      authToken: token,
      data: { dateLabel: "2026-11-30", activeGoals: [{ title: "Python" }] }
    });
    assert.equal(rPlan.status, 200);
    assert.equal(rPlan.body.result.tasks.length, 1);

    const rPerf = await invokeHttpCallable(functionsIndex.analysePerformance, {
      authToken: token,
      data: { periodDays: 7, measuredSummary: { totalPlanned: 3, completedCount: 2 } }
    });
    assert.equal(rPerf.status, 200);
    assert.equal(rPerf.body.result.hasSufficientData, true);

    const rReport = await invokeHttpCallable(functionsIndex.generateReport, {
      authToken: token,
      data: { periodDays: 7, measuredSummary: { totalPlanned: 3, completedCount: 2 } }
    });
    assert.equal(rReport.status, 200);
    assert.equal(rReport.body.result.title, "7-Day Report");

    const rPred = await invokeHttpCallable(functionsIndex.predictProgress, {
      authToken: token,
      data: { goalId: "g1", goalSnapshot: { title: "Python", currentProgressPercent: 40 } }
    });
    assert.equal(rPred.status, 200);
    assert.equal(rPred.body.result.potentialProblems[0], "Slipping target date");

    const rRec = await invokeHttpCallable(functionsIndex.suggestRecovery, {
      authToken: token,
      data: { missedTasks: [{ title: "Variables practice", plannedMinutes: 30 }] }
    });
    assert.equal(rRec.status, 200);
    assert.equal(rRec.body.result.adjustedTasks.length, 1);

    const rOut = await invokeHttpCallable(functionsIndex.analyseOutdoorActivities, {
      authToken: token,
      data: { outdoorRecords: [{ title: "Morning Run", durationMinutes: 25 }] }
    });
    assert.equal(rOut.status, 200);
    assert.equal(rOut.body.result.summary, "Outdoor summary");
  } finally {
    if (prevUrl === undefined) delete process.env.GEMINI_API_BASE_URL;
    else process.env.GEMINI_API_BASE_URL = prevUrl;
    if (prevKey === undefined) delete process.env.GEMINI_API_KEY;
    else process.env.GEMINI_API_KEY = prevKey;
    mockGemini.close();
  }
});

test("throwGeminiHttpError maps 401/403/429/500 cleanly", () => {
  assert.throws(() => throwGeminiHttpError(401, "bad key"), { code: "unauthenticated" });
  assert.throws(() => throwGeminiHttpError(403, "forbidden"), { code: "permission-denied" });
  assert.throws(() => throwGeminiHttpError(429, "quota"), { code: "resource-exhausted" });
  assert.throws(() => throwGeminiHttpError(502, "bad gateway"), { code: "internal" });
});

test("malformed Gemini JSON and invalid periodDays are rejected cleanly", async () => {
  const token = makeJwtForUid("user_test_3");
  const badPeriod = await invokeHttpCallable(functionsIndex.analysePerformance, {
    authToken: token,
    data: { periodDays: 14 }
  });
  assert.equal(badPeriod.status, 400);
  assert.equal(badPeriod.body.error?.status, "INVALID_ARGUMENT");

  const brokenGemini = http.createServer((_req, res) => {
    res.writeHead(200, { "Content-Type": "application/json" });
    res.end("{not-valid-json");
  });
  await new Promise((r) => brokenGemini.listen(0, "127.0.0.1", r));
  const prevUrl = process.env.GEMINI_API_BASE_URL;
  process.env.GEMINI_API_BASE_URL = `http://127.0.0.1:${brokenGemini.address().port}/v1beta`;
  try {
    await assert.rejects(
      () => generateCoachReply({
        apiKey: "AQ.test-local-only",
        systemInstruction: "Coach",
        history: [],
        message: "Hello"
      }),
      { code: "internal" }
    );
  } finally {
    if (prevUrl === undefined) delete process.env.GEMINI_API_BASE_URL;
    else process.env.GEMINI_API_BASE_URL = prevUrl;
    brokenGemini.close();
  }
});


// =====================================================
// STAGE 1: Security & Contracts Foundation — Unit Tests
// =====================================================

test("Stage1: requireAuth rejects mismatched client userId (UID spoofing)", () => {
  // Simulates a request where auth.uid = "real-user" but data.userId = "attacker"
  const fakeRequest = {
    auth: { uid: "real-user" },
    data: { userId: "attacker", message: "test" }
  };
  assert.throws(
    () => requireAuth(fakeRequest),
    (err) => err.code === "permission-denied" && err.message.includes("does not match"),
    "Should throw permission-denied for mismatched userId"
  );
});

test("Stage1: requireAuth allows matching client userId", () => {
  const fakeRequest = {
    auth: { uid: "user123" },
    data: { userId: "user123", message: "test" }
  };
  const uid = requireAuth(fakeRequest);
  assert.equal(uid, "user123");
});

test("Stage1: requireAuth allows request without data.userId field", () => {
  const fakeRequest = {
    auth: { uid: "user456" },
    data: { message: "test" }
  };
  const uid = requireAuth(fakeRequest);
  assert.equal(uid, "user456");
});

test("Stage1: requireAuth rejects unauthenticated request", () => {
  assert.throws(
    () => requireAuth({ auth: null, data: {} }),
    (err) => err.code === "unauthenticated"
  );
  assert.throws(
    () => requireAuth({ data: {} }),
    (err) => err.code === "unauthenticated"
  );
});

test("Stage1: requireAppCheckIfEnforced blocks missing appId when ENFORCE_APP_CHECK=true", () => {
  const prevEnforce = process.env.ENFORCE_APP_CHECK;
  const prevEmulator = process.env.FUNCTIONS_EMULATOR;
  try {
    process.env.ENFORCE_APP_CHECK = "true";
    delete process.env.FUNCTIONS_EMULATOR;

    assert.throws(
      () => requireAppCheckIfEnforced({ app: null }),
      (err) => err.code === "failed-precondition" && err.message.includes("App Check"),
      "Should require valid App Check when ENFORCE_APP_CHECK=true"
    );

    // Valid app should pass
    requireAppCheckIfEnforced({ app: { appId: "1:123:android:abc" } });
  } finally {
    if (prevEnforce === undefined) delete process.env.ENFORCE_APP_CHECK;
    else process.env.ENFORCE_APP_CHECK = prevEnforce;
    if (prevEmulator === undefined) delete process.env.FUNCTIONS_EMULATOR;
    else process.env.FUNCTIONS_EMULATOR = prevEmulator;
  }
});

test("Stage1: requireAppCheckIfEnforced does nothing when ENFORCE_APP_CHECK is not true", () => {
  const prevEnforce = process.env.ENFORCE_APP_CHECK;
  try {
    delete process.env.ENFORCE_APP_CHECK;
    // Should not throw
    requireAppCheckIfEnforced({ app: null });
    requireAppCheckIfEnforced({});
  } finally {
    if (prevEnforce === undefined) delete process.env.ENFORCE_APP_CHECK;
    else process.env.ENFORCE_APP_CHECK = prevEnforce;
  }
});

test("Stage1: isAppCheckEnforced skips enforcement inside emulator", () => {
  const prevEnforce = process.env.ENFORCE_APP_CHECK;
  const prevEmulator = process.env.FUNCTIONS_EMULATOR;
  try {
    process.env.ENFORCE_APP_CHECK = "true";
    process.env.FUNCTIONS_EMULATOR = "true";
    assert.equal(isAppCheckEnforced(), false, "Should not enforce inside emulator");
  } finally {
    if (prevEnforce === undefined) delete process.env.ENFORCE_APP_CHECK;
    else process.env.ENFORCE_APP_CHECK = prevEnforce;
    if (prevEmulator === undefined) delete process.env.FUNCTIONS_EMULATOR;
    else process.env.FUNCTIONS_EMULATOR = prevEmulator;
  }
});

test("Stage1: redactSecrets scrubs provider API keys from error messages", () => {
  const dirty1 = "Error with key AQ.AbcDefGhi1234567890 leaked";
  const clean1 = redactSecrets(dirty1);
  assert.ok(!clean1.includes("AQ.AbcDefGhi1234567890"), "AQ. key must be redacted");
  assert.ok(clean1.includes("[REDACTED_KEY]"), "Should have redaction placeholder");

  const dirty2 = "token: sk-proj-abcdefghij1234567890 exposed";
  const clean2 = redactSecrets(dirty2);
  assert.ok(!clean2.includes("sk-proj-abcdefghij1234567890"), "sk-proj key must be redacted");

  const dirty3 = "Authorization: Bearer eyJhbGciOiJSUzI1NiJ9.test.payload sent";
  const clean3 = redactSecrets(dirty3);
  assert.ok(!clean3.includes("eyJhbGciOiJSUzI1NiJ9"), "Bearer token must be redacted");
});

test("Stage1: redactSecrets scrubs JSON secret fields", () => {
  const dirty = '{"apiKey":"secret123","accessToken":"tok456","data":"safe"}';
  const clean = redactSecrets(dirty);
  assert.ok(!clean.includes("secret123"), "apiKey value must be redacted");
  assert.ok(!clean.includes("tok456"), "accessToken value must be redacted");
  assert.ok(clean.includes("safe"), "Non-secret data should survive");
});

test("Stage1: redactSecrets scrubs query params", () => {
  const dirty = "https://example.com/api?key=mysecretkey123&other=ok";
  const clean = redactSecrets(dirty);
  assert.ok(!clean.includes("mysecretkey123"), "key param must be redacted");
  assert.ok(clean.includes("ok"), "Non-secret param should survive");
});

test("Stage1: throwGeminiHttpError redacts secrets in error details", () => {
  try {
    throwGeminiHttpError(401, '{"error":{"message":"Invalid key AQ.AbcDefGhi1234567890"}}');
    assert.fail("Should have thrown");
  } catch (err) {
    assert.ok(!err.message.includes("AQ.AbcDefGhi1234567890"), "Key must be redacted in thrown error");
    assert.equal(err.code, "unauthenticated");
  }
});

test("Stage1: resolveConfiguredDatabaseId reads from env", () => {
  const prevId = process.env.FIRESTORE_DATABASE_ID;
  try {
    process.env.FIRESTORE_DATABASE_ID = "test-db-id-stage1";
    const resolved = resolveConfiguredDatabaseId();
    assert.equal(resolved, "test-db-id-stage1");

    // Explicit override wins
    const explicit = resolveConfiguredDatabaseId("explicit-id");
    assert.equal(explicit, "explicit-id");

    // Empty env returns empty
    delete process.env.FIRESTORE_DATABASE_ID;
    const empty = resolveConfiguredDatabaseId("");
    assert.equal(typeof empty, "string");
  } finally {
    if (prevId === undefined) delete process.env.FIRESTORE_DATABASE_ID;
    else process.env.FIRESTORE_DATABASE_ID = prevId;
  }
});

// =====================================================
// Z.AI GLM-4.5 / OpenAI-Compatible Provider Tests
// =====================================================

test("Z.AI coachChat routes Bearer auth, prefers ZAI_API_KEY in auto mode, supports explicit Gemini override, and handles search fallback", async () => {
  const zaiCalls = [];
  const geminiCalls = [];

  const mockZai = http.createServer((req, res) => {
    const chunks = [];
    req.on("data", (c) => chunks.push(c));
    req.on("end", () => {
      const body = JSON.parse(Buffer.concat(chunks).toString("utf8"));
      zaiCalls.push({
        url: req.url,
        auth: req.headers.authorization,
        body
      });

      if (Array.isArray(body.tools) && body.tools.length > 0) {
        res.writeHead(429, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ error: { code: "1302", message: "Search rate limited" } }));
        return;
      }

      const lastMsg = body.messages[body.messages.length - 1].content;
      res.writeHead(200, { "Content-Type": "application/json" });
      res.end(JSON.stringify({
        choices: [
          {
            message: {
              role: "assistant",
              reasoning_content: "internal hidden thinking",
              content: `Z.AI (${body.model}) reply: ${lastMsg}`
            }
          }
        ],
        web_search: [{ title: "Z.AI Docs", link: "https://docs.z.ai" }]
      }));
    });
  });

  const mockGemini = http.createServer((req, res) => {
    const chunks = [];
    req.on("data", (c) => chunks.push(c));
    req.on("end", () => {
      const body = JSON.parse(Buffer.concat(chunks).toString("utf8"));
      geminiCalls.push({ url: req.url, key: req.headers["x-goog-api-key"] });
      res.writeHead(200, { "Content-Type": "application/json" });
      res.end(JSON.stringify({
        candidates: [{ content: { parts: [{ text: `Gemini override: ${body.contents.at(-1).parts[0].text}` }] } }]
      }));
    });
  });

  await new Promise((r) => mockZai.listen(0, "127.0.0.1", r));
  await new Promise((r) => mockGemini.listen(0, "127.0.0.1", r));

  const prevZaiUrl = process.env.ZAI_API_BASE_URL;
  const prevZaiKey = process.env.ZAI_API_KEY;
  const prevGeminiUrl = process.env.GEMINI_API_BASE_URL;
  const prevGeminiKey = process.env.GEMINI_API_KEY;
  const prevProvider = process.env.AI_PROVIDER;

  const fakeZaiKey = "0123456789abcdef0123456789abcdef.TestZaiSecretToken123456";
  process.env.ZAI_API_BASE_URL = `http://127.0.0.1:${mockZai.address().port}/api/paas/v4`;
  process.env.ZAI_API_KEY = fakeZaiKey;
  process.env.GEMINI_API_BASE_URL = `http://127.0.0.1:${mockGemini.address().port}/v1beta`;
  process.env.GEMINI_API_KEY = "AQ.test-gemini-alongside";
  process.env.AI_PROVIDER = "auto";

  try {
    const token = makeJwtForUid("user_zai_1");

    // 1. Auto mode prefers ZAI_API_KEY when set; DEEP mode uses glm-4.5 + thinking enabled + search fallback
    const rDeep = await invokeHttpCallable(functionsIndex.coachChat, {
      authToken: token,
      data: {
        message: "Build my Kotlin roadmap",
        history: [{ sender: "USER", content: "Hi" }, { sender: "COACH", content: "Hello!" }],
        model: "gemini-3.6-flash",
        mode: "DEEP",
        useGoogleSearch: true
      }
    });
    assert.equal(rDeep.status, 200);
    assert.equal(rDeep.body.result?.provider, "zai");
    assert.equal(rDeep.body.result?.model, "glm-4.5");
    assert.equal(rDeep.body.result?.reply, "Z.AI (glm-4.5) reply: Build my Kotlin roadmap");
    assert.equal(rDeep.body.result?.sources?.[0]?.uri, "https://docs.z.ai");
    assert.equal(zaiCalls[0].auth, `Bearer ${fakeZaiKey}`);
    assert.equal(zaiCalls[0].url, "/api/paas/v4/chat/completions");
    assert.equal(zaiCalls[0].body.thinking.type, "enabled");

    // 2. FAST mode selects glm-4.5-air and thinking disabled
    const rFast = await invokeHttpCallable(functionsIndex.coachChat, {
      authToken: token,
      data: {
        message: "Quick focus tip",
        mode: "FAST",
        useGoogleSearch: false
      }
    });
    assert.equal(rFast.status, 200);
    assert.equal(rFast.body.result?.model, "glm-4.5-air");
    assert.equal(zaiCalls[2].body.model, "glm-4.5-air");
    assert.equal(zaiCalls[2].body.thinking.type, "disabled");

    // 3. Explicit provider="gemini" routes to Gemini even when ZAI_API_KEY is configured
    const rGemini = await invokeHttpCallable(functionsIndex.coachChat, {
      authToken: token,
      data: {
        message: "Use Gemini explicitly",
        provider: "gemini",
        mode: "BALANCED"
      }
    });
    assert.equal(rGemini.status, 200);
    assert.equal(rGemini.body.result?.provider, "gemini");
    assert.equal(geminiCalls.length, 1);

    // 4. Invalid provider rejects cleanly with 400 INVALID_ARGUMENT
    const rInvalid = await invokeHttpCallable(functionsIndex.coachChat, {
      authToken: token,
      data: { message: "Test", provider: "invalid-provider" }
    });
    assert.equal(rInvalid.status, 400);
    assert.equal(rInvalid.body.error?.status, "INVALID_ARGUMENT");
  } finally {
    if (prevZaiUrl === undefined) delete process.env.ZAI_API_BASE_URL;
    else process.env.ZAI_API_BASE_URL = prevZaiUrl;
    if (prevZaiKey === undefined) delete process.env.ZAI_API_KEY;
    else process.env.ZAI_API_KEY = prevZaiKey;
    if (prevGeminiUrl === undefined) delete process.env.GEMINI_API_BASE_URL;
    else process.env.GEMINI_API_BASE_URL = prevGeminiUrl;
    if (prevGeminiKey === undefined) delete process.env.GEMINI_API_KEY;
    else process.env.GEMINI_API_KEY = prevGeminiKey;
    if (prevProvider === undefined) delete process.env.AI_PROVIDER;
    else process.env.AI_PROVIDER = prevProvider;
    mockZai.close();
    mockGemini.close();
  }
});

test("Z.AI structured JSON supports response_format json_object and model fallback from glm-4.5 to glm-4.5-air", async () => {
  const modelsSeen = [];
  const mockZai = http.createServer((req, res) => {
    const chunks = [];
    req.on("data", (c) => chunks.push(c));
    req.on("end", () => {
      const body = JSON.parse(Buffer.concat(chunks).toString("utf8"));
      modelsSeen.push(body.model);
      if (body.model === "glm-4.5") {
        res.writeHead(503, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ error: { code: "1305", message: "Temporarily busy" } }));
        return;
      }
      assert.equal(body.response_format?.type, "json_object");
      assert.equal(body.thinking?.type, "disabled");
      const jsonText = JSON.stringify({
        suggestedTimeline: "3 weeks",
        weeklyPlanSummary: ["Week 1 setup"],
        milestones: [{ title: "M1", description: "Basics", targetWeek: 1, tasks: [{ title: "T1", description: "Do", plannedMinutes: 25, priority: "HIGH", dayOffset: 0, scheduledTimeLabel: "09:00 AM" }] }]
      });
      res.writeHead(200, { "Content-Type": "application/json" });
      res.end(JSON.stringify({
        choices: [{ message: { role: "assistant", content: "```json\n" + jsonText + "\n```" } }]
      }));
    });
  });

  await new Promise((r) => mockZai.listen(0, "127.0.0.1", r));
  try {
    const parsed = await generateZaiStructuredJson({
      apiKey: "0123456789abcdef0123456789abcdef.TestZaiSecretToken123456",
      systemInstruction: "Return JSON",
      prompt: "Break down goal",
      baseUrl: `http://127.0.0.1:${mockZai.address().port}/api/paas/v4`
    });
    assert.deepEqual(modelsSeen, ["glm-4.5", "glm-4.5-air"]);
    assert.equal(parsed.milestones[0].title, "M1");
  } finally {
    mockZai.close();
  }
});

test("redactSecrets and throwZaiHttpError scrub Z.AI keys and map business error codes cleanly", () => {
  const sampleZaiKey = "fedcba9876543210fedcba9876543210.FakeUnitTestSecretToken12";
  const redacted = redactSecrets(`Failed auth with key ${sampleZaiKey}`);
  assert.ok(!redacted.includes("fedcba9876543210fedcba9876543210"));
  assert.ok(!redacted.includes("FakeUnitTestSecretToken12"));
  assert.ok(redacted.includes("[REDACTED_KEY]"));

  assert.throws(
    () => throwZaiHttpError(400, JSON.stringify({ error: { code: "1000", message: `Bad key ${sampleZaiKey}` } })),
    (err) => err.code === "unauthenticated" && !err.message.includes("fedcba9876543210fedcba9876543210")
  );
  assert.throws(
    () => throwZaiHttpError(403, JSON.stringify({ error: { code: "1220", message: "Forbidden" } })),
    { code: "permission-denied" }
  );
  assert.throws(
    () => throwZaiHttpError(429, JSON.stringify({ error: { code: "1113", message: "Insufficient balance" } })),
    { code: "resource-exhausted" }
  );
});
