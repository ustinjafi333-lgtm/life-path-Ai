package com.example.di

import android.content.Context
import com.example.BuildConfig
import com.example.R
import com.example.data.ai.security.AndroidKeystoreSecretStore
import com.example.data.local.LifePathDatabase
import com.example.data.local.PreferencesManager
import com.example.data.remote.FirestoreDataSource
import com.example.data.remote.GeminiAiService
import com.example.data.repository.LifePathRepository
import com.google.firebase.firestore.FirebaseFirestore

/**
 * Clean constructor-injection dependency container for LifePath AI.
 * Resolves the named Firestore database ID from R.string.firestore_database_id at the DI boundary.
 */
class AppContainer private constructor(appContext: Context) {

    val secretStore: AndroidKeystoreSecretStore = AndroidKeystoreSecretStore(appContext)
    val preferences: PreferencesManager = PreferencesManager(appContext, secretStore)
    val database: LifePathDatabase by lazy { LifePathDatabase.getInstance(appContext) }

    // CRITICAL: Always initialize with named enterprise database ID from firebase_applet_config.xml
    val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(
            appContext.getString(R.string.firestore_database_id)
        )
    }

    val firestoreDataSource: FirestoreDataSource by lazy { FirestoreDataSource(firestore) }
    val aiService: GeminiAiService by lazy {
        GeminiAiService(
            preferencesManager = preferences,
            secretStore = secretStore,
            buildConfigKey = BuildConfig.BUILT_IN_GEMINI_API_KEY
        )
    }
    val repository: LifePathRepository by lazy {
        LifePathRepository(
            context = appContext,
            db = database,
            remote = firestoreDataSource,
            preferences = preferences,
            secretStore = secretStore
        )
    }

    companion object {
        @Volatile
        private var INSTANCE: AppContainer? = null

        fun getInstance(context: Context): AppContainer {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AppContainer(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
