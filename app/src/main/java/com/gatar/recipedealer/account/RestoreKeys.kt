package com.gatar.recipedealer.account

import android.content.Context
import android.util.Base64
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CreateRestoreCredentialRequest
import androidx.credentials.CreateRestoreCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetRestoreCredentialOption
import androidx.credentials.RestoreCredential
import androidx.credentials.exceptions.NoCredentialException
import androidx.credentials.exceptions.restorecredential.E2eeUnavailableException
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.BackendClient
import com.gatar.recipedealer.settings.AppEnvironment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.SecureRandom

/**
 * Restore keys (Credential Manager "Restore Credentials", accounts plan §6, stage 7): a key pair the system keeps per
 * app and moves to a new phone (device-to-device transfer, or the end-to-end encrypted Google backup). The server
 * holds the public half of this device's key; on a new phone the app signs with it and continues as the same person
 * without logging in. One key per app on a phone: production and stage take turns ([registeredFor]).
 */
object RestoreKeys {
    private const val TAG = "RestoreKeys"
    const val RP_ID = "recipedealer.com"
    private val json = Json { ignoreUnknownKeys = true }

    /** The environment a key's user handle names (the server's public host); null = unknown. */
    fun environmentOf(userHandle: String?): AppEnvironment? = when {
        userHandle == null -> null
        userHandle.startsWith("stage.") -> AppEnvironment.STAGE
        userHandle == RP_ID -> AppEnvironment.PROD
        else -> null
    }

    /** `response.userHandle` (base64url) of an authenticationResponseJson as text. */
    fun userHandle(authenticationResponseJson: String): String? = runCatching {
        val response = json.parseToJsonElement(authenticationResponseJson).jsonObject["response"] as JsonObject
        val encoded = response["userHandle"]?.jsonPrimitive?.content ?: return null
        String(Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP), Charsets.UTF_8)
    }.getOrNull()

    /** Request options signed only on the phone (no server): to learn whether there is a key and whose it is. */
    fun localRequestJson(): String {
        val challenge = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val encoded = Base64.encodeToString(challenge, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        return """{"challenge":"$encoded","rpId":"$RP_ID","allowCredentials":[],"timeout":60000,"userVerification":"discouraged"}"""
    }

    /** Signs [requestJson] with this phone's restore key: the authenticationResponseJson, null when there is none. */
    suspend fun sign(context: Context, requestJson: String): String? = try {
        val request = GetCredentialRequest.Builder().addCredentialOption(GetRestoreCredentialOption(requestJson)).build()
        val credential = CredentialManager.create(context).getCredential(context, request).credential
        (credential as? RestoreCredential)?.authenticationResponseJson
    } catch (_: NoCredentialException) {
        null
    } catch (e: Exception) {
        Log.w(TAG, "restore key not readable: ${e.javaClass.simpleName} ${e.message}")
        null
    }

    /**
     * Creates this phone's key for the signed-in device and gives the server its public half. Cloud backup when the
     * phone can (screen lock, backup on), else device-to-device transfer only. True when the server stored it.
     */
    suspend fun register(context: Context, client: BackendClient): Boolean {
        val options = (client.restoreKeyOptions() as? ApiResult.Ok)?.value?.requestJson ?: return false
        val manager = CredentialManager.create(context)
        val response = try {
            try {
                manager.createCredential(context, CreateRestoreCredentialRequest(options, isCloudBackupEnabled = true))
            } catch (_: E2eeUnavailableException) {
                manager.createCredential(context, CreateRestoreCredentialRequest(options, isCloudBackupEnabled = false))
            }
        } catch (e: Exception) {
            Log.w(TAG, "restore key not created: ${e.javaClass.simpleName} ${e.message}")
            return false
        }
        val responseJson = (response as? CreateRestoreCredentialResponse)?.responseJson
            ?: response.data.getString(CreateRestoreCredentialResponse.BUNDLE_KEY_CREATE_RESTORE_CREDENTIAL_RESPONSE)
            ?: run { Log.w(TAG, "restore key not created: empty response"); return false }
        val stored = client.putRestoreKey(responseJson)
        if (stored !is ApiResult.Ok) Log.w(TAG, "restore key refused: $stored")
        return stored is ApiResult.Ok
    }

    /** Forgets this phone's key ("Odłącz", "Usuń mnie z domu", a refused key): a new phone must not restore it. */
    suspend fun clear(context: Context) {
        runCatching {
            CredentialManager.create(context)
                .clearCredentialState(ClearCredentialStateRequest(ClearCredentialStateRequest.TYPE_CLEAR_RESTORE_CREDENTIAL))
        }.onFailure { Log.w(TAG, "restore key not cleared: ${it.message}") }
    }
}
