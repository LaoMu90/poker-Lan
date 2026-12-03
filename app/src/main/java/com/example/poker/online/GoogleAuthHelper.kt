package com.example.poker.online

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

private fun resolveDefaultWebClientId(context: Context): String {
    val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
    return if (resId != 0) context.getString(resId) else ""
}

suspend fun attemptAutoSignIn(
    activity: Activity,
    onSuccess: (FirebaseUser) -> Unit,
    onFallbackToManual: () -> Unit
) {
    val webClientId = resolveDefaultWebClientId(activity)
    if (webClientId.isBlank()) {
        onFallbackToManual()
        return
    }
    val credentialManager = CredentialManager.create(activity)
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(webClientId)
        .setAutoSelectEnabled(true)
        .build()

    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    try {
        val result = credentialManager.getCredential(activity, request)
        val credential = result.credential
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
            val firebaseCred = GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)
            val authResult = Firebase.auth.signInWithCredential(firebaseCred).await()
            val user = authResult.user
            if (user != null) {
                onSuccess(user)
            } else {
                onFallbackToManual()
            }
        } else {
            onFallbackToManual()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: NoCredentialException) {
        Log.d("Auth", "No previously authorized Google account found; waiting for manual tap.")
        onFallbackToManual()
    } catch (e: GetCredentialCancellationException) {
        Log.w("Auth", "Silent Google sign-in cancelled", e)
        onFallbackToManual()
    } catch (e: Exception) {
        Log.w("Auth", "Silent Google sign-in fallback", e)
        onFallbackToManual()
    }
}

suspend fun onGoogleSignInClicked(
    activity: Activity,
    onSuccess: (FirebaseUser) -> Unit,
    onCancelled: () -> Unit,
    onError: (String) -> Unit
) {
    val webClientId = resolveDefaultWebClientId(activity)
    if (webClientId.isBlank()) {
        onError("Thiếu cấu hình Google Sign-In (google-services.json).")
        return
    }
    val credentialManager = CredentialManager.create(activity)
    val signInOption = GetSignInWithGoogleOption.Builder(webClientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    try {
        val result = credentialManager.getCredential(activity, request)
        val credential = result.credential
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
            val firebaseCred = GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)
            val authResult = Firebase.auth.signInWithCredential(firebaseCred).await()
            val user = authResult.user
            if (user != null) {
                onSuccess(user)
            } else {
                onError("Không thể hoàn tất đăng nhập Google.")
            }
        } else {
            onError("Loại thông tin đăng nhập không được hỗ trợ.")
        }
    } catch (e: GetCredentialCancellationException) {
        Log.w("Auth", "User cancelled sign-in", e)
        onCancelled()
    } catch (e: GetCredentialException) {
        Log.e("Auth", "Google sign-in failed", e)
        onError("Đăng nhập Google thất bại: ${e.localizedMessage ?: "Vui lòng thử lại."}")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e("Auth", "Firebase Google auth failed", e)
        onError("Lỗi xác thực tài khoản: ${e.localizedMessage ?: "Vui lòng kiểm tra kết nối mạng."}")
    }
}

suspend fun signOutGoogle(context: Context) {
    withContext(NonCancellable) {
        try {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        } catch (e: Exception) {
            Log.w("Auth", "Failed to clear credential state on sign-out", e)
        }
        Firebase.auth.signOut()
    }
}
