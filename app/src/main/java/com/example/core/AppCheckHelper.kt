package com.example.core

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "AppCheckInit"
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val HARNESS_META_PREFS = "radja_appcheck_meta"
private const val HARNESS_TOKEN_SAVED_KEY = "harness_debug_token_saved"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
            val metaPrefs = context.getSharedPreferences(HARNESS_META_PREFS, Context.MODE_PRIVATE)

            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit() ensures token is persisted before DebugAppCheckProviderFactory reads it
                val committed = prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                metaPrefs.edit()
                    .putBoolean(HARNESS_TOKEN_SAVED_KEY, true)
                    .commit()
                Log.d(TAG, "App Check debug secret persisted synchronously (committed=$committed).")

                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                Log.d(TAG, "DebugAppCheckProviderFactory installed successfully (harness token).")
            } else if (metaPrefs.getBoolean(HARNESS_TOKEN_SAVED_KEY, false)) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                Log.d(TAG, "DebugAppCheckProviderFactory installed successfully (cached harness token).")
            } else if (installRecaptchaAppCheckProvider(context)) {
                Log.d(TAG, "RecaptchaAppCheckProviderFactory installed for standalone device launch.")
            } else {
                Log.w(TAG, "No FIREBASE_APPCHECK_DEBUG_TOKEN and no recaptcha_site_key; falling back to DebugAppCheckProviderFactory.")
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
            }
        } else {
            installRecaptchaAppCheckProvider(context)
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check: ${e::class.java.simpleName}: ${e.message}", e)
    }
}

private fun installRecaptchaAppCheckProvider(context: Context): Boolean {
    val resId = context.resources.getIdentifier(
        RECAPTCHA_SITE_KEY_RES,
        "string",
        context.packageName
    )
    if (resId == 0) {
        Log.e(TAG, "recaptcha_site_key string resource not found in package.")
        return false
    }
    val siteKey = context.getString(resId)
    if (siteKey.isBlank()) {
        Log.e(TAG, "recaptcha_site_key resource string is blank.")
        return false
    }
    return try {
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
            RecaptchaAppCheckProviderFactory.getInstance(siteKey)
        )
        Log.d(TAG, "RecaptchaAppCheckProviderFactory installed successfully.")
        true
    } catch (e: Exception) {
        Log.e(TAG, "Failed to install RecaptchaAppCheckProviderFactory: ${e::class.java.simpleName}: ${e.message}", e)
        false
    }
}

suspend fun diagnoseAppCheckToken(): String {
    return try {
        val tokenResult = withTimeoutOrNull(4_000L) {
            FirebaseAppCheck.getInstance().getAppCheckToken(false).await()
        }
        if (tokenResult == null) {
            "AppCheck token fetch timed out (>4s)"
        } else {
            "AppCheck token OK (expireTimeMillis=${tokenResult.expireTimeMillis})"
        }
    } catch (e: Exception) {
        Log.e(TAG, "App Check token diagnostic failed: ${e::class.java.simpleName}: ${e.message}", e)
        "AppCheck error: ${e::class.java.simpleName}: ${e.message}"
    }
}

