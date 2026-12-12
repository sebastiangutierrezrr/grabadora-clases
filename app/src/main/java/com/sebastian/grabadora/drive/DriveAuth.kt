package com.sebastian.grabadora.drive

import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.tasks.await

/**
 * Google permission to use Drive, with the most limited scope: drive.file
 * (the app only sees the files and folders it created itself).
 */
object DriveAuth {
    const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"

    val request: AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
        .build()

    /** Starts authorization. If the result has a resolution, the screen must show Google's consent UI. */
    suspend fun authorize(context: Context): AuthorizationResult =
        Identity.getAuthorizationClient(context).authorize(request).await()

    /**
     * Gets an access token without showing anything (for background uploads).
     * Returns null if the user must connect again from the app.
     */
    suspend fun tokenSilently(context: Context): String? {
        val result = authorize(context)
        return if (result.hasResolution()) null else result.accessToken
    }

    /** Forgets a token that Drive rejected, so the next call gets a fresh one. */
    suspend fun clearToken(context: Context, token: String) {
        runCatching {
            Identity.getAuthorizationClient(context)
                .clearToken(ClearTokenRequest.builder().setToken(token).build()).await()
        }
    }
}
