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

    val database: LifePathDatabase = LifePathDatabase.getInstance(appContext)
    val preferences: PreferencesManager = PreferencesManager(appContext)

    // CRITICAL: Always initialize with named enterprise database ID from firebase_applet_config.xml
    val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(
        appContext.getString(R.string.firestore_database_id)
    )

    val firestoreDataSource: FirestoreDataSource = FirestoreDataSource(firestore)
    val aiService: FirebaseAiService = FirebaseAiService()
    val repository: LifePathRepository = LifePathRepository(
        context = appContext,
        db = database,
        remote = firestoreDataSource,
        preferences = preferences
    )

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
