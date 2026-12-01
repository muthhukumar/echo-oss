package com.muthukumar.echo.ui

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.muthukumar.echo.R
import com.muthukumar.echo.capture.AppPolicy
import com.muthukumar.echo.data.capture.CaptureStore
import com.muthukumar.echo.data.db.CaptureDayEntity
import com.muthukumar.echo.data.db.EchoDatabase
import com.muthukumar.echo.data.db.EntryEntity
import com.muthukumar.echo.data.settings.SettingsRepository
import com.muthukumar.echo.data.sync.Account
import com.muthukumar.echo.data.sync.CloudSync
import com.muthukumar.echo.data.sync.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** An app installed on the phone, for the denylist and allowlist editor. */
data class InstalledApp(val pkg: String, val label: String, val deniedByDefault: Boolean)

/** Capture, sign-in and sync for the companion app. */
@HiltViewModel
class CaptureViewModel @Inject constructor(
    private val app: Application,
    private val account: Account,
    private val cloud: CloudSync,
    private val scheduler: SyncScheduler,
    private val store: CaptureStore,
    private val settingsRepo: SettingsRepository,
    private val db: EchoDatabase,
) : AndroidViewModel(app) {

    val user: StateFlow<Account.User?> = account.user
    val syncStatus: StateFlow<CloudSync.Status> = cloud.status
    val unsynced: StateFlow<Int> = store.unsyncedCount().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val today: StateFlow<CaptureDayEntity?> = store.today().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val recent: StateFlow<List<EntryEntity>> = store.recent(100).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message
    private val _apps = MutableStateFlow<List<InstalledApp>>(emptyList())
    val apps: StateFlow<List<InstalledApp>> = _apps

    fun consumeMessage() { _message.value = null }

    fun signIn(activity: Activity) = viewModelScope.launch {
        _busy.value = true
        try {
            val option = GetSignInWithGoogleOption.Builder(app.getString(R.string.default_web_client_id)).build()
            val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
            val cred = CredentialManager.create(activity).getCredential(activity, request).credential
            require(cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) { "Unexpected credential" }
            account.signInWithGoogle(GoogleIdTokenCredential.createFrom(cred.data).idToken)
            _message.value = "Signed in. Messages will sync."
        } catch (_: GetCredentialCancellationException) {
        } catch (t: Throwable) {
            Log.w("EchoSignIn", "sign-in failed", t)
            _message.value = "Couldn't sign in: ${t.message ?: t.javaClass.simpleName}"
        } finally {
            _busy.value = false
        }
    }

    fun signOut() = viewModelScope.launch {
        account.signOut()
        try { CredentialManager.create(app).clearCredentialState(ClearCredentialStateRequest()) } catch (_: Throwable) {}
        _message.value = "Signed out. New messages stay on this phone until you sign in."
    }

    fun syncNow() {
        scheduler.requestSync(forceBackup = true)
        _message.value = if (user.value == null) "Sign in first" else "Syncing…"
    }

    /** Pause capture until [until] (epoch ms), or until resumed when null. */
    fun pause(until: Long?) = viewModelScope.launch {
        settingsRepo.update { if (until == null) it.copy(captureEnabled = false) else it.copy(captureEnabled = true, capturePausedUntil = until) }
    }

    fun resume() = viewModelScope.launch { settingsRepo.update { it.copy(captureEnabled = true, capturePausedUntil = 0L) } }

    fun pauseOneHour() = pause(System.currentTimeMillis() + 3_600_000L)

    fun pauseUntilTomorrow() = pause(
        LocalDate.now().plusDays(1).atTime(6, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    )

    fun delete(id: String) = viewModelScope.launch {
        db.entries().delete(id)
        cloud.deleteEntry(id)
    }

    fun loadApps() = viewModelScope.launch {
        val policy = AppPolicy()
        _apps.value = withContext(Dispatchers.IO) {
            val pm = app.packageManager
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.packageName }
                .distinct()
                .filter { it != app.packageName }
                .map { pkg ->
                    val label = try { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }
                    InstalledApp(pkg, label, policy.deniedByDefault(pkg))
                }
                .sortedWith(compareByDescending<InstalledApp> { it.deniedByDefault }.thenBy { it.label.lowercase() })
        }
    }
}
