package com.example.data.remote

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write")
}

fun findFirestoreException(error: Throwable): FirebaseFirestoreException? =
    generateSequence(error) { it.cause }
        .filterIsInstance<FirebaseFirestoreException>()
        .firstOrNull()

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?,
    auth: FirebaseAuth = FirebaseAuth.getInstance()
): String {
    if (exception is CancellationException) throw exception
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = runCatching { auth.currentUser }.getOrNull()
    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email ?: JSONObject.NULL)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid ?: JSONObject.NULL)
        put("email", currentUser?.email ?: JSONObject.NULL)
        put("emailVerified", currentUser?.isEmailVerified ?: JSONObject.NULL)
        put("isAnonymous", currentUser?.isAnonymous ?: JSONObject.NULL)
        put("tenantId", currentUser?.tenantId ?: JSONObject.NULL)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path ?: JSONObject.NULL)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

fun formatFriendlyFirestoreError(error: Throwable, path: String? = null): String {
    val fsEx = findFirestoreException(error)
    return when (fsEx?.code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED -> {
            val scope = path?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "облака"
            "Нет прав доступа к данным ($scope). Нажмите «Синхронизировать» или войдите снова."
        }
        FirebaseFirestoreException.Code.UNAVAILABLE,
        FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
            "Сервер облачной синхронизации временно недоступен. Проверьте сеть и попробуйте позже."
        FirebaseFirestoreException.Code.UNAUTHENTICATED ->
            "Сессия Google устарела. Войдите в аккаунт заново."
        FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED ->
            "Превышена дневная квота Cloud Firestore."
        else -> error.localizedMessage?.take(180)?.takeIf { it.isNotBlank() }
            ?: "Ошибка синхронизации с облаком"
    }
}
