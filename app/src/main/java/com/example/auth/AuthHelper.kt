package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private tailrec fun Context.findActivity(): Activity? =
  when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
  }

internal fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
  val listener = FirebaseAuth.AuthStateListener { auth -> trySend(auth.currentUser) }
  addAuthStateListener(listener)
  awaitClose { removeAuthStateListener(listener) }
}

fun attemptAutoSignIn(
  context: Context,
  credentialManager: CredentialManager?,
  onAuthSuccess: () -> Unit,
  onUnauthenticated: () -> Unit,
  scope: CoroutineScope,
): Job? {
  if (Firebase.auth.currentUser != null) {
    onAuthSuccess()
    return null
  }
  if (credentialManager == null) {
    onUnauthenticated()
    return null
  }
  val activity = context.findActivity()
  if (activity == null) {
    onUnauthenticated()
    return null
  }
  val gmsAvailable =
    runCatching {
      GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(activity) ==
        ConnectionResult.SUCCESS
    }.getOrDefault(false)
  if (!gmsAvailable) {
    onUnauthenticated()
    return null
  }
  val clientId =
    try {
      context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
      onUnauthenticated()
      return null
    }
  val googleIdOption =
    GetGoogleIdOption.Builder()
      .setFilterByAuthorizedAccounts(true)
      .setServerClientId(clientId)
      .setAutoSelectEnabled(true)
      .build()
  val request = GetCredentialRequest.Builder().addCredentialOption(googleIdOption).build()
  return scope.launch {
    try {
      val response =
        withTimeoutOrNull(3_500L) { credentialManager.getCredential(activity, request) }
      val cred = response?.credential
      if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
        Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
        onAuthSuccess()
      } else {
        onUnauthenticated()
      }
    } catch (e: CancellationException) {
      throw e
    } catch (_: Throwable) {
      onUnauthenticated()
    }
  }
}

@Composable
fun GoogleSignInButton(
  onAuthSuccess: () -> Unit,
  onAuthError: (String) -> Unit,
  onAuthCancelled: () -> Unit = {},
  onBeforeSignIn: () -> Unit = {},
  onLoadingChanged: (Boolean) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val credentialManager = remember(context) { runCatching { CredentialManager.create(context) }.getOrNull() }
  var isLoading by remember { mutableStateOf(false) }

  Button(
    onClick = {
      onBeforeSignIn()
      isLoading = true
      onLoadingChanged(true)
      onGoogleSignInClicked(
        context = context,
        credentialManager = credentialManager,
        onAuthSuccess = {
          isLoading = false
          onLoadingChanged(false)
          onAuthSuccess()
        },
        onAuthError = { msg ->
          isLoading = false
          onLoadingChanged(false)
          onAuthError(msg)
        },
        scope = scope,
        onAuthCancelled = {
          isLoading = false
          onLoadingChanged(false)
          onAuthCancelled()
        },
      )
    },
    enabled = !isLoading,
    shape = RoundedCornerShape(12.dp),
    colors =
      ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
      ),
    modifier = modifier.fillMaxWidth().height(52.dp).testTag("google_sign_in_button"),
  ) {
    if (isLoading) {
      CircularProgressIndicator(
        modifier = Modifier.size(22.dp),
        color = MaterialTheme.colorScheme.onPrimary,
        strokeWidth = 2.5.dp,
      )
    } else {
      Icon(
        imageVector = Icons.AutoMirrored.Filled.Login,
        contentDescription = null,
        modifier = Modifier.size(20.dp),
      )
      Spacer(modifier = Modifier.width(10.dp))
      Text(
        text = stringResource(R.string.sign_in_with_google),
        style = MaterialTheme.typography.labelLarge,
      )
    }
  }
}

fun onGoogleSignInClicked(
  context: Context,
  credentialManager: CredentialManager?,
  onAuthSuccess: () -> Unit,
  onAuthError: (String) -> Unit,
  scope: CoroutineScope,
  onAuthCancelled: () -> Unit = {},
) {
  if (credentialManager == null) {
    onAuthError(context.getString(R.string.auth_play_services_unavailable))
    return
  }
  val clientId =
    try {
      context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
      onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
      return
    }
  val activity = context.findActivity()
  if (activity == null) {
    onAuthError("Unable to launch Google Sign-In without an Activity context")
    return
  }
  val gmsStatus =
    runCatching { GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(activity) }
      .getOrDefault(ConnectionResult.SERVICE_MISSING)
  if (gmsStatus != ConnectionResult.SUCCESS) {
    val reason =
      runCatching { GoogleApiAvailability.getInstance().getErrorString(gmsStatus) }
        .getOrDefault("Unavailable")
    Log.w("Auth", "Google Play Services unavailable: status=$gmsStatus ($reason)")
    onAuthError("${context.getString(R.string.auth_play_services_unavailable)} ($reason)")
    return
  }
  val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
  val request = GetCredentialRequest.Builder().addCredentialOption(signInOption).build()
  scope.launch {
    try {
      val cred = credentialManager.getCredential(activity, request).credential
      if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
        Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
        onAuthSuccess()
      } else {
        onAuthError("Unexpected credential type")
      }
    } catch (e: GetCredentialCancellationException) {
      Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
      onAuthCancelled()
    } catch (e: NoCredentialException) {
      Log.w("Auth", "No Google credentials available on device: ${e.message}", e)
      onAuthError(context.getString(R.string.auth_no_account_error))
    } catch (e: CancellationException) {
      throw e
    } catch (e: Throwable) {
      Log.e("Auth", "Google Sign-In failed", e)
      val detail = e.localizedMessage?.takeIf { it.isNotBlank() }
      onAuthError(detail ?: "Sign in failed (${e::class.java.simpleName})")
    }
  }
}

fun signOut(
  credentialManager: CredentialManager?,
  scope: CoroutineScope,
  beforeSignOut: suspend () -> Unit = {},
  onSignOutComplete: () -> Unit = {},
) {
  scope.launch {
    withContext(NonCancellable) {
      try {
        beforeSignOut()
      } catch (e: Exception) {
        Log.w("Auth", "Cleanup before sign-out failed: ${e.message}")
      }
      try {
        credentialManager?.clearCredentialState(ClearCredentialStateRequest())
      } catch (e: Throwable) {
        Log.w("Auth", "Failed to clear credential state: ${e.message}")
      } finally {
        runCatching { Firebase.auth.signOut() }
        onSignOutComplete()
      }
    }
  }
}

fun deleteAccount(
  credentialManager: CredentialManager?,
  scope: CoroutineScope,
  beforeDelete: suspend () -> Unit = {},
  onSuccess: () -> Unit = {},
  onError: (String) -> Unit = {},
) {
  scope.launch {
    withContext(NonCancellable) {
      try {
        beforeDelete()
        val user = Firebase.auth.currentUser
        if (user == null) {
          onSuccess()
          return@withContext
        }
        user.delete().await()
        try {
          credentialManager?.clearCredentialState(ClearCredentialStateRequest())
        } catch (e: Throwable) {
          Log.w("Auth", "Failed clearing credential state after account deletion: ${e.message}")
        }
        runCatching { Firebase.auth.signOut() }
        onSuccess()
      } catch (_: FirebaseAuthRecentLoginRequiredException) {
        onError("For security, please Sign Out and Sign In again, then tap Delete Account immediately.")
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.e("Auth", "Account deletion failed", e)
        onError(e.localizedMessage ?: "Unable to delete account right now. Please try again.")
      }
    }
  }
}
