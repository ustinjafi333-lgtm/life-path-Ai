package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AiConnectionEntity
import com.example.data.local.LifePathDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tests non-destructive Room v2 -> v3 migration using exact v2 DDL from LifePathDatabase_Impl,
 * verifying that all 10 original tables preserve their rows and the new ai_connections table
 * passes Room schema validation and supports DAO operations.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomMigrationTest {

    private lateinit var context: Context
    private lateinit var dbName: String

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbName = "migration_v2_to_v3_${System.nanoTime()}.db"
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    private fun createAndSeedV2Database() {
        val callback = object : SupportSQLiteOpenHelper.Callback(2) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `users` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `displayName` TEXT NOT NULL, `email` TEXT NOT NULL, `onboardingCompleted` INTEGER NOT NULL, `availableDailyHours` REAL NOT NULL, `preferredTimeOfDay` TEXT NOT NULL, `ambition` TEXT NOT NULL, `mainGoalsSummary` TEXT NOT NULL, `currentSkills` TEXT NOT NULL, `challenges` TEXT NOT NULL, `focusAreasJson` TEXT NOT NULL, `aiTone` TEXT NOT NULL, `dailyRemindersEnabled` INTEGER NOT NULL, `weeklyReviewEnabled` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `syncState` TEXT NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `goals` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `category` TEXT NOT NULL, `priority` TEXT NOT NULL, `status` TEXT NOT NULL, `startDateEpochDay` INTEGER NOT NULL, `targetDateEpochDay` INTEGER NOT NULL, `completionPercent` INTEGER NOT NULL, `aiSummary` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `syncState` TEXT NOT NULL, `deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `milestones` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `goalId` TEXT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `orderIndex` INTEGER NOT NULL, `completed` INTEGER NOT NULL, `targetDateEpochDay` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `syncState` TEXT NOT NULL, `deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `tasks` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `goalId` TEXT, `milestoneId` TEXT, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `category` TEXT NOT NULL, `scheduledDateEpochDay` INTEGER NOT NULL, `scheduledTimeLabel` TEXT NOT NULL, `plannedMinutes` INTEGER NOT NULL, `actualMinutes` INTEGER NOT NULL, `priority` TEXT NOT NULL, `status` TEXT NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `syncState` TEXT NOT NULL, `deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `activity_logs` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `goalId` TEXT, `taskId` TEXT, `title` TEXT NOT NULL, `category` TEXT NOT NULL, `dateEpochDay` INTEGER NOT NULL, `plannedMinutes` INTEGER NOT NULL, `actualMinutes` INTEGER NOT NULL, `status` TEXT NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `syncState` TEXT NOT NULL, `deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `wellness_logs` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `logType` TEXT NOT NULL, `title` TEXT NOT NULL, `dateEpochDay` INTEGER NOT NULL, `valueAmount` REAL NOT NULL, `unit` TEXT NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `syncState` TEXT NOT NULL, `deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `focus_records` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `goalId` TEXT, `recordType` TEXT NOT NULL, `title` TEXT NOT NULL, `dateEpochDay` INTEGER NOT NULL, `durationMinutes` INTEGER NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `syncState` TEXT NOT NULL, `deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `coach_messages` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `conversationId` TEXT NOT NULL, `sender` TEXT NOT NULL, `content` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `syncState` TEXT NOT NULL, `deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `reports` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `periodDays` INTEGER NOT NULL, `title` TEXT NOT NULL, `summary` TEXT NOT NULL, `completionRate` INTEGER NOT NULL, `completedCount` INTEGER NOT NULL, `pendingCount` INTEGER NOT NULL, `skippedCount` INTEGER NOT NULL, `totalFocusMinutes` INTEGER NOT NULL, `strengthsJson` TEXT NOT NULL, `improvementsJson` TEXT NOT NULL, `obstaclesJson` TEXT NOT NULL, `recommendationsJson` TEXT NOT NULL, `nextPeriodPlan` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `syncState` TEXT NOT NULL, `deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `outdoor_activities` (`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `recordKind` TEXT NOT NULL, `activityType` TEXT NOT NULL, `customTypeName` TEXT NOT NULL, `title` TEXT NOT NULL, `extracurricularCategory` TEXT, `startTimeMillis` INTEGER NOT NULL, `endTimeMillis` INTEGER NOT NULL, `dateEpochDay` INTEGER NOT NULL, `durationSeconds` INTEGER NOT NULL, `distanceMeters` REAL NOT NULL, `avgSpeedKmh` REAL NOT NULL, `avgPaceMinPerKm` REAL NOT NULL, `routePointsJson` TEXT NOT NULL, `locationLabel` TEXT NOT NULL, `description` TEXT NOT NULL, `attendanceStatus` TEXT NOT NULL, `notes` TEXT NOT NULL, `completionStatus` TEXT NOT NULL, `linkedGoalId` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `syncState` TEXT NOT NULL, `deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
                db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'bfcf3fd127e12e0164624ee8dd5d91c8')")

                db.execSQL("""INSERT INTO users (id, userId, displayName, email, onboardingCompleted, availableDailyHours, preferredTimeOfDay, ambition, mainGoalsSummary, currentSkills, challenges, focusAreasJson, aiTone, dailyRemindersEnabled, weeklyReviewEnabled, createdAt, updatedAt, syncState) VALUES ('u1', 'uid1', 'Test User', 'test@example.com', 1, 4.0, 'MORNING', 'high', 'goals', 'kotlin', 'time', '[]', 'BALANCED', 1, 1, 1000, 2000, 'SYNCED')""")
                db.execSQL("""INSERT INTO goals (id, userId, title, description, category, priority, status, startDateEpochDay, targetDateEpochDay, completionPercent, aiSummary, createdAt, updatedAt, syncState, deleted) VALUES ('g1', 'uid1', 'Learn Kotlin', 'Master Kotlin', 'SKILLS', 'HIGH', 'ACTIVE', 19000, 19100, 25, 'On track', 1000, 2000, 'SYNCED', 0)""")
                db.execSQL("""INSERT INTO milestones (id, userId, goalId, title, description, orderIndex, completed, targetDateEpochDay, createdAt, updatedAt, syncState, deleted) VALUES ('m1', 'uid1', 'g1', 'Basics', 'Learn basics', 0, 0, 19050, 1000, 2000, 'SYNCED', 0)""")
                db.execSQL("""INSERT INTO tasks (id, userId, goalId, milestoneId, title, description, category, scheduledDateEpochDay, scheduledTimeLabel, plannedMinutes, actualMinutes, priority, status, notes, createdAt, updatedAt, syncState, deleted) VALUES ('t1', 'uid1', 'g1', 'm1', 'Read Chapter 1', 'Read intro', 'SKILLS', 19001, '09:00 AM', 60, 0, 'HIGH', 'PENDING', '', 1000, 2000, 'SYNCED', 0)""")
                db.execSQL("""INSERT INTO activity_logs (id, userId, goalId, taskId, title, category, dateEpochDay, plannedMinutes, actualMinutes, status, notes, createdAt, updatedAt, syncState, deleted) VALUES ('a1', 'uid1', 'g1', 't1', 'Read intro', 'SKILLS', 19001, 60, 55, 'COMPLETED', '', 1000, 2000, 'SYNCED', 0)""")
                db.execSQL("""INSERT INTO wellness_logs (id, userId, logType, title, dateEpochDay, valueAmount, unit, notes, createdAt, updatedAt, syncState, deleted) VALUES ('w1', 'uid1', 'SLEEP', 'Sleep', 19001, 7.5, 'hours', '', 1000, 2000, 'SYNCED', 0)""")
                db.execSQL("""INSERT INTO focus_records (id, userId, goalId, recordType, title, dateEpochDay, durationMinutes, notes, createdAt, updatedAt, syncState, deleted) VALUES ('f1', 'uid1', 'g1', 'POMODORO', 'Deep work', 19001, 45, '', 1000, 2000, 'SYNCED', 0)""")
                db.execSQL("""INSERT INTO coach_messages (id, userId, conversationId, sender, content, createdAt, updatedAt, syncState, deleted) VALUES ('c1', 'uid1', 'conv1', 'USER', 'Hello coach', 1000, 2000, 'SYNCED', 0)""")
                db.execSQL("""INSERT INTO reports (id, userId, periodDays, title, summary, completionRate, completedCount, pendingCount, skippedCount, totalFocusMinutes, strengthsJson, improvementsJson, obstaclesJson, recommendationsJson, nextPeriodPlan, createdAt, updatedAt, syncState, deleted) VALUES ('r1', 'uid1', 7, 'Weekly', 'Good progress', 80, 4, 1, 0, 180, '[]', '[]', '[]', '[]', 'Continue', 1000, 2000, 'SYNCED', 0)""")
                db.execSQL("""INSERT INTO outdoor_activities (id, userId, recordKind, activityType, customTypeName, title, extracurricularCategory, startTimeMillis, endTimeMillis, dateEpochDay, durationSeconds, distanceMeters, avgSpeedKmh, avgPaceMinPerKm, routePointsJson, locationLabel, description, attendanceStatus, notes, completionStatus, linkedGoalId, createdAt, updatedAt, syncState, deleted) VALUES ('o1', 'uid1', 'GPS_OUTDOOR', 'RUNNING', '', 'Morning Run', NULL, 1000000, 1003600, 19001, 3600, 5000.0, 5.0, 12.0, '[]', 'Park', 'Run', 'ATTENDED', '', 'COMPLETED', NULL, 1000, 2000, 'SYNCED', 0)""")
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(callback)
                .build()
        )
        helper.writableDatabase.close()
        helper.close()
    }

    @Test
    fun migrate2to3_preservesAllTenOriginalTablesAndValidatesAiConnectionsSchema() = runBlocking {
        createAndSeedV2Database()

        val roomDb = Room.databaseBuilder(
            context,
            LifePathDatabase::class.java,
            dbName
        )
            .addMigrations(LifePathDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()

        try {
            // 1. Verify all 10 pre-existing tables retained their records identically
            val user = roomDb.userDao().getUser("uid1")
            assertNotNull(user)
            assertEquals("Test User", user?.displayName)
            assertEquals("test@example.com", user?.email)

            val goals = roomDb.goalDao().getGoals("uid1")
            assertEquals(1, goals.size)
            assertEquals("Learn Kotlin", goals.first().title)
            assertEquals(25, goals.first().completionPercent)

            val milestones = roomDb.milestoneDao().getMilestonesForGoal("uid1", "g1")
            assertEquals(1, milestones.size)
            assertEquals("Basics", milestones.first().title)

            val tasks = roomDb.taskDao().getAllTasks("uid1")
            assertEquals(1, tasks.size)
            assertEquals("Read Chapter 1", tasks.first().title)

            val activities = roomDb.activityLogDao().getLogs("uid1")
            assertEquals(1, activities.size)
            assertEquals(55, activities.first().actualMinutes)

            val wellness = roomDb.wellnessLogDao().getLogs("uid1")
            assertEquals(1, wellness.size)
            assertEquals(7.5, wellness.first().valueAmount, 0.01)

            val focus = roomDb.focusRecordDao().getRecords("uid1")
            assertEquals(1, focus.size)
            assertEquals(45, focus.first().durationMinutes)

            val messages = roomDb.coachMessageDao().getMessages("uid1")
            assertEquals(1, messages.size)
            assertEquals("Hello coach", messages.first().content)

            val reports = roomDb.reportDao().getReports("uid1")
            assertEquals(1, reports.size)
            assertEquals(80, reports.first().completionRate)

            val outdoor = roomDb.outdoorActivityDao().getAll("uid1")
            assertEquals(1, outdoor.size)
            assertEquals("Morning Run", outdoor.first().title)

            // 2. Verify new ai_connections table works via AiConnectionDao
            val dao = roomDb.aiConnectionDao()
            assertTrue(dao.getConnections("uid1").isEmpty())

            val conn1 = AiConnectionEntity(
                id = "ac1",
                userId = "uid1",
                providerType = "GEMINI",
                authMethod = "API_KEY",
                displayName = "My Gemini",
                endpointUrl = null,
                selectedModel = "gemini-3.5-flash-lite",
                customAuthHeaderName = null,
                secretKeyHint = "••••1234",
                storageLocation = "DEVICE_KEYSTORE",
                executionMode = "DEVICE_DIRECT",
                capabilitiesJson = "{}",
                status = "CONNECTED",
                isDefault = true,
                lastTestedAtMillis = 1000L,
                lastErrorSummary = "",
                createdAt = 1000L,
                updatedAt = 2000L,
                syncState = "PENDING",
                deleted = false
            )
            val conn2 = conn1.copy(
                id = "ac2",
                providerType = "OPENAI_COMPATIBLE",
                displayName = "Self-Hosted",
                endpointUrl = "https://ai.example.com/v1",
                selectedModel = "llama-3.3",
                isDefault = false
            )
            dao.upsertAll(listOf(conn1, conn2))
            assertEquals(2, dao.getConnections("uid1").size)
            assertEquals("ac1", dao.getDefaultConnection("uid1")?.id)

            dao.setDefaultConnection("uid1", "ac2", 3000L)
            assertEquals("ac2", dao.getDefaultConnection("uid1")?.id)

            dao.markDeleted("uid1", "ac1", 4000L)
            assertEquals(1, dao.getConnections("uid1").size)
            assertNull(dao.getConnections("uid1").firstOrNull { it.id == "ac1" })
        } finally {
            roomDb.close()
        }
    }
}
