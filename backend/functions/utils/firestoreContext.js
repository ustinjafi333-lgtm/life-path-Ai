const admin = require("firebase-admin");

async function loadCompactUserContext(uid, databaseId) {
  const db = databaseId
    ? admin.firestore().databaseId === databaseId
      ? admin.firestore()
      : require("firebase-admin/firestore").getFirestore(admin.app(), databaseId)
    : admin.firestore();

  const userRef = db.collection("users").doc(uid);
  const [profileSnap, goalsSnap, tasksSnap, focusSnap, outdoorSnap] = await Promise.all([
    userRef.get(),
    userRef.collection("goals").limit(15).get(),
    userRef.collection("tasks").orderBy("updatedAt", "desc").limit(30).get(),
    userRef.collection("focus_records").orderBy("updatedAt", "desc").limit(20).get(),
    userRef.collection("outdoor_activities").orderBy("updatedAt", "desc").limit(30).get()
  ]);

  return {
    profile: profileSnap.exists ? profileSnap.data() : {},
    goals: goalsSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
    tasks: tasksSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
    focusRecords: focusSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
    outdoorActivities: outdoorSnap.docs.map((d) => {
      const data = d.data();
      // Exclude raw GPS polyline JSON from compact AI context to keep token footprint lean
      const { routePointsJson, ...summaryFields } = data;
      return { id: d.id, ...summaryFields };
    })
  };
}

module.exports = {
  loadCompactUserContext
};
