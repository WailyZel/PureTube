package com.example.domain.model

data class AuthUser(
    val uid: String,
    val displayName: String,
    val email: String,
    val photoUrl: String?
)

sealed interface CloudSyncStatus {
    data object Idle : CloudSyncStatus
    data object Syncing : CloudSyncStatus
    data class Synced(val lastSyncedAtEpochMs: Long) : CloudSyncStatus
    data class Error(val message: String) : CloudSyncStatus
}
