package com.example.bajeti

import android.app.Application
import android.util.Log
import com.clerk.api.Clerk

class BajetiApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val publishableKey: String = BuildConfig.CLERK_PUBLISHABLE_KEY
        if (publishableKey.isNotBlank() && !publishableKey.contains("replace_me")) {
            Clerk.initialize(this, publishableKey = publishableKey)
        } else {
            Log.w(TAG, "Clerk publishable key not set. Add CLERK_PUBLISHABLE_KEY to gradle.properties. See https://dashboard.clerk.com")
        }
    }

    companion object {
        private const val TAG = "BajetiApplication"
    }
}
