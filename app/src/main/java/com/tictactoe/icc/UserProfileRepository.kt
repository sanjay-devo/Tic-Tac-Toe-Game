package com.tictactoe.icc

import android.content.Context
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.MutableData
import com.google.firebase.database.Transaction

data class UserProfile(
    var uid: String = "",
    var name: String = "",
    var email: String = "",
    var photoUrl: String = "",
    var createdAt: Long = 0L,
    var lastLoginAt: Long = 0L
)

object UserProfileRepository {
    private const val PROFILE_CACHE = "signed_in_profile"
    private const val SETTINGS_PREFS = "tictactoe_prefs"

    fun saveFromFirebaseUser(context: Context, user: FirebaseUser) {
        val now = System.currentTimeMillis()
        val profile = UserProfile(
            uid = user.uid,
            name = user.displayName?.takeIf { it.isNotBlank() }
                ?: user.email?.substringBefore('@').orEmpty(),
            email = user.email.orEmpty(),
            photoUrl = user.photoUrl?.toString().orEmpty(),
            lastLoginAt = now
        )
        cacheProfile(context, profile)

        val localSettings = context.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)
        val userRef = userReference(user.uid)
        userRef.runTransaction(object : Transaction.Handler {
            override fun doTransaction(currentData: MutableData): Transaction.Result {
                val createdAt = currentData.child("createdAt").getValue(Long::class.java) ?: now
                currentData.child("uid").value = profile.uid
                currentData.child("name").value = profile.name
                currentData.child("email").value = profile.email
                currentData.child("photoUrl").value = profile.photoUrl
                currentData.child("createdAt").value = createdAt
                currentData.child("lastLoginAt").value = now

                val settings = currentData.child("settings")
                if (!settings.hasChildren()) {
                    settings.child("difficulty").value =
                        localSettings.getString("difficulty_level", "Easy") ?: "Easy"
                    settings.child("vibration").value = localSettings.getBoolean("vibration_enabled", true)
                }
                return Transaction.success(currentData)
            }

            override fun onComplete(
                error: com.google.firebase.database.DatabaseError?,
                committed: Boolean,
                currentData: DataSnapshot?
            ) {
                if (error != null) {
                    android.util.Log.e("UserProfileRepository", "Profile sync failed: ${error.message}")
                }
                if (currentData != null) {
                    try {
                        currentData.getValue(UserProfile::class.java)?.let { cacheProfile(context, it) }
                        applyRemoteSettings(context, currentData)
                    } catch (exception: Exception) {
                        android.util.Log.e("UserProfileRepository", "Unable to read profile", exception)
                    }
                }
            }
        })
    }

    fun userReference(uid: String) = FirebaseDatabase.getInstance().reference
        .child("ttt")
        .child("users")
        .child(uid)

    fun cachedProfile(context: Context, uid: String): UserProfile? {
        val preferences = context.getSharedPreferences(PROFILE_CACHE, Context.MODE_PRIVATE)
        if (preferences.getString("uid", null) != uid) return null
        return UserProfile(
            uid = uid,
            name = preferences.getString("name", "").orEmpty(),
            email = preferences.getString("email", "").orEmpty(),
            photoUrl = preferences.getString("photoUrl", "").orEmpty(),
            createdAt = preferences.getLong("createdAt", 0L),
            lastLoginAt = preferences.getLong("lastLoginAt", 0L)
        )
    }

    fun cacheProfile(context: Context, profile: UserProfile) {
        context.getSharedPreferences(PROFILE_CACHE, Context.MODE_PRIVATE).edit()
            .putString("uid", profile.uid)
            .putString("name", profile.name)
            .putString("email", profile.email)
            .putString("photoUrl", profile.photoUrl)
            .putLong("createdAt", profile.createdAt)
            .putLong("lastLoginAt", profile.lastLoginAt)
            .apply()
    }

    fun clearCachedProfile(context: Context) {
        context.getSharedPreferences(PROFILE_CACHE, Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun applyRemoteSettings(context: Context, userSnapshot: DataSnapshot) {
        val settings = userSnapshot.child("settings")
        if (!settings.exists()) return

        val preferences = context.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE).edit()
        settings.child("difficulty").getValue(String::class.java)?.let {
            preferences.putString("difficulty_level", it)
        }
        settings.child("vibration").getValue(Boolean::class.java)?.let {
            preferences.putBoolean("vibration_enabled", it)
        }
        preferences.apply()
    }

    fun updateSetting(uid: String?, key: String, value: Any) {
        if (uid.isNullOrBlank()) return
        userReference(uid).child("settings").child(key).setValue(value)
    }
}