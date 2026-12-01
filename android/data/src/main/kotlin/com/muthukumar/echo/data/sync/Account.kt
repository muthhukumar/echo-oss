package com.muthukumar.echo.data.sync

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.muthukumar.echo.data.AppScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/** The signed-in Google account (Firebase Auth). The app gets the Google ID token; this does the rest. */
@Singleton
class Account @Inject constructor(
    private val cloud: CloudSync,
    private val scheduler: SyncScheduler,
    @AppScope private val scope: CoroutineScope,
) {
    data class User(val uid: String, val email: String?, val name: String?)

    private val auth get() = FirebaseAuth.getInstance()
    private val _user = MutableStateFlow(auth.currentUser?.let { User(it.uid, it.email, it.displayName) })
    val user: StateFlow<User?> = _user

    init {
        auth.addAuthStateListener { a -> _user.value = a.currentUser?.let { User(it.uid, it.email, it.displayName) } }
    }

    /** Sign in to Firebase with a Google ID token, then restore and upload in the background. */
    suspend fun signInWithGoogle(idToken: String) {
        val result = auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).await()
        val uid = result.user?.uid ?: error("Sign-in returned no user")
        scope.launch {
            try {
                cloud.pullSettings(uid)
                cloud.restoreLexiconIfEmpty(uid)
            } catch (t: Throwable) {
                Log.w("EchoSync", "restore after sign-in failed", t)
            }
            scheduler.requestSync()
        }
    }

    fun signOut() = auth.signOut()
}
