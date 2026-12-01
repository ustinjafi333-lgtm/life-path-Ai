package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {
    @Query("SELECT * FROM users WHERE userId = :userId LIMIT 1")
    fun observeUser(userId: String): Flow<UserEntity?>

    @Query("SELECT * FROM users WHERE userId = :userId LIMIT 1")
    suspend fun getUser(userId: String): UserEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(user: UserEntity)

    @Query("DELETE FROM users WHERE userId = :userId")
    suspend fun deleteUser(userId: String)
}

@Dao
interface GoalDao {
    @Query("SELECT * FROM goals WHERE userId = :userId AND deleted = 0 ORDER BY updatedAt DESC")
    fun observeGoals(userId: String): Flow<List<GoalEntity>>

    @Query("SELECT * FROM goals WHERE userId = :userId AND deleted = 0")
    suspend fun getGoals(userId: String): List<GoalEntity>

    @Query("SELECT * FROM goals WHERE userId = :userId AND id = :goalId AND deleted = 0 LIMIT 1")
    fun observeGoal(userId: String, goalId: String): Flow<GoalEntity?>

    @Query("SELECT * FROM goals WHERE userId = :userId AND id = :goalId LIMIT 1")
    suspend fun getGoal(userId: String, goalId: String): GoalEntity?

    @Query("SELECT * FROM goals WHERE userId = :userId AND syncState != 'SYNCED'")
    suspend fun getPendingSync(userId: String): List<GoalEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(goal: GoalEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(goals: List<GoalEntity>)

    @Query("UPDATE goals SET deleted = 1, syncState = 'PENDING', updatedAt = :updatedAt WHERE userId = :userId AND id = :goalId")
    suspend fun markDeleted(userId: String, goalId: String, updatedAt: Long)

    @Query("DELETE FROM goals WHERE userId = :userId AND id = :goalId")
    suspend fun hardDelete(userId: String, goalId: String)

    @Query("DELETE FROM goals WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)
}

@Dao
interface MilestoneDao {
    @Query("SELECT * FROM milestones WHERE userId = :userId AND deleted = 0 ORDER BY orderIndex ASC")
    fun observeAllMilestones(userId: String): Flow<List<MilestoneEntity>>

    @Query("SELECT * FROM milestones WHERE userId = :userId AND goalId = :goalId AND deleted = 0 ORDER BY orderIndex ASC")
    fun observeMilestonesForGoal(userId: String, goalId: String): Flow<List<MilestoneEntity>>

    @Query("SELECT * FROM milestones WHERE userId = :userId AND goalId = :goalId AND deleted = 0 ORDER BY orderIndex ASC")
    suspend fun getMilestonesForGoal(userId: String, goalId: String): List<MilestoneEntity>

    @Query("SELECT * FROM milestones WHERE userId = :userId AND syncState != 'SYNCED'")
    suspend fun getPendingSync(userId: String): List<MilestoneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(milestone: MilestoneEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(milestones: List<MilestoneEntity>)

    @Query("UPDATE milestones SET deleted = 1, syncState = 'PENDING', updatedAt = :updatedAt WHERE userId = :userId AND id = :id")
    suspend fun markDeleted(userId: String, id: String, updatedAt: Long)

    @Query("DELETE FROM milestones WHERE userId = :userId AND id = :id")
    suspend fun hardDelete(userId: String, id: String)

    @Query("DELETE FROM milestones WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks WHERE userId = :userId AND deleted = 0 ORDER BY scheduledDateEpochDay ASC, createdAt ASC")
    fun observeAllTasks(userId: String): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE userId = :userId AND deleted = 0")
    suspend fun getAllTasks(userId: String): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE userId = :userId AND id = :taskId AND deleted = 0 LIMIT 1")
    fun observeTask(userId: String, taskId: String): Flow<TaskEntity?>

    @Query("SELECT * FROM tasks WHERE userId = :userId AND id = :taskId LIMIT 1")
    suspend fun getTask(userId: String, taskId: String): TaskEntity?

    @Query("SELECT * FROM tasks WHERE userId = :userId AND goalId = :goalId AND deleted = 0 ORDER BY scheduledDateEpochDay ASC")
    fun observeTasksForGoal(userId: String, goalId: String): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE userId = :userId AND goalId = :goalId AND deleted = 0")
    suspend fun getTasksForGoal(userId: String, goalId: String): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE userId = :userId AND syncState != 'SYNCED'")
    suspend fun getPendingSync(userId: String): List<TaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: TaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tasks: List<TaskEntity>)

    @Query("UPDATE tasks SET deleted = 1, syncState = 'PENDING', updatedAt = :updatedAt WHERE userId = :userId AND id = :taskId")
    suspend fun markDeleted(userId: String, taskId: String, updatedAt: Long)

    @Query("DELETE FROM tasks WHERE userId = :userId AND id = :taskId")
    suspend fun hardDelete(userId: String, taskId: String)

    @Query("DELETE FROM tasks WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)
}

@Dao
interface ActivityLogDao {
    @Query("SELECT * FROM activity_logs WHERE userId = :userId AND deleted = 0 ORDER BY dateEpochDay DESC, createdAt DESC")
    fun observeLogs(userId: String): Flow<List<ActivityLogEntity>>

    @Query("SELECT * FROM activity_logs WHERE userId = :userId AND deleted = 0")
    suspend fun getLogs(userId: String): List<ActivityLogEntity>

    @Query("SELECT * FROM activity_logs WHERE userId = :userId AND syncState != 'SYNCED'")
    suspend fun getPendingSync(userId: String): List<ActivityLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(log: ActivityLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(logs: List<ActivityLogEntity>)

    @Query("DELETE FROM activity_logs WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)
}

@Dao
interface WellnessLogDao {
    @Query("SELECT * FROM wellness_logs WHERE userId = :userId AND deleted = 0 ORDER BY dateEpochDay DESC, createdAt DESC")
    fun observeLogs(userId: String): Flow<List<WellnessLogEntity>>

    @Query("SELECT * FROM wellness_logs WHERE userId = :userId AND deleted = 0")
    suspend fun getLogs(userId: String): List<WellnessLogEntity>

    @Query("SELECT * FROM wellness_logs WHERE userId = :userId AND syncState != 'SYNCED'")
    suspend fun getPendingSync(userId: String): List<WellnessLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(log: WellnessLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(logs: List<WellnessLogEntity>)

    @Query("UPDATE wellness_logs SET deleted = 1, syncState = 'PENDING', updatedAt = :updatedAt WHERE userId = :userId AND id = :id")
    suspend fun markDeleted(userId: String, id: String, updatedAt: Long)

    @Query("DELETE FROM wellness_logs WHERE userId = :userId AND id = :id")
    suspend fun hardDelete(userId: String, id: String)

    @Query("DELETE FROM wellness_logs WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)
}

@Dao
interface FocusRecordDao {
    @Query("SELECT * FROM focus_records WHERE userId = :userId AND deleted = 0 ORDER BY dateEpochDay DESC, createdAt DESC")
    fun observeRecords(userId: String): Flow<List<FocusRecordEntity>>

    @Query("SELECT * FROM focus_records WHERE userId = :userId AND deleted = 0")
    suspend fun getRecords(userId: String): List<FocusRecordEntity>

    @Query("SELECT * FROM focus_records WHERE userId = :userId AND syncState != 'SYNCED'")
    suspend fun getPendingSync(userId: String): List<FocusRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: FocusRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(records: List<FocusRecordEntity>)

    @Query("UPDATE focus_records SET deleted = 1, syncState = 'PENDING', updatedAt = :updatedAt WHERE userId = :userId AND id = :id")
    suspend fun markDeleted(userId: String, id: String, updatedAt: Long)

    @Query("DELETE FROM focus_records WHERE userId = :userId AND id = :id")
    suspend fun hardDelete(userId: String, id: String)

    @Query("DELETE FROM focus_records WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)
}

@Dao
interface CoachMessageDao {
    @Query("SELECT * FROM coach_messages WHERE userId = :userId AND deleted = 0 ORDER BY createdAt ASC")
    fun observeMessages(userId: String): Flow<List<CoachMessageEntity>>

    @Query("SELECT * FROM coach_messages WHERE userId = :userId AND deleted = 0 ORDER BY createdAt ASC")
    suspend fun getMessages(userId: String): List<CoachMessageEntity>

    @Query("SELECT * FROM coach_messages WHERE userId = :userId AND syncState != 'SYNCED'")
    suspend fun getPendingSync(userId: String): List<CoachMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(message: CoachMessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(messages: List<CoachMessageEntity>)

    @Query("DELETE FROM coach_messages WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)
}

@Dao
interface ReportDao {
    @Query("SELECT * FROM reports WHERE userId = :userId AND deleted = 0 ORDER BY createdAt DESC")
    fun observeReports(userId: String): Flow<List<ReportEntity>>

    @Query("SELECT * FROM reports WHERE userId = :userId AND id = :reportId AND deleted = 0 LIMIT 1")
    fun observeReport(userId: String, reportId: String): Flow<ReportEntity?>

    @Query("SELECT * FROM reports WHERE userId = :userId AND deleted = 0 ORDER BY createdAt DESC")
    suspend fun getReports(userId: String): List<ReportEntity>

    @Query("SELECT * FROM reports WHERE userId = :userId AND syncState != 'SYNCED'")
    suspend fun getPendingSync(userId: String): List<ReportEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(report: ReportEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(reports: List<ReportEntity>)

    @Query("DELETE FROM reports WHERE userId = :userId AND id = :reportId")
    suspend fun hardDelete(userId: String, reportId: String)

    @Query("DELETE FROM reports WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)
}

@Dao
interface OutdoorActivityDao {
    @Query("SELECT * FROM outdoor_activities WHERE userId = :userId AND deleted = 0 ORDER BY startTimeMillis DESC, createdAt DESC")
    fun observeAll(userId: String): Flow<List<OutdoorActivityEntity>>

    @Query("SELECT * FROM outdoor_activities WHERE userId = :userId AND deleted = 0 ORDER BY startTimeMillis DESC")
    suspend fun getAll(userId: String): List<OutdoorActivityEntity>

    @Query("SELECT * FROM outdoor_activities WHERE userId = :userId AND id = :id LIMIT 1")
    suspend fun getById(userId: String, id: String): OutdoorActivityEntity?

    @Query("SELECT * FROM outdoor_activities WHERE userId = :userId AND syncState != 'SYNCED'")
    suspend fun getPendingSync(userId: String): List<OutdoorActivityEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: OutdoorActivityEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<OutdoorActivityEntity>)

    @Query("UPDATE outdoor_activities SET deleted = 1, syncState = 'PENDING', updatedAt = :updatedAt WHERE userId = :userId AND id = :id")
    suspend fun markDeleted(userId: String, id: String, updatedAt: Long)

    @Query("DELETE FROM outdoor_activities WHERE userId = :userId AND id = :id")
    suspend fun hardDelete(userId: String, id: String)

    @Query("DELETE FROM outdoor_activities WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)
}

@Dao
interface AiConnectionDao {
    @Query("SELECT * FROM ai_connections WHERE userId = :userId AND deleted = 0 ORDER BY isDefault DESC, updatedAt DESC")
    fun observeConnections(userId: String): Flow<List<AiConnectionEntity>>

    @Query("SELECT * FROM ai_connections WHERE userId = :userId AND deleted = 0 ORDER BY isDefault DESC, updatedAt DESC")
    suspend fun getConnections(userId: String): List<AiConnectionEntity>

    @Query("SELECT * FROM ai_connections WHERE userId = :userId AND id = :id LIMIT 1")
    suspend fun getConnection(userId: String, id: String): AiConnectionEntity?

    @Query("SELECT * FROM ai_connections WHERE userId = :userId AND deleted = 0 AND isDefault = 1 LIMIT 1")
    suspend fun getDefaultConnection(userId: String): AiConnectionEntity?

    @Query("SELECT * FROM ai_connections WHERE userId = :userId AND syncState != 'SYNCED'")
    suspend fun getPendingSync(userId: String): List<AiConnectionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(connection: AiConnectionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(connections: List<AiConnectionEntity>)

    @Query("UPDATE ai_connections SET isDefault = 0 WHERE userId = :userId AND id != :activeId")
    suspend fun clearDefaultExcept(userId: String, activeId: String)

    @Query("UPDATE ai_connections SET isDefault = 1, updatedAt = :updatedAt, syncState = 'PENDING' WHERE userId = :userId AND id = :connectionId")
    suspend fun markDefault(userId: String, connectionId: String, updatedAt: Long)

    @Transaction
    suspend fun setDefaultConnection(userId: String, connectionId: String, updatedAt: Long) {
        clearDefaultExcept(userId, connectionId)
        markDefault(userId, connectionId, updatedAt)
    }

    @Query("UPDATE ai_connections SET deleted = 1, syncState = 'PENDING', updatedAt = :updatedAt WHERE userId = :userId AND id = :id")
    suspend fun markDeleted(userId: String, id: String, updatedAt: Long)

    @Query("DELETE FROM ai_connections WHERE userId = :userId AND id = :id")
    suspend fun hardDelete(userId: String, id: String)

    @Query("DELETE FROM ai_connections WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)
}

@Database(
    entities = [
        UserEntity::class,
        GoalEntity::class,
        MilestoneEntity::class,
        TaskEntity::class,
        ActivityLogEntity::class,
        WellnessLogEntity::class,
        FocusRecordEntity::class,
        CoachMessageEntity::class,
        ReportEntity::class,
        OutdoorActivityEntity::class,
        AiConnectionEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class LifePathDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun goalDao(): GoalDao
    abstract fun milestoneDao(): MilestoneDao
    abstract fun taskDao(): TaskDao
    abstract fun activityLogDao(): ActivityLogDao
    abstract fun wellnessLogDao(): WellnessLogDao
    abstract fun focusRecordDao(): FocusRecordDao
    abstract fun coachMessageDao(): CoachMessageDao
    abstract fun reportDao(): ReportDao
    abstract fun outdoorActivityDao(): OutdoorActivityDao
    abstract fun aiConnectionDao(): AiConnectionDao

    companion object {
        @Volatile
        private var INSTANCE: LifePathDatabase? = null

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_connections` (
                        `id` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `providerType` TEXT NOT NULL,
                        `authMethod` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `endpointUrl` TEXT,
                        `selectedModel` TEXT NOT NULL,
                        `customAuthHeaderName` TEXT,
                        `secretKeyHint` TEXT NOT NULL,
                        `storageLocation` TEXT NOT NULL,
                        `executionMode` TEXT NOT NULL,
                        `capabilitiesJson` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `isDefault` INTEGER NOT NULL,
                        `lastTestedAtMillis` INTEGER NOT NULL,
                        `lastErrorSummary` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `syncState` TEXT NOT NULL,
                        `deleted` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): LifePathDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LifePathDatabase::class.java,
                    "lifepath_ai.db"
                ).addMigrations(MIGRATION_2_3).build().also { INSTANCE = it }
            }
        }
    }
}
