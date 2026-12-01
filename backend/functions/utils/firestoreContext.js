const admin = require("firebase-admin");
const { defineString } = require("firebase-functions/params");

const firestoreDatabaseIdParam = defineString("FIRESTORE_DATABASE_ID", {
  default: "",
  description: "Target Firestore database ID matching Android R.string.firestore_database_id (empty for default database)."
});

let warnedMissingDatabaseId = false;

function resolveConfiguredDatabaseId(explicitDatabaseId) {
  const explicit = typeof explicitDatabaseId === "string" ? explicitDatabaseId.trim() : "";
  if (explicit) return explicit;

  const envVal = typeof process.env.FIRESTORE_DATABASE_ID === "string"
    ? process.env.FIRESTORE_DATABASE_ID.trim()
    : "";
  if (envVal) return envVal;

  try {
    const paramVal = firestoreDatabaseIdParam.value();
    if (typeof paramVal === "string" && paramVal.trim()) {
      return paramVal.trim();
    }
  } catch (_) {
    // Expected during local unit tests when Firebase params are not parameterized
  }
  return "";
}

function getFirestoreDb(databaseIdOverride) {
  const databaseId = resolveConfiguredDatabaseId(databaseIdOverride);
  if (!databaseId && !warnedMissingDatabaseId && !process.env.FIRESTORE_EMULATOR_HOST) {
    warnedMissingDatabaseId = true;
    console.warn(
      "FIRESTORE_DATABASE_ID is not set; Admin SDK will use '(default)'. Set FIRESTORE_DATABASE_ID in backend/functions/.env to match Android firestore_database_id."
    );
  }
  if (databaseId) {
    const defaultDb = admin.firestore();
    return defaultDb.databaseId === databaseId
      ? defaultDb
      : require("firebase-admin/firestore").getFirestore(admin.app(), databaseId);
  }
  return admin.firestore();
}

async function safeGetCollection(query, fallback = []) {
  try {
    const snap = await query.get();
    return snap.docs.map((d) => ({ id: d.id, ...d.data() }));
  } catch (err) {
    return fallback;
  }
}

async function loadCompactUserContext(uid, databaseId) {
  const db = getFirestoreDb(databaseId);
  const userRef = db.collection("users").doc(uid);

  const profilePromise = userRef.get().then((snap) => (snap.exists ? snap.data() : {})).catch(() => ({}));
  const goalsPromise = safeGetCollection(userRef.collection("goals").limit(15));
  const tasksPromise = safeGetCollection(userRef.collection("tasks").orderBy("updatedAt", "desc").limit(30))
    .then(async (ordered) => (ordered.length > 0 ? ordered : safeGetCollection(userRef.collection("tasks").limit(30))));
  const focusPromise = safeGetCollection(userRef.collection("focus_records").orderBy("updatedAt", "desc").limit(20))
    .then(async (ordered) => (ordered.length > 0 ? ordered : safeGetCollection(userRef.collection("focus_records").limit(20))));
  const outdoorPromise = safeGetCollection(userRef.collection("outdoor_activities").orderBy("updatedAt", "desc").limit(30))
    .then(async (ordered) => (ordered.length > 0 ? ordered : safeGetCollection(userRef.collection("outdoor_activities").limit(30))));

  const [profile, goals, tasks, focusRecords, rawOutdoor] = await Promise.all([
    profilePromise,
    goalsPromise,
    tasksPromise,
    focusPromise,
    outdoorPromise
  ]);

  const outdoorActivities = rawOutdoor.map((data) => {
    // Exclude raw GPS polyline JSON from compact AI context to keep token footprint lean
    const { routePointsJson, ...summaryFields } = data;
    return summaryFields;
  });

  return {
    profile,
    goals,
    tasks,
    focusRecords,
    outdoorActivities
  };
}

module.exports = {
  resolveConfiguredDatabaseId,
  getFirestoreDb,
  loadCompactUserContext
};
