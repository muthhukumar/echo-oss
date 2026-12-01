package com.muthukumar.echo

import android.app.Application
import com.muthukumar.echo.data.AppScope
import com.muthukumar.echo.data.settings.SettingsRepository
import com.muthukumar.echo.data.sync.SyncScheduler
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class EchoApp : Application() {
    @Inject lateinit var sync: SyncScheduler
    @Inject lateinit var settingsRepo: SettingsRepository
    @Inject @AppScope lateinit var scope: CoroutineScope

    override fun onCreate() {
        useFirebaseEmulator()
        super.onCreate()
        // Upload anything left from before (offline, or saved before sign-in), and back up daily.
        sync.requestSync()
        sync.schedulePeriodic()
        // Daily review reminder at the chosen time.
        Reminders.createChannel(this)
        scope.launch {
            settingsRepo.settings.map { it.reminderEnabled to it.reminderMinutes }.distinctUntilChanged()
                .collect { (on, minutes) -> Reminders.schedule(this@EchoApp, on, minutes) }
        }
        // Filters and denylist changes go to settings/app.
        scope.launch {
            settingsRepo.settings.map { it.captureRulesChangedAt }.distinctUntilChanged().drop(1).collect { sync.requestSync() }
        }
    }

    /** Local test builds only (see `firebaseEmulator` in app/build.gradle.kts). */
    private fun useFirebaseEmulator() {
        val host = BuildConfig.FIREBASE_EMULATOR
        if (host.isEmpty()) return
        com.google.firebase.firestore.FirebaseFirestore.getInstance().useEmulator(host, 8085)
        val auth = com.google.firebase.auth.FirebaseAuth.getInstance()
        auth.useEmulator(host, 9099)
        if (auth.currentUser == null) auth.signInAnonymously()
            .addOnSuccessListener { android.util.Log.i("EchoSync", "emulator sign-in: ${it.user?.uid}") }
            .addOnFailureListener { android.util.Log.w("EchoSync", "emulator sign-in failed", it) }
        android.util.Log.w("EchoSync", "using the Firebase emulators at $host")
    }
}
