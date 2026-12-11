package com.example.domain.repository

import android.content.Context
import com.example.domain.model.AuthUser
import com.example.domain.model.CloudSyncStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface AuthRepository {
    val currentUser: Flow<AuthUser?>
    val syncStatus: StateFlow<CloudSyncStatus>
    suspend fun signInWithGoogle(activityContext: Context): Result<AuthUser>
    suspend fun signOut()
    suspend fun syncNow(): Result<Unit>
}
