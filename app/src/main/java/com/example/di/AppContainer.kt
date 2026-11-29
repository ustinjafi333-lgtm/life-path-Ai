package com.example.di

import android.content.Context
import com.example.R
import com.example.data.local.LifePathDatabase
import com.example.data.local.PreferencesManager
import com.example.data.remote.FirebaseAiService
import com.example.data.remote.FirestoreDataSource
import com.example.data.repository.LifePathRepository
import com.google.firebase.firestore.FirebaseFirestore

/**
 * Clean constructor-injection dependency container for LifePath AI.
 * Resolves the named Firestore database ID from R.string.firestore_database_id at the DI boundary.
 */
class AppContainer private constructor(appContext: Context) {

    val preferences: PreferencesManager = PreferencesManager(appContext)
    val database: LifePathDatabase by lazy { LifePathDatabase.getInstance(appContext) }

    // CRITICAL: Always initialize with named enterprise database ID from firebase_applet_config.xml
    val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(
            appContext.getString(R.string.firestore_database_id)
        )
    }

    val firestoreDataSource: FirestoreDataSource by lazy { FirestoreDataSource(firestore) }
    val aiService: FirebaseAiService by lazy { FirebaseAiService() }
    val repository: LifePathRepository by lazy {
        LifePathRepository(
            context = appContext,
            db = database,
            remote = firestoreDataSource,
            preferences = preferences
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
