package com.example.pet.data.repository

import android.content.Context
import androidx.core.content.edit
import com.example.pet.data.UserRole

interface AuthStorage {
    var sessionId: String?
    var email: String?
    var role: UserRole?
    var fullName: String?
    var phone: String?
    var userId: String?
        get() = null
        set(_) {}
    var joinedAt: String?
        get() = null
        set(_) {}
    var avatarUri: String?
        get() = null
        set(_) {}
    var pendingRegisterEmail: String?
    var pendingRegisterRole: UserRole?
    var pendingResetEmail: String?
    var pendingResetToken: String?
    fun clearSession()
}

class PrefsAuthStorage(context: Context) : AuthStorage {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override var sessionId: String?
        get() = prefs.getString(KEY_SESSION, null)
        set(value) = prefs.edit {
            if (value == null) remove(KEY_SESSION) else putString(KEY_SESSION, value)
        }

    override var email: String?
        get() = prefs.getString(KEY_EMAIL, null)
        set(value) = prefs.edit {
            if (value == null) remove(KEY_EMAIL) else putString(KEY_EMAIL, value)
        }

    override var role: UserRole?
        get() = prefs.getString(KEY_ROLE, null)?.let { name ->
            UserRole.entries.firstOrNull { it.name == name }
        }
        set(value) = prefs.edit {
            if (value == null) remove(KEY_ROLE) else putString(KEY_ROLE, value.name)
        }

    override var fullName: String?
        get() = prefs.getString(KEY_FULL_NAME, null)
        set(value) = prefs.edit {
            if (value == null) remove(KEY_FULL_NAME) else putString(KEY_FULL_NAME, value)
        }

    override var phone: String?
        get() = prefs.getString(KEY_PHONE, null)
        set(value) = prefs.edit {
            if (value == null) remove(KEY_PHONE) else putString(KEY_PHONE, value)
        }

    override var userId: String?
        get() = prefs.getString(KEY_USER_ID, null)
        set(value) = prefs.edit {
            if (value == null) remove(KEY_USER_ID) else putString(KEY_USER_ID, value)
        }

    override var joinedAt: String?
        get() = prefs.getString(KEY_JOINED_AT, null)
        set(value) = prefs.edit {
            if (value == null) remove(KEY_JOINED_AT) else putString(KEY_JOINED_AT, value)
        }

    override var avatarUri: String?
        get() = prefs.getString(KEY_AVATAR_URI, null)
        set(value) = prefs.edit {
            if (value == null) remove(KEY_AVATAR_URI) else putString(KEY_AVATAR_URI, value)
        }

    override var pendingRegisterEmail: String?
        get() = prefs.getString(KEY_PENDING_REGISTER_EMAIL, null)
        set(value) = prefs.edit {
            if (value == null) remove(KEY_PENDING_REGISTER_EMAIL) else putString(KEY_PENDING_REGISTER_EMAIL, value)
        }

    override var pendingRegisterRole: UserRole?
        get() = prefs.getString(KEY_PENDING_REGISTER_ROLE, null)?.let { name ->
            UserRole.entries.firstOrNull { it.name == name }
        }
        set(value) = prefs.edit {
            if (value == null) remove(KEY_PENDING_REGISTER_ROLE) else putString(KEY_PENDING_REGISTER_ROLE, value.name)
        }

    override var pendingResetEmail: String?
        get() = prefs.getString(KEY_PENDING_RESET_EMAIL, null)
        set(value) = prefs.edit {
            if (value == null) remove(KEY_PENDING_RESET_EMAIL) else putString(KEY_PENDING_RESET_EMAIL, value)
        }

    override var pendingResetToken: String?
        get() = prefs.getString(KEY_PENDING_RESET_TOKEN, null)
        set(value) = prefs.edit {
            if (value == null) remove(KEY_PENDING_RESET_TOKEN) else putString(KEY_PENDING_RESET_TOKEN, value)
        }

    override fun clearSession() {
        prefs.edit {
            remove(KEY_SESSION)
            remove(KEY_EMAIL)
            remove(KEY_ROLE)
            remove(KEY_FULL_NAME)
            remove(KEY_PHONE)
            remove(KEY_USER_ID)
            remove(KEY_JOINED_AT)
            remove(KEY_AVATAR_URI)
        }
    }

    private companion object {
        const val PREFS_NAME = "pet_auth"
        const val KEY_SESSION = "session_id"
        const val KEY_EMAIL = "email"
        const val KEY_ROLE = "role"
        const val KEY_FULL_NAME = "full_name"
        const val KEY_PHONE = "phone"
        const val KEY_USER_ID = "user_id"
        const val KEY_JOINED_AT = "joined_at"
        const val KEY_AVATAR_URI = "avatar_uri"
        const val KEY_PENDING_REGISTER_EMAIL = "pending_register_email"
        const val KEY_PENDING_REGISTER_ROLE = "pending_register_role"
        const val KEY_PENDING_RESET_EMAIL = "pending_reset_email"
        const val KEY_PENDING_RESET_TOKEN = "pending_reset_token"
    }
}
