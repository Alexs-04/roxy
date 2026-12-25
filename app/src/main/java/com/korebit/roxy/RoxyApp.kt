package com.korebit.roxy

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.korebit.roxy.data.LocalDatabase
import com.korebit.roxy.data.Photos
import com.korebit.roxy.data.RoxyApi
import com.korebit.roxy.data.RoxyRepository
import com.korebit.roxy.data.SyncWorker
import com.korebit.roxy.data.Synchronizer
import com.korebit.roxy.data.UserPreferences
import com.korebit.roxy.data.preferencesStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class RoxyApp : Application() {
    val container by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        container.start()
    }
}

/** App-wide dependencies, wired by hand. */
class AppContainer(private val context: Context, serverUrl: String = BuildConfig.SERVER_URL) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val database = Room.databaseBuilder(context, LocalDatabase::class.java, "roxy.db").build()

    /** The backup account is not offered when no server is configured. */
    val hasServer = serverUrl.isNotEmpty()
    val preferences = UserPreferences(context.preferencesStore)
    val photos = Photos(context)
    val repository = RoxyRepository(database, photos, onChange = ::scheduleSync)
    val synchronizer = Synchronizer(database, RoxyApi(serverUrl), preferences, photos, onSignedIn = ::scheduleSync)

    fun start() {
        scope.launch { repository.seedCatalog() }
    }

    /** Opening the app does not wait for WorkManager, which may be backing off after a failure. */
    fun syncNow() {
        if (hasServer) scope.launch { synchronizer.sync() }
    }

    private fun scheduleSync() {
        if (hasServer) SyncWorker.schedule(context)
    }
}
