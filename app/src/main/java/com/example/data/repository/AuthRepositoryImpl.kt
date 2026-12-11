package com.example.data.repository

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.data.remote.CloudSyncManager
import com.example.domain.model.AuthUser
import com.example.domain.model.CloudSyncStatus
import com.example.domain.repository.AuthRepository
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

class SignInCancelledException : Exception("Вход отменён")

@Singleton
class AuthRepositoryImpl @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val firebaseAuth: FirebaseAuth,
    private val cloudSyncManager: CloudSyncManager
) : AuthRepository {

    override val syncStatus: StateFlow<CloudSyncStatus> = cloudSyncManager.syncStatus

    private val _currentUser = MutableStateFlow(firebaseAuth.currentUser?.toAuthUser())
    override val currentUser: StateFlow<AuthUser?> = _currentUser.asStateFlow()

    private val authStateListener = FirebaseAuth.AuthStateListener { auth ->
        val fbUser = auth.currentUser
        if (fbUser != null) {
            cloudSyncManager.startSync(fbUser)
            _currentUser.value = fbUser.toAuthUser()
        } else {
            cloudSyncManager.stopSync()
            _currentUser.value = null
        }
    }

    init {
        firebaseAuth.addAuthStateListener(authStateListener)
        firebaseAuth.currentUser?.let { initial ->
            cloudSyncManager.startSync(initial)
            _currentUser.value = initial.toAuthUser()
        }
    }

    override suspend fun signInWithGoogle(activityContext: Context): Result<AuthUser> = try {
        val credentialManager = CredentialManager.create(activityContext)
        val webClientId = appContext.getString(R.string.default_web_client_id)
        val signInOption = GetSignInWithGoogleOption.Builder(webClientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        val result = credentialManager.getCredential(
            context = activityContext,
            request = request
        )
        val credential = result.credential
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val googleCred = GoogleIdTokenCredential.createFrom(credential.data)
            val firebaseCred = GoogleAuthProvider.getCredential(googleCred.idToken, null)
            val authResult = firebaseAuth.signInWithCredential(firebaseCred).await()
            val signedIn = authResult.user
                ?: throw IllegalStateException("Не удалось получить профиль пользователя")
            cloudSyncManager.startSync(signedIn)
            val authUser = signedIn.toAuthUser()
            _currentUser.value = authUser
            Result.success(authUser)
        } else {
            Result.failure(IllegalStateException("Неподдерживаемый тип учётных данных"))
        }
    } catch (ce: GetCredentialCancellationException) {
        Result.failure(SignInCancelledException())
    } catch (nce: NoCredentialException) {
        Result.failure(IllegalStateException("На устройстве не найден Google-аккаунт. Добавьте аккаунт в настройках Android."))
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun signOut() {
        withContext(NonCancellable) {
            cloudSyncManager.stopSync()
            _currentUser.value = null
            runCatching {
                CredentialManager.create(appContext)
                    .clearCredentialState(ClearCredentialStateRequest())
            }
            firebaseAuth.signOut()
        }
    }

    override suspend fun syncNow(): Result<Unit> = cloudSyncManager.syncNow()

    private fun FirebaseUser.toAuthUser(): AuthUser = AuthUser(
        uid = uid,
        displayName = displayName?.takeIf { it.isNotBlank() } ?: email?.substringBefore('@') ?: "Профиль Google",
        email = email.orEmpty(),
        photoUrl = photoUrl?.toString()
    )
}
